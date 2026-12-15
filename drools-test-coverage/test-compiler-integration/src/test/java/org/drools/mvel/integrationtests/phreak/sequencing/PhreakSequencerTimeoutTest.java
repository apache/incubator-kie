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
package org.drools.mvel.integrationtests.phreak.sequencing;

import java.util.concurrent.TimeUnit;

import org.drools.base.rule.Pattern;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.Sequence.TimeoutController;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.LogicGateTimerAction;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.LogicGateTimerJobContext;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.TimeoutTimer;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGateOutputSignalProcessor;
import org.drools.base.reteoo.sequencing.signalprocessors.SignalIndex;
import org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor;
import org.drools.base.reteoo.sequencing.signalprocessors.VetoSignalProcessor;
import org.drools.base.reteoo.sequencing.steps.Step;
import org.drools.core.time.impl.DurationTimer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.kie.api.time.SessionPseudoClock;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runtime-layer tests for per-step {@code within} timeouts (wired as {@link TimeoutTimer})
 * and whole-sequence {@code completeWithin} deadlines (wired as {@link TimeoutController}).
 *
 * Builds a one-step sequence: a single AND gate consuming filter 0 (BEvent).
 * Time is controlled via the session's pseudo clock.
 */
public class PhreakSequencerTimeoutTest extends AbstractPhreakSequencerSubsequenceTest {

    /**
     * Per-step timeout gate (5 000 ms).
     * Layout: gate0 accepts bpattern (filter index 0), outputs to TerminatingSignalProcessor.
     * A TimeoutTimer is attached: if the step doesn't match within 5 s the sequence fails.
     */
    @BeforeEach
    public void setup() {
        initKBaseWithEmptyRule();

        LogicGate gate0 = new LogicGate(Gates::and, 0,
                                        new int[]{0}, // bpattern
                                        new int[]{0}, // signal adapter 0
                                        0);
        gate0.setOutput(TerminatingSignalProcessor.get());
        gate0.setPropagationTimer(new TimeoutTimer(new DurationTimer(5_000L)));

        LogicCircuit circuit = new LogicCircuit(gate0);

        seq0 = new Sequence(0, Step.of(circuit));
        seq0.setFilters(new Pattern[]{bpattern});
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
    }

    // -------------------------------------------------------------------------
    // Per-step timeout: step matches before deadline — sequence terminates normally
    // -------------------------------------------------------------------------

    @Test
    public void stepMatchesBeforeDeadlineSequenceTerminates() {
        createSession();   // pseudo clock starts at 0 ms
        SessionPseudoClock clock = (SessionPseudoClock) session.getSessionClock();

        // Advance 2 s — still within the 5 s deadline
        clock.advanceTime(2_000, TimeUnit.MILLISECONDS);

        // Insert B("b") → gate0 fires → TerminatingSignalProcessor → step -1 (terminated)
        session.insert(new BEvent(0, "b"));
        session.fireAllRules();

        SequenceMemory sequenceMemory = sequencerMemory.getSequenceMemory(seq0);
        assertThat(sequenceMemory.getStep()).isEqualTo(seq0.getSteps().length);  // normal termination
    }

    // -------------------------------------------------------------------------
    // Per-step timeout: deadline fires before match — sequence fails silently
    // -------------------------------------------------------------------------

    @Test
    public void stepDeadlineExpiresSequenceFails() {
        createSession();
        SessionPseudoClock clock = (SessionPseudoClock) session.getSessionClock();

        // Advance 6 s — past the 5 s per-step deadline without inserting B
        clock.advanceTime(6_000, TimeUnit.MILLISECONDS);
        session.fireAllRules();   // processes the pending timer action

        SequenceMemory sequenceMemory = sequencerMemory.getSequenceMemory(seq0);
        // Sequence failed silently — step pointer is at steps.length (terminal)
        assertThat(sequenceMemory.getStep()).isEqualTo(seq0.getSteps().length);

        // A late B event must NOT advance or re-activate the sequence
        session.insert(new BEvent(0, "b"));
        session.fireAllRules();
        assertThat(sequenceMemory.getStep()).isEqualTo(seq0.getSteps().length);
    }

    // -------------------------------------------------------------------------
    // Whole-sequence deadline: sequence completes before the global deadline
    // -------------------------------------------------------------------------

    @Test
    public void sequenceCompletesBeforeGlobalDeadlineTerminates() {
        initKBaseWithEmptyRule();

        // Rebuild seq0 WITHOUT per-step timeout, but WITH a TimeoutController (global deadline = 10 s)
        LogicGate gate0 = new LogicGate(Gates::and, 0,
                                        new int[]{0},
                                        new int[]{0},
                                        0);
        gate0.setOutput(TerminatingSignalProcessor.get());

        LogicCircuit circuit = new LogicCircuit(gate0);

        seq0 = new Sequence(0, Step.of(circuit));
        seq0.setFilters(new Pattern[]{bpattern});
        seq0.setController(new TimeoutController(new DurationTimer(10_000L)));
        rule.addSequence(seq0);
        kbase.addPackage(pkg);

        createSession();
        SessionPseudoClock clock = (SessionPseudoClock) session.getSessionClock();

        // Advance 3 s — still within 10 s global deadline
        clock.advanceTime(3_000, TimeUnit.MILLISECONDS);

        // Insert B("b") → gate0 fires → terminates; deadline job must be cancelled
        session.insert(new BEvent(0, "b"));
        session.fireAllRules();

        SequenceMemory sequenceMemory = sequencerMemory.getSequenceMemory(seq0);
        assertThat(sequenceMemory.getStep()).isEqualTo(seq0.getSteps().length);  // normal termination

        // Advance well past the original deadline — no spurious timeout should fire
        clock.advanceTime(15_000, TimeUnit.MILLISECONDS);
        session.fireAllRules();
        // Step unchanged — no secondary failure
        assertThat(sequenceMemory.getStep()).isEqualTo(seq0.getSteps().length);
    }

    // -------------------------------------------------------------------------
    // Whole-sequence deadline: deadline fires before sequence completes
    // -------------------------------------------------------------------------

    @Test
    public void globalDeadlineExpiresSequenceFails() {
        initKBaseWithEmptyRule();

        // Rebuild seq0 WITHOUT per-step timeout, WITH a TimeoutController (global deadline = 5 s)
        LogicGate gate0 = new LogicGate(Gates::and, 0,
                                        new int[]{0},
                                        new int[]{0},
                                        0);
        gate0.setOutput(TerminatingSignalProcessor.get());

        LogicCircuit circuit = new LogicCircuit(gate0);

        seq0 = new Sequence(0, Step.of(circuit));
        seq0.setFilters(new Pattern[]{bpattern});
        seq0.setController(new TimeoutController(new DurationTimer(5_000L)));
        rule.addSequence(seq0);
        kbase.addPackage(pkg);

        createSession();
        SessionPseudoClock clock = (SessionPseudoClock) session.getSessionClock();

        // Advance 6 s past global deadline without completing the sequence
        clock.advanceTime(6_000, TimeUnit.MILLISECONDS);
        session.fireAllRules();   // processes the pending timer action

        SequenceMemory sequenceMemory = sequencerMemory.getSequenceMemory(seq0);
        assertThat(sequenceMemory.getStep()).isEqualTo(seq0.getSteps().length);  // failed silently

        // Late event must not re-advance
        session.insert(new BEvent(0, "b"));
        session.fireAllRules();
        assertThat(sequenceMemory.getStep()).isEqualTo(seq0.getSteps().length);
    }

    private static final long TIMEOUT_MILLIS = 5_000L;

    private LogicGate timedChild;
    private LogicGate parent;

    @Test
    public void timedChildGateThatMatchesCancelsItsJobAtTheMatchAndTheStepKeepsWaitingPastTheDeadline() {
        installTimedChildUnderParentAnd(false);
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);
        assertThat(scheduledJobs()).isEqualTo(1);
        assertThat(session.getTimerService().getTimeToNextJob()).isEqualTo(TIMEOUT_MILLIS);

        clock().advanceTime(1_000, TimeUnit.MILLISECONDS);
        session.insert(new BEvent(0, "b"));
        assertThat(session.fireAllRules()).isZero();

        assertThat(memory.hasJobHandle(timedChild.getGateIndex())).isFalse();
        assertThat(scheduledJobs()).isZero();
        assertThat(session.getTimerService().getTimeToNextJob()).isEqualTo(-1);
        assertThat(memory.getLogicGateMemory()[parent.getGateIndex()]).as("the child's bit in its parent").isEqualTo(0b10L);

        clock().advanceTime(10_000, TimeUnit.MILLISECONDS);
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.getStep()).as("the child met its deadline; nothing fails").isZero();
        assertThat(memory.getLogicGateMemory()[parent.getGateIndex()]).isEqualTo(0b10L);

        session.insert(new CEvent(0, "c"));
        assertThat(session.fireAllRules()).isEqualTo(1);
        assertThat(memory.getStep()).isEqualTo(1);
    }

    @Test
    public void timeoutTimerOnAGateTrueAtActivationSchedulesThenCancelsItsJobAndTheStepAdvancesAtOnce() {
        // two steps: step 0 = XNOR(B, C) with a TimeoutTimer, true with no input matched; step 1 = D
        initKBaseWithEmptyRule();
        LogicGate xnorRoot = new LogicGate(LogicGate.XNOR, 0, new int[]{0, 1}, new int[]{0, 1}, 0);
        xnorRoot.setOutput(TerminatingSignalProcessor.get());
        xnorRoot.setPropagationTimer(new TimeoutTimer(new DurationTimer(TIMEOUT_MILLIS)));
        LogicGate dGate = new LogicGate(LogicGate.AND, 1, new int[]{2}, new int[]{2}, 0);
        dGate.setOutput(TerminatingSignalProcessor.get());
        install(new Sequence(0, Step.of(new LogicCircuit(xnorRoot)), Step.of(new LogicCircuit(dGate))),
                bpattern, cpattern, dpattern);

        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        assertThat(memory.getStep()).as("advanced inside the activation of step 0").isEqualTo(1);
        assertThat(memory.hasJobHandle(xnorRoot.getGateIndex())).isFalse();
        assertThat(scheduledJobs()).isZero();

        clock().advanceTime(10_000, TimeUnit.MILLISECONDS);
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.getStep()).isEqualTo(1);
    }

    @Test
    public void restartOnAStepWithATimedGateLeavesOneJobDueOneFullTimeoutAfterTheRestart() {
        // the one-step sequence of setup(): gate0 on B with a 5 s TimeoutTimer
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        clock().advanceTime(2_000, TimeUnit.MILLISECONDS);
        seq0.restart(memory, session);

        assertThat(scheduledJobs()).isEqualTo(1);
        assertThat(session.getTimerService().getTimeToNextJob()).isEqualTo(TIMEOUT_MILLIS);

        clock().advanceTime(4_000, TimeUnit.MILLISECONDS);   // past the first job's due time
        session.fireAllRules();
        assertThat(memory.getStep()).isZero();

        clock().advanceTime(2_000, TimeUnit.MILLISECONDS);   // past the restarted job's due time
        session.fireAllRules();
        assertThat(memory.getStep()).isEqualTo(seq0.getSteps().length);
        assertThat(scheduledJobs()).isZero();
    }

    @ParameterizedTest(name = "child statusCanRevert = {0}")
    @ValueSource(booleans = {false, true})
    public void actionOfAJobCancelledByTheChildsMatchAfterItFiredDoesNothing(boolean revertableChild) {
        installTimedChildUnderParentAnd(revertableChild);
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);
        // stands for the action the timer queued just before the matching event was delivered
        LogicGateTimerJobContext ctx = new LogicGateTimerJobContext(session, timedChild, memory, LogicGate.TIMEOUT);
        ctx.setJobHandle(memory.getJobHandle(timedChild.getGateIndex()));
        assertThat(ctx.getJobHandle()).isNotNull();
        LogicGateTimerAction queuedBeforeTheMatch = new LogicGateTimerAction(ctx);

        session.insert(new BEvent(0, "b"));
        assertThat(session.fireAllRules()).isZero();
        queuedBeforeTheMatch.execute(session);

        assertThat(memory.getStep()).as("not failed").isZero();
        assertThat(memory.getLogicGateMemory()[parent.getGateIndex()]).as("the parent still holds the child's bit").isEqualTo(0b10L);
        assertThat(memory.hasJobHandle(timedChild.getGateIndex())).isFalse();

        session.insert(new CEvent(0, "c"));
        assertThat(session.fireAllRules()).isEqualTo(1);
        assertThat(memory.getStep()).isEqualTo(1);
    }

    @Test
    public void timedChildGateWithNoMatchFailsTheSequenceAlthoughTheParentsOtherInputMatched() {
        installTimedChildUnderParentAnd(false);
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        session.insert(new CEvent(0, "c"));
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.getLogicGateMemory()[parent.getGateIndex()]).isEqualTo(0b01L);

        clock().advanceTime(6_000, TimeUnit.MILLISECONDS);
        assertThat(session.fireAllRules()).isZero();

        assertThat(memory.getStep()).as("failed").isEqualTo(seq0.getSteps().length);
        assertThat(nodeMemory.getActiveFilterMask()).containsOnly(0L);
        assertThat(scheduledJobs()).isZero();
    }

    @Test
    public void revertableTimedChildThatMatchesThenRevertsIsNotReArmedAndTheStepWaitsPastTheDeadline() {
        // one step: xorChild = XOR(B, D), statusCanRevert, TimeoutTimer → bit 2 of parent = AND(C, xorChild) → terminates
        initKBaseWithEmptyRule();
        LogicGate xorChild = new LogicGate(LogicGate.XOR, 0, new int[]{0, 2}, new int[]{0, 2}, 0, true);
        xorChild.setPropagationTimer(new TimeoutTimer(new DurationTimer(TIMEOUT_MILLIS)));
        parent = new LogicGate(LogicGate.AND, 1, new int[]{1}, new int[]{1}, 1);
        parent.setInputGates(xorChild);
        parent.setOutput(TerminatingSignalProcessor.get());
        xorChild.setOutput(new LogicGateOutputSignalProcessor(SignalIndex.of(parent, 2)));
        install(new Sequence(0, Step.of(new LogicCircuit(xorChild, parent))), bpattern, cpattern, dpattern);
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        session.insert(new BEvent(0, "b"));
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.isLogicGateMatched(xorChild)).isTrue();
        assertThat(memory.getLogicGateMemory()[parent.getGateIndex()]).isEqualTo(0b10L);
        assertThat(scheduledJobs()).isZero();

        session.insert(new DEvent(0, "d"));
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.isLogicGateMatched(xorChild)).isFalse();
        assertThat(memory.getLogicGateMemory()[parent.getGateIndex()]).as("the reversion cleared the parent's bit").isZero();
        assertThat(scheduledJobs()).as("not re-armed on reversion").isZero();

        clock().advanceTime(10_000, TimeUnit.MILLISECONDS);
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.getStep()).as("still waiting").isZero();
        for (int adapter = 0; adapter < 3; adapter++) {
            assertThat(memory.getSignalAdapters()[adapter].isActive()).as("adapter %d still registered", adapter).isTrue();
        }
    }

    @ParameterizedTest(name = "timer on the veto root = {0}")
    @ValueSource(booleans = {true, false})
    public void vetoWithinTheTimeoutRestartsTheSequenceWithOneJobDueOneFullTimeoutAfterTheRestart(boolean timerOnVetoRoot) {
        installVetoStep(timerOnVetoRoot);
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        clock().advanceTime(2_000, TimeUnit.MILLISECONDS);
        session.insert(new DEvent(0, "d"));
        assertThat(session.fireAllRules()).isZero();

        assertThat(memory.getStep()).isZero();
        assertThat(scheduledJobs()).isEqualTo(1);
        assertThat(session.getTimerService().getTimeToNextJob()).isEqualTo(TIMEOUT_MILLIS);

        clock().advanceTime(4_000, TimeUnit.MILLISECONDS);   // past the first activation's deadline
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.getStep()).isZero();

        clock().advanceTime(2_000, TimeUnit.MILLISECONDS);   // past the restarted activation's deadline
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.getStep()).as("failed").isEqualTo(seq0.getSteps().length);
    }

    @ParameterizedTest(name = "timer on the veto root = {0}")
    @ValueSource(booleans = {true, false})
    public void noEventOnAVetoStepFailsTheSequenceWhenTheTimeoutElapses(boolean timerOnVetoRoot) {
        installVetoStep(timerOnVetoRoot);
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        clock().advanceTime(6_000, TimeUnit.MILLISECONDS);
        assertThat(session.fireAllRules()).isZero();

        assertThat(memory.getStep()).as("failed").isEqualTo(seq0.getSteps().length);
        assertThat(nodeMemory.getActiveFilterMask()).containsOnly(0L);
    }

    @ParameterizedTest(name = "timer on the veto root = {0}")
    @ValueSource(booleans = {true, false})
    public void mainRootMatchingFirstOnAVetoStepAdvancesTheStepAndLeavesNoJob(boolean timerOnVetoRoot) {
        installVetoStep(timerOnVetoRoot);
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        clock().advanceTime(2_000, TimeUnit.MILLISECONDS);
        session.insert(new BEvent(0, "b"));
        assertThat(session.fireAllRules()).isZero();

        assertThat(memory.getStep()).isEqualTo(1);
        assertThat(scheduledJobs()).isZero();

        clock().advanceTime(10_000, TimeUnit.MILLISECONDS);
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.getStep()).isEqualTo(1);
    }

    private void installTimedChildUnderParentAnd(boolean revertableChild) {
        // one step: timedChild = AND(B) with a TimeoutTimer → bit 2 of parent = AND(C, timedChild) → terminates
        initKBaseWithEmptyRule();
        timedChild = new LogicGate(LogicGate.AND, 0, new int[]{0}, new int[]{0}, 0, revertableChild);
        timedChild.setPropagationTimer(new TimeoutTimer(new DurationTimer(TIMEOUT_MILLIS)));
        parent = new LogicGate(LogicGate.AND, 1, new int[]{1}, new int[]{1}, 1);
        parent.setInputGates(timedChild);
        parent.setOutput(TerminatingSignalProcessor.get());
        timedChild.setOutput(new LogicGateOutputSignalProcessor(SignalIndex.of(parent, 2)));
        install(new Sequence(0, Step.of(new LogicCircuit(timedChild, parent))), bpattern, cpattern);
    }

    private void installVetoStep(boolean timerOnVetoRoot) {
        // two steps, wired as KiePackagesBuilder folds an absence: step 0 = vetoGate(D) → VetoSignalProcessor and
        // mainRoot(B) → terminates, the veto gate first; step 1 = C. The TimeoutTimer goes on one of the two roots.
        initKBaseWithEmptyRule();
        LogicGate vetoGate = new LogicGate(LogicGate.AND, 0, new int[]{1}, new int[]{1}, 0);
        vetoGate.setOutput(VetoSignalProcessor.get());
        LogicGate mainRoot = new LogicGate(LogicGate.AND, 1, new int[]{0}, new int[]{0}, 0);
        mainRoot.setOutput(TerminatingSignalProcessor.get());
        LogicGate cGate = new LogicGate(LogicGate.AND, 2, new int[]{2}, new int[]{2}, 0);
        cGate.setOutput(TerminatingSignalProcessor.get());
        (timerOnVetoRoot ? vetoGate : mainRoot).setPropagationTimer(new TimeoutTimer(new DurationTimer(TIMEOUT_MILLIS)));
        install(new Sequence(0, Step.of(new LogicCircuit(vetoGate, mainRoot)), Step.of(new LogicCircuit(cGate))),
                bpattern, dpattern, cpattern);
    }

    private void install(Sequence sequence, Pattern... filters) {
        seq0 = sequence;
        seq0.setFilters(filters);
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
    }

    private SessionPseudoClock clock() {
        return (SessionPseudoClock) session.getSessionClock();
    }

    private int scheduledJobs() {
        return session.getTimerService().getTimerJobInstances(0).size();
    }
}
