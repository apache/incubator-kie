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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.drools.base.reteoo.SignalAdapter;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.SequencerMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.util.CircularArrayList;
import org.drools.core.common.InternalFactHandle;
import org.drools.core.time.impl.DurationTimer;
import org.drools.mvel.integrationtests.phreak.A;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kie.api.time.SessionPseudoClock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.filter;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.gate;

public class PhreakSequencerCallbacksTest extends AbstractPhreakSequencerSubsequenceTest {

    private static final long DEADLINE_MILLIS = 10_000L;

    private final List<String> onStartCalls = new ArrayList<>();
    private final List<String> onEndCalls   = new ArrayList<>();

    @BeforeEach
    public void setup() {
        initKBaseWithEmptyRule();
    }

    private void loopingSequenceWithRecordingCallbacks() {
        seq0 = loopingSequence();
        installAndCreateSession();
    }

    private Sequence loopingSequence() {
        return Sequence.builder(0)
                       .step(on(0))
                       .step(on(1).vetoGate(filter(2)))
                       .onStart(m -> onStartCalls.add("count=" + m.getCount() + " slots=" + slots(m)))
                       .onEnd(m -> onEndCalls.add("count=" + m.getCount() + " slots=" + slots(m)))
                       .loop(m -> m.getCount() < 2)
                       .filters(bpattern, cpattern, dpattern)
                       .build();
    }

    private static LogicCircuit.Builder on(int filterIndex) {
        return LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(filterIndex)));
    }

    private void installAndCreateSession() {
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
        createSession();
    }

    private void pass(int id) {
        session.insert(new BEvent(id, "b"));
        session.insert(new CEvent(id, "c"));
    }

    @Test
    public void loopOfThreePassesCallsOnStartOnceAndOnEndAtTheEndOfEachPassWithThatPassesDataAndCount() {
        loopingSequenceWithRecordingCallbacks();
        assertThat(onStartCalls).containsExactly("count=0 slots=[null, null, null]");
        assertThat(onEndCalls).isEmpty();

        pass(1);
        assertThat(onEndCalls).containsExactly("count=0 slots=[b1, c1, null]");
        pass(2);
        pass(3);

        assertThat(onEndCalls).containsExactly("count=0 slots=[b1, c1, null]",
                                               "count=1 slots=[b2, c2, null]",
                                               "count=2 slots=[b3, c3, null]");
        assertThat(onStartCalls).as("not called on a loop pass").hasSize(1);
        assertThat(session.fireAllRules()).isEqualTo(1);
        assertThat(sequencerMemory.getSequenceMemory(seq0).getCount()).isEqualTo(3);
    }

    @Test
    public void vetoRestartInPassTwoCallsOnStartAgainOnAClearedAttemptAndNotOnEndThenThreeFurtherPassesCallOnEndThreeTimes() {
        loopingSequenceWithRecordingCallbacks();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);
        pass(1);
        session.insert(new BEvent(2, "b"));
        assertThat(memory.getStep()).as("pass two, waiting for C").isEqualTo(1);

        session.insert(new DEvent(2, "d"));

        assertThat(onStartCalls).containsExactly("count=0 slots=[null, null, null]",
                                                 "count=0 slots=[null, null, null]");
        assertThat(onEndCalls).as("the vetoed pass did not end").containsExactly("count=0 slots=[b1, c1, null]");
        assertThat(memory.getStep()).isZero();
        assertThat(memory.getCount()).isZero();

        pass(3);
        pass(4);
        assertThat(session.fireAllRules()).as("two passes of the new attempt are not enough").isZero();
        pass(5);

        assertThat(onEndCalls).containsExactly("count=0 slots=[b1, c1, null]",
                                               "count=0 slots=[b3, c3, null]",
                                               "count=1 slots=[b4, c4, null]",
                                               "count=2 slots=[b5, c5, null]");
        assertThat(onStartCalls).as("not called again after the veto").hasSize(2);
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @Test
    public void updateOfTheDrivingFactMidPassCallsOnStartAfterTheOldRunsDataIsCleared() {
        loopingSequenceWithRecordingCallbacks();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);
        pass(1);
        session.insert(new BEvent(2, "b"));
        assertThat(slots(memory)).as("pass two holds its B").containsExactly("b2", null, null);

        session.update(fhA0, fhA0.getObject());
        session.fireAllRules();

        assertThat(onStartCalls).containsExactly("count=0 slots=[null, null, null]",
                                                 "count=0 slots=[null, null, null]");
        assertThat(onEndCalls).containsExactly("count=0 slots=[b1, c1, null]");
        assertThat(memory.getStep()).isZero();
    }

    @Test
    public void cloneOfASequenceCarriesBothCallbacksIntoTheSession() {
        // The network is built with GroupElement.cloneOnlyGroup(), which does not clone the sequence: install the clone itself.
        seq0 = (Sequence) loopingSequence().clone();
        installAndCreateSession();
        assertThat(onStartCalls).hasSize(1);

        pass(1);

        assertThat(onEndCalls).containsExactly("count=0 slots=[b1, c1, null]");
    }

    private void recordStepOnStart(SequenceMemory memory) {
        onStartCalls.add("step=" + memory.getStep() + " finished=" + memory.isFinished());
    }

    // two steps, AND(B) then AND(C) with a veto on D
    private void twoStepsWithARecordingOnStart() {
        seq0 = Sequence.builder(0)
                       .step(on(0))
                       .step(on(1).vetoGate(filter(2)))
                       .onStart(this::recordStepOnStart)
                       .filters(bpattern, cpattern, dpattern)
                       .build();
        installAndCreateSession();
    }

    @Test
    public void onStartReadsStepZeroOnAFirstStartAndAgainWhenTheDrivingFactIsUpdatedAfterCompletion() {
        twoStepsWithARecordingOnStart();
        assertThat(onStartCalls).as("first start").containsExactly("step=0 finished=false");
        pass(1);
        assertThat(session.fireAllRules()).isEqualTo(1);
        assertThat(root().isFinished()).as("the first run completed").isTrue();

        session.update(fhA0, fhA0.getObject());
        session.fireAllRules();

        assertThat(onStartCalls).containsExactly("step=0 finished=false", "step=0 finished=false");
        assertThat(root().getStep()).isZero();
        pass(2);
        assertThat(root().isFinished()).as("the second run completes").isTrue();
    }

    @Test
    public void onStartReadsStepZeroWhenTheDrivingFactIsUpdatedWhileTheSequenceWaitsOnStepOne() {
        twoStepsWithARecordingOnStart();
        session.insert(new BEvent(1, "b"));
        assertThat(root().getStep()).isEqualTo(1);

        session.update(fhA0, fhA0.getObject());
        session.fireAllRules();

        assertThat(onStartCalls).containsExactly("step=0 finished=false", "step=0 finished=false");
        assertThat(root().getStep()).isZero();
    }

    @Test
    public void onStartReadsStepZeroInARestartByAVetoThatArrivesOnStepOne() {
        twoStepsWithARecordingOnStart();
        session.insert(new BEvent(1, "b"));
        assertThat(root().getStep()).isEqualTo(1);

        session.insert(new DEvent(1, "d"));

        assertThat(onStartCalls).containsExactly("step=0 finished=false", "step=0 finished=false");
        assertThat(root().getStep()).isZero();
        pass(2);
        assertThat(session.fireAllRules()).as("the new attempt completes").isEqualTo(1);
    }

    @Test
    public void onStartOfAChildReadsStepZeroEachTimeItsLoopingParentEntersIt() {
        // the root's one step is the child, AND(B) then AND(C); the root makes two passes
        seq1 = Sequence.builder(1).step(on(0)).step(on(1)).onStart(this::recordStepOnStart).build();
        seq0 = Sequence.builder(0).step(seq1).loop(m -> m.getCount() < 1).filters(bpattern, cpattern).build();
        installAndCreateSession();
        SequenceMemory child = sequencerMemory.getSequenceMemory(seq1);
        assertThat(onStartCalls).as("entered by the first pass").containsExactly("step=0 finished=false");

        pass(1);

        assertThat(onStartCalls).as("entered again by the second pass").containsExactly("step=0 finished=false", "step=0 finished=false");
        assertThat(sequencerMemory.getSequenceMemory(seq1)).as("the memory is reused").isSameAs(child);
        assertThat(sequencerMemory.getCurrentSequence()).isSameAs(child);
        assertThat(child.getStep()).isZero();

        pass(2);
        assertThat(onStartCalls).hasSize(2);
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    private void timedSequence(Consumer<SequenceMemory> onStart, Consumer<SequenceMemory> onEnd) {
        seq0 = Sequence.builder(0)
                       .step(on(0).vetoGate(filter(2)))
                       .step(on(1))
                       .onStart(onStart)
                       .onEnd(onEnd)
                       .completeWithin(new DurationTimer(DEADLINE_MILLIS))
                       .filters(bpattern, cpattern, dpattern)
                       .build();
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
        createSession();
    }

    @Test
    public void onEndThatThrowsPropagatesAndDeletingTheDrivingFactThenLeavesNoStackNoAdapterAndNoJob() {
        RuntimeException thrownByOnEnd = new RuntimeException("onEnd failed");
        timedSequence(null, m -> { throw thrownByOnEnd; });
        SequenceMemory root = root();
        session.insert(new BEvent(0, "b"));

        Throwable thrown = null;
        try {
            session.insert(new CEvent(0, "c"));
        } catch (Throwable t) {
            thrown = t;
        }
        assertThat(causeChainContains(thrown, thrownByOnEnd)).as("insert threw the callback's exception: %s", thrown).isTrue();
        assertThat(sequencerMemory.getStackDepth()).as("nothing completed or stopped the root").isEqualTo(1);
        assertThat(scheduledJobs()).as("the deadline is still armed").isEqualTo(1);

        session.delete(fhA0);
        assertThat(session.fireAllRules()).isZero();

        assertThat(sequencerMemory.getStackDepth()).isZero();
        assertThat(root.getStep()).isEqualTo(seq0.getSteps().length);
        assertNoAdapterRegistered(root);
        assertNoJobScheduled();
    }

    @Test
    public void onEndThatMovesTheClockPastTheDeadlineFailsTheSequenceAndItDoesNotComplete() {
        timedSequence(null, m -> clock().advanceTime(DEADLINE_MILLIS + 1_000, TimeUnit.MILLISECONDS));
        SequenceMemory root = root();
        session.insert(new BEvent(0, "b"));

        session.insert(new CEvent(0, "c"));

        assertTheDeadlineStoppedTheSequence(root);
    }

    @Test
    public void onStartOfAVetoRestartThatMovesTheClockPastTheDeadlineFailsTheSequenceAndItDoesNotStartAgain() {
        timedSequence(m -> {
            onStartCalls.add("onStart");
            if (onStartCalls.size() == 2) {
                clock().advanceTime(DEADLINE_MILLIS + 1_000, TimeUnit.MILLISECONDS);
            }
        }, null);
        SequenceMemory root = root();
        assertThat(onStartCalls).as("Sequence.start").hasSize(1);
        assertThat(scheduledJobs()).isEqualTo(1);

        session.insert(new DEvent(0, "d"));

        assertThat(onStartCalls).as("the veto restart").hasSize(2);
        assertTheDeadlineStoppedTheSequence(root);
    }

    @Test
    public void onEndThatInsertsAnEventAdvancesAnotherLeftTupleOneStepAndTheCallingSequenceStillCompletes() {
        timedSequence(null, m -> {
            if (onEndCalls.isEmpty()) {
                onEndCalls.add("inserted");
                session.insert(new BEvent(9, "b"));
            }
        });
        SequenceMemory first = root();
        session.insert(new BEvent(0, "b"));
        assertThat(first.getStep()).isEqualTo(1);

        InternalFactHandle fhA1 = (InternalFactHandle) session.insert(new A(1));
        assertThat(session.fireAllRules()).isZero();
        SequencerMemory secondSequencerMemory = (SequencerMemory) fhA1.getFirstLeftTuple().getContextObject();
        SequenceMemory second = secondSequencerMemory.getSequenceMemory(seq0);
        assertThat(second.getStep()).as("the second tuple waits on step 0").isZero();

        session.insert(new CEvent(0, "c"));

        assertThat(onEndCalls).containsExactly("inserted");
        assertThat(second.getStep()).as("the inserted B advanced the second tuple").isEqualTo(1);
        assertThat(secondSequencerMemory.getStackDepth()).isEqualTo(1);
        assertThat(first.getStep()).isEqualTo(seq0.getSteps().length);
        assertThat(sequencerMemory.getStackDepth()).as("the first completed: a completed root stays on the stack").isEqualTo(1);
        assertThat(session.fireAllRules()).as("the first tuple's match").isEqualTo(1);
        assertThat(scheduledJobs()).as("the second tuple's deadline only").isEqualTo(1);
    }

    private void assertTheDeadlineStoppedTheSequence(SequenceMemory root) {
        assertThat(sequencerMemory.getStackDepth()).isZero();
        assertThat(root.getStep()).isEqualTo(seq0.getSteps().length);
        assertNoAdapterRegistered(root);
        assertNoJobScheduled();
        assertThat(session.fireAllRules()).isZero();
    }

    private SequenceMemory root() {
        return sequencerMemory.getSequenceMemory(seq0);
    }

    private static List<String> slots(SequenceMemory memory) {
        CircularArrayList<Object> data = memory.getSequencerMemory().getData();
        List<String> slots = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            Object handle = data.getOrNull(i);
            slots.add(handle == null ? null : label(((InternalFactHandle) handle).getObject()));
        }
        return slots;
    }

    private static String label(Object event) {
        if (event instanceof BEvent) {
            return "b" + ((BEvent) event).getObject();
        }
        if (event instanceof CEvent) {
            return "c" + ((CEvent) event).getObject();
        }
        return String.valueOf(event);
    }

    private static boolean causeChainContains(Throwable thrown, Throwable expected) {
        for (Throwable t = thrown; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t == expected) {
                return true;
            }
        }
        return false;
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

    private SessionPseudoClock clock() {
        return (SessionPseudoClock) session.getSessionClock();
    }

    private int scheduledJobs() {
        return session.getTimerService().getTimerJobInstances(0).size();
    }
}
