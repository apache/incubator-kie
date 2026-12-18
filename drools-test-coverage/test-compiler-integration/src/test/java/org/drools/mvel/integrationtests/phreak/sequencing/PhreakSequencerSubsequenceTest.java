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

import org.drools.base.base.ClassObjectType;
import org.drools.base.reteoo.SignalAdapter;
import org.drools.base.reteoo.sequencing.SequencerMemory;
import org.drools.base.rule.Pattern;
import org.drools.core.common.InternalFactHandle;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.FailureCause;
import org.drools.base.reteoo.sequencing.Sequence.LoopController;
import org.drools.base.reteoo.sequencing.Sequence.TimeoutController;
import org.drools.base.reteoo.sequencing.Sequencer;
import org.drools.base.reteoo.sequencing.steps.Step;
import org.drools.base.reteoo.sequencing.steps.Step.StepFactory;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor;
import org.drools.base.reteoo.sequencing.signalprocessors.VetoSignalProcessor;
import org.drools.core.time.impl.DurationTimer;
import org.drools.mvel.integrationtests.phreak.A;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.kie.api.time.SessionPseudoClock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class PhreakSequencerSubsequenceTest extends AbstractPhreakSequencerSubsequenceTest {

    private static final long DEADLINE_MILLIS = 10_000L;

    @BeforeEach
    public void setup() {
        initKBaseWithEmptyRule();
    }

    // The original's setup: two child sequences of two steps each, every gate on filter 0 (B).
    private void twoChildSequencesOfTwoSteps() {
        LogicGate gate1 = get1InputLogicGate(0);
        gate1.setOutput(TerminatingSignalProcessor.get());
        LogicCircuit circuit1 = new LogicCircuit(gate1);

        LogicGate gate2 = get1InputLogicGate(1);
        gate2.setOutput(TerminatingSignalProcessor.get());
        LogicCircuit circuit2 = new LogicCircuit(gate2);

        LogicGate gate3 = get1InputLogicGate(0);
        gate3.setOutput(TerminatingSignalProcessor.get());
        LogicCircuit circuit3 = new LogicCircuit(gate3);

        LogicGate gate4 = get1InputLogicGate(1);
        gate4.setOutput(TerminatingSignalProcessor.get());
        LogicCircuit circuit4 = new LogicCircuit(gate4);

        seq1 = new Sequence(1, Step.of(circuit1), Step.of(circuit2));
        seq2 = new Sequence(2, Step.of(circuit3), Step.of(circuit4));

        seq0 = new Sequence(0, Step.of(seq1), Step.of(seq2));
        seq0.setFilters(new Pattern[]{bpattern});
        rule.addSequence(seq0);
        kbase.addPackage(pkg);

        createSession();
    }

    private static LogicGate get1InputLogicGate(int index) {
        LogicGate gate1 = new LogicGate((inputMask, sourceMask) -> Gates.and(inputMask, sourceMask),index,
                                        new int[] {0}, // B
                                        new int[] {index}, //
                                        0);
        return gate1;
    }

    @Test
    public void testSubSequence() {
        twoChildSequencesOfTwoSteps();
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);

        assertThat(sequencerMemory.getParentSequence(sequencerMemory.getCurrentSequence()).getSequence()).isSameAs(seq0);
        assertThat(sequencerMemory.getCurrentSequence().getSequence()).isSameAs(seq1);
        assertThat(sequencerMemory.getCurrentSequence().getSequence()).isSameAs(seq1);
        assertThat(getCurrentSequenceStep(sequencerMemory)).isSameAs(0);

        InternalFactHandle fhB0 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(getCurrentSequenceStep(sequencerMemory)).isSameAs(1);

        // After this B it should transition to the next step, which is a subsequence
        InternalFactHandle fhB1 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);
        assertThat(sequencerMemory.getParentSequence(sequencerMemory.getCurrentSequence()).getSequence()).isSameAs(seq0);
        assertThat(sequencerMemory.getCurrentSequence().getSequence()).isSameAs(seq2);
        assertThat(sequencerMemory.getCurrentSequence().getSequence()).isSameAs(seq2);
        assertThat(getCurrentSequenceStep(sequencerMemory)).isSameAs(0);

        InternalFactHandle fhB2 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);
        assertThat(sequencerMemory.getParentSequence(sequencerMemory.getCurrentSequence()).getSequence()).isSameAs(seq0);
        assertThat(sequencerMemory.getCurrentSequence().getSequence()).isSameAs(seq2);
        assertThat(sequencerMemory.getCurrentSequence().getSequence()).isSameAs(seq2);
        assertThat(getCurrentSequenceStep(sequencerMemory)).isSameAs(1);

        InternalFactHandle fhB3 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
        assertThat(sequencerMemory.getSequenceMemory(seq0).getStep()).isEqualTo(seq0.getSteps().length);

        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(-1); // terminated
    }

    // ---- Plan 3.2, one test per invariant ----

    // Root: B (filter 0), the child, E (filter 3). levels 1: the child is C (filter 1) then D (filter 2).
    // levels 2: the child is C then a grandchild, which is D. The same four events complete both.
    private void nested(int levels) {
        nested(levels, null, null);
    }

    private void nested(int levels, Consumer<SequenceMemory> childOnStart, Consumer<SequenceMemory> childOnEnd) {
        if (levels == 1) {
            seq1 = new Sequence(1, childOnStart, childOnEnd, step(gate(0, 1)), step(gate(1, 2)));
        } else {
            seq2 = new Sequence(2, step(gate(0, 2)));
            seq1 = new Sequence(1, childOnStart, childOnEnd, step(gate(0, 1)), Step.of(seq2));
        }
        seq0 = new Sequence(0, step(gate(0, 0)), Step.of(seq1), step(gate(1, 3)));
        seq0.setFilters(new Pattern[]{bpattern, cpattern, dpattern, epattern});
    }

    private void install() {
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
        createSession();
    }

    private static LogicGate gate(int index, int filter) {
        LogicGate gate = new LogicGate(LogicGate.AND, index, new int[]{filter}, new int[]{index}, 0);
        gate.setOutput(TerminatingSignalProcessor.get());
        return gate;
    }

    private static StepFactory step(LogicGate gate) {
        return Step.of(new LogicCircuit(gate));
    }

    private static TimeoutController deadline() {
        return new TimeoutController(new DurationTimer(DEADLINE_MILLIS));
    }

    @ParameterizedTest(name = "levels {0}")
    @ValueSource(ints = {1, 2})
    public void nestedChildCompletesAdvancesTheRootAndTheRuleFiresOnce(int levels) {
        nested(levels);
        install();
        SequenceMemory root = memoryOf(seq0);

        session.insert(new BEvent(0, "b"));
        assertThat(sequencerMemory.getStackDepth()).as("the child waits for C").isEqualTo(2);
        assertThat(sequencerMemory.getCurrentSequence()).isSameAs(memoryOf(seq1));

        session.insert(new CEvent(0, "c"));
        assertThat(sequencerMemory.getStackDepth()).as("the innermost waits for D").isEqualTo(1 + levels);
        assertThat(sequencerMemory.getCurrentSequence().getSequence()).isSameAs(levels == 1 ? seq1 : seq2);

        session.insert(new DEvent(0, "d"));
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
        assertThat(root.getStep()).as("the root waits for E").isEqualTo(2);
        assertThat(session.fireAllRules()).isZero();

        session.insert(new EEvent(0, "e"));
        assertThat(sequencerMemory.getStackDepth()).as("a completed root stays on the stack").isEqualTo(1);
        assertThat(root.getStep()).isEqualTo(seq0.getSteps().length);
        assertThat(session.fireAllRules()).isEqualTo(1);

        session.insert(new BEvent(1, "b"));
        session.insert(new CEvent(1, "c"));
        assertThat(session.fireAllRules()).as("nothing listens after completion").isZero();
    }

    @Test
    public void childCompletionPopsTheChildOnceAndLeavesTheParentCurrentOnItsNextStep() {
        nested(1);
        install();
        SequenceMemory root = memoryOf(seq0);
        session.insert(new BEvent(0, "b"));
        session.insert(new CEvent(0, "c"));
        SequenceMemory child = memoryOf(seq1);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);

        session.insert(new DEvent(0, "d"));

        assertThat(sequencerMemory.getStackDepth()).as("popped once, the root is still there").isEqualTo(1);
        assertThat(sequencerMemory.getCurrentSequence()).isSameAs(root);
        assertThat(root.getStep()).isEqualTo(2);
        assertThat(child.getStep()).isEqualTo(seq1.getSteps().length);
        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(2);
    }

    @ParameterizedTest(name = "levels {0}")
    @ValueSource(ints = {1, 2})
    public void deletingTheDrivingFactWhileTheInnermostChildWaitsAbortsEveryLevelAndItsEventIsIgnored(int levels) {
        nested(levels);
        seq0.setController(deadline());
        seq1.setController(deadline());
        if (levels == 2) {
            seq2.setController(deadline());
        }
        install();
        session.insert(new BEvent(0, "b"));
        session.insert(new CEvent(0, "c"));
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1 + levels);
        assertThat(scheduledJobs()).as("one deadline per level").isEqualTo(1 + levels);
        List<SequenceMemory> memories = memories();

        session.delete(fhA0);
        session.insert(new DEvent(0, "d"));

        assertThat(session.fireAllRules()).isZero();
        assertThat(sequencerMemory.getStackDepth()).isZero();
        for (SequenceMemory memory : memories) {
            assertThat(memory.getStep()).as("%s", memory).isEqualTo(memory.getSequence().getSteps().length);
        }
        assertNoAdapterRegistered(memories);
        assertNoJobScheduled();
    }

    @ParameterizedTest(name = "levels {0}")
    @ValueSource(ints = {1, 2})
    public void updatingTheDrivingFactWhileTheInnermostChildWaitsRestartsTheRootAndReusesTheChildMemories(int levels) {
        nested(levels);
        seq0.setController(deadline());
        seq1.setController(deadline());
        if (levels == 2) {
            seq2.setController(deadline());
        }
        install();
        SequenceMemory root = memoryOf(seq0);
        BEvent b = new BEvent(0, "b");
        CEvent c = new CEvent(0, "c");
        session.insert(b);
        session.insert(c);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1 + levels);
        assertThat(slots()).containsExactly(b, c, null, null);
        List<SequenceMemory> children = memories().subList(1, 1 + levels);

        session.update(fhA0, fhA0.getObject());
        assertThat(session.fireAllRules()).isZero();

        assertThat(sequencerMemory.getStackDepth()).as("only the restarted root").isEqualTo(1);
        assertThat(sequencerMemory.getCurrentSequence()).isSameAs(root);
        assertThat(root.getStep()).isZero();
        for (SequenceMemory child : children) {
            assertThat(child.getStep()).as("%s", child).isEqualTo(child.getSequence().getSteps().length);
            assertThat(child.getSignalAdapters()).as("%s", child).allMatch(adapter -> adapter == null || !adapter.isActive());
        }
        assertThat(slots()).as("the root owns its children's slots").containsOnlyNulls();
        assertThat(scheduledJobs()).as("the root's new deadline only").isEqualTo(1);

        session.insert(new DEvent(0, "d"));
        assertThat(sequencerMemory.getStackDepth()).as("the old innermost's event is ignored").isEqualTo(1);
        assertThat(root.getStep()).isZero();

        session.insert(new BEvent(1, "b"));
        session.insert(new CEvent(1, "c"));
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1 + levels);
        assertThat(memories().subList(1, 1 + levels)).as("the child memories are reused").containsExactlyElementsOf(children);
        session.insert(new DEvent(1, "d"));
        session.insert(new EEvent(1, "e"));
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @ParameterizedTest(name = "levels {0}")
    @ValueSource(ints = {1, 2})
    public void failOfTheInnermostChildStopsTheWholeStack(int levels) {
        nested(levels);
        install();
        session.insert(new BEvent(0, "b"));
        session.insert(new CEvent(0, "c"));
        SequenceMemory innermost = sequencerMemory.getCurrentSequence();
        List<SequenceMemory> memories = memories();

        innermost.getSequence().fail(innermost, FailureCause.DEADLINE, null, session);

        assertThat(sequencerMemory.getStackDepth()).isZero();
        for (SequenceMemory memory : memories) {
            assertThat(memory.getStep()).as("%s", memory).isEqualTo(memory.getSequence().getSteps().length);
        }
        assertNoAdapterRegistered(memories);
        session.insert(new DEvent(0, "d"));
        session.insert(new EEvent(0, "e"));
        assertThat(session.fireAllRules()).isZero();
    }

    @Test
    public void getParentSequenceWalksDownTheStackAndIsNullForTheRootAndForAPoppedChild() {
        nested(2);
        install();
        session.insert(new BEvent(0, "b"));
        session.insert(new CEvent(0, "c"));
        SequenceMemory root = memoryOf(seq0);
        SequenceMemory child = memoryOf(seq1);
        SequenceMemory grandchild = memoryOf(seq2);

        assertThat(sequencerMemory.getParentSequence(grandchild)).isSameAs(child);
        assertThat(sequencerMemory.getParentSequence(child)).isSameAs(root);
        assertThat(sequencerMemory.getParentSequence(root)).isNull();

        session.insert(new DEvent(0, "d"));

        assertThat(sequencerMemory.getParentSequence(grandchild)).isNull();
    }

    @Test
    public void restartOfTheParentWhileTheChildWaitsAbortsAndPopsTheChildWhichThenActivatesAgain() {
        nested(1);
        install();
        SequenceMemory root = memoryOf(seq0);
        session.insert(new BEvent(0, "b"));
        session.insert(new CEvent(0, "c"));
        SequenceMemory child = memoryOf(seq1);
        assertThat(slot(1)).as("the child's C").isNotNull();

        seq0.restart(root, session);

        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
        assertThat(root.getStep()).isZero();
        assertThat(child.getStep()).isEqualTo(seq1.getSteps().length);
        assertThat(child.getSignalAdapters()).allMatch(adapter -> adapter == null || !adapter.isActive());
        assertThat(slots()).as("the parent owns its child's slots").containsOnlyNulls();

        session.insert(new BEvent(1, "b"));
        assertThat(sequencerMemory.getStackDepth()).as("the child is active again").isEqualTo(2);
        assertThat(memoryOf(seq1)).as("its memory is reused").isSameAs(child);
        assertThat(child.getStep()).isZero();
        session.insert(new CEvent(1, "c"));
        session.insert(new DEvent(1, "d"));
        session.insert(new EEvent(1, "e"));
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @Test
    public void childLoopPassClearsTheChildsSlotsAndKeepsTheParentSlotWrittenBeforeTheChildStarted() {
        nested(1);
        seq1.setController(new LoopController(m -> m.getCount() < 1));
        install();
        BEvent b = new BEvent(0, "b");
        session.insert(b);
        session.insert(new CEvent(0, "c"));
        assertThat(slot(1)).isNotNull();

        session.insert(new DEvent(0, "d"));

        assertThat(memoryOf(seq1).getCount()).as("pass one ended").isEqualTo(1);
        assertThat(memoryOf(seq1).getStep()).isZero();
        assertThat(slot(0)).as("the parent's B").isSameAs(b);
        assertThat(slot(1)).isNull();
        assertThat(slot(2)).isNull();

        CEvent c = new CEvent(1, "c");
        DEvent d = new DEvent(1, "d");
        session.insert(c);
        session.insert(d);
        assertThat(memoryOf(seq0).getStep()).as("the root waits for E").isEqualTo(2);
        assertThat(slots()).containsExactly(b, c, d, null);
    }

    @Test
    public void loopingChildWithCallbacksCallsOnStartOnceAndOnEndPerPassAndAdvancesItsParentOnce() {
        List<String> calls = new ArrayList<>();
        nested(1, m -> calls.add("onStart"), m -> calls.add("onEnd count=" + m.getCount()));
        seq1.setController(new LoopController(m -> m.getCount() < 2));
        install();
        SequenceMemory root = memoryOf(seq0);
        session.insert(new BEvent(0, "b"));

        for (int pass = 0; pass < 3; pass++) {
            assertThat(root.getStep()).as("the root waits on the child before pass %d", pass).isEqualTo(1);
            session.insert(new CEvent(pass, "c"));
            session.insert(new DEvent(pass, "d"));
        }

        assertThat(calls).containsExactly("onStart", "onEnd count=0", "onEnd count=1", "onEnd count=2");
        assertThat(root.getStep()).as("advanced once, to E").isEqualTo(2);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
        session.insert(new EEvent(0, "e"));
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @Test
    public void loopingChildInsideALoopingParentCallsOnStartOncePerActivationByTheParent() {
        List<String> calls = new ArrayList<>();
        nested(1, m -> calls.add("onStart"), m -> calls.add("onEnd"));
        seq0.setController(new LoopController(m -> m.getCount() < 1));
        seq1.setController(new LoopController(m -> m.getCount() < 2));
        install();

        for (int parentPass = 0; parentPass < 2; parentPass++) {
            assertThat(session.fireAllRules()).isZero();
            session.insert(new BEvent(parentPass, "b"));
            for (int childPass = 0; childPass < 3; childPass++) {
                session.insert(new CEvent(childPass, "c"));
                session.insert(new DEvent(childPass, "d"));
            }
            session.insert(new EEvent(parentPass, "e"));
        }

        assertThat(calls).containsExactly("onStart", "onEnd", "onEnd", "onEnd", "onStart", "onEnd", "onEnd", "onEnd");
        assertThat(memoryOf(seq0).getCount()).isEqualTo(2);
        assertThat(memoryOf(seq1).getCount()).as("reset by the second activation").isEqualTo(3);
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @Test
    public void childOnStartThatMovesTheClockPastTheParentsDeadlineStopsTheStackBeforeTheChildActivates() {
        nested(1, m -> clock().advanceTime(DEADLINE_MILLIS + 1_000, TimeUnit.MILLISECONDS), null);
        seq0.setController(deadline());
        install();
        SequenceMemory root = memoryOf(seq0);
        assertThat(scheduledJobs()).isEqualTo(1);

        session.insert(new BEvent(0, "b"));

        assertThat(sequencerMemory.getStackDepth()).isZero();
        SequenceMemory child = memoryOf(seq1);
        assertThat(root.getStep()).isEqualTo(seq0.getSteps().length);
        assertThat(child.getStep()).isEqualTo(seq1.getSteps().length);
        assertNoAdapterRegistered(List.of(root, child));
        assertNoJobScheduled();
        assertThat(session.fireAllRules()).isZero();
        session.insert(new CEvent(0, "c"));
        assertThat(child.getSignalAdapters()).allMatch(adapter -> adapter == null || !adapter.isActive());
    }

    // Root: B (filter 0), the child, E (filter 3). Child: C (filter 1), then D (filter 2) with a veto gate on E beside it.
    // The veto is on E and not B: a child's restart clears the child's owned slots, which include its veto gate's filter.
    private void rootOverAChildWithAVetoGate(List<String> onStartCalls) {
        LogicGate childVeto = new LogicGate(LogicGate.AND, 2, new int[]{3}, new int[]{2}, 0);
        childVeto.setOutput(VetoSignalProcessor.get());
        seq1 = new Sequence(1, m -> onStartCalls.add("child"), null,
                            step(gate(0, 1)), Step.of(new LogicCircuit(gate(1, 2), childVeto)));
        seq0 = new Sequence(0, m -> onStartCalls.add("root"), null,
                            step(gate(0, 0)), Step.of(seq1), step(gate(1, 3)));
        seq0.setFilters(new Pattern[]{bpattern, cpattern, dpattern, epattern});
    }

    @Test
    public void vetoInsideALoopingChildRestartsOnlyTheChildAtStepZeroWithItsCountResetAndCallsItsOnStartAgain() {
        List<String> onStartCalls = new ArrayList<>();
        rootOverAChildWithAVetoGate(onStartCalls);
        seq1.setController(new LoopController(m -> m.getCount() < 1));
        install();
        SequenceMemory root = memoryOf(seq0);
        BEvent b = new BEvent(0, "b");
        session.insert(b);
        SequenceMemory child = memoryOf(seq1);
        session.insert(new CEvent(0, "c"));
        session.insert(new DEvent(0, "d"));
        session.insert(new CEvent(1, "c"));
        assertThat(child.getCount()).as("pass one ended").isEqualTo(1);
        assertThat(child.getStep()).as("pass two waits for D").isEqualTo(1);

        session.insert(new EEvent(0, "e"));

        assertThat(sequencerMemory.getStackDepth()).as("the child is still active").isEqualTo(2);
        assertThat(sequencerMemory.getCurrentSequence()).isSameAs(child);
        assertThat(child.getStep()).isZero();
        assertThat(child.getCount()).isZero();
        assertThat(root.getStep()).as("the parent is not told").isEqualTo(1);
        assertThat(onStartCalls).as("one activation of the child, two attempts").containsExactly("root", "child", "child");
        assertThat(slot(0)).as("the parent's B").isSameAs(b);
        assertThat(slot(1)).as("the child's C").isNull();
        assertThat(slot(3)).as("the vetoing E").isNull();
        assertThat(session.fireAllRules()).isZero();

        session.insert(new CEvent(2, "c"));
        session.insert(new DEvent(2, "d"));
        assertThat(root.getStep()).as("the count starts again from 0, so one pass does not end the child").isEqualTo(1);
        assertThat(child.getCount()).isEqualTo(1);
        session.insert(new CEvent(3, "c"));
        session.insert(new DEvent(3, "d"));
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
        assertThat(root.getStep()).as("the root waits for E").isEqualTo(2);
        session.insert(new EEvent(1, "e"));
        assertThat(session.fireAllRules()).isEqualTo(1);
        assertThat(onStartCalls).containsExactly("root", "child", "child");
    }

    @Test
    public void vetoOfTheParentWhileTheChildWaitsAbortsAndPopsTheChildRestartsTheParentAndTheChildActivatesAgain() {
        List<String> onStartCalls = new ArrayList<>();
        rootOverAChildWithAVetoGate(onStartCalls);
        install();
        SequenceMemory root = memoryOf(seq0);
        session.insert(new BEvent(0, "b"));
        session.insert(new CEvent(0, "c"));
        SequenceMemory child = memoryOf(seq1);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);
        assertThat(child.getStep()).isEqualTo(1);

        // No event can reach a veto of the parent here: its current step is the SequenceStep, which has no gate.
        VetoSignalProcessor.get().consume(root, session);

        assertThat(sequencerMemory.getStackDepth()).as("the child is popped").isEqualTo(1);
        assertThat(sequencerMemory.getCurrentSequence()).isSameAs(root);
        assertThat(root.getStep()).isZero();
        assertThat(child.getStep()).as("the child is aborted").isEqualTo(seq1.getSteps().length);
        assertThat(child.getSignalAdapters()).allMatch(adapter -> adapter == null || !adapter.isActive());
        assertThat(root.getSignalAdapters()).as("the root's step 0 listens for B").anyMatch(adapter -> adapter != null && adapter.isActive());
        assertThat(slots()).as("the parent owns its child's slots").containsOnlyNulls();
        assertThat(onStartCalls).containsExactly("root", "child", "root");

        session.insert(new BEvent(1, "b"));
        assertThat(sequencerMemory.getStackDepth()).as("the child is active again").isEqualTo(2);
        assertThat(memoryOf(seq1)).as("its memory is reused").isSameAs(child);
        assertThat(child.getStep()).isZero();
        assertThat(onStartCalls).as("a new activation of the child").containsExactly("root", "child", "root", "child");
        session.insert(new CEvent(1, "c"));
        session.insert(new DEvent(1, "d"));
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
        assertThat(root.getStep()).isEqualTo(2);
        session.insert(new EEvent(1, "e"));
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @Test
    public void eventThatAdvancesTheParentIntoAChildOnTheSameFilterIsNotConsumedByTheChildsFirstStep() {
        // Root: B (filter 0), then the child. Child: B (filter 0), then C (filter 1).
        seq1 = new Sequence(1, step(gate(0, 0)), step(gate(1, 1)));
        seq0 = new Sequence(0, step(gate(0, 0)), Step.of(seq1));
        seq0.setFilters(new Pattern[]{bpattern, cpattern});
        install();
        SequenceMemory root = memoryOf(seq0);

        session.insert(new BEvent(0, "b"));

        SequenceMemory child = memoryOf(seq1);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);
        assertThat(sequencerMemory.getCurrentSequence()).isSameAs(child);
        assertThat(root.getStep()).isEqualTo(1);
        assertThat(child.getStep()).as("the B that pushed the child is not the child's").isZero();

        session.insert(new BEvent(1, "b"));

        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);
        assertThat(child.getStep()).as("a second B advances the child").isEqualTo(1);
        assertThat(session.fireAllRules()).isZero();

        session.insert(new CEvent(0, "c"));
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
        assertThat(root.getStep()).isEqualTo(seq0.getSteps().length);
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @Test
    public void eventPassingTwoFiltersAdvancesOneTuplesParentIntoTheChildAndAnotherTuplesWaitingChildStepButNotTheNewChild() {
        // Two filters of BEvent that every "b" passes. Root: B on filter 0, then the child.
        // Child: B on filter 1, then C (filter 2). The parent's filter is walked first.
        Pattern secondBPattern = new Pattern(0, new ClassObjectType(BEvent.class), "b2");
        secondBPattern.addConstraint(new AlphaConstraint((Predicate1<BEvent>) b -> b.getText().equals("b")));
        seq1 = new Sequence(1, step(gate(0, 1)), step(gate(1, 2)));
        seq0 = new Sequence(0, step(gate(0, 0)), Step.of(seq1));
        seq0.setFilters(new Pattern[]{bpattern, secondBPattern, cpattern});
        install();

        // The tuple of A(0) goes into the child first, so that filter 1 is active when the second B arrives.
        session.insert(new BEvent(0, "b"));
        SequenceMemory waitingChild = memoryOf(seq1);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);
        assertThat(waitingChild.getStep()).isZero();

        InternalFactHandle fhA1 = (InternalFactHandle) session.insert(new A(1));
        assertThat(session.fireAllRules()).isZero();
        SequencerMemory secondSequencerMemory = (SequencerMemory) fhA1.getFirstLeftTuple().getContextObject();
        SequenceMemory secondRoot = secondSequencerMemory.getSequenceMemory(seq0);
        assertThat(secondRoot.getStep()).isZero();
        assertThat(nodeMemory.getActiveFilterMask()[0]).as("both B filters are active").isEqualTo(0b11L);

        session.insert(new BEvent(1, "b"));

        assertThat(secondSequencerMemory.getStackDepth()).isEqualTo(2);
        assertThat(secondRoot.getStep()).isEqualTo(1);
        SequenceMemory newChild = secondSequencerMemory.getSequenceMemory(seq1);
        assertThat(secondSequencerMemory.getCurrentSequence()).isSameAs(newChild);
        assertThat(newChild.getStep()).as("registered on filter 1 during the delivery: skipped by its stamp").isZero();
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);
        assertThat(waitingChild.getStep()).as("registered before the delivery: it receives the B").isEqualTo(1);
        assertThat(memoryOf(seq0).getStep()).isEqualTo(1);

        session.insert(new CEvent(0, "c"));
        assertThat(session.fireAllRules()).as("the first tuple completes; the new child still waits for a B").isEqualTo(1);
        assertThat(newChild.getStep()).isZero();
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);

        session.insert(new BEvent(2, "b"));
        session.insert(new CEvent(1, "c"));
        assertThat(session.fireAllRules()).isEqualTo(1);
        assertThat(secondRoot.getStep()).isEqualTo(seq0.getSteps().length);
    }

    @Test
    public void sequencerRejectsTwoSequencesWithOneIndex() {
        Sequence grandchild = new Sequence(1, step(gate(0, 2)));
        Sequence child = new Sequence(1, step(gate(0, 1)), Step.of(grandchild));
        Sequence root = new Sequence(0, step(gate(0, 0)), Step.of(child));

        assertThatThrownBy(() -> new Sequencer(root)).isInstanceOf(IllegalArgumentException.class)
                                                     .hasMessage("Sequence indexes of a node must be 0..2, each once; got 1");
    }

    @Test
    public void sequencerRejectsAnIndexEqualToTheNumberOfSequences() {
        Sequence child = new Sequence(2, step(gate(0, 1)));
        Sequence root = new Sequence(0, step(gate(0, 0)), Step.of(child));

        assertThatThrownBy(() -> new Sequencer(root)).isInstanceOf(IllegalArgumentException.class)
                                                     .hasMessage("Sequence indexes of a node must be 0..1, each once; got 2");
    }

    @Test
    public void sequencerRejectsARootWhoseIndexIsNotZero() {
        Sequence child = new Sequence(0, step(gate(0, 1)));
        Sequence root = new Sequence(1, step(gate(0, 0)), Step.of(child));

        assertThatThrownBy(() -> new Sequencer(root)).isInstanceOf(IllegalArgumentException.class)
                                                     .hasMessage("The root sequence must have index 0; got 1");
    }

    @Test
    public void sequencerRejectsOneChildSequenceAtTwoSteps() {
        Sequence child = new Sequence(1, step(gate(0, 1)));
        Sequence root = new Sequence(0, Step.of(child), step(gate(0, 0)), Step.of(child));

        assertThatThrownBy(() -> new Sequencer(root)).isInstanceOf(IllegalArgumentException.class)
                                                     .hasMessage("Sequence 1 appears more than once in the sequence tree");
    }

    private SequenceMemory memoryOf(Sequence sequence) {
        return sequencerMemory.getSequenceMemory(sequence);
    }

    private List<SequenceMemory> memories() {
        List<SequenceMemory> memories = new ArrayList<>();
        for (Sequence sequence : sequencerMemory.getSequencer().getSequences()) {
            memories.add(memoryOf(sequence));
        }
        return memories;
    }

    private Object slot(int filterIndex) {
        Object handle = sequencerMemory.getData().getOrNull(filterIndex);
        return handle == null ? null : ((InternalFactHandle) handle).getObject();
    }

    private List<Object> slots() {
        List<Object> slots = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            slots.add(slot(i));
        }
        return slots;
    }

    private void assertNoAdapterRegistered(List<SequenceMemory> memories) {
        assertThat(nodeMemory.getActiveFilterMask()).containsOnly(0L);
        for (SequenceMemory memory : memories) {
            for (SignalAdapter adapter : memory.getSignalAdapters()) {
                assertThat(adapter == null || !adapter.isActive()).as("%s", memory).isTrue();
            }
        }
    }

    private void assertNoJobScheduled() {
        assertThat(session.getTimerService().getTimeToNextJob()).isEqualTo(-1);
        assertThat(scheduledJobs()).isZero();
    }

    private int scheduledJobs() {
        return session.getTimerService().getTimerJobInstances(0).size();
    }

    private SessionPseudoClock clock() {
        return (SessionPseudoClock) session.getSessionClock();
    }
}
