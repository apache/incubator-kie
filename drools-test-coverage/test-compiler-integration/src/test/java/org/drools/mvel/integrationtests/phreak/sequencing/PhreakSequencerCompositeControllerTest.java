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

import java.lang.reflect.Field;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import org.drools.base.reteoo.SignalAdapter;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.CompositeController;
import org.drools.base.reteoo.sequencing.Sequence.DefaultController;
import org.drools.base.reteoo.sequencing.Sequence.LoopController;
import org.drools.base.reteoo.sequencing.Sequence.SequenceController;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.Sequence.TimeoutController;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.core.time.impl.DurationTimer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kie.api.time.SessionPseudoClock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.filter;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.gate;

public class PhreakSequencerCompositeControllerTest extends AbstractPhreakSequencerSubsequenceTest {

    private static final long DEADLINE_MILLIS = 10_000L;

    private static final Predicate<SequenceMemory> THREE_PASSES = m -> m.getCount() < 2;

    private int predicateCalls;

    @BeforeEach
    public void setup() {
        initKBaseWithEmptyRule();
    }

    // Two steps: step 0 = AND(B) beside a veto gate on D, step 1 = AND(C); filters B 0, C 1, D 2.
    private Sequence.Builder twoSteps() {
        return Sequence.builder(0)
                       .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))).vetoGate(filter(2)))
                       .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(1))))
                       .filters(bpattern, cpattern, dpattern);
    }

    private void installUnder(SequenceController controller) {
        Sequence sequence = twoSteps().build();
        replaceController(sequence, controller);
        install(sequence);
    }

    private void install(Sequence sequence) {
        seq0 = sequence;
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
        createSession();
    }

    // Reflection: a sequence's builder makes only the controllers its loop and deadline ask for.
    static void replaceController(Sequence sequence, SequenceController controller) {
        try {
            Field field = Sequence.class.getDeclaredField("controller");
            field.setAccessible(true);
            field.set(sequence, controller);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private void loopUnderDeadline(Predicate<SequenceMemory> predicate) {
        install(twoSteps().loop(predicate).completeWithin(new DurationTimer(DEADLINE_MILLIS)).build());
    }

    private void pass(int id) {
        session.insert(new BEvent(id, "b"));
        session.insert(new CEvent(id, "c"));
    }

    @Test
    public void loopOfThreePassesInsideTheDeadlineFiresOnceAndLeavesNoJobScheduled() {
        loopUnderDeadline(THREE_PASSES);
        SequenceMemory root = root();
        assertThat(scheduledJobs()).as("armed at activation").isEqualTo(1);

        pass(1);
        pass(2);
        assertThat(session.fireAllRules()).isZero();
        assertThat(scheduledJobs()).as("the deadline covers the whole loop").isEqualTo(1);
        pass(3);

        assertThat(session.fireAllRules()).isEqualTo(1);
        assertThat(root.getCount()).isEqualTo(3);
        assertThat(root.getStep()).isEqualTo(seq0.getSteps().length);
        assertThat(sequencerMemory.getStackDepth()).as("a completed root stays on the stack").isEqualTo(1);
        assertNoAdapterRegistered(root);
        assertNoJobScheduled();
    }

    @Test
    public void loopPassDoesNotReArmTheDeadlineWhichKeepsItsOriginalDueTimeInPassTwo() {
        loopUnderDeadline(THREE_PASSES);
        clock().advanceTime(2_000, TimeUnit.MILLISECONDS);
        pass(1);
        clock().advanceTime(3_000, TimeUnit.MILLISECONDS);

        session.insert(new BEvent(2, "b"));

        assertThat(root().getCount()).as("in pass two").isEqualTo(1);
        assertThat(root().getStep()).isEqualTo(1);
        assertThat(scheduledJobs()).isEqualTo(1);
        assertThat(timeToDeadline()).as("due at 10 s from activation, 5 s elapsed").isEqualTo(DEADLINE_MILLIS - 5_000);
    }

    @Test
    public void deadlineExpiringDuringPassTwoFailsTheLoopAndLeavesNoAdapterRegistered() {
        loopUnderDeadline(THREE_PASSES);
        SequenceMemory root = root();
        pass(1);
        session.insert(new BEvent(2, "b"));
        assertThat(root.getStep()).as("pass two, waiting for C").isEqualTo(1);

        clock().advanceTime(DEADLINE_MILLIS + 1_000, TimeUnit.MILLISECONDS);

        assertThat(sequencerMemory.getStackDepth()).as("failed: the stack is empty").isZero();
        assertThat(root.getStep()).isEqualTo(seq0.getSteps().length);
        assertThat(root.getCount()).as("one pass had ended").isEqualTo(1);
        assertNoAdapterRegistered(root);
        assertNoJobScheduled();

        session.insert(new CEvent(2, "c"));
        assertThat(session.fireAllRules()).isZero();
    }

    @Test
    public void vetoDuringPassOneReArmsAFullDeadlineFromTheVetoAndTheFirstDeadlineNoLongerApplies() {
        loopUnderDeadline(THREE_PASSES);
        SequenceMemory root = root();
        clock().advanceTime(4_000, TimeUnit.MILLISECONDS);
        assertThat(timeToDeadline()).isEqualTo(DEADLINE_MILLIS - 4_000);

        session.insert(new DEvent(1, "d"));

        assertThat(root.getStep()).isZero();
        assertThat(scheduledJobs()).as("the first deadline is cancelled, not left beside the new one").isEqualTo(1);
        assertThat(timeToDeadline()).isEqualTo(DEADLINE_MILLIS);

        clock().advanceTime(7_000, TimeUnit.MILLISECONDS);
        assertThat(sequencerMemory.getStackDepth()).as("11 s from activation, past the first deadline: still running").isEqualTo(1);
        assertThat(root.getStep()).isZero();
        assertThat(timeToDeadline()).isEqualTo(DEADLINE_MILLIS - 7_000);
    }

    @Test
    public void vetoDuringPassTwoResetsTheCountReArmsAFullDeadlineAndThreeFurtherPassesFireOnce() {
        loopUnderDeadline(THREE_PASSES);
        SequenceMemory root = root();
        pass(1);
        clock().advanceTime(3_000, TimeUnit.MILLISECONDS);
        assertThat(root.getCount()).as("in pass two").isEqualTo(1);
        assertThat(root.getStep()).isZero();

        session.insert(new DEvent(2, "d"));

        assertThat(root.getCount()).as("the veto discards every pass of the attempt").isZero();
        assertThat(root.getStep()).isZero();
        assertThat(scheduledJobs()).isEqualTo(1);
        assertThat(timeToDeadline()).as("due one full deadline after the veto").isEqualTo(DEADLINE_MILLIS);

        pass(3);
        pass(4);
        clock().advanceTime(8_000, TimeUnit.MILLISECONDS);
        assertThat(session.fireAllRules()).as("two passes of the new attempt, 11 s from activation").isZero();
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
        pass(5);

        assertThat(session.fireAllRules()).isEqualTo(1);
        assertThat(root.getCount()).isEqualTo(3);
        assertNoJobScheduled();
    }

    @Test
    public void loopPredicateThatMovesTheClockPastTheDeadlineFailsTheSequenceWhichNeitherCountsThePassNorLoops() {
        loopUnderDeadline(m -> {
            predicateCalls++;
            clock().advanceTime(DEADLINE_MILLIS + 1_000, TimeUnit.MILLISECONDS);
            return m.getCount() < 2;
        });
        SequenceMemory root = root();
        session.insert(new BEvent(1, "b"));

        session.insert(new CEvent(1, "c"));

        assertThat(predicateCalls).isEqualTo(1);
        assertThat(sequencerMemory.getStackDepth()).isZero();
        assertThat(root.getStep()).isEqualTo(seq0.getSteps().length);
        assertThat(root.getCount()).as("not incremented after the deadline stopped the sequence").isZero();
        assertNoAdapterRegistered(root);
        assertNoJobScheduled();
        assertThat(session.fireAllRules()).isZero();
    }

    @Test
    public void compositeOfDefaultControllerAndTimeoutCompletesOnceInsideTheDeadlineAndCancelsIt() {
        installUnder(new CompositeController(DefaultController.getInstance(),
                                             new TimeoutController[]{new TimeoutController(new DurationTimer(DEADLINE_MILLIS))}));
        SequenceMemory root = root();
        assertThat(scheduledJobs()).isEqualTo(1);

        pass(1);

        assertThat(session.fireAllRules()).isEqualTo(1);
        assertThat(root.getStep()).isEqualTo(seq0.getSteps().length);
        assertThat(root.getCount()).as("no loop: the count stays 0").isZero();
        assertNoJobScheduled();
    }

    @Test
    public void constructorRejectsAnEmptyModifierArray() {
        assertThatThrownBy(() -> new CompositeController(new LoopController(THREE_PASSES), new TimeoutController[0]))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void constructorRejectsTwoTimeoutModifiersBecauseTheSecondArmWouldCancelTheFirstDeadline() {
        TimeoutController[] twoDeadlines = {new TimeoutController(new DurationTimer(DEADLINE_MILLIS)),
                                            new TimeoutController(new DurationTimer(2 * DEADLINE_MILLIS))};
        assertThatThrownBy(() -> new CompositeController(new LoopController(THREE_PASSES), twoDeadlines))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void constructorRejectsATimeoutControllerAsPrimaryBecauseItsOwnStartWouldArmAgain() {
        TimeoutController[] oneDeadline = {new TimeoutController(new DurationTimer(DEADLINE_MILLIS))};
        assertThatThrownBy(() -> new CompositeController(new TimeoutController(new DurationTimer(DEADLINE_MILLIS)), oneDeadline))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void constructorRejectsANullPrimary() {
        TimeoutController[] oneDeadline = {new TimeoutController(new DurationTimer(DEADLINE_MILLIS))};
        assertThatThrownBy(() -> new CompositeController(null, oneDeadline))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("CompositeController primary must not be null");
    }

    @Test
    public void constructorRejectsANullModifier() {
        assertThatThrownBy(() -> new CompositeController(new LoopController(THREE_PASSES), new TimeoutController[1]))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("CompositeController modifier 0 is null");
    }

    @Test
    public void callerNullingItsModifierArrayAfterConstructionLeavesTheDeadlineArmed() {
        TimeoutController[] modifiers = {new TimeoutController(new DurationTimer(DEADLINE_MILLIS))};
        CompositeController composite = new CompositeController(new LoopController(THREE_PASSES), modifiers);
        modifiers[0] = null;

        installUnder(composite);

        assertThat(scheduledJobs()).as("armed at activation from the constructor's copy").isEqualTo(1);
        assertThat(timeToDeadline()).isEqualTo(DEADLINE_MILLIS);
    }

    private SequenceMemory root() {
        return sequencerMemory.getSequenceMemory(seq0);
    }

    private void assertNoAdapterRegistered(SequenceMemory root) {
        assertThat(nodeMemory.getActiveFilterMask()).containsOnly(0L);
        for (SignalAdapter adapter : root.getSignalAdapters()) {
            assertThat(adapter == null || !adapter.isActive()).isTrue();
        }
    }

    private void assertNoJobScheduled() {
        assertThat(session.getTimerService().getTimeToNextJob()).isEqualTo(-1);
        assertThat(scheduledJobs()).isZero();
    }

    private long timeToDeadline() {
        return session.getTimerService().getTimeToNextJob();
    }

    private SessionPseudoClock clock() {
        return (SessionPseudoClock) session.getSessionClock();
    }

    private int scheduledJobs() {
        return session.getTimerService().getTimerJobInstances(0).size();
    }
}
