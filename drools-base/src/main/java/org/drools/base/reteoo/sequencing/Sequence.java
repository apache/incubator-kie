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
package org.drools.base.reteoo.sequencing;

import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.sequencing.signalprocessors.ConditionalSignalCounter;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.SignalProcessor;
import org.drools.base.reteoo.sequencing.signalprocessors.VetoSignalProcessor;
import org.drools.base.reteoo.sequencing.steps.LogicCircuitStep;
import org.drools.base.reteoo.sequencing.steps.SequenceStep;
import org.drools.base.reteoo.sequencing.steps.Step;
import org.drools.base.reteoo.sequencing.steps.Step.StepFactory;
import org.drools.base.rule.Declaration;
import org.drools.base.rule.Pattern;
import org.drools.base.rule.RuleConditionElement;
import org.drools.base.reteoo.SignalAdapter;
import org.drools.base.time.Job;
import org.drools.base.time.JobContext;
import org.drools.base.time.JobHandle;
import org.drools.base.time.Trigger;
import org.drools.base.time.impl.Timer;
import org.drools.base.util.CircularArrayList;
import org.kie.api.runtime.rule.FactHandle;

import java.io.IOException;
import java.io.ObjectInput;
import java.io.ObjectOutput;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

public class Sequence implements RuleConditionElement {
    private final int sequenceIndex;

    private final String label;

    private Pattern[] filters;

    private final Step[] steps;

    private LogicGate[] gates;

    private int[] ownedSlots;

    private SequenceController controller;

    private final Consumer<SequenceMemory> onStart;

    private final Consumer<SequenceMemory> onEnd;

    private final boolean recordsEvents;

    private final int outputSlot;

    private final boolean completesWithoutEvent;

    private final String[] stepLabels;

    public Sequence(int sequenceIndex, StepFactory... stepFactories) {
        this(sequenceIndex, null, null, DefaultController.getInstance(), null, null, false, -1, stepFactories, false,
             new String[stepFactories.length]);
    }

    public Sequence(int sequenceIndex, Consumer<SequenceMemory> onStart, Consumer<SequenceMemory> onEnd, StepFactory... stepFactories) {
        this(sequenceIndex, null, null, DefaultController.getInstance(), onStart, onEnd, false, -1, stepFactories, false,
             new String[stepFactories.length]);
    }

    public Sequence(int sequenceIndex, Consumer<SequenceMemory> onStart, Consumer<SequenceMemory> onEnd,
                    boolean recordsEvents, int outputSlot, StepFactory... stepFactories) {
        this(sequenceIndex, null, null, DefaultController.getInstance(), onStart, onEnd, recordsEvents, outputSlot, stepFactories, false,
             new String[stepFactories.length]);
    }

    private Sequence(int sequenceIndex, String label, Pattern[] filters, SequenceController controller,
                     Consumer<SequenceMemory> onStart, Consumer<SequenceMemory> onEnd,
                     boolean recordsEvents, int outputSlot, StepFactory[] stepFactories, boolean completesWithoutEvent,
                     String[] stepLabels) {
        if (stepFactories.length == 0) {
            throw new IllegalArgumentException("Sequence " + name(sequenceIndex, label) + ": a sequence needs at least one step");
        }
        this.steps = new Step[stepFactories.length];
        this.sequenceIndex = sequenceIndex;
        this.label = label;
        this.filters = filters;
        this.controller = controller;
        this.onStart = onStart;
        this.onEnd = onEnd;
        this.recordsEvents = recordsEvents;
        this.outputSlot = outputSlot;
        this.completesWithoutEvent = completesWithoutEvent;
        this.stepLabels = stepLabels;

        for ( int i = 0; i < steps.length; i++ ) {
            steps[i] = stepFactories[i].createStep();
        }
        populateLogicGates();
    }

    private Sequence(int sequenceIndex, String label, Step[] steps, Consumer<SequenceMemory> onStart, Consumer<SequenceMemory> onEnd,
                     boolean recordsEvents, int outputSlot, boolean completesWithoutEvent, String[] stepLabels) {
        this.sequenceIndex = sequenceIndex;
        this.label = label;
        this.steps = steps;
        this.controller = DefaultController.getInstance();
        this.onStart = onStart;
        this.onEnd = onEnd;
        this.recordsEvents = recordsEvents;
        this.outputSlot = outputSlot;
        this.completesWithoutEvent = completesWithoutEvent;
        this.stepLabels = stepLabels;
    }

    private static String name(int sequenceIndex, String label) {
        return label == null ? Integer.toString(sequenceIndex) : "'" + label + "'";
    }

    public Pattern[] getFilters() {
        return filters;
    }

    public void setFilters(Pattern[] filters) {
        this.filters = filters;
    }

    public void populateLogicGates() {
        List<LogicGate> list = new ArrayList<>();
        for (Step step : getSteps()) {
            if (step instanceof LogicCircuitStep) {
                LogicGate[] circuitGates = ((LogicCircuitStep) step).getCircuit().getGates();
                for (int i = 0; i < circuitGates.length; i++) {
                    list.add(circuitGates[i]);
                }
            }
        }
        gates = list.toArray(new LogicGate[0]);

        int size = 0;
        for (int i = 0; i < gates.length; i++) {
            size += gates[i].getFilterIndexes().length;
        }
        for (int i = 0; i < steps.length; i++) {
            if (steps[i] instanceof SequenceStep) {
                Sequence child = ((SequenceStep) steps[i]).getChildSequence();
                size += child.ownedSlots.length + (child.outputSlot >= 0 ? 1 : 0);
            }
        }
        int[] slots = new int[size];
        int next = 0;
        for (int i = 0; i < gates.length; i++) {
            int[] filterIndexes = gates[i].getFilterIndexes();
            System.arraycopy(filterIndexes, 0, slots, next, filterIndexes.length);
            next += filterIndexes.length;
        }
        // A child's slots are the parent's too: a restart of the parent must not leave the facts its child matched.
        for (int i = 0; i < steps.length; i++) {
            if (steps[i] instanceof SequenceStep) {
                Sequence child = ((SequenceStep) steps[i]).getChildSequence();
                System.arraycopy(child.ownedSlots, 0, slots, next, child.ownedSlots.length);
                next += child.ownedSlots.length;
                // The child's result outlives its passes: only the parent's clear, when the parent starts again, empties it.
                if (child.outputSlot >= 0) {
                    slots[next++] = child.outputSlot;
                }
            }
        }
        ownedSlots = slots;
    }

    public int getSequenceIndex() {
        return sequenceIndex;
    }

    public String getLabel() {
        return label;
    }

    public String[] getStepLabels() {
        return stepLabels;
    }

    public Step[] getSteps() {
        return steps;
    }

    public LogicGate[] getGates() {
        return gates;
    }

    public int[] getOwnedSlots() {
        return ownedSlots;
    }

    public boolean isRecordsEvents() {
        return recordsEvents;
    }

    public int getOutputSlot() {
        return outputSlot;
    }

    public boolean isCompletesWithoutEvent() {
        return completesWithoutEvent;
    }

    @Override
    public Map<String, Declaration> getInnerDeclarations() {
        return Map.of();
    }

    @Override
    public Map<String, Declaration> getOuterDeclarations() {
        return Map.of();
    }

    @Override
    public Declaration resolveDeclaration(String identifier) {
        return null;
    }

    @Override
    public RuleConditionElement clone() {
        Sequence clone = new Sequence(sequenceIndex, this.label, this.steps, this.onStart, this.onEnd, this.recordsEvents, this.outputSlot,
                                      this.completesWithoutEvent, this.stepLabels);
        clone.gates      = this.gates;
        clone.ownedSlots = this.ownedSlots;
        clone.filters    = this.filters;
        clone.controller = this.controller;
        return clone;
    }

    @Override
    public List<? extends RuleConditionElement> getNestedElements() {
        return List.of();
    }

    @Override
    public boolean isPatternScopeDelimiter() {
        return false;
    }

    @Override
    public void writeExternal(ObjectOutput out) throws IOException {
        throw new UnsupportedOperationException("Sequence does not support serialization");
    }

    @Override
    public void readExternal(ObjectInput in) throws IOException, ClassNotFoundException {
        throw new UnsupportedOperationException("Sequence does not support serialization");
    }

    public SequenceController getController() {
        return controller;
    }

    public void setController(SequenceController controller) {
        this.controller = controller;
    }

    public void start(SequenceMemory memory, ValueResolver valueResolver) {
        memory.setCount(0);
        // A start after a left-tuple update reuses the memory: facts matched by the abandoned run must not survive.
        memory.clearData();
        if (onStart != null) {
            int stepEpoch = memory.getStepEpoch();
            int runEpoch = memory.getRunEpoch();
            onStart.accept(memory);
            if (memory.getStepEpoch() != stepEpoch || memory.getRunEpoch() != runEpoch) {
                return;
            }
        }
        controller.start(memory, valueResolver);
    }

    public void next(SequenceMemory sequenceMemory, ValueResolver valueResolver) {
        controller.next(sequenceMemory, valueResolver);
    }

    static void complete(SequenceMemory sequenceMemory, ValueResolver valueResolver) {
        sequenceMemory.cancelDeadline(valueResolver);
        sequenceMemory.clearHistory();
        SequencerMemory sequencerMemory = sequenceMemory.getSequencerMemory();
        if (sequencerMemory.getStackDepth() > 1) {
            // Pop before the parent's next: it deactivates the parent's SequenceStep, which tests whether the child is still on the stack.
            sequencerMemory.popSequence();
            SequenceMemory parent = sequencerMemory.getCurrentSequence();
            parent.getSequence().next(parent, valueResolver);
        } else {
            sequencerMemory.match(valueResolver);
        }
    }

    public void abort(SequenceMemory sequenceMemory, ValueResolver valueResolver) {
        sequenceMemory.cancelDeadline(valueResolver);
        sequenceMemory.clearHistory();
        int step = sequenceMemory.getStep();
        if (step < steps.length) {
            steps[step].deactivate(sequenceMemory, valueResolver);
            sequenceMemory.setStep(steps.length);
        }
    }

    public void fail(SequenceMemory sequenceMemory, FailureCause cause, SignalProcessor source, ValueResolver valueResolver) {
        int step = sequenceMemory.getStep();
        if (step == steps.length) {
            step--;
        }
        steps[step].onFail(cause, source, sequenceMemory, valueResolver);
    }

    public void restart(SequenceMemory sequenceMemory, ValueResolver valueResolver) {
        controller.restart(sequenceMemory, valueResolver);
    }

    public static Builder builder(int sequenceIndex) {
        return new Builder(sequenceIndex);
    }

    public static final class Builder {
        private final int sequenceIndex;

        private String                    label;
        private Object[]                  steps = new Object[4];
        private String[]                  stepLabels = new String[4];
        private int                       nbrOfSteps;
        private Consumer<SequenceMemory>  onStart;
        private Consumer<SequenceMemory>  onEnd;
        private boolean                   recordsEvents;
        private int                       outputSlot = -1;
        private Predicate<SequenceMemory> loop;
        private Timer                     completeWithin;
        private Pattern[]                 filters;

        private boolean built;

        private Builder(int sequenceIndex) {
            this.sequenceIndex = sequenceIndex;
        }

        public Builder label(String label) {
            this.label = label;
            return this;
        }

        public Builder step(LogicCircuit.Builder circuit) {
            return step(null, circuit);
        }

        public Builder step(LogicCircuit circuit) {
            return step(null, circuit);
        }

        public Builder step(Sequence child) {
            return step(null, child);
        }

        public Builder step(StepFactory factory) {
            return step(null, factory);
        }

        public Builder step(String label, LogicCircuit.Builder circuit) {
            add(label, circuit);
            return this;
        }

        public Builder step(String label, LogicCircuit circuit) {
            return step(label, Step.of(circuit));
        }

        public Builder step(String label, Sequence child) {
            return step(label, Step.of(child));
        }

        public Builder step(String label, StepFactory factory) {
            add(label, factory);
            return this;
        }

        public Builder action(Consumer<SequenceMemory> action) {
            return step(Step.of(action));
        }

        public Builder aggregate(Sequence child) {
            return step(Step.aggregate(child));
        }

        public Builder onStart(Consumer<SequenceMemory> onStart) {
            this.onStart = onStart;
            return this;
        }

        public Builder onEnd(Consumer<SequenceMemory> onEnd) {
            this.onEnd = onEnd;
            return this;
        }

        public Builder recordsEvents() {
            this.recordsEvents = true;
            return this;
        }

        public Builder outputSlot(int slot) {
            this.outputSlot = slot;
            return this;
        }

        public Builder loop(Predicate<SequenceMemory> predicate) {
            this.loop = predicate;
            return this;
        }

        public Builder completeWithin(Timer timer) {
            this.completeWithin = timer;
            return this;
        }

        public Builder filters(Pattern... filters) {
            this.filters = filters;
            return this;
        }

        public Sequence build() {
            if (built) {
                throw new IllegalStateException(prefix() + "build may be called once");
            }
            built = true;

            StepFactory[] factories = new StepFactory[nbrOfSteps];
            int gate    = 0;
            int adapter = 0;
            int counter = 0;
            for (int i = 0; i < nbrOfSteps; i++) {
                StepFactory factory = steps[i] instanceof LogicCircuit.Builder ?
                                      Step.of(((LogicCircuit.Builder) steps[i]).build(gate, adapter, counter)) :
                                      (StepFactory) steps[i];
                // A circuit given built occupies indexes of this sequence's memory too: a circuit built after it must number past it.
                if (factory.getType() == Step.StepFactoryType.LOGIC_CIRCUIT) {
                    LogicGate[] circuitGates = factory.getCircuit().getGates();
                    gate += circuitGates.length;
                    for (int g = 0; g < circuitGates.length; g++) {
                        adapter += circuitGates[g].getSignalAdapterIndexes().length;
                        ConditionalSignalCounter[] inputCounters = circuitGates[g].getInputCounters();
                        for (int c = 0; c < inputCounters.length; c++) {
                            if (inputCounters[c] != null) {
                                counter++;
                            }
                        }
                        if (circuitGates[g].getOutput() instanceof ConditionalSignalCounter) {
                            counter++;
                        }
                    }
                }
                factories[i] = factory;
            }
            checkIndexes(factories, gate, adapter, counter);
            if (filters != null) {
                checkSlots(factories);
            }
            boolean completesWithoutEvent = nbrOfSteps > 0;
            for (int i = 0; i < nbrOfSteps; i++) {
                completesWithoutEvent &= stepCompletesWithoutEvent(factories[i]);
            }
            if (completesWithoutEvent && (loop != null || hasVetoGate(factories))) {
                throw new IllegalArgumentException(prefix() + "a sequence that loops or has a veto gate needs a step that waits for an event");
            }
            return new Sequence(sequenceIndex, label, filters, controller(), onStart, onEnd, recordsEvents, outputSlot, factories,
                                completesWithoutEvent, Arrays.copyOf(stepLabels, nbrOfSteps));
        }

        private void checkIndexes(StepFactory[] factories, int gates, int adapters, int counters) {
            boolean[] gateSeen    = new boolean[gates];
            boolean[] adapterSeen = new boolean[adapters];
            boolean[] counterSeen = new boolean[counters];
            for (int i = 0; i < factories.length; i++) {
                if (factories[i].getType() != Step.StepFactoryType.LOGIC_CIRCUIT) {
                    continue;
                }
                LogicGate[] circuitGates = factories[i].getCircuit().getGates();
                for (int g = 0; g < circuitGates.length; g++) {
                    mark(gateSeen, circuitGates[g].getGateIndex(), "gate", i);
                    int[] adapterIndexes = circuitGates[g].getSignalAdapterIndexes();
                    for (int a = 0; a < adapterIndexes.length; a++) {
                        mark(adapterSeen, adapterIndexes[a], "adapter", i);
                    }
                    ConditionalSignalCounter[] inputCounters = circuitGates[g].getInputCounters();
                    for (int c = 0; c < inputCounters.length; c++) {
                        if (inputCounters[c] != null) {
                            mark(counterSeen, inputCounters[c].getCounterIndex(), "counter", i);
                        }
                    }
                    if (circuitGates[g].getOutput() instanceof ConditionalSignalCounter) {
                        mark(counterSeen, ((ConditionalSignalCounter) circuitGates[g].getOutput()).getCounterIndex(), "counter", i);
                    }
                }
            }
        }

        private void mark(boolean[] seen, int index, String kind, int step) {
            if (index < 0 || index >= seen.length || seen[index]) {
                throw new IllegalArgumentException(prefix(step) + "the " + kind + " indexes of a sequence must be 0 to " + (seen.length - 1) +
                                                   ", none repeated; found " + kind + " index " + index);
            }
            seen[index] = true;
        }

        private void checkSlots(StepFactory[] factories) {
            if (outputSlot >= 0) {
                throw new IllegalArgumentException(prefix() + "the root sequence has no output slot; got " + outputSlot);
            }
            int[] slots = new int[0];
            for (int i = 0; i < factories.length; i++) {
                if (factories[i].getType() == Step.StepFactoryType.LOGIC_CIRCUIT) {
                    checkFilterIndexes(factories[i].getCircuit().getGates(), i, null);
                } else if (factories[i].getSequence() != null) {
                    slots = checkChild(factories[i].getSequence(), slots, i);
                }
            }
        }

        private int[] checkChild(Sequence child, int[] slots, int step) {
            checkFilterIndexes(child.getGates(), step, child);
            int slot = child.getOutputSlot();
            if (slot >= 0) {
                if (slot < filters.length) {
                    throw new IllegalArgumentException(prefix(step) + "sequence " + name(child.sequenceIndex, child.label) + " has output slot " + slot +
                                                       ", one of the " + filters.length + " filter slots");
                }
                for (int i = 0; i < slots.length; i++) {
                    if (slots[i] == slot) {
                        throw new IllegalArgumentException(prefix(step) + "sequence " + name(child.sequenceIndex, child.label) + " has output slot " + slot +
                                                           ", which another sequence of the tree has");
                    }
                }
                slots = Arrays.copyOf(slots, slots.length + 1);
                slots[slots.length - 1] = slot;
            }
            Step[] childSteps = child.getSteps();
            for (int i = 0; i < childSteps.length; i++) {
                if (childSteps[i] instanceof SequenceStep) {
                    slots = checkChild(((SequenceStep) childSteps[i]).getChildSequence(), slots, step);
                }
            }
            return slots;
        }

        private void checkFilterIndexes(LogicGate[] gates, int step, Sequence child) {
            for (int g = 0; g < gates.length; g++) {
                int[] filterIndexes = gates[g].getFilterIndexes();
                for (int f = 0; f < filterIndexes.length; f++) {
                    if (filterIndexes[f] >= filters.length) {
                        throw new IllegalArgumentException(prefix(step) + (child == null ? "" : "sequence " + name(child.sequenceIndex, child.label) + " ") +
                                                           "gate[" + gates[g].getGateIndex() + "] reads filter " + filterIndexes[f] +
                                                           " but the node has " + filters.length + " filters");
                    }
                }
            }
        }

        private String prefix() {
            return "Sequence " + name(sequenceIndex, label) + ": ";
        }

        private String prefix(int step) {
            return "Sequence " + name(sequenceIndex, label) + ", step " + step + (stepLabels[step] == null ? "" : " ('" + stepLabels[step] + "')") + ": ";
        }

        private static boolean stepCompletesWithoutEvent(StepFactory factory) {
            switch (factory.getType()) {
                case ACTION:
                    return true;
                case LOGIC_CIRCUIT:
                    return factory.getCircuit().isCompletesAtActivation();
                default:
                    return factory.getSequence().isCompletesWithoutEvent();
            }
        }

        private static boolean hasVetoGate(StepFactory[] factories) {
            for (int i = 0; i < factories.length; i++) {
                if (factories[i].getType() != Step.StepFactoryType.LOGIC_CIRCUIT) {
                    continue;
                }
                LogicGate[] circuitGates = factories[i].getCircuit().getGates();
                for (int g = 0; g < circuitGates.length; g++) {
                    if (circuitGates[g].getOutput() == VetoSignalProcessor.get() || circuitGates[g].getReversionOutput() == VetoSignalProcessor.get()) {
                        return true;
                    }
                }
            }
            return false;
        }

        private SequenceController controller() {
            if (loop == null && completeWithin == null) {
                return DefaultController.getInstance();
            }
            if (completeWithin == null) {
                return new LoopController(loop);
            }
            if (loop == null) {
                return new TimeoutController(completeWithin);
            }
            return new CompositeController(new LoopController(loop), new TimeoutController[] {new TimeoutController(completeWithin)});
        }

        private void add(String label, Object step) {
            if (nbrOfSteps == steps.length) {
                steps = Arrays.copyOf(steps, nbrOfSteps * 2);
                stepLabels = Arrays.copyOf(stepLabels, nbrOfSteps * 2);
            }
            stepLabels[nbrOfSteps] = label;
            steps[nbrOfSteps++] = step;
        }
    }

    public enum FailureCause { DEADLINE, STEP_TIMEOUT, DELAY, COUNTER }

    public interface SequenceController {
        void start(SequenceMemory memory, ValueResolver valueResolver);

        void next(SequenceMemory memory, ValueResolver valueResolver);

        void end(SequenceMemory memory, ValueResolver valueResolver);

        void restart(SequenceMemory memory, ValueResolver valueResolver);
    }

    public static class DefaultController implements SequenceController {
        private static final DefaultController INSTANCE = new DefaultController();

        protected DefaultController() {}

        public static DefaultController getInstance() {
            return INSTANCE;
        }

        @Override
        public void start(SequenceMemory sequenceMemory, ValueResolver valueResolver) {
            sequenceMemory.setStep(0);
            sequenceMemory.getSequence().steps[0].activate(sequenceMemory, valueResolver);
        }

        @Override
        public final void next(SequenceMemory sequenceMemory, ValueResolver valueResolver) {
            Sequence sequence = sequenceMemory.getSequence();
            sequence.steps[sequenceMemory.getStep()].deactivate(sequenceMemory, valueResolver);
            int step = sequenceMemory.incrementStep();
            if (step < sequence.steps.length) {
                sequence.steps[step].activate(sequenceMemory, valueResolver);
                return;
            }
            if (sequence.onEnd != null) {
                int stepEpoch = sequenceMemory.getStepEpoch();
                int runEpoch = sequenceMemory.getRunEpoch();
                sequence.onEnd.accept(sequenceMemory);
                if (sequenceMemory.getStepEpoch() != stepEpoch || sequenceMemory.getRunEpoch() != runEpoch) {
                    return;
                }
            }
            end(sequenceMemory, valueResolver);
        }

        @Override
        public void end(SequenceMemory sequenceMemory, ValueResolver valueResolver)  {
            Sequence.complete(sequenceMemory, valueResolver);
        }

        @Override
        public void restart(SequenceMemory sequenceMemory, ValueResolver valueResolver) {
            Sequence sequence = sequenceMemory.getSequence();
            int step = sequenceMemory.getStep();
            if (step < sequence.steps.length) {
                sequence.steps[step].deactivate(sequenceMemory, valueResolver);
            }
            sequenceMemory.setCount(0);
            sequenceMemory.clearData();
            if (sequence.outputSlot >= 0) {
                sequenceMemory.setOutput(null);
            }
            if (sequence.onStart != null) {
                int stepEpoch = sequenceMemory.getStepEpoch();
                int runEpoch = sequenceMemory.getRunEpoch();
                sequence.onStart.accept(sequenceMemory);
                if (sequenceMemory.getStepEpoch() != stepEpoch || sequenceMemory.getRunEpoch() != runEpoch) {
                    return;
                }
            }
            start(sequenceMemory, valueResolver);
        }

        @Override
        public String toString() {
            return "DefaultController{}";
        }
    }

    public static class LoopController extends DefaultController {
        private final Predicate<SequenceMemory> predicate;

        public LoopController(Predicate<SequenceMemory> predicate) {
            this.predicate = predicate;
        }

        @Override
        public void end(SequenceMemory sequenceMemory, ValueResolver valueResolver) {
            int stepEpoch = sequenceMemory.getStepEpoch();
            int runEpoch = sequenceMemory.getRunEpoch();
            // Tested before the increment, as in the original: the predicate sees the passes ended before this one.
            boolean again = predicate.test(sequenceMemory);
            // The predicate is caller code: by moving the clock or inserting it can have stopped this sequence (Plan 3.1).
            if (sequenceMemory.getStepEpoch() != stepEpoch || sequenceMemory.getRunEpoch() != runEpoch) {
                return;
            }
            sequenceMemory.setCount(sequenceMemory.getCount() + 1);
            if (again) {
                // Not restart(): the last step is already deactivated and the step reads steps.length.
                sequenceMemory.clearData();
                start(sequenceMemory, valueResolver);
            } else {
                Sequence.complete(sequenceMemory, valueResolver);
            }
        }

        @Override
        public String toString() {
            return "LoopController{}";
        }
    }

    public static class SequenceMemory {
        private final Sequence sequence;

        private int step;

        // Changes whenever the step changes: a per-step timer action scheduled under an older value is stale.
        private int stepEpoch;

        // Changes whenever the whole-sequence deadline is armed or cancelled: a deadline action scheduled under an older value is stale.
        private int runEpoch;

        private int count;

        private final SequencerMemory sequencerMemory;

        private final SignalAdapter[] signalAdapters;

        private final long[] gateMemory;

        private long matchedMask;

        private long counterMatchedMask;

        private final long[] counterMemories;

        private CircularArrayList<Object> data;

        private Object[] history;

        private int historySize;

        private JobHandle jobHandle;

        private JobHandle[] jobHandles;

        public SequenceMemory(SequencerMemory sequencerMemory, Sequence sequence, CircularArrayList<Object> data,
                              SignalAdapter[] signalAdapters, long[] gateMemory, long[] counterMemories) {
            this.sequencerMemory      = sequencerMemory;
            this.data                 = data;
            this.sequence             = sequence;
            this.signalAdapters       = signalAdapters;
            this.gateMemory           = gateMemory;
            this.counterMemories      = counterMemories;
        }

        public Sequence getSequence() {
            return sequence;
        }

        public SequencerMemory getSequencerMemory() {
            return sequencerMemory;
        }

        public boolean isLogicGateMatched(LogicGate gate) {
            return (matchedMask & gate.getMatchedBit()) != 0;
        }

        public void setLogicGateMatched(LogicGate gate, boolean matched) {
            if (matched) {
                matchedMask |= gate.getMatchedBit();
            } else {
                matchedMask &= ~gate.getMatchedBit();
            }
        }

        public SignalAdapter[] getSignalAdapters() {
            return signalAdapters;
        }

        public long[] getLogicGateMemory() {
            return gateMemory;
        }

        public long[] getCounterMemories() {
            return counterMemories;
        }

        public boolean isCounterMatched(ConditionalSignalCounter counter) {
            return (counterMatchedMask & counter.getMatchedBit()) != 0;
        }

        public void setCounterMatched(ConditionalSignalCounter counter, boolean matched) {
            if (matched) {
                counterMatchedMask |= counter.getMatchedBit();
            } else {
                counterMatchedMask &= ~counter.getMatchedBit();
            }
        }

        public void resetCounterMemory(ConditionalSignalCounter counter) {
            counterMemories[counter.getCounterIndex()] = 0;
            counterMatchedMask &= ~counter.getMatchedBit();
        }

        // A matched bit is a gate's position in its step, so the next step's gates reuse the bits.
        public int incrementStep() {
            stepEpoch++;
            matchedMask = 0;
            counterMatchedMask = 0;
            return ++step;
        }

        public int getStep() {
            return step;
        }

        public void setStep(int step) {
            stepEpoch++;
            matchedMask = 0;
            counterMatchedMask = 0;
            this.step = step;
        }

        public int getStepEpoch() {
            return stepEpoch;
        }

        public int getRunEpoch() {
            return runEpoch;
        }

        public int getCount() {
            return count;
        }

        public void setCount(int count) {
            this.count = count;
        }

        /**
         * Cancels the whole-sequence deadline, if one is scheduled. Also invalidates a deadline action that
         * the timer has already queued for the session but that has not run yet.
         */
        public void cancelDeadline(ValueResolver valueResolver) {
            runEpoch++;
            if (jobHandle != null) {
                valueResolver.getTimerService().removeJob(jobHandle);
                jobHandle = null;
            }
        }

        public void setData(int filterIndex, FactHandle handle) {
            data.put(filterIndex, handle);
        }

        public void clearData() {
            int[] owned = sequence.ownedSlots;
            for (int i = 0; i < owned.length; i++) {
                data.set(owned[i], null);
            }
            clearHistory();
        }

        public Object[] getHistory() {
            return history;
        }

        public int getHistorySize() {
            return historySize;
        }

        public final void record(Object event) {
            if (history == null) {
                history = new Object[8];
            } else if (historySize == history.length) {
                history = Arrays.copyOf(history, historySize << 1);
            }
            history[historySize++] = event;
        }

        public final void clearHistory() {
            if (historySize != 0) {
                for (int i = 0; i < historySize; i++) {
                    history[i] = null;
                }
                historySize = 0;
            }
        }

        public Object getOutput() {
            int slot = sequence.outputSlot;
            if (slot < 0) {
                throw new IllegalStateException("Sequence " + sequence.getSequenceIndex() + " has no output slot");
            }
            return data.getOrNull(slot);
        }

        public void setOutput(Object output) {
            int slot = sequence.outputSlot;
            if (slot < 0) {
                throw new IllegalStateException("Sequence " + sequence.getSequenceIndex() + " has no output slot");
            }
            data.put(slot, output);
        }

        public void activateSignalAdapter(int filterIndex, SignalProcessor output, int signalAdapterIndex, int signalBitIndex) {
            SignalAdapter signalAdapter = signalAdapters[signalAdapterIndex];

            if (signalAdapter == null) {
                signalAdapter = new SignalAdapter(output, signalBitIndex, filterIndex, this, sequencerMemory.getActiveDynamicFilter(filterIndex));
                signalAdapters[signalAdapterIndex] = signalAdapter;
            }

            signalAdapter.activate(sequencerMemory.getRegistrationStamp());
        }

        public void deactivateSignalAdapter(int signalAdapterIndex) {
            SignalAdapter signalAdapter = signalAdapters[signalAdapterIndex];
            if (signalAdapter == null) {
                return;
            }
            signalAdapter.deactivate();
        }

        // This gate's bit only: resetPrior resets the inputs of a reverting parent whose own bit must survive (Plan 2.3).
        public void resetLogicGateMemory(LogicGate gate) {
            gateMemory[gate.getGateIndex()] = 0;
            matchedMask &= ~gate.getMatchedBit();
        }

        // ---- whole-sequence timeout job handle ----

        public JobHandle getJobHandle() {
            return jobHandle;
        }

        public void setJobHandle(JobHandle jobHandle) {
            this.jobHandle = jobHandle;
        }

        // ---- per-gate timeout job handles ----

        public void setJobHandle(int gateIndex, JobHandle handle) {
            if (jobHandles == null) {
                jobHandles = new JobHandle[gateMemory.length];
            }
            jobHandles[gateIndex] = handle;
        }

        public void cancelJobHandle(int gateIndex, ValueResolver valueResolver) {
            if (jobHandles != null) {
                JobHandle handle = jobHandles[gateIndex];
                if (handle != null) {
                    valueResolver.getTimerService().removeJob(handle);
                    jobHandles[gateIndex] = null;
                }
            }
        }

        public void clearJobHandle(int gateIndex) {
            if (jobHandles != null) {
                jobHandles[gateIndex] = null;
            }
        }

        public boolean hasJobHandle(int gateIndex) {
            return jobHandles != null && jobHandles[gateIndex] != null;
        }

        public JobHandle getJobHandle(int gateIndex) {
            return jobHandles == null ? null : jobHandles[gateIndex];
        }

        @Override
        public String toString() {
            return "SequenceMemory{" +
                   "sequence=" + sequence.getSequenceIndex() +
                   ", step=" + step +
                   '}';
        }
    }

    public static class TimeoutController extends DefaultController {
        private final Timer timer;

        public TimeoutController(Timer timer) {
            this.timer = timer;
        }

        void arm(SequenceMemory memory, ValueResolver valueResolver) {
            // First: a superseded deadline must not fail the new run, and the cancel advances runEpoch, which the new job context captures.
            memory.cancelDeadline(valueResolver);
            Trigger trigger = timer.createTrigger(valueResolver.getTimerService().getCurrentTime(), null, null);
            SequenceTimerJobContext ctx = new SequenceTimerJobContext(valueResolver, memory);
            JobHandle jobHandle = valueResolver.getTimerService().scheduleJob(SequenceJob.getInstance(), ctx, trigger);
            memory.setJobHandle(jobHandle);
        }

        @Override
        public void start(SequenceMemory memory, ValueResolver valueResolver) {
            // Activate after arming: step 0 can complete the sequence at once, and complete() must find the deadline to cancel.
            arm(memory, valueResolver);
            super.start(memory, valueResolver);
        }

        @Override
        public String toString() {
            return "TimeoutController{timer=" + timer + '}';
        }
    }

    public static class CompositeController implements SequenceController {
        private final DefaultController primary;

        private final TimeoutController[] modifiers;

        public CompositeController(DefaultController primary, TimeoutController[] modifiers) {
            if (primary == null) {
                throw new IllegalArgumentException("CompositeController primary must not be null");
            }
            // Copied before it is checked: a caller's later write to its array would get past these checks.
            TimeoutController[] copy = modifiers.clone();
            // A sequence memory has one deadline handle and arm() cancels it first: a second arm would drop a deadline silently.
            if (copy.length != 1) {
                throw new IllegalArgumentException("CompositeController takes exactly one TimeoutController modifier, got " + copy.length);
            }
            for (int i = 0; i < copy.length; i++) {
                if (copy[i] == null) {
                    throw new IllegalArgumentException("CompositeController modifier " + i + " is null");
                }
            }
            if (primary instanceof TimeoutController) {
                throw new IllegalArgumentException("CompositeController primary must not be a TimeoutController: " + primary);
            }
            this.primary   = primary;
            this.modifiers = copy;
        }

        @Override
        public void start(SequenceMemory memory, ValueResolver valueResolver) {
            // Arm before the primary activates step 0: activation can complete the sequence at once.
            for (int i = 0; i < modifiers.length; i++) {
                modifiers[i].arm(memory, valueResolver);
            }
            primary.start(memory, valueResolver);
        }

        @Override
        public void next(SequenceMemory memory, ValueResolver valueResolver) {
            primary.next(memory, valueResolver);
        }

        @Override
        public void end(SequenceMemory memory, ValueResolver valueResolver) {
            primary.end(memory, valueResolver);
        }

        @Override
        public void restart(SequenceMemory memory, ValueResolver valueResolver) {
            // A veto discards the attempt, and the deadline belongs to the attempt: arm a full one again.
            for (int i = 0; i < modifiers.length; i++) {
                modifiers[i].arm(memory, valueResolver);
            }
            primary.restart(memory, valueResolver);
        }

        @Override
        public String toString() {
            return "CompositeController{primary=" + primary + ", modifiers=" + Arrays.toString(modifiers) + '}';
        }
    }

    /**
     * The timer-service job that fires when the whole-sequence deadline expires.
     */
    public static class SequenceJob implements Job {
        private static final SequenceJob INSTANCE = new SequenceJob();

        public static SequenceJob getInstance() {
            return INSTANCE;
        }

        @Override
        public void execute(JobContext ctx) {
            SequenceTimerJobContext timerJobCtx = (SequenceTimerJobContext) ctx;
            ValueResolver valueResolver = timerJobCtx.getValueResolver();
            valueResolver.addTimerAction(new SequenceTimerAction(timerJobCtx));
        }
    }

    /**
     * Context passed to the {@link SequenceJob} when a whole-sequence deadline is scheduled.
     */
    public static class SequenceTimerJobContext implements JobContext {
        private static final long serialVersionUID = 1L;

        private       JobHandle     jobHandle;
        private final ValueResolver valueResolver;
        private final SequenceMemory sequenceMemory;
        private final int           runEpoch;

        public SequenceTimerJobContext(ValueResolver valueResolver, SequenceMemory sequenceMemory) {
            this.valueResolver  = valueResolver;
            this.sequenceMemory = sequenceMemory;
            this.runEpoch       = sequenceMemory.getRunEpoch();
        }

        public int getRunEpoch() {
            return runEpoch;
        }

        @Override
        public JobHandle getJobHandle() {
            return jobHandle;
        }

        @Override
        public ValueResolver getValueResolver() {
            return valueResolver;
        }

        @Override
        public void setJobHandle(JobHandle jobHandle) {
            this.jobHandle = jobHandle;
        }

        public SequenceMemory getSequenceMemory() {
            return sequenceMemory;
        }
    }

    /**
     * Action executed on the session thread when a whole-sequence deadline fires.
     */
    public static class SequenceTimerAction implements ValueResolver.TimerAction {

        private final SequenceTimerJobContext jobCtx;

        public SequenceTimerAction(SequenceTimerJobContext jobCtx) {
            this.jobCtx = jobCtx;
        }

        @Override
        public void execute(ValueResolver valueResolver) {
            SequenceMemory sequenceMemory = jobCtx.getSequenceMemory();

            // The timer queued this action before the deadline was cancelled or re-armed, or before the session
            // was reset: it belongs to an earlier run and must not touch this one.
            if (jobCtx.getRunEpoch() != sequenceMemory.getRunEpoch() || !sequenceMemory.getSequencerMemory().isValid()) {
                return;
            }

            // Clear the handle first — the job is firing, not being cancelled.
            sequenceMemory.setJobHandle(null);

            // No test of the step: at the end of a pass it reads steps.length before the sequence has completed (Plan 3.1).
            sequenceMemory.getSequence().fail(sequenceMemory, FailureCause.DEADLINE, null, valueResolver);
        }
    }

    @Override
    public String toString() {
        return "Sequence{" +
               "sequenceIndex=" + sequenceIndex +
               ", label=" + label +
               ", stepLabels=" + Arrays.toString(stepLabels) +
               ", steps=" + Arrays.toString(steps) +
               ", controller=" + controller +
               '}';
    }
}
