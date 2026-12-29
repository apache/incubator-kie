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

import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.LongBiPredicate;
import org.drools.base.reteoo.sequencing.Sequence.FailureCause;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.time.Job;
import org.drools.base.time.JobContext;
import org.drools.base.time.JobHandle;
import org.drools.base.time.Trigger;
import org.drools.base.time.impl.Timer;

// Call sites and inlining record: docs/sequencing-call-sites.md
public class LogicGate extends SignalProcessor {
    public static final int AND = 0, OR = 1, XOR = 2, XNOR = 3, NOR = 4, NAND = 5, CUSTOM = 6;

    public static final int TIMEOUT = 0, DELAY = 1, DELAY_FROM_MATCH = 2;

    private final int gateIndex;

    protected final long allMatched;

    private long matchedBit;

    private final int op;

    private SignalProcessor output;

    private final boolean statusCanRevert;

    private final int[] filterIndexes;

    private final int[] signalAdapterIndexes;

    private LogicGate[] inputGates = EMPTY_INPUT_GATES;

    private ConditionalSignalCounter[] inputCounters;

    private PropagationTimer propagationTimer;

    private SignalProcessor reversionOutput;

    private final LongBiPredicate predicate;

    private boolean vetoInput;

    private static final LogicGate[] EMPTY_INPUT_GATES = new LogicGate[0];

    private static final ConditionalSignalCounter[] EMPTY_INPUT_COUNTERS = new ConditionalSignalCounter[0];

    public LogicGate(LongBiPredicate predicate, int gateIndex, int[] filterIndexes, int[] signalAdapterIndexes, int nbrOfInputGates) {
        this(predicate, gateIndex, filterIndexes, signalAdapterIndexes, nbrOfInputGates, false);
    }

    public LogicGate(int op, int gateIndex, int[] filterIndexes, int[] signalAdapterIndexes, int nbrOfInputGates) {
        this(op, gateIndex, filterIndexes, signalAdapterIndexes, nbrOfInputGates, false);
    }

    private LogicGate(int op, LongBiPredicate predicate, int gateIndex, int[] filterIndexes, int[] signalAdapterIndexes,
                      int nbrOfInputGates, boolean statusCanRevert, SignalProcessor output, SignalProcessor reversionOutput,
                      PropagationTimer propagationTimer, ConditionalSignalCounter[] inputCounters) {
        this.op        = op;
        this.predicate = predicate;

        this.output           = output;
        this.reversionOutput  = reversionOutput;
        this.propagationTimer = propagationTimer;
        this.inputCounters    = inputCounters;

        this.filterIndexes        = filterIndexes;
        this.signalAdapterIndexes = signalAdapterIndexes;

        int totalInputs = signalAdapterIndexes.length + nbrOfInputGates;
        if (totalInputs > Long.SIZE) {
            throw new IllegalArgumentException(
                    "LogicGate supports at most " + Long.SIZE + " inputs; got " + totalInputs);
        }
        long all = 0L;
        for (int i = 0; i < totalInputs; i++) {
            all = all | (1L << i);
        }
        this.allMatched = all;

        this.gateIndex       = gateIndex;
        this.statusCanRevert = statusCanRevert;
    }

    public LogicGate(LongBiPredicate predicate, int gateIndex, int[] filterIndexes,
                     int[] signalAdapterIndexes, int nbrOfInputGates, boolean statusCanRevert) {
        this(CUSTOM, predicate, gateIndex, filterIndexes, signalAdapterIndexes, nbrOfInputGates, statusCanRevert,
             null, null, null, EMPTY_INPUT_COUNTERS);
    }

    public LogicGate(int op, int gateIndex, int[] filterIndexes,
                     int[] signalAdapterIndexes, int nbrOfInputGates, boolean statusCanRevert) {
        this(op, null, gateIndex, filterIndexes, signalAdapterIndexes, nbrOfInputGates, statusCanRevert,
             null, null, null, EMPTY_INPUT_COUNTERS);
        if (op < AND || op >= CUSTOM) {
            throw new IllegalArgumentException("LogicGate op must be AND, OR, XOR, XNOR, NOR or NAND (0 to 5); got " + op);
        }
    }

    public static Builder builder(int gateIndex) {
        return new Builder(gateIndex);
    }

    // current is always a subset of allMatched, so the "& b" of the Gates functions is not needed
    public final boolean matches(long current) {
        switch (op) {
            case AND:  return current == allMatched;
            case OR:   return current != 0L;
            case XOR:  return current != 0L && (current & (current - 1)) == 0L;
            case XNOR: return current == 0L || current == allMatched;
            case NOR:  return current == 0L;
            case NAND: return current != allMatched;
            default:   return predicate.test(current, allMatched);
        }
    }

    public int getGateIndex() {
        return gateIndex;
    }

    public int getOp() {
        return op;
    }

    public LongBiPredicate getPredicate() {
        return predicate;
    }

    public long getAllMatched() {
        return allMatched;
    }

    public final long getMatchedBit() {
        return matchedBit;
    }

    void assignMatchedBit(long bit) {
        this.matchedBit = bit;
    }

    public boolean isStatusCanRevert() {
        return statusCanRevert;
    }

    public PropagationTimer getPropagationTimer() {
        return propagationTimer;
    }

    public void setPropagationTimer(PropagationTimer propagationTimer) {
        this.propagationTimer = propagationTimer;
    }

    public int[] getFilterIndexes() {
        return filterIndexes;
    }

    public int[] getSignalAdapterIndexes() {
        return signalAdapterIndexes;
    }

    public void setInputGates(LogicGate... inputGates) {
        this.inputGates = inputGates;
    }

    public LogicGate[] getInputGates() {
        return inputGates;
    }

    void wireInputs(LogicGate[] inputGates) {
        if (this.inputGates != EMPTY_INPUT_GATES) {
            throw new IllegalStateException("LogicGate " + gateIndex + ": input gates are already wired");
        }
        this.inputGates = inputGates;
    }

    @Override
    public boolean isVetoInput() {
        return vetoInput;
    }

    void assignVetoInput(boolean vetoInput) {
        this.vetoInput = vetoInput;
    }

    public ConditionalSignalCounter[] getInputCounters() {
        return inputCounters;
    }

    public void setInputCounters(ConditionalSignalCounter[] inputCounters) {
        if (inputCounters.length != filterIndexes.length) {
            throw new IllegalArgumentException("LogicGate " + gateIndex + " has " + filterIndexes.length +
                                               " filter inputs; got " + inputCounters.length + " input counters");
        }
        this.inputCounters = inputCounters;
    }

    public SignalProcessor getOutput() {
        return output;
    }

    public void setOutput(SignalProcessor output) {
        this.output = output;
    }

    public SignalProcessor getReversionOutput() {
        return reversionOutput;
    }

    public void setReversionOutput(SignalProcessor reversionOutput) {
        this.reversionOutput = reversionOutput;
    }

    @Override
    public void consume(SequenceMemory memory, ValueResolver valueResolver) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void consume(long signalBitMask, SequenceMemory memory, ValueResolver valueResolver) {
        long[] gateMemory = memory.getLogicGateMemory();
        long currentMatched = gateMemory[gateIndex] | signalBitMask;
        gateMemory[gateIndex] = currentMatched;

        if (!matches(currentMatched)) {
            if (statusCanRevert) {
                revert(memory, valueResolver);
            }
            return;
        }
        onMatched(memory, valueResolver);
    }

    private void revert(SequenceMemory memory, ValueResolver valueResolver) {
        if (!memory.isLogicGateMatched(this)) {
            return;
        }
        memory.setLogicGateMatched(this, false);
        if (reversionOutput != null) {
            reversionOutput.consume(memory, valueResolver);
        } else {
            output.clearParentBit(memory, valueResolver);
        }
    }

    public void clearInputBit(int signalBitIndex, SequenceMemory memory, ValueResolver valueResolver) {
        long[] gateMemory = memory.getLogicGateMemory();
        long currentMatched = gateMemory[gateIndex] & ~(1L << (signalBitIndex - 1));
        gateMemory[gateIndex] = currentMatched;

        boolean wasMatched = memory.isLogicGateMatched(this);
        boolean matched = matches(currentMatched);

        if (!wasMatched && matched) {
            onMatched(memory, valueResolver);
        } else if (wasMatched && !matched) {
            memory.setLogicGateMatched(this, false);
            output.clearParentBit(memory, valueResolver);
        }
    }

    private void onMatched(SequenceMemory memory, ValueResolver valueResolver) {
        // Only the gate's own timer and reversion read its matched bit; without either, resetPrior would clear it before output.consume.
        if (propagationTimer == null && !statusCanRevert) {
            propagate(memory, valueResolver);
            return;
        }
        if (memory.isLogicGateMatched(this)) {
            return;
        }
        memory.setLogicGateMatched(this, true);
        if (propagationTimer == null) {
            propagate(memory, valueResolver);
            return;
        }
        propagationTimer.matched(this, memory, valueResolver);
        if (!propagationTimer.holdsMatch() || !memory.hasJobHandle(gateIndex)) {
            propagate(memory, valueResolver);
        }
    }

    void schedule(Timer timer, int kind, SequenceMemory memory, ValueResolver valueResolver) {
        memory.cancelJobHandle(gateIndex, valueResolver);
        Trigger trigger = timer.createTrigger(valueResolver.getTimerService().getCurrentTime(), null, null);
        LogicGateTimerJobContext ctx = new LogicGateTimerJobContext(valueResolver, this, memory, kind);
        JobHandle jobHandle = valueResolver.getTimerService().scheduleJob(LogicGateJob.getInstance(), ctx, trigger);
        memory.setJobHandle(gateIndex, jobHandle);
        ctx.setJobHandle(jobHandle);
    }

    public void propagate(SequenceMemory memory, ValueResolver valueResolver) {
        resetPrior(memory, valueResolver);
        output.consume(memory, valueResolver);
    }

    public void resetPrior(SequenceMemory memory, ValueResolver valueResolver) {
        for (LogicGate gate : inputGates) {
            gate.reset(memory, valueResolver);
        }
        // Every propagation of every gate comes through here; the loop is kept out of it for a gate with no counters.
        if (inputCounters != EMPTY_INPUT_COUNTERS) {
            resetInputCounters(memory);
        }

        if (!statusCanRevert) {
            if (propagationTimer == null) {
                // onMatched never sets the matched bit of this gate
                memory.getLogicGateMemory()[gateIndex] = 0;
            } else {
                memory.resetLogicGateMemory(this);
            }
        }
    }

    private void resetInputCounters(SequenceMemory memory) {
        for (ConditionalSignalCounter counter : inputCounters) {
            if (counter != null) {
                memory.resetCounterMemory(counter);
            }
        }
    }

    public void reset(SequenceMemory memory, ValueResolver valueResolver) {
        resetPrior(memory, valueResolver);
        output.reset(memory, valueResolver);
    }

    public void activate(SequenceMemory memory, ValueResolver valueResolver) {
        for (int i = 0; i < filterIndexes.length; i++) {
            SignalProcessor adapterOutput = inputCounters.length == 0 || inputCounters[i] == null ? this : inputCounters[i];
            memory.activateSignalAdapter(filterIndexes[i], adapterOutput, signalAdapterIndexes[i], i + 1); // bit indexes start at 1
        }
        if (propagationTimer != null) {
            propagationTimer.activated(this, memory, valueResolver);
        }
        if (!memory.isLogicGateMatched(this) && matches(memory.getLogicGateMemory()[gateIndex])) {
            onMatched(memory, valueResolver);
        }
    }

    public void deactivate(SequenceMemory memory, ValueResolver valueResolver) {
        for (int i = 0; i < filterIndexes.length; i++) {
            memory.deactivateSignalAdapter(signalAdapterIndexes[i]);
        }
        if (propagationTimer != null) {
            propagationTimer.failed(this, memory, valueResolver);
        }

        memory.resetLogicGateMemory(this);
        for (ConditionalSignalCounter counter : inputCounters) {
            if (counter != null) {
                memory.resetCounterMemory(counter);
            }
        }
        output.reset(memory, valueResolver);
    }

    /**
     * Timer attached to a gate that fires when the gate has been activated but not yet
     * matched within a deadline.  Used to implement {@code within(Duration, step)}.
     */
    public interface PropagationTimer {
        void activated(LogicGate gate, SequenceMemory memory, ValueResolver valueResolver);

        boolean holdsMatch();

        void matched(LogicGate gate, SequenceMemory memory, ValueResolver valueResolver);

        void failed(LogicGate gate, SequenceMemory memory, ValueResolver valueResolver);
    }

    /**
     * A {@link PropagationTimer} that schedules a timeout job when the gate activates.
     * If the gate matches before the deadline, the job is cancelled.
     * If the deadline fires first, the sequence fails.
     */
    public static class TimeoutTimer implements PropagationTimer {
        private final Timer timer;

        public TimeoutTimer(Timer timer) {
            this.timer = timer;
        }

        @Override
        public void activated(LogicGate gate, SequenceMemory memory, ValueResolver valueResolver) {
            gate.schedule(timer, TIMEOUT, memory, valueResolver);
        }

        @Override
        public boolean holdsMatch() {
            return false;
        }

        @Override
        public void matched(LogicGate gate, SequenceMemory memory, ValueResolver valueResolver) {
            memory.cancelJobHandle(gate.getGateIndex(), valueResolver);
        }

        @Override
        public void failed(LogicGate gate, SequenceMemory memory, ValueResolver valueResolver) {
            memory.cancelJobHandle(gate.getGateIndex(), valueResolver);
        }
    }

    public static final class DelayFromActivatedTimer implements PropagationTimer {
        private final Timer timer;

        public DelayFromActivatedTimer(Timer timer) {
            this.timer = timer;
        }

        @Override
        public void activated(LogicGate gate, SequenceMemory memory, ValueResolver valueResolver) {
            gate.schedule(timer, DELAY, memory, valueResolver);
        }

        @Override
        public boolean holdsMatch() {
            return true;
        }

        @Override
        public void matched(LogicGate gate, SequenceMemory memory, ValueResolver valueResolver) {
        }

        @Override
        public void failed(LogicGate gate, SequenceMemory memory, ValueResolver valueResolver) {
            memory.cancelJobHandle(gate.getGateIndex(), valueResolver);
        }
    }

    public static final class DelayFromMatchTimer implements PropagationTimer {
        private final Timer timer;

        public DelayFromMatchTimer(Timer timer) {
            this.timer = timer;
        }

        @Override
        public void activated(LogicGate gate, SequenceMemory memory, ValueResolver valueResolver) {
        }

        @Override
        public boolean holdsMatch() {
            return true;
        }

        @Override
        public void matched(LogicGate gate, SequenceMemory memory, ValueResolver valueResolver) {
            gate.schedule(timer, DELAY_FROM_MATCH, memory, valueResolver);
        }

        @Override
        public void failed(LogicGate gate, SequenceMemory memory, ValueResolver valueResolver) {
            memory.cancelJobHandle(gate.getGateIndex(), valueResolver);
        }
    }

    public static class LogicGateJob implements Job {
        private static final LogicGateJob INSTANCE = new LogicGateJob();

        public static LogicGateJob getInstance() {
            return INSTANCE;
        }

        @Override
        public void execute(JobContext ctx) {
            LogicGateTimerJobContext timerJobCtx = (LogicGateTimerJobContext) ctx;
            ValueResolver valueResolver = timerJobCtx.getValueResolver();
            valueResolver.addTimerAction(new LogicGateTimerAction(timerJobCtx));
        }
    }

    /**
     * Context passed to the {@link LogicGateJob} when a per-step timeout is scheduled.
     */
    public static class LogicGateTimerJobContext implements JobContext {
        private static final long serialVersionUID = 1L;

        private       JobHandle     jobHandle;
        private final ValueResolver valueResolver;
        private final LogicGate     gate;
        private final SequenceMemory sequenceMemory;
        private final int           stepEpoch;
        private final int           kind;

        public LogicGateTimerJobContext(ValueResolver valueResolver,
                                        LogicGate gate, SequenceMemory sequenceMemory, int kind) {
            this.valueResolver  = valueResolver;
            this.gate           = gate;
            this.sequenceMemory = sequenceMemory;
            this.stepEpoch      = sequenceMemory.getStepEpoch();
            this.kind           = kind;
        }

        public int getStepEpoch() {
            return stepEpoch;
        }

        public int getKind() {
            return kind;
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

        public LogicGate getGate() {
            return gate;
        }

        public SequenceMemory getSequenceMemory() {
            return sequenceMemory;
        }
    }

    /**
     * Action executed on the session thread when a per-step timeout fires.
     */
    public static class LogicGateTimerAction implements ValueResolver.TimerAction {

        private final LogicGateTimerJobContext jobCtx;

        public LogicGateTimerAction(LogicGateTimerJobContext jobCtx) {
            this.jobCtx = jobCtx;
        }

        @Override
        public void execute(ValueResolver valueResolver) {
            LogicGate gate = jobCtx.getGate();
            SequenceMemory sequenceMemory = jobCtx.getSequenceMemory();

            // The timer queued this action before the step changed, or before the session was reset: the gate it
            // was scheduled for is no longer waiting, and the matched flag below cannot tell (it is cleared on propagation).
            if (jobCtx.getStepEpoch() != sequenceMemory.getStepEpoch() || !sequenceMemory.getSequencerMemory().isValid()) {
                return;
            }

            // Not the gate's current job: it was cancelled or replaced after it fired, and the slot may hold a newer handle.
            if (sequenceMemory.getJobHandle(gate.getGateIndex()) != jobCtx.getJobHandle()) {
                return;
            }

            sequenceMemory.clearJobHandle(gate.getGateIndex());

            int kind = jobCtx.getKind();
            if (kind == TIMEOUT) {
                if (!sequenceMemory.isLogicGateMatched(gate)) {
                    sequenceMemory.getSequence().fail(sequenceMemory, FailureCause.STEP_TIMEOUT, gate, valueResolver);
                }
                return;
            }

            // The matched flag stays set while a match is held: that is how the action knows there is one to release.
            if (sequenceMemory.isLogicGateMatched(gate)) {
                gate.propagate(sequenceMemory, valueResolver);
            } else if (kind == DELAY) {
                sequenceMemory.getSequence().fail(sequenceMemory, FailureCause.DELAY, gate, valueResolver);
            }
            // DELAY_FROM_MATCH, not matched: the match it was scheduled for reverted or was reset; a later match schedules a new delay.
        }
    }

    public static final class Builder {
        private final int gateIndex;

        private boolean         hasFunction;
        private int             op;
        private LongBiPredicate predicate;

        private int[] filterIndexes        = new int[2];
        private int[] signalAdapterIndexes = new int[2];
        private int   nbrOfFilterBindings;
        private int   nbrOfInputGates;

        private SignalProcessor  output;
        private SignalProcessor  reversionOutput;
        private PropagationTimer propagationTimer;
        private boolean          revertable;

        private int[]           counterInputs      = new int[0];
        private int[]           counterIndexes     = new int[0];
        private long[]          counterMatchedBits = new long[0];
        private LongPredicate[] counterConstraints = new LongPredicate[0];

        private Builder(int gateIndex) {
            this.gateIndex = gateIndex;
        }

        public Builder function(int op) {
            this.hasFunction = true;
            this.op          = op;
            this.predicate   = null;
            return this;
        }

        public Builder function(LongBiPredicate custom) {
            this.hasFunction = true;
            this.op          = CUSTOM;
            this.predicate   = custom;
            return this;
        }

        public Builder filterBinding(int filterIndex, int signalAdapterIndex) {
            if (nbrOfFilterBindings == filterIndexes.length) {
                filterIndexes        = Arrays.copyOf(filterIndexes, nbrOfFilterBindings * 2);
                signalAdapterIndexes = Arrays.copyOf(signalAdapterIndexes, nbrOfFilterBindings * 2);
            }
            filterIndexes[nbrOfFilterBindings]        = filterIndex;
            signalAdapterIndexes[nbrOfFilterBindings] = signalAdapterIndex;
            nbrOfFilterBindings++;
            return this;
        }

        public Builder inputGates(int count) {
            this.nbrOfInputGates = count;
            return this;
        }

        public Builder output(SignalProcessor output) {
            this.output = output;
            return this;
        }

        public Builder reversionOutput(SignalProcessor reversionOutput) {
            this.reversionOutput = reversionOutput;
            return this;
        }

        public Builder timer(PropagationTimer timer) {
            this.propagationTimer = timer;
            return this;
        }

        public Builder counter(int input, int counterIndex, long matchedBit, LongPredicate constraint) {
            int n = counterInputs.length;
            counterInputs      = Arrays.copyOf(counterInputs, n + 1);
            counterIndexes     = Arrays.copyOf(counterIndexes, n + 1);
            counterMatchedBits = Arrays.copyOf(counterMatchedBits, n + 1);
            counterConstraints = Arrays.copyOf(counterConstraints, n + 1);
            counterInputs[n]      = input;
            counterIndexes[n]     = counterIndex;
            counterMatchedBits[n] = matchedBit;
            counterConstraints[n] = constraint;
            return this;
        }

        public Builder revertable() {
            this.revertable = true;
            return this;
        }

        public LogicGate build() {
            validate();

            ConditionalSignalCounter[] counters = EMPTY_INPUT_COUNTERS;
            if (counterInputs.length > 0) {
                counters = new ConditionalSignalCounter[nbrOfFilterBindings];
                for (int i = 0; i < counterInputs.length; i++) {
                    counters[counterInputs[i]] = new ConditionalSignalCounter(counterIndexes[i], counterMatchedBits[i], counterConstraints[i]);
                }
            }

            boolean statusCanRevert = revertable || op == XOR || op == XNOR || op == NOR || op == NAND;
            LogicGate gate = new LogicGate(op, predicate, gateIndex,
                                           Arrays.copyOf(filterIndexes, nbrOfFilterBindings),
                                           Arrays.copyOf(signalAdapterIndexes, nbrOfFilterBindings),
                                           nbrOfInputGates, statusCanRevert, output, reversionOutput, propagationTimer, counters);

            for (ConditionalSignalCounter counter : counters) {
                if (counter != null) {
                    counter.setOutput(gate);
                }
            }
            return gate;
        }

        private void validate() {
            if (!hasFunction) {
                throw new IllegalArgumentException("LogicGate[" + gateIndex + "]: no function given");
            }
            if (op == CUSTOM ? predicate == null : op < AND || op > NAND) {
                throw new IllegalArgumentException("LogicGate[" + gateIndex + "]: the function must be AND, OR, XOR, XNOR, NOR, NAND (0 to 5) or a non-null custom function; got op " + op);
            }
            if (output == null) {
                throw new IllegalArgumentException("LogicGate[" + gateIndex + "]: no output given");
            }
            if (gateIndex < 0) {
                throw new IllegalArgumentException("LogicGate[" + gateIndex + "]: the gate index must be at least 0");
            }
            for (int i = 0; i < nbrOfFilterBindings; i++) {
                if (filterIndexes[i] < 0 || signalAdapterIndexes[i] < 0) {
                    throw new IllegalArgumentException("LogicGate[" + gateIndex + "]: filter binding " + i + " has a negative index: filter " +
                                                       filterIndexes[i] + ", signal adapter " + signalAdapterIndexes[i]);
                }
            }
            int inputs = nbrOfFilterBindings + nbrOfInputGates;
            if (inputs < 1 || inputs > Long.SIZE) {
                throw new IllegalArgumentException("LogicGate[" + gateIndex + "]: a gate must have 1 to " + Long.SIZE + " inputs; got " + inputs);
            }
            for (int i = 0; i < counterInputs.length; i++) {
                int input = counterInputs[i];
                if (input < 0 || input >= nbrOfFilterBindings) {
                    throw new IllegalArgumentException("LogicGate[" + gateIndex + "]: counter on input " + input + ", which is not a filter binding (0 to " +
                                                       (nbrOfFilterBindings - 1) + ")");
                }
                if (counterConstraints[i] == null) {
                    throw new IllegalArgumentException("LogicGate[" + gateIndex + "]: counter on input " + input + " has no constraint");
                }
                for (int j = 0; j < i; j++) {
                    if (counterInputs[j] == input) {
                        throw new IllegalArgumentException("LogicGate[" + gateIndex + "]: two counters on input " + input);
                    }
                }
            }
        }
    }

}
