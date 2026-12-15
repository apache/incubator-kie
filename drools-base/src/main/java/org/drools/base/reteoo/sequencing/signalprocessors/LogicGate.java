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

import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.LongBiPredicate;
import org.drools.base.reteoo.sequencing.Sequence.FailureCause;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.time.Job;
import org.drools.base.time.JobContext;
import org.drools.base.time.JobHandle;
import org.drools.base.time.Trigger;
import org.drools.base.time.impl.Timer;

public class LogicGate extends SignalProcessor {
    public static final int AND = 0, OR = 1, XOR = 2, XNOR = 3, NOR = 4, NAND = 5, CUSTOM = 6;

    protected long allMatched;

    private long matchedBit;

    private SignalProcessor output;

    private SignalProcessor reversionOutput;

    private final LongBiPredicate predicate;

    private final int op;

    private final int gateIndex;

    private LogicGate[] inputGates = EMPTY_INPUT_GATES;

    private ConditionalSignalCounter[] inputCounters = EMPTY_INPUT_COUNTERS;

    private final int[] filterIndexes;

    private int[] signalAdapterIndexes;

    private boolean statusCanRevert;

    private static final LogicGate[] EMPTY_INPUT_GATES = new LogicGate[0];

    private static final ConditionalSignalCounter[] EMPTY_INPUT_COUNTERS = new ConditionalSignalCounter[0];

    private PropagationTimer propagationTimer;

    public LogicGate(LongBiPredicate predicate, int gateIndex, int[] filterIndexes, int[] signalAdapterIndexes, int nbrOfInputGates) {
        this(CUSTOM, predicate, gateIndex, filterIndexes, signalAdapterIndexes, nbrOfInputGates);
    }

    public LogicGate(int op, int gateIndex, int[] filterIndexes, int[] signalAdapterIndexes, int nbrOfInputGates) {
        this(op, null, gateIndex, filterIndexes, signalAdapterIndexes, nbrOfInputGates);
        if (op < AND || op >= CUSTOM) {
            throw new IllegalArgumentException("LogicGate op must be AND, OR, XOR, XNOR, NOR or NAND (0 to 5); got " + op);
        }
    }

    private LogicGate(int op, LongBiPredicate predicate, int gateIndex, int[] filterIndexes, int[] signalAdapterIndexes, int nbrOfInputGates) {
        this.op        = op;
        this.predicate = predicate;

        this.filterIndexes        = filterIndexes;
        this.signalAdapterIndexes = signalAdapterIndexes;

        int totalInputs = signalAdapterIndexes.length + nbrOfInputGates;
        if (totalInputs > Long.SIZE) {
            throw new IllegalArgumentException(
                    "LogicGate supports at most " + Long.SIZE + " inputs; got " + totalInputs);
        }
        for (int i = 0; i < totalInputs; i++) {
            allMatched = allMatched | (1L << i);
        }

        this.gateIndex = gateIndex;
    }

    public LogicGate(LongBiPredicate predicate, int gateIndex, int[] filterIndexes,
                     int[] signalAdapterIndexes, int nbrOfInputGates, boolean statusCanRevert) {
        this(predicate, gateIndex, filterIndexes, signalAdapterIndexes, nbrOfInputGates);
        this.statusCanRevert = statusCanRevert;
    }

    public LogicGate(int op, int gateIndex, int[] filterIndexes,
                     int[] signalAdapterIndexes, int nbrOfInputGates, boolean statusCanRevert) {
        this(op, gateIndex, filterIndexes, signalAdapterIndexes, nbrOfInputGates);
        this.statusCanRevert = statusCanRevert;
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

    public final long getMatchedBit() {
        return matchedBit;
    }

    void assignMatchedBit(long bit) {
        this.matchedBit = bit;
    }

    public boolean isStatusCanRevert() {
        return statusCanRevert;
    }

    public void setPropagationTimer(PropagationTimer propagationTimer) {
        this.propagationTimer = propagationTimer;
    }

    public int[] getSignalAdapterIndexes() {
        return signalAdapterIndexes;
    }

    public void setInputGates(LogicGate... inputGates) {
        this.inputGates = inputGates;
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

        boolean matched = matches(currentMatched);

        if (matched && !memory.isLogicGateMatched(this)) {
            memory.setLogicGateMatched(this, true);
            if (propagationTimer != null) {
                propagationTimer.matched(memory, valueResolver);
            } else {
                propagate(memory, valueResolver);
            }
        } else if (!matched && statusCanRevert) {
            if (memory.isLogicGateMatched(this)) {
                // Gate was previously MATCHED and is now reverting.
                memory.setLogicGateMatched(this, false);
                if (reversionOutput != null) {
                    // Dedicated reversion handler (e.g. VetoSignalProcessor for XOR) — takes
                    // priority over the default clearParentBit path.
                    reversionOutput.consume(memory, valueResolver);
                } else if (output instanceof LogicGateOutputSignalProcessor) {
                    // Default path: clear the parent gate's contribution bit so the parent
                    // AND/OR gate no longer sees this gate as matched (used by XNOR).
                    ((LogicGateOutputSignalProcessor) output).clearParentBit(memory, valueResolver);
                }
            }
        }
    }

    public void clearInputBit(int signalBitIndex, SequenceMemory memory, ValueResolver valueResolver) {
        long[] gateMemory = memory.getLogicGateMemory();
        long currentMatched = gateMemory[gateIndex] & ~(1L << (signalBitIndex - 1));
        gateMemory[gateIndex] = currentMatched;

        boolean wasMatched = memory.isLogicGateMatched(this);
        boolean matched = matches(currentMatched);

        if (!wasMatched && matched) {
            memory.setLogicGateMatched(this, true);
            propagate(memory, valueResolver);
        } else if (wasMatched && !matched) {
            memory.setLogicGateMatched(this, false);
            if (output instanceof LogicGateOutputSignalProcessor) {
                ((LogicGateOutputSignalProcessor) output).clearParentBit(memory, valueResolver);
            }
        }
    }

    public void propagate(SequenceMemory memory, ValueResolver valueResolver) {
        resetPrior(memory, valueResolver);
        output.consume(memory, valueResolver);
    }

    public void resetPrior(SequenceMemory memory, ValueResolver valueResolver) {
        for (LogicGate gate : inputGates) {
            gate.reset(memory, valueResolver);
        }
        for (ConditionalSignalCounter counter : inputCounters) {
            if (counter != null) {
                memory.resetCounterMemory(counter);
            }
        }

        if (!statusCanRevert) {
            memory.resetLogicGateMemory(this);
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
        if (!memory.isLogicGateMatched(this) && matches(memory.getLogicGateMemory()[gateIndex])) {
            memory.setLogicGateMatched(this, true);
            if (propagationTimer != null) {
                propagationTimer.matched(memory, valueResolver);
            } else {
                propagate(memory, valueResolver);
            }
        } else if (propagationTimer != null) {
            propagationTimer.activated(memory, valueResolver);
        }
    }

    public void deactivate(SequenceMemory memory, ValueResolver valueResolver) {
        for (int i = 0; i < filterIndexes.length; i++) {
            memory.deactivateSignalAdapter(signalAdapterIndexes[i]);
        }
        if (propagationTimer != null) {
            propagationTimer.failed(memory, valueResolver);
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
        default void activated(SequenceMemory memory, ValueResolver valueResolver) {}

        default void matched(SequenceMemory memory, ValueResolver valueResolver) {
            // no default behaviour: an implementation must propagate, as TimeoutTimer.matched does
        }

        default void failed(SequenceMemory memory, ValueResolver valueResolver) {}
    }

    /**
     * A {@link PropagationTimer} that schedules a timeout job when the gate activates.
     * If the gate matches before the deadline, the job is cancelled.
     * If the deadline fires first, the sequence fails.
     */
    public static class TimeoutTimer implements PropagationTimer {
        private final LogicGate gate;
        private final Timer     timer;

        public TimeoutTimer(LogicGate gate, Timer timer) {
            this.gate  = gate;
            this.timer = timer;
        }

        @Override
        public void activated(SequenceMemory memory, ValueResolver valueResolver) {
            Trigger trigger = timer.createTrigger(valueResolver.getTimerService().getCurrentTime(), null, null);
            LogicGateTimerJobContext ctx = new LogicGateTimerJobContext(valueResolver, gate, memory);
            JobHandle jobHandle = valueResolver.getTimerService().scheduleJob(LogicGateJob.getInstance(), ctx, trigger);
            memory.setJobHandle(gate.getGateIndex(), jobHandle);
        }

        @Override
        public void matched(SequenceMemory memory, ValueResolver valueResolver) {
            memory.cancelJobHandle(gate.getGateIndex(), valueResolver);
            gate.propagate(memory, valueResolver);
        }

        @Override
        public void failed(SequenceMemory memory, ValueResolver valueResolver) {
            memory.cancelJobHandle(gate.getGateIndex(), valueResolver);
        }
    }

    /**
     * The job executed by the timer service when a per-step timeout fires.
     */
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

        public LogicGateTimerJobContext(ValueResolver valueResolver,
                                        LogicGate gate, SequenceMemory sequenceMemory) {
            this.valueResolver  = valueResolver;
            this.gate           = gate;
            this.sequenceMemory = sequenceMemory;
            this.stepEpoch      = sequenceMemory.getStepEpoch();
        }

        public int getStepEpoch() {
            return stepEpoch;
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

            // Clear the handle first — the job is firing, not being cancelled.
            sequenceMemory.clearJobHandle(gate.getGateIndex());

            // Match-monotonicity: if the gate already matched (step advanced), do nothing.
            if (!sequenceMemory.isLogicGateMatched(gate)) {
                // Timeout: fail the sequence silently.
                sequenceMemory.getSequence().fail(sequenceMemory, FailureCause.STEP_TIMEOUT, gate, valueResolver);
            }
        }
    }

}
