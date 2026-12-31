/**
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

import org.drools.base.rule.Pattern;
import org.drools.core.common.InternalFactHandle;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.DelayFromActivatedTimer;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.DelayFromMatchTimer;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.LogicGateTimerAction;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.LogicGateTimerJobContext;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.PropagationTimer;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.TimeoutTimer;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.GateSpec;
import org.drools.core.time.impl.DurationTimer;
import org.drools.core.time.impl.PseudoClockScheduler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kie.api.time.SessionPseudoClock;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.filter;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.gate;

public class PhreakSequencerSignalProcessorTimerTest extends AbstractPhreakSequencerSubsequenceTest {


    @BeforeEach
    public void setup() {
        initKBaseWithEmptyRule();
    }

    @Test
    public void testTimeout() {
        Sequence seq = Sequence.builder(0)
                               .step(LogicCircuit.builder().root(gate(Gates::and).input(filter(0)).input(filter(1)).timer(new TimeoutTimer(new DurationTimer(1000)))))
                               .filters(bpattern, cpattern)
                               .build();
        rule.addSequence(seq);
        kbase.addPackage(pkg);

        createSession();
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0); // step 0
        InternalFactHandle   fhB0   = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        PseudoClockScheduler pseudo = (PseudoClockScheduler) session.getTimerService();
        assertThat(pseudo.getTimeToNextJob()).isEqualTo(1000);
        pseudo.advanceTime(2000, TimeUnit.MILLISECONDS);
        session.fireAllRules(); // if the rest of the system is immediate, why isn't this?
        assertThat(pseudo.getTimeToNextJob()).isEqualTo(-1);

        createSession();
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0); // step 0
        fhB0   = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        pseudo = (PseudoClockScheduler) session.getTimerService();
        assertThat(pseudo.getTimeToNextJob()).isEqualTo(1000);

        InternalFactHandle fhC0   = (InternalFactHandle) session.insert(new CEvent(0, "c"));
        pseudo = (PseudoClockScheduler) session.getTimerService();
        assertThat(pseudo.getTimeToNextJob()).isEqualTo(-1);
        pseudo.advanceTime(2000, TimeUnit.MILLISECONDS);
        session.fireAllRules(); // if the rest of the system is immediate, why isn't this?
    }

    @Test
    public void testTimeoutWithCountFailure() {
        Sequence seq = Sequence.builder(0)
                               .step(LogicCircuit.builder().root(gate(Gates::and).input(filter(0).counter(c -> c <= 2))))
                               .filters(bpattern)
                               .build();
        rule.addSequence(seq);
        kbase.addPackage(pkg);

        createSession();

        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0); // step 0
        InternalFactHandle   fhB0   = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        InternalFactHandle   fhB1   = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        InternalFactHandle   fhB2   = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        PseudoClockScheduler pseudo = (PseudoClockScheduler) session.getTimerService();
        session.fireAllRules(); // if the rest of the system is immediate, why isn't this?
    }


    @Test
    public void testDelayFromActivation() {
        Sequence seq = Sequence.builder(0)
                               .step(LogicCircuit.builder().root(gate(Gates::and).input(filter(0)).input(filter(1)).timer(new DelayFromActivatedTimer(new DurationTimer(1000)))))
                               .filters(bpattern, cpattern)
                               .build();
        rule.addSequence(seq);
        kbase.addPackage(pkg);

        createSession();

        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0); // step 0
        InternalFactHandle   fhB0   = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        InternalFactHandle fhC0   = (InternalFactHandle) session.insert(new CEvent(0, "c"));
        PseudoClockScheduler pseudo = (PseudoClockScheduler) session.getTimerService();
        assertThat(pseudo.getTimeToNextJob()).isEqualTo(1000);
        pseudo.advanceTime(2000, TimeUnit.MILLISECONDS);
        session.fireAllRules(); // if the rest of the system is immediate, why isn't this?
        assertThat(pseudo.getTimeToNextJob()).isEqualTo(-1);

        createSession();

        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0); // step 0
        fhB0   = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        pseudo = (PseudoClockScheduler) session.getTimerService();
        assertThat(pseudo.getTimeToNextJob()).isEqualTo(1000);
        pseudo.advanceTime(2000, TimeUnit.MILLISECONDS);
        session.fireAllRules(); // if the rest of the system is immediate, why isn't this?
        assertThat(pseudo.getTimeToNextJob()).isEqualTo(-1);
    }

    @Test
    public void testDelayFromMatch() {
        Sequence seq = Sequence.builder(0)
                               .step(LogicCircuit.builder().root(gate(Gates::and).input(filter(0)).input(filter(1)).timer(new DelayFromMatchTimer(new DurationTimer(1000)))))
                               .filters(bpattern, cpattern)
                               .build();
        rule.addSequence(seq);
        kbase.addPackage(pkg);

        createSession();

        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0); // step 0
        InternalFactHandle   fhB0   = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        PseudoClockScheduler pseudo = (PseudoClockScheduler) session.getTimerService();
        assertThat(pseudo.getTimeToNextJob()).isEqualTo(-1); // not created activation, only on match
        InternalFactHandle fhC0   = (InternalFactHandle) session.insert(new CEvent(0, "c"));
        assertThat(pseudo.getTimeToNextJob()).isEqualTo(1000);
        pseudo.advanceTime(500, TimeUnit.MILLISECONDS);
        session.fireAllRules(); // if the rest of the system is immediate, why isn't this?
        assertThat(pseudo.getTimeToNextJob()).isEqualTo(500); // still 1
        pseudo.advanceTime(1000, TimeUnit.MILLISECONDS);
        session.fireAllRules();
        assertThat(pseudo.getTimeToNextJob()).isEqualTo(-1);
    }

    // ---- Plan 2.2: the delay timers as specified. Every event is inserted strictly before or after a due time. ----

    private static final long DELAY_MILLIS = 1_000L;

    private LogicGate timedGate;
    private LogicGate parent;

    @Test
    public void delayFromActivatedTimerHoldsAMatchUntilTheDelayElapsesAndThenAdvancesTheStep() {
        installTimedGateOnBThenC(new DelayFromActivatedTimer(new DurationTimer(DELAY_MILLIS)));
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);
        assertThat(session.getTimerService().getTimeToNextJob()).as("scheduled at activation").isEqualTo(DELAY_MILLIS);

        clock().advanceTime(200, TimeUnit.MILLISECONDS);
        session.insert(new BEvent(0, "b"));
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.isLogicGateMatched(timedGate)).isTrue();
        assertThat(memory.getStep()).as("the match is held").isZero();
        assertThat(session.getTimerService().getTimeToNextJob()).as("the job is still due at activation + delay").isEqualTo(800);

        clock().advanceTime(700, TimeUnit.MILLISECONDS);
        session.fireAllRules();
        assertThat(memory.getStep()).as("still held just before the delay elapses").isZero();

        clock().advanceTime(200, TimeUnit.MILLISECONDS);
        session.fireAllRules();
        assertThat(memory.getStep()).as("released when the delay elapses").isEqualTo(1);
        assertThat(scheduledJobs()).isZero();
    }

    @Test
    public void delayFromActivatedTimerWithNoMatchByTheDelayFailsTheSequence() {
        installTimedGateOnBThenC(new DelayFromActivatedTimer(new DurationTimer(DELAY_MILLIS)));
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        clock().advanceTime(1_500, TimeUnit.MILLISECONDS);
        assertThat(session.fireAllRules()).isZero();

        assertThat(memory.getStep()).as("failed").isEqualTo(seq0.getSteps().length);
        assertThat(nodeMemory.getActiveFilterMask()).containsOnly(0L);
        assertThat(scheduledJobs()).isZero();

        session.insert(new BEvent(0, "b"));
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.getStep()).isEqualTo(seq0.getSteps().length);
    }

    @Test
    public void delayFromMatchTimerSchedulesNothingAtActivationAndAdvancesTheStepOneDelayAfterTheMatch() {
        installTimedGateOnBThenC(new DelayFromMatchTimer(new DurationTimer(DELAY_MILLIS)));
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);
        assertThat(scheduledJobs()).as("nothing at activation").isZero();

        clock().advanceTime(300, TimeUnit.MILLISECONDS);
        session.insert(new BEvent(0, "b"));
        assertThat(session.fireAllRules()).isZero();
        assertThat(scheduledJobs()).isEqualTo(1);
        assertThat(session.getTimerService().getTimeToNextJob()).as("due one delay after the match").isEqualTo(DELAY_MILLIS);
        assertThat(memory.getStep()).as("the match is held").isZero();

        clock().advanceTime(900, TimeUnit.MILLISECONDS);
        session.fireAllRules();
        assertThat(memory.getStep()).isZero();

        clock().advanceTime(200, TimeUnit.MILLISECONDS);
        session.fireAllRules();
        assertThat(memory.getStep()).isEqualTo(1);
        assertThat(scheduledJobs()).isZero();
    }

    @Test
    public void delayFromMatchTimerOnAGateThatNeverMatchesHasNoDeadlineAndNeverFails() {
        installTimedGateOnBThenC(new DelayFromMatchTimer(new DurationTimer(DELAY_MILLIS)));
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        clock().advanceTime(10_000, TimeUnit.MILLISECONDS);
        assertThat(session.fireAllRules()).isZero();

        assertThat(memory.getStep()).as("still waiting").isZero();
        assertThat(memory.getSignalAdapters()[0].isActive()).isTrue();
        assertThat(scheduledJobs()).isZero();
    }

    @Test
    public void norGateWithDelayFromActivatedTimerAdvancesTheStepWhenNoEventArrivesWithinTheDelay() {
        installRevertableTimedGateOnBAndDThenC(LogicGate.NOR, new DelayFromActivatedTimer(new DurationTimer(DELAY_MILLIS)));
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        // activation order (Plan 2.2, invariant 5): the job exists before the gate, true at activation, is evaluated, so the match is held
        assertThat(memory.getStep()).as("held, not advanced at activation").isZero();
        assertThat(memory.isLogicGateMatched(timedGate)).isTrue();
        assertThat(session.getTimerService().getTimeToNextJob()).isEqualTo(DELAY_MILLIS);

        clock().advanceTime(1_500, TimeUnit.MILLISECONDS);
        session.fireAllRules();

        assertThat(memory.getStep()).as("none of B, D within the delay").isEqualTo(1);
        assertThat(scheduledJobs()).isZero();
    }

    @Test
    public void norGateWithDelayFromActivatedTimerFailsTheSequenceWhenTheDelayElapsesAfterAnEventWithinIt() {
        installRevertableTimedGateOnBAndDThenC(LogicGate.NOR, new DelayFromActivatedTimer(new DurationTimer(DELAY_MILLIS)));
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        clock().advanceTime(500, TimeUnit.MILLISECONDS);
        session.insert(new DEvent(0, "d"));
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.isLogicGateMatched(timedGate)).as("the event cleared the held match").isFalse();
        assertThat(memory.getStep()).isZero();
        assertThat(scheduledJobs()).isEqualTo(1);

        clock().advanceTime(1_000, TimeUnit.MILLISECONDS);
        assertThat(session.fireAllRules()).isZero();

        assertThat(memory.getStep()).as("failed").isEqualTo(seq0.getSteps().length);
        assertThat(nodeMemory.getActiveFilterMask()).containsOnly(0L);
        assertThat(scheduledJobs()).isZero();
    }

    @Test
    public void delayFromActivatedActionQueuedBeforeTheStepAdvancedDoesNothingWhenRunAfterIt() {
        installTimedGateOnBThenC(new DelayFromActivatedTimer(new DurationTimer(DELAY_MILLIS)));
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);
        // the shape of bug2_staleStepTimeoutActionDoesNotFailAnAdvancedSequence: a context whose handle is never set
        LogicGateTimerAction builtAtScheduling = new LogicGateTimerAction(new LogicGateTimerJobContext(session, timedGate, memory, LogicGate.DELAY));

        clock().advanceTime(200, TimeUnit.MILLISECONDS);
        session.insert(new BEvent(0, "b"));
        clock().advanceTime(1_000, TimeUnit.MILLISECONDS);
        session.fireAllRules();
        assertThat(memory.getStep()).isEqualTo(1);

        builtAtScheduling.execute(session);

        assertThat(memory.getStep()).as("step 1 is still waiting; the gate is not matched in it, and a DELAY action on it would fail").isEqualTo(1);
        session.insert(new CEvent(0, "c"));
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @Test
    public void delayFromMatchActionQueuedBeforeTheStepAdvancedDoesNothingWhenRunAfterIt() {
        installTimedGateOnBThenC(new DelayFromMatchTimer(new DurationTimer(DELAY_MILLIS)));
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        clock().advanceTime(200, TimeUnit.MILLISECONDS);
        session.insert(new BEvent(0, "b"));
        session.fireAllRules();
        LogicGateTimerAction builtAtScheduling = new LogicGateTimerAction(new LogicGateTimerJobContext(session, timedGate, memory, LogicGate.DELAY_FROM_MATCH));
        clock().advanceTime(1_100, TimeUnit.MILLISECONDS);
        session.fireAllRules();
        assertThat(memory.getStep()).isEqualTo(1);

        builtAtScheduling.execute(session);

        assertThat(memory.getStep()).isEqualTo(1);
        assertThat(scheduledJobs()).isZero();
        session.insert(new CEvent(0, "c"));
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @Test
    public void heldMatchIsReleasedOnceAndLeavesNoJobBehind() {
        installTimedGateOnBThenC(new DelayFromActivatedTimer(new DurationTimer(DELAY_MILLIS)));
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        clock().advanceTime(200, TimeUnit.MILLISECONDS);
        session.insert(new BEvent(0, "b"));
        clock().advanceTime(1_000, TimeUnit.MILLISECONDS);
        session.fireAllRules();

        assertThat(memory.getStep()).isEqualTo(1);
        assertThat(memory.hasJobHandle(timedGate.getGateIndex())).isFalse();
        assertThat(scheduledJobs()).isZero();

        session.insert(new BEvent(1, "b"));
        clock().advanceTime(5_000, TimeUnit.MILLISECONDS);
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.getStep()).as("no second release").isEqualTo(1);

        session.insert(new CEvent(0, "c"));
        assertThat(session.fireAllRules()).isEqualTo(1);
        assertThat(memory.getStep()).isEqualTo(seq0.getSteps().length);
    }

    @Test
    public void revertableChildWithDelayFromActivatedTimerThatMatchesAgainAfterItsReleaseSetsItsParentsBitAtOnce() {
        // one step: timedGate = XNOR(B, D), statusCanRevert, DelayFromActivatedTimer → bit 2 of parent = AND(C, timedGate) → terminates
        GateSpec delayedXnor = gate(LogicGate.XNOR).input(filter(0)).input(filter(1))
                                                   .timer(new DelayFromActivatedTimer(new DurationTimer(DELAY_MILLIS)));
        install(Sequence.builder(0).step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(2)).input(delayedXnor))),
                bpattern, dpattern, cpattern);
        timedGate = seq0.getGates()[0];
        parent = seq0.getGates()[1];
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);
        assertThat(memory.isLogicGateMatched(timedGate)).as("XNOR with no input is true at activation").isTrue();
        assertThat(memory.getLogicGateMemory()[parent.getGateIndex()]).as("held").isZero();

        clock().advanceTime(1_500, TimeUnit.MILLISECONDS);
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.getLogicGateMemory()[parent.getGateIndex()]).as("released into the parent").isEqualTo(0b10L);
        assertThat(scheduledJobs()).isZero();

        session.insert(new BEvent(0, "b"));
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.isLogicGateMatched(timedGate)).isFalse();
        assertThat(memory.getLogicGateMemory()[parent.getGateIndex()]).as("the reversion cleared the parent's bit").isZero();

        session.insert(new DEvent(0, "d"));
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.isLogicGateMatched(timedGate)).isTrue();
        assertThat(memory.getLogicGateMemory()[parent.getGateIndex()]).as("no job is pending, so the match is not held").isEqualTo(0b10L);
        assertThat(memory.hasJobHandle(timedGate.getGateIndex())).isFalse();
        assertThat(scheduledJobs()).isZero();
        assertThat(memory.getStep()).as("waits for C").isZero();

        session.insert(new CEvent(0, "c"));
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @Test
    public void restartWhileADelayFromMatchTimerHoldsAMatchLeavesNoJobAndDiscardsTheMatch() {
        installTimedGateOnBThenC(new DelayFromMatchTimer(new DurationTimer(DELAY_MILLIS)));
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        clock().advanceTime(200, TimeUnit.MILLISECONDS);
        session.insert(new BEvent(0, "b"));
        session.fireAllRules();
        assertThat(scheduledJobs()).isEqualTo(1);   // due at 1 200

        clock().advanceTime(300, TimeUnit.MILLISECONDS);
        seq0.restart(memory, session);
        assertThat(scheduledJobs()).as("the gate is not matched at activation, so nothing is scheduled").isZero();

        clock().advanceTime(700, TimeUnit.MILLISECONDS);   // the old due time
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.getStep()).as("the old match is not released").isZero();
        assertThat(memory.isLogicGateMatched(timedGate)).isFalse();

        clock().advanceTime(10_000, TimeUnit.MILLISECONDS);
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.getStep()).isZero();
    }

    @Test
    public void restartWhileADelayFromActivatedTimerHoldsAMatchLeavesOneJobDueOneFullDelayAfterTheRestart() {
        installTimedGateOnBThenC(new DelayFromActivatedTimer(new DurationTimer(DELAY_MILLIS)));
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        clock().advanceTime(200, TimeUnit.MILLISECONDS);
        session.insert(new BEvent(0, "b"));
        session.fireAllRules();
        assertThat(memory.isLogicGateMatched(timedGate)).isTrue();

        clock().advanceTime(300, TimeUnit.MILLISECONDS);
        seq0.restart(memory, session);
        assertThat(scheduledJobs()).isEqualTo(1);
        assertThat(session.getTimerService().getTimeToNextJob()).isEqualTo(DELAY_MILLIS);

        clock().advanceTime(500, TimeUnit.MILLISECONDS);   // the old due time
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.getStep()).as("the old match is not released").isZero();

        clock().advanceTime(600, TimeUnit.MILLISECONDS);   // past the restarted job's due time, with no match since the restart
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.getStep()).as("failed").isEqualTo(seq0.getSteps().length);
    }

    @Test
    public void gateThatMatchesRevertsAndMatchesAgainWithinADelayFromMatchHasOneJobDueOneDelayAfterTheSecondMatch() {
        installRevertableTimedGateOnBAndDThenC(LogicGate.XNOR, new DelayFromMatchTimer(new DurationTimer(DELAY_MILLIS)));
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);
        assertThat(scheduledJobs()).as("matched at activation").isEqualTo(1);

        clock().advanceTime(200, TimeUnit.MILLISECONDS);
        session.insert(new BEvent(0, "b"));
        session.fireAllRules();
        assertThat(memory.isLogicGateMatched(timedGate)).isFalse();
        assertThat(scheduledJobs()).isEqualTo(1);

        clock().advanceTime(200, TimeUnit.MILLISECONDS);
        session.insert(new DEvent(0, "d"));
        session.fireAllRules();
        assertThat(scheduledJobs()).as("the second match replaced the job").isEqualTo(1);
        assertThat(session.getTimerService().getTimeToNextJob()).isEqualTo(DELAY_MILLIS);

        clock().advanceTime(900, TimeUnit.MILLISECONDS);   // past the first job's due time
        session.fireAllRules();
        assertThat(memory.getStep()).isZero();

        clock().advanceTime(200, TimeUnit.MILLISECONDS);
        session.fireAllRules();
        assertThat(memory.getStep()).isEqualTo(1);
        assertThat(scheduledJobs()).isZero();
    }

    @Test
    public void delayFromMatchJobOnAGateThatRevertedWithoutMatchingAgainFailsNothingAndALaterMatchStartsANewDelay() {
        installRevertableTimedGateOnBAndDThenC(LogicGate.XNOR, new DelayFromMatchTimer(new DurationTimer(DELAY_MILLIS)));
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        clock().advanceTime(200, TimeUnit.MILLISECONDS);
        session.insert(new BEvent(0, "b"));
        session.fireAllRules();
        assertThat(memory.isLogicGateMatched(timedGate)).isFalse();

        clock().advanceTime(1_300, TimeUnit.MILLISECONDS);
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.getStep()).as("not failed, still waiting").isZero();
        assertThat(memory.getSignalAdapters()[0].isActive()).isTrue();
        assertThat(memory.getSignalAdapters()[1].isActive()).isTrue();
        assertThat(scheduledJobs()).isZero();

        session.insert(new DEvent(0, "d"));
        session.fireAllRules();
        assertThat(scheduledJobs()).isEqualTo(1);
        assertThat(session.getTimerService().getTimeToNextJob()).isEqualTo(DELAY_MILLIS);

        clock().advanceTime(1_100, TimeUnit.MILLISECONDS);
        session.fireAllRules();
        assertThat(memory.getStep()).isEqualTo(1);
    }

    @Test
    public void timeoutTimerInputGateResetByItsParentOrFailsTheSequenceAtItsDeadline() {
        installTimedInputGateUnderParentOr(new TimeoutTimer(new DurationTimer(DELAY_MILLIS)));
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        clock().advanceTime(200, TimeUnit.MILLISECONDS);
        session.insert(new DEvent(0, "d"));
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.getLogicGateMemory()[parent.getGateIndex()]).as("the OR gate propagated into the root").isEqualTo(0b10L);
        assertThat(scheduledJobs()).as("the reset does not cancel the job").isEqualTo(1);

        clock().advanceTime(1_000, TimeUnit.MILLISECONDS);
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.getStep()).as("failed").isEqualTo(seq0.getSteps().length);
        assertThat(nodeMemory.getActiveFilterMask()).containsOnly(0L);
    }

    @Test
    public void delayFromActivatedInputGateWhoseHeldMatchWasResetByItsParentOrFailsTheSequenceAtTheDelay() {
        installTimedInputGateUnderParentOr(new DelayFromActivatedTimer(new DurationTimer(DELAY_MILLIS)));
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        clock().advanceTime(200, TimeUnit.MILLISECONDS);
        session.insert(new BEvent(0, "b"));
        session.fireAllRules();
        assertThat(memory.isLogicGateMatched(timedGate)).isTrue();
        assertThat(memory.getLogicGateMemory()[parent.getGateIndex()]).as("held, the OR gate has not propagated").isZero();

        clock().advanceTime(100, TimeUnit.MILLISECONDS);
        session.insert(new DEvent(0, "d"));
        session.fireAllRules();
        assertThat(memory.isLogicGateMatched(timedGate)).as("the reset discarded the held match").isFalse();
        assertThat(memory.getLogicGateMemory()[parent.getGateIndex()]).isEqualTo(0b10L);
        assertThat(scheduledJobs()).isEqualTo(1);

        clock().advanceTime(1_000, TimeUnit.MILLISECONDS);
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.getStep()).as("failed").isEqualTo(seq0.getSteps().length);
        assertThat(nodeMemory.getActiveFilterMask()).containsOnly(0L);
    }

    @Test
    public void delayFromMatchInputGateWhoseHeldMatchWasResetByItsParentOrDoesNothingAtTheDelay() {
        installTimedInputGateUnderParentOr(new DelayFromMatchTimer(new DurationTimer(DELAY_MILLIS)));
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        clock().advanceTime(200, TimeUnit.MILLISECONDS);
        session.insert(new BEvent(0, "b"));
        session.fireAllRules();
        assertThat(memory.isLogicGateMatched(timedGate)).isTrue();
        assertThat(scheduledJobs()).isEqualTo(1);

        clock().advanceTime(100, TimeUnit.MILLISECONDS);
        session.insert(new DEvent(0, "d"));
        session.fireAllRules();
        assertThat(memory.isLogicGateMatched(timedGate)).isFalse();
        assertThat(scheduledJobs()).isEqualTo(1);

        clock().advanceTime(1_000, TimeUnit.MILLISECONDS);
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.getStep()).as("not failed, still waiting").isZero();
        assertThat(memory.getLogicGateMemory()[parent.getGateIndex()]).isEqualTo(0b10L);
        assertThat(scheduledJobs()).isZero();

        session.insert(new CEvent(0, "c"));
        session.fireAllRules();
        assertThat(memory.getStep()).isEqualTo(1);
    }

    @Test
    public void actionOfADelayFromMatchJobReplacedAfterItFiredDoesNothing() {
        installRevertableTimedGateOnBAndDThenC(LogicGate.XNOR, new DelayFromMatchTimer(new DurationTimer(DELAY_MILLIS)));
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);
        // stands for the first job's action, queued and not yet run
        LogicGateTimerJobContext ctx = new LogicGateTimerJobContext(session, timedGate, memory, LogicGate.DELAY_FROM_MATCH);
        ctx.setJobHandle(memory.getJobHandle(timedGate.getGateIndex()));
        assertThat(ctx.getJobHandle()).isNotNull();
        LogicGateTimerAction firstJobsAction = new LogicGateTimerAction(ctx);

        clock().advanceTime(200, TimeUnit.MILLISECONDS);
        session.insert(new BEvent(0, "b"));
        clock().advanceTime(200, TimeUnit.MILLISECONDS);
        session.insert(new DEvent(0, "d"));
        session.fireAllRules();
        assertThat(memory.isLogicGateMatched(timedGate)).isTrue();

        firstJobsAction.execute(session);

        assertThat(memory.getStep()).as("the second match is still held").isZero();
        assertThat(memory.getJobHandle(timedGate.getGateIndex())).as("the new job's handle is kept").isNotNull().isNotSameAs(ctx.getJobHandle());
        assertThat(scheduledJobs()).isEqualTo(1);
        assertThat(session.getTimerService().getTimeToNextJob()).isEqualTo(DELAY_MILLIS);

        clock().advanceTime(1_000, TimeUnit.MILLISECONDS);
        session.fireAllRules();
        assertThat(memory.getStep()).isEqualTo(1);
        assertThat(scheduledJobs()).isZero();
    }

    private void installTimedGateOnBThenC(PropagationTimer timer) {
        // two steps: step 0 = timedGate AND(B) with the timer; step 1 = AND(C)
        install(Sequence.builder(0)
                        .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0)).timer(timer)))
                        .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(1)))),
                bpattern, cpattern);
        timedGate = seq0.getGates()[0];
    }

    private void installRevertableTimedGateOnBAndDThenC(int op, PropagationTimer timer) {
        // two steps: step 0 = timedGate op(B, D), statusCanRevert, with the timer; step 1 = AND(C)
        install(Sequence.builder(0)
                        .step(LogicCircuit.builder().root(gate(op).input(filter(0)).input(filter(1)).timer(timer).revertable()))
                        .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(2)))),
                bpattern, dpattern, cpattern);
        timedGate = seq0.getGates()[0];
    }

    private void installTimedInputGateUnderParentOr(PropagationTimer timer) {
        // two steps. Step 0: timedGate = AND(B) with the timer → bit 1 and dGate = AND(D) → bit 2 of orGate = OR(timedGate, dGate)
        // → bit 2 of parent = AND(C, orGate), the root. Step 1 = AND(E).
        GateSpec orGate = gate(LogicGate.OR)
                .input(gate(LogicGate.AND).input(filter(0)).timer(timer))
                .input(gate(LogicGate.AND).input(filter(1)));
        install(Sequence.builder(0)
                        .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(2)).input(orGate)))
                        .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(3)))),
                bpattern, dpattern, cpattern, epattern);
        timedGate = seq0.getGates()[0];
        parent = seq0.getGates()[3];
    }

    private void install(Sequence.Builder sequence, Pattern... filters) {
        seq0 = sequence.filters(filters).build();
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
