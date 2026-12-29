/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.drools.base.reteoo.sequencing.signalprocessors;

import java.util.Arrays;
import java.util.function.LongPredicate;

import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.PropagationTimer;

public class LogicCircuit {

    private final LogicGate[] gates;

    private final boolean completesAtActivation;

        public LogicCircuit(LogicGate... gates) {
            this(false, gates);
        }

        private LogicCircuit(boolean completesAtActivation, LogicGate[] gates) {
            if (gates.length > Long.SIZE) {
                throw new IllegalArgumentException("LogicCircuit: supports at most 64 gates; got " + gates.length);
            }
            int counters = 0;
            for (LogicGate gate : gates) {
                for (ConditionalSignalCounter counter : gate.getInputCounters()) {
                    if (counter != null) {
                        counters++;
                    }
                }
                if (gate.getOutput() instanceof ConditionalSignalCounter) {
                    counters++;
                }
            }
            if (counters > Long.SIZE) {
                throw new IllegalArgumentException("LogicCircuit: supports at most 64 counters; got " + counters);
            }
            for (int i = 0; i < gates.length; i++) {
                gates[i].assignMatchedBit(1L << i);
            }
            for (int i = 0; i < gates.length; i++) {
                if (isVeto(gates[i].getOutput())) {
                    assignVetoInput(gates[i], true);
                }
            }
            // Cleared after marking: a gate that feeds a veto tree and the main tree is an input of the match.
            for (int i = 0; i < gates.length; i++) {
                SignalProcessor output = gates[i].getOutput();
                if (!isVeto(output) && !isTreeLink(output)) {
                    assignVetoInput(gates[i], false);
                }
            }
            this.gates = gates;
            this.completesAtActivation = completesAtActivation;
        }

    private static boolean isVeto(SignalProcessor output) {
        return output == VetoSignalProcessor.get() ||
               (output instanceof ConditionalSignalCounter && ((ConditionalSignalCounter) output).getOutput() == VetoSignalProcessor.get());
    }

    private static boolean isTreeLink(SignalProcessor output) {
        return output instanceof LogicGateOutputSignalProcessor ||
               (output instanceof ConditionalSignalCounter && ((ConditionalSignalCounter) output).getOutput() instanceof LogicGateOutputSignalProcessor);
    }

    private static void assignVetoInput(LogicGate gate, boolean vetoInput) {
        gate.assignVetoInput(vetoInput);
        LogicGate[] inputGates = gate.getInputGates();
        for (int i = 0; i < inputGates.length; i++) {
            assignVetoInput(inputGates[i], vetoInput);
        }
    }

    public LogicGate[] getGates() {
        return gates;
    }

    public boolean isCompletesAtActivation() {
        return completesAtActivation;
    }

    public static Builder builder() {
        return new Builder(0, 0, 0);
    }

    public static Builder builder(int firstGateIndex, int firstAdapterIndex, int firstCounterIndex) {
        return new Builder(firstGateIndex, firstAdapterIndex, firstCounterIndex);
    }

    public static GateSpec gate(int op) {
        return new GateSpec(op, null);
    }

    public static GateSpec gate(LongBiPredicate custom) {
        return new GateSpec(LogicGate.CUSTOM, custom);
    }

    public static InputSpec filter(int filterIndex) {
        return new InputSpec(filterIndex);
    }

    public interface LongBiPredicate {
        boolean test(long a, long b);
    }

    public static final class InputSpec {
        private final int filterIndex;

        private LongPredicate counterConstraint;

        private boolean built;
        private Builder usedBy;
        private int     adapterIndex;
        private int     counterIndex;
        private long    counterMatchedBit;

        private InputSpec(int filterIndex) {
            this.filterIndex = filterIndex;
        }

        public InputSpec counter(LongPredicate constraint) {
            this.counterConstraint = constraint;
            return this;
        }
    }

    public static final class GateSpec {
        private final int             op;
        private final LongBiPredicate predicate;

        private Object[] inputs = new Object[2];
        private int      nbrOfInputs;
        private int      nbrOfFilters;
        private int      nbrOfChildren;

        private PropagationTimer timer;
        private SignalProcessor  reversionOutput;
        private LongPredicate    outputCounterConstraint;
        private boolean          revertable;

        private boolean     built;
        private Builder     rootOf;
        private Builder     checkedBy;
        private boolean     onPath;
        private int         gateIndex;
        private boolean     statusCanRevert;
        private boolean     matchesAtActivation;
        private boolean     propagatesAtActivation;
        private GateSpec[]  parents    = new GateSpec[0];
        private int[]       parentBits = new int[0];
        private int         outputCounterIndex;
        private long        outputCounterMatchedBit;
        private LogicGate   gate;

        private GateSpec(int op, LongBiPredicate predicate) {
            this.op        = op;
            this.predicate = predicate;
        }

        public GateSpec input(InputSpec filter) {
            // A custom function reads the bits, and filter inputs take the bits before child gates: never reorder them.
            if (op == LogicGate.CUSTOM && nbrOfChildren > 0) {
                throw new IllegalStateException("LogicCircuit: a custom gate takes its filter inputs before its child gates");
            }
            add(filter);
            nbrOfFilters++;
            return this;
        }

        public GateSpec input(GateSpec child) {
            add(child);
            nbrOfChildren++;
            return this;
        }

        public GateSpec timer(PropagationTimer timer) {
            this.timer = timer;
            return this;
        }

        public GateSpec reversionOutput(SignalProcessor reversionOutput) {
            this.reversionOutput = reversionOutput;
            return this;
        }

        public GateSpec outputCounter(LongPredicate constraint) {
            this.outputCounterConstraint = constraint;
            return this;
        }

        public GateSpec revertable() {
            this.revertable = true;
            return this;
        }

        private void add(Object input) {
            if (nbrOfInputs == inputs.length) {
                inputs = Arrays.copyOf(inputs, nbrOfInputs * 2);
            }
            inputs[nbrOfInputs++] = input;
        }

        private void addParent(GateSpec parent, int bit) {
            int n = parents.length;
            parents       = Arrays.copyOf(parents, n + 1);
            parentBits    = Arrays.copyOf(parentBits, n + 1);
            parents[n]    = parent;
            parentBits[n] = bit;
        }

        // Delivery is last argument first (1.1), so descending parent gate index reaches the parents in ascending order.
        private SignalProcessor parentOutput() {
            int   n     = parents.length;
            int[] order = new int[n];
            for (int i = 0; i < n; i++) {
                int j = i;
                while (j > 0 && deliveredBefore(order[j - 1], i)) {
                    order[j] = order[j - 1];
                    j--;
                }
                order[j] = i;
            }
            SignalIndex[] targets = new SignalIndex[n];
            for (int i = 0; i < n; i++) {
                targets[i] = SignalIndex.of(parents[order[i]].gate, parentBits[order[i]]);
            }
            return new LogicGateOutputSignalProcessor(targets);
        }

        private boolean deliveredBefore(int a, int b) {
            int ga = parents[a].gateIndex;
            int gb = parents[b].gateIndex;
            return ga < gb || (ga == gb && parentBits[a] < parentBits[b]);
        }
    }

    public static final class Builder {
        private final int firstGateIndex;
        private final int firstAdapterIndex;
        private final int firstCounterIndex;

        private GateSpec        root;
        private int             nbrOfRootCalls;
        private SignalProcessor output = TerminatingSignalProcessor.get();
        private GateSpec[]      vetoRoots = new GateSpec[0];

        private boolean    built;
        private GateSpec[] gateOrder;
        private int        nbrOfGates;
        private int        gateBase;
        private int        adapter;

        private int nextGateIndex;
        private int nextAdapterIndex;
        private int nextCounterIndex;

        private Builder(int firstGateIndex, int firstAdapterIndex, int firstCounterIndex) {
            this.firstGateIndex    = firstGateIndex;
            this.firstAdapterIndex = firstAdapterIndex;
            this.firstCounterIndex = firstCounterIndex;
            this.nextGateIndex     = firstGateIndex;
            this.nextAdapterIndex  = firstAdapterIndex;
            this.nextCounterIndex  = firstCounterIndex;
        }

        public Builder root(GateSpec root) {
            this.root = root;
            nbrOfRootCalls++;
            return this;
        }

        public Builder output(SignalProcessor rootOutput) {
            this.output = rootOutput;
            return this;
        }

        public Builder vetoGate(GateSpec vetoRoot) {
            int n = vetoRoots.length;
            vetoRoots    = Arrays.copyOf(vetoRoots, n + 1);
            vetoRoots[n] = vetoRoot;
            return this;
        }

        public Builder vetoGate(InputSpec filter) {
            return vetoGate(gate(LogicGate.AND).input(filter));
        }

        public LogicCircuit build() {
            return build(firstGateIndex, firstAdapterIndex, firstCounterIndex);
        }

        public LogicCircuit build(int firstGateIndex, int firstAdapterIndex, int firstCounterIndex) {
            if (built) {
                throw new IllegalStateException("LogicCircuit: build may be called once");
            }
            built = true;

            checkTrees();
            gateOrder = new GateSpec[4];
            gateBase  = firstGateIndex;
            adapter   = firstAdapterIndex;
            for (int i = 0; i < vetoRoots.length; i++) {
                number(vetoRoots[i]);
            }
            number(root);
            int counters = numberCounters(firstCounterIndex);
            checkGates();

            // One pass in descending gate index, not tree by tree: a gate may feed parents in two trees, and every parent has a higher index than its children.
            for (int i = nbrOfGates - 1; i >= 0; i--) {
                construct(gateOrder[i]);
            }
            LogicGate[] gates = new LogicGate[nbrOfGates];
            for (int i = 0; i < nbrOfGates; i++) {
                GateSpec spec = gateOrder[i];
                gates[i] = spec.gate;
                if (spec.nbrOfChildren > 0) {
                    spec.gate.wireInputs(childGates(spec));
                }
            }
            LogicCircuit circuit = new LogicCircuit(root.propagatesAtActivation, gates);

            nextGateIndex    = firstGateIndex + nbrOfGates;
            nextAdapterIndex = adapter;
            nextCounterIndex = firstCounterIndex + counters;
            return circuit;
        }

        public int nextGateIndex() {
            return nextGateIndex;
        }

        public int nextAdapterIndex() {
            return nextAdapterIndex;
        }

        public int nextCounterIndex() {
            return nextCounterIndex;
        }

        private void checkTrees() {
            if (nbrOfRootCalls != 1 || root == null) {
                throw new IllegalArgumentException("LogicCircuit: root must be called exactly once, with a gate; called " + nbrOfRootCalls + " times");
            }
            markRoot(root);
            for (int i = 0; i < vetoRoots.length; i++) {
                markRoot(vetoRoots[i]);
            }
            checkTree(root);
            for (int i = 0; i < vetoRoots.length; i++) {
                checkTree(vetoRoots[i]);
            }
        }

        private void markRoot(GateSpec spec) {
            if (spec.rootOf == this) {
                throw new IllegalArgumentException("LogicCircuit: a gate is the root of two trees");
            }
            spec.rootOf = this;
        }

        private void checkTree(GateSpec spec) {
            if (spec.built) {
                throw new IllegalArgumentException("LogicCircuit: a gate was built by an earlier build, as gate[" + spec.gateIndex + "]");
            }
            spec.checkedBy = this;
            spec.onPath    = true;
            for (int i = 0; i < spec.nbrOfInputs; i++) {
                Object input = spec.inputs[i];
                if (input instanceof InputSpec) {
                    InputSpec filter = (InputSpec) input;
                    if (filter.built || filter.usedBy == this) {
                        throw new IllegalArgumentException("LogicCircuit: the input of filter " + filter.filterIndex + " is used twice, or was built by an earlier build");
                    }
                    filter.usedBy = this;
                } else {
                    GateSpec child = (GateSpec) input;
                    if (child.rootOf == this) {
                        throw new IllegalArgumentException("LogicCircuit: the root of a tree is an input of a gate");
                    }
                    if (child.checkedBy != this) {
                        checkTree(child);
                    } else if (child.onPath) {
                        throw new IllegalArgumentException("LogicCircuit: a gate is an input of itself");
                    }
                }
            }
            spec.onPath = false;
        }

        private void checkGates() {
            for (int g = 0; g < nbrOfGates; g++) {
                GateSpec spec = gateOrder[g];
                spec.matchesAtActivation    = matchesAtActivation(spec);
                spec.propagatesAtActivation = spec.matchesAtActivation && !holdsMatch(spec.timer);
            }
            for (int g = 0; g < nbrOfGates; g++) {
                GateSpec spec = gateOrder[g];
                if ((spec.op == LogicGate.NOR || spec.op == LogicGate.NAND) && !holdsMatch(spec.timer) && !hasAParentWithAPositiveSibling(spec)) {
                    throw new IllegalArgumentException("LogicCircuit: gate[" + spec.gateIndex + "] is a NOR or NAND gate and needs a timer that holds its match, or an AND parent with an input that is false at activation");
                }
                if (spec.timer != null && (spec.outputCounterConstraint != null || (spec == root && output instanceof ConditionalSignalCounter))) {
                    throw new IllegalArgumentException("LogicCircuit: gate[" + spec.gateIndex + "] has both a timer and an output counter");
                }
                if (spec.statusCanRevert && spec.outputCounterConstraint != null && spec.rootOf != this) {
                    throw new IllegalArgumentException("LogicCircuit: gate[" + spec.gateIndex + "] is revertable and not the root of a tree, so it cannot have an output counter");
                }
            }
            for (int i = 0; i < vetoRoots.length; i++) {
                if (vetoRoots[i].propagatesAtActivation) {
                    throw new IllegalArgumentException("LogicCircuit: gate[" + vetoRoots[i].gateIndex + "] is the root of a veto tree and propagates at activation");
                }
            }
            if (output == VetoSignalProcessor.get() && root.propagatesAtActivation) {
                throw new IllegalArgumentException("LogicCircuit: gate[" + root.gateIndex + "] is the root, its output is a veto, and it propagates at activation");
            }
        }

        private static boolean matchesAtActivation(GateSpec spec) {
            int  filters     = spec.nbrOfFilters;
            int  inputs      = filters + spec.nbrOfChildren;
            int  propagating = 0;
            long bits        = 0L;
            int  child       = 0;
            for (int i = 0; i < spec.nbrOfInputs; i++) {
                if (spec.inputs[i] instanceof GateSpec) {
                    if (((GateSpec) spec.inputs[i]).propagatesAtActivation) {
                        propagating++;
                        bits |= 1L << (filters + child);
                    }
                    child++;
                }
            }
            switch (spec.op) {
                case LogicGate.AND:  return filters == 0 && propagating == spec.nbrOfChildren;
                case LogicGate.OR:   return propagating > 0;
                case LogicGate.XOR:  return propagating == 1;
                case LogicGate.XNOR: return propagating == 0 || propagating == inputs;
                case LogicGate.NOR:  return propagating == 0;
                case LogicGate.NAND: return propagating != inputs;
                default:             return spec.predicate.test(bits, inputs >= Long.SIZE ? -1L : (1L << inputs) - 1L);
            }
        }

        private static boolean holdsMatch(PropagationTimer timer) {
            return timer != null && timer.holdsMatch();
        }

        private static boolean hasAParentWithAPositiveSibling(GateSpec spec) {
            for (int p = 0; p < spec.parents.length; p++) {
                if (spec.parents[p].op == LogicGate.AND && hasPositiveInputBesides(spec.parents[p], spec.parentBits[p])) {
                    return true;
                }
            }
            return false;
        }

        private static boolean hasPositiveInputBesides(GateSpec parent, int bit) {
            if (parent.nbrOfFilters > 0) {
                return true;
            }
            int child = 0;
            for (int i = 0; i < parent.nbrOfInputs; i++) {
                if (parent.inputs[i] instanceof GateSpec) {
                    if (parent.nbrOfFilters + child + 1 != bit && !((GateSpec) parent.inputs[i]).matchesAtActivation) {
                        return true;
                    }
                    child++;
                }
            }
            return false;
        }

        private boolean numbered(GateSpec spec) {
            int position = spec.gateIndex - gateBase;
            return position >= 0 && position < nbrOfGates && gateOrder[position] == spec;
        }

        private void number(GateSpec spec) {
            spec.built = true;
            boolean revertable = spec.revertable || spec.op == LogicGate.XOR || spec.op == LogicGate.XNOR ||
                                 spec.op == LogicGate.NOR || spec.op == LogicGate.NAND;
            int child = 0;
            for (int i = 0; i < spec.nbrOfInputs; i++) {
                Object input = spec.inputs[i];
                if (input instanceof InputSpec) {
                    InputSpec filter = (InputSpec) input;
                    filter.built        = true;
                    filter.adapterIndex = adapter++;
                } else {
                    GateSpec childSpec = (GateSpec) input;
                    childSpec.addParent(spec, spec.nbrOfFilters + child + 1);
                    child++;
                    if (!numbered(childSpec)) {
                        number(childSpec);
                    }
                    revertable |= childSpec.statusCanRevert;
                }
            }
            spec.statusCanRevert = revertable;
            if (nbrOfGates == gateOrder.length) {
                gateOrder = Arrays.copyOf(gateOrder, nbrOfGates * 2);
            }
            spec.gateIndex          = gateBase + nbrOfGates;
            gateOrder[nbrOfGates++] = spec;
        }

        private int numberCounters(int firstCounterIndex) {
            int position = 0;
            for (int g = 0; g < nbrOfGates; g++) {
                GateSpec spec = gateOrder[g];
                for (int i = 0; i < spec.nbrOfInputs; i++) {
                    if (spec.inputs[i] instanceof InputSpec && ((InputSpec) spec.inputs[i]).counterConstraint != null) {
                        InputSpec filter = (InputSpec) spec.inputs[i];
                        filter.counterIndex      = firstCounterIndex + position;
                        filter.counterMatchedBit = 1L << position;
                        position++;
                    }
                }
                if (spec.outputCounterConstraint != null) {
                    spec.outputCounterIndex      = firstCounterIndex + position;
                    spec.outputCounterMatchedBit = 1L << position;
                    position++;
                }
            }
            return position;
        }

        private void construct(GateSpec spec) {
            SignalProcessor gateOutput = outputOf(spec);
            if (spec.outputCounterConstraint != null) {
                ConditionalSignalCounter counter = new ConditionalSignalCounter(spec.outputCounterIndex, spec.outputCounterMatchedBit,
                                                                                spec.outputCounterConstraint);
                counter.setOutput(gateOutput);
                gateOutput = counter;
            }

            LogicGate.Builder gate = LogicGate.builder(spec.gateIndex);
            if (spec.op == LogicGate.CUSTOM) {
                gate.function(spec.predicate);
            } else {
                gate.function(spec.op);
            }
            int binding = 0;
            for (int i = 0; i < spec.nbrOfInputs; i++) {
                if (spec.inputs[i] instanceof InputSpec) {
                    InputSpec filter = (InputSpec) spec.inputs[i];
                    gate.filterBinding(filter.filterIndex, filter.adapterIndex);
                    if (filter.counterConstraint != null) {
                        gate.counter(binding, filter.counterIndex, filter.counterMatchedBit, filter.counterConstraint);
                    }
                    binding++;
                }
            }
            gate.inputGates(spec.nbrOfChildren)
                .output(gateOutput)
                .reversionOutput(spec.reversionOutput)
                .timer(spec.timer);
            if (spec.statusCanRevert) {
                gate.revertable();
            }
            spec.gate = gate.build();
        }

        private SignalProcessor outputOf(GateSpec spec) {
            if (spec == root) {
                return output;
            }
            for (int i = 0; i < vetoRoots.length; i++) {
                if (spec == vetoRoots[i]) {
                    return VetoSignalProcessor.get();
                }
            }
            return spec.parentOutput();
        }

        private static LogicGate[] childGates(GateSpec spec) {
            LogicGate[] children = new LogicGate[spec.nbrOfChildren];
            int child = 0;
            for (int i = 0; i < spec.nbrOfInputs; i++) {
                if (spec.inputs[i] instanceof GateSpec) {
                    children[child++] = ((GateSpec) spec.inputs[i]).gate;
                }
            }
            return children;
        }
    }

}
