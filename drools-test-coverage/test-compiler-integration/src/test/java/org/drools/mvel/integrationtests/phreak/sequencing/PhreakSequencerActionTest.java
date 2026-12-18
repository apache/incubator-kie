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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.drools.base.reteoo.SignalAdapter;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.CompositeController;
import org.drools.base.reteoo.sequencing.Sequence.DefaultController;
import org.drools.base.reteoo.sequencing.Sequence.LoopController;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.Sequence.TimeoutController;
import org.drools.base.reteoo.sequencing.SequencerMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor;
import org.drools.base.reteoo.sequencing.steps.Step;
import org.drools.base.reteoo.sequencing.steps.Step.StepFactory;
import org.drools.base.rule.Pattern;
import org.drools.core.common.InternalFactHandle;
import org.drools.core.time.impl.DurationTimer;
import org.drools.mvel.integrationtests.phreak.A;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.kie.api.runtime.rule.FactHandle;
import org.kie.api.time.SessionPseudoClock;

import static org.assertj.core.api.Assertions.assertThat;

public class PhreakSequencerActionTest extends AbstractPhreakSequencerSubsequenceTest {

    private static final long DEADLINE_MILLIS = 10_000L;

    private final List<Object> recorder = new ArrayList<>();

    @BeforeEach
    public void setup() {
        initKBaseWithEmptyRule();
        recorder.clear();
    }

    private void twoCircuitsEachFollowedByActions() {
        LogicCircuit circuit1 = getLogicCircuit(0);

        LogicCircuit circuit2 = getLogicCircuit(1);

        seq0 = new Sequence(0,
                            Step.of(circuit1),
                            Step.of( m -> recorder.add(((FactHandle)m.getSequencerMemory().getData().getOrNull(0)).getObject())),
                            Step.of(circuit2),
                            Step.of( m -> recorder.add("spacer")),
                            Step.of( m -> recorder.add(((FactHandle)m.getSequencerMemory().getData().getOrNull(0)).getObject())));

        seq0.setFilters(new Pattern[]{bpattern});
        rule.addSequence(seq0);
        kbase.addPackage(pkg);

        createSession();
    }

    private LogicCircuit getLogicCircuit(int index) {
        LogicGate gate1 = get1InputLogicGate(index);
        gate1.setOutput(TerminatingSignalProcessor.get());
        LogicCircuit circuit1 = new LogicCircuit(gate1);
        return circuit1;
    }

    private static LogicGate get1InputLogicGate(int index) {
        LogicGate gate1 = new LogicGate((inputMask, sourceMask) -> Gates.and(inputMask, sourceMask), index,
                                        new int[]{0}, // B
                                        new int[]{index}, //
                                        0);
        return gate1;
    }

    @Test
    public void testAction() {
        twoCircuitsEachFollowedByActions();
        assertThat(sequencerMemory.getData().size()).isEqualTo(0);
        InternalFactHandle fhB0 = (InternalFactHandle) session.insert(b(0));
        InternalFactHandle fhB1 = (InternalFactHandle) session.insert(b(1));
        assertThat(recorder).containsExactly(b(0), "spacer", b(1));
    }

    public BEvent b(int i) {
        return new BEvent(i, "b");
    }

    @Test
    public void actionAsTheFirstAMiddleAndTheLastStepEachRunOnce() {
        // 5 steps: action, B on filter 0, action, C on filter 1, action
        seq0 = new Sequence(0,
                            Step.of(m -> recorder.add("first")),
                            step(gate(0, 0)),
                            Step.of(m -> recorder.add("middle saw " + slotLabel(m, 0))),
                            step(gate(1, 1)),
                            Step.of(m -> recorder.add("last saw " + slotLabel(m, 1))));
        seq0.setFilters(new Pattern[]{bpattern, cpattern});
        installAndCreateSession();
        SequenceMemory root = root();
        assertThat(recorder).as("the first step ran when the sequence started").containsExactly("first");
        assertThat(root.getStep()).as("waiting for B").isEqualTo(1);

        session.insert(new BEvent(0, "b"));
        assertThat(recorder).containsExactly("first", "middle saw b0");
        assertThat(root.getStep()).as("the middle action advanced to the C step").isEqualTo(3);
        assertThat(session.fireAllRules()).isZero();

        session.insert(new CEvent(0, "c"));
        assertThat(recorder).containsExactly("first", "middle saw b0", "last saw c0");
        assertThat(root.getStep()).isEqualTo(seq0.getSteps().length);
        assertThat(sequencerMemory.getStackDepth()).as("a completed root stays on the stack").isEqualTo(1);
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    private void timedPatternActionPattern(Consumer<SequenceMemory> action) {
        // 3 steps: B on filter 0, the action, C on filter 1; a whole-sequence deadline
        seq0 = new Sequence(0, step(gate(0, 0)), Step.of(action), step(gate(1, 1)));
        seq0.setFilters(new Pattern[]{bpattern, cpattern});
        seq0.setController(new TimeoutController(new DurationTimer(DEADLINE_MILLIS)));
        installAndCreateSession();
    }

    @Test
    public void actionThatMovesTheClockPastTheDeadlineFailsTheSequenceAndItDoesNotAdvance() {
        timedPatternActionPattern(m -> {
            recorder.add("action");
            clock().advanceTime(DEADLINE_MILLIS + 1_000, TimeUnit.MILLISECONDS);
        });
        SequenceMemory root = root();
        assertThat(scheduledJobs()).as("the deadline is armed").isEqualTo(1);

        session.insert(new BEvent(0, "b"));

        assertThat(recorder).containsExactly("action");
        assertThat(sequencerMemory.getStackDepth()).isZero();
        assertThat(root.getStep()).isEqualTo(seq0.getSteps().length);
        assertNoAdapterRegistered(root);
        assertNoJobScheduled();
        assertThat(session.fireAllRules()).isZero();
    }

    @Test
    public void actionThatInsertsAnEventAdvancesAnotherLeftTupleWaitingOnStepZeroAndTheCallingSequenceStillAdvances() {
        timedPatternActionPattern(m -> {
            recorder.add(slotLabel(m, 0));
            if (recorder.size() == 1) {
                session.insert(new BEvent(9, "b"));
            }
        });
        SequenceMemory first = root();
        InternalFactHandle fhA1 = (InternalFactHandle) session.insert(new A(1));
        assertThat(session.fireAllRules()).isZero();
        SequencerMemory secondSequencerMemory = (SequencerMemory) fhA1.getFirstLeftTuple().getContextObject();
        SequenceMemory second = secondSequencerMemory.getSequenceMemory(seq0);
        assertThat(first.getStep()).as("both tuples wait on step 0").isZero();
        assertThat(second.getStep()).isZero();

        // The first tuple's adapter is visited first; the B its action inserts reaches the second tuple before b0 does.
        session.insert(new BEvent(0, "b"));

        assertThat(recorder).as("each tuple's action ran once, on the B in its own slot").containsExactly("b0", "b9");
        assertThat(second.getStep()).as("the inserted B advanced the second tuple past its action").isEqualTo(2);
        assertThat(first.getStep()).as("the calling sequence advanced past its action as if nothing had been inserted").isEqualTo(2);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
        assertThat(secondSequencerMemory.getStackDepth()).isEqualTo(1);
        assertThat(scheduledJobs()).as("one deadline per tuple").isEqualTo(2);
        assertThat(session.fireAllRules()).isZero();

        session.insert(new CEvent(0, "c"));

        assertThat(session.fireAllRules()).as("both tuples complete on the C").isEqualTo(2);
        assertThat(recorder).hasSize(2);
        assertNoJobScheduled();
    }

    @ParameterizedTest(name = "composite={0}")
    @ValueSource(booleans = {false, true})
    public void sequenceOfOnlyActionStepsCompletesAtActivationAndLeavesNoDeadlineScheduled(boolean composite) {
        // 2 steps, both actions: the sequence completes inside Sequencer.start, after the deadline is armed
        seq0 = new Sequence(0, Step.of(m -> recorder.add("one")), Step.of(m -> recorder.add("two")));
        seq0.setFilters(new Pattern[]{bpattern});
        TimeoutController timeout = new TimeoutController(new DurationTimer(DEADLINE_MILLIS));
        seq0.setController(composite
                           ? new CompositeController(DefaultController.getInstance(), new TimeoutController[]{timeout})
                           : timeout);
        installAndCreateSession();
        assertThat(recorder).containsExactly("one", "two");
        assertThat(root().getStep()).isEqualTo(seq0.getSteps().length);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
        assertNoJobScheduled();

        session.insert(new A(1));

        assertThat(session.fireAllRules()).as("the second tuple's sequence also completes at activation").isEqualTo(1);
        assertThat(recorder).containsExactly("one", "two", "one", "two");
        assertNoJobScheduled();
    }

    @Test
    public void actionAsTheLastStepOfALoopRunsOncePerPassAndSeesTheCountOfThePassesBeforeIt() {
        // 2 steps, B on filter 0 then the action; three passes
        seq0 = new Sequence(0, step(gate(0, 0)), Step.of(m -> recorder.add("count=" + m.getCount() + " saw " + slotLabel(m, 0))));
        seq0.setFilters(new Pattern[]{bpattern});
        seq0.setController(new LoopController(m -> m.getCount() < 2));
        installAndCreateSession();
        SequenceMemory root = root();

        session.insert(new BEvent(1, "b"));
        session.insert(new BEvent(2, "b"));
        assertThat(recorder).containsExactly("count=0 saw b1", "count=1 saw b2");
        assertThat(root.getStep()).as("pass three waits for B").isZero();
        assertThat(session.fireAllRules()).isZero();

        session.insert(new BEvent(3, "b"));

        assertThat(recorder).containsExactly("count=0 saw b1", "count=1 saw b2", "count=2 saw b3");
        assertThat(root.getCount()).isEqualTo(3);
        assertThat(root.getStep()).isEqualTo(seq0.getSteps().length);
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @Test
    public void childSequenceOfOneActionStepCompletesAtActivationAndTheParentAdvancesPastIt() {
        // parent: B on filter 0, the child, C on filter 1; child: one action
        seq1 = new Sequence(1, Step.of(m -> recorder.add("child saw " + slotLabel(m, 0))));
        seq0 = new Sequence(0, step(gate(0, 0)), Step.of(seq1), step(gate(1, 1)));
        seq0.setFilters(new Pattern[]{bpattern, cpattern});
        installAndCreateSession();
        SequenceMemory root = root();

        session.insert(new BEvent(0, "b"));

        assertThat(recorder).containsExactly("child saw b0");
        assertThat(sequencerMemory.getStackDepth()).as("the child was popped when it completed").isEqualTo(1);
        assertThat(sequencerMemory.getCurrentSequence()).isSameAs(root);
        assertThat(root.getStep()).as("the parent waits for C").isEqualTo(2);
        SequenceMemory child = sequencerMemory.getSequenceMemory(seq1);
        assertThat(child.getStep()).isEqualTo(seq1.getSteps().length);
        assertThat(session.fireAllRules()).isZero();

        session.insert(new CEvent(0, "c"));

        assertThat(session.fireAllRules()).isEqualTo(1);
        assertThat(recorder).hasSize(1);
    }

    private static LogicGate gate(int index, int filterIndex) {
        LogicGate gate = new LogicGate(LogicGate.AND, index, new int[]{filterIndex}, new int[]{index}, 0);
        gate.setOutput(TerminatingSignalProcessor.get());
        return gate;
    }

    private static StepFactory step(LogicGate gate) {
        return Step.of(new LogicCircuit(gate));
    }

    private void installAndCreateSession() {
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
        createSession();
    }

    private SequenceMemory root() {
        return sequencerMemory.getSequenceMemory(seq0);
    }

    private static String slotLabel(SequenceMemory memory, int filterIndex) {
        Object event = ((InternalFactHandle) memory.getSequencerMemory().getData().getOrNull(filterIndex)).getObject();
        if (event instanceof BEvent) {
            return "b" + ((BEvent) event).getObject();
        }
        return "c" + ((CEvent) event).getObject();
    }

    private void assertNoAdapterRegistered(SequenceMemory memory) {
        assertThat(nodeMemory.getActiveFilterMask()).containsOnly(0L);
        for (SignalAdapter adapter : memory.getSignalAdapters()) {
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
