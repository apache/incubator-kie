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
import java.util.function.Consumer;

import org.drools.base.base.ClassObjectType;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.FailureCause;
import org.drools.base.reteoo.sequencing.Sequence.LoopController;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.Sequencer;
import org.drools.base.reteoo.sequencing.SequencerMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.ConditionalSignalCounter;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGateOutputSignalProcessor;
import org.drools.base.reteoo.sequencing.signalprocessors.SignalIndex;
import org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor;
import org.drools.base.reteoo.sequencing.signalprocessors.VetoSignalProcessor;
import org.drools.base.reteoo.sequencing.steps.Step;
import org.drools.base.reteoo.sequencing.steps.Step.StepFactory;
import org.drools.base.rule.Pattern;
import org.drools.core.common.InternalFactHandle;
import org.drools.mvel.integrationtests.phreak.A;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class PhreakSequencerEventHistoryTest extends AbstractPhreakSequencerSubsequenceTest {

    private static final int OUTPUT_SLOT = 4;

    // What each onEnd read from its history, copied: once onEnd returns the pass is over and the history is cleared.
    private final List<List<String>> historiesAtOnEnd = new ArrayList<>();

    private final Consumer<SequenceMemory> copyHistory = m -> historiesAtOnEnd.add(labels(m));

    @BeforeEach
    public void setup() {
        initKBaseWithEmptyRule();
    }

    @Test
    public void nonRecordingSequenceNeverAllocatesAHistory() {
        // 2-step sequence, not recording: B on filter 0, then C on filter 1.
        seq0 = new Sequence(0, step(gate(0, 0)), step(gate(1, 1)));
        seq0.setFilters(new Pattern[]{bpattern, cpattern});
        install();
        SequenceMemory root = memoryOf(seq0);

        session.insert(new BEvent(1, "b"));
        assertThat(root.getStep()).isEqualTo(1);
        assertThat(root.getHistory()).isNull();

        session.insert(new CEvent(1, "c"));
        assertThat(session.fireAllRules()).isEqualTo(1);
        assertThat(root.getHistory()).isNull();
        assertThat(root.getHistorySize()).isZero();
    }

    @Test
    public void recordingSequenceWithAnAtLeastThreeCounterHoldsTheThreeMatchesInArrivalOrderAndTheSlotHoldsTheLast() {
        // 1-step recording sequence: one gate over filter 0 (B) behind an atLeast(3) input counter.
        LogicGate bGate = gate(0, 0);
        ConditionalSignalCounter atLeastThree = new ConditionalSignalCounter(0, 1L, ConditionalSignalCounter.atLeast(3));
        atLeastThree.setOutput(bGate);
        bGate.setInputCounters(new ConditionalSignalCounter[]{atLeastThree});
        List<String> slotAtOnEnd = new ArrayList<>();
        seq0 = new Sequence(0, null, copyHistory.andThen(m -> slotAtOnEnd.add(slotLabel(0))), true, -1, step(bGate));
        seq0.setFilters(new Pattern[]{bpattern});
        install();

        session.insert(new BEvent(1, "b"));
        session.insert(new BEvent(2, "b"));
        assertThat(memoryOf(seq0).getHistorySize()).as("recorded before the counter").isEqualTo(2);
        session.insert(new BEvent(3, "b"));

        assertThat(historiesAtOnEnd).containsExactly(List.of("b1", "b2", "b3"));
        assertThat(slotAtOnEnd).containsExactly("b3");
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @Test
    public void oneEventPassingBothFiltersOfAnAndStepIsRecordedOncePerFilter() {
        // 1-step recording sequence: one AND gate over filter 0 and filter 1, both accepting a BEvent with text "b".
        Pattern bAgainPattern = new Pattern(0, new ClassObjectType(BEvent.class), "b2");
        bAgainPattern.addConstraint(new AlphaConstraint((Predicate1<BEvent>) b -> b.getText().equals("b")));
        LogicGate bAndBGate = new LogicGate(LogicGate.AND, 0, new int[]{0, 1}, new int[]{0, 1}, 0);
        bAndBGate.setOutput(TerminatingSignalProcessor.get());
        seq0 = new Sequence(0, null, copyHistory, true, -1, step(bAndBGate));
        seq0.setFilters(new Pattern[]{bpattern, bAgainPattern});
        install();

        session.insert(new BEvent(1, "b"));

        assertThat(historiesAtOnEnd).containsExactly(List.of("b1", "b1"));
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @Test
    public void recordingLoopHoldsOnlyTheEventsOfTheCurrentPassAtEachOnEnd() {
        // 2-step recording sequence (B, then C) looping for three passes.
        seq0 = new Sequence(0, null, copyHistory, true, -1, step(gate(0, 0)), step(gate(1, 1)));
        seq0.setFilters(new Pattern[]{bpattern, cpattern});
        seq0.setController(new LoopController(m -> m.getCount() < 2));
        install();

        for (int pass = 1; pass <= 3; pass++) {
            session.insert(new BEvent(pass, "b"));
            session.insert(new CEvent(pass, "c"));
        }

        assertThat(historiesAtOnEnd).containsExactly(List.of("b1", "c1"), List.of("b2", "c2"), List.of("b3", "c3"));
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @Test
    public void recordingChildUnderANonRecordingParentHoldsOnlyItsOwnEventsAndTheParentRecordsNothing() {
        // Root: B on filter 0, the child, E on filter 3. Child (recording): C on filter 1, then D on filter 2.
        seq1 = new Sequence(1, null, copyHistory, true, -1, step(gate(0, 1)), step(gate(1, 2)));
        seq0 = new Sequence(0, step(gate(0, 0)), Step.of(seq1), step(gate(1, 3)));
        seq0.setFilters(new Pattern[]{bpattern, cpattern, dpattern, epattern});
        install();

        insertBCDE(1);

        assertThat(historiesAtOnEnd).containsExactly(List.of("c1", "d1"));
        assertThat(memoryOf(seq0).getHistory()).isNull();
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @Test
    public void nonRecordingChildUnderARecordingParentLeavesTheChildsEventsOutOfTheParentsHistory() {
        // Root (recording): B on filter 0, the child, E on filter 3. Child (not recording): C on filter 1, then D on filter 2.
        seq1 = new Sequence(1, step(gate(0, 1)), step(gate(1, 2)));
        seq0 = new Sequence(0, null, copyHistory, true, -1, step(gate(0, 0)), Step.of(seq1), step(gate(1, 3)));
        seq0.setFilters(new Pattern[]{bpattern, cpattern, dpattern, epattern});
        install();

        insertBCDE(1);

        assertThat(historiesAtOnEnd).containsExactly(List.of("b1", "e1"));
        assertThat(memoryOf(seq1).getHistory()).isNull();
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @Test
    public void vetoInPassTwoOfARecordingLoopingChildEmptiesItsHistoryClearsItsOutputAndResetsItsCount() {
        loopingChildWithVetoOnItsSecondStep(null, m -> m.setOutput("result of pass " + m.getCount()));
        install();
        SequenceMemory root = memoryOf(seq0);
        session.insert(new BEvent(0, "b"));
        // A child's memory is created when the child is first activated.
        SequenceMemory child = memoryOf(seq1);

        session.insert(new CEvent(1, "c"));
        session.insert(new DEvent(1, "d"));
        assertThat(child.getOutput()).as("pass one wrote it").isEqualTo("result of pass 0");
        assertThat(child.getCount()).isEqualTo(1);

        session.insert(new CEvent(2, "c"));
        assertThat(child.getHistorySize()).as("pass two so far").isEqualTo(1);
        session.insert(new EEvent(2, "e"));

        assertThat(child.getHistorySize()).isZero();
        assertThat(child.getHistory()[0]).isNull();
        assertThat(child.getOutput()).isNull();
        assertThat(child.getCount()).isZero();
        assertThat(child.getStep()).as("the child starts again").isZero();
        assertThat(root.getStep()).as("the parent still waits on the child").isEqualTo(1);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);
        assertThat(sequencerMemory.getCurrentSequence()).isSameAs(child);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void onStartAfterAVetoCreatesANewOutputListAndTheNextOnEndFindsNoEventOfTheDiscardedPasses() {
        loopingChildWithVetoOnItsSecondStep(m -> m.setOutput(new ArrayList<String>()),
                                            m -> ((List<String>) m.getOutput()).addAll(labels(m)));
        install();
        session.insert(new BEvent(0, "b"));
        SequenceMemory child = memoryOf(seq1);

        session.insert(new CEvent(1, "c"));
        session.insert(new DEvent(1, "d"));
        List<String> firstAttempt = (List<String>) child.getOutput();
        assertThat(firstAttempt).containsExactly("c1", "d1");

        session.insert(new CEvent(2, "c"));
        session.insert(new EEvent(2, "e"));
        assertThat(child.getOutput()).as("onStart ran again, after the output was cleared")
                                     .isInstanceOf(List.class).isNotSameAs(firstAttempt);
        assertThat((List<String>) child.getOutput()).isEmpty();

        session.insert(new CEvent(3, "c"));
        session.insert(new DEvent(3, "d"));
        assertThat((List<String>) child.getOutput()).containsExactly("c3", "d3");
        assertThat(firstAttempt).containsExactly("c1", "d1");
    }

    @Test
    public void eventsOnACountedVetoInputAreNotRecordedAndTheThirdRestartsTheSequence() {
        // 1-step recording sequence: a positive gate over filter 0 (B) and a veto gate over filter 1 (C) behind an
        // atLeast(3) input counter.
        LogicGate bGate = gate(0, 0);
        LogicGate vetoGate = vetoGate(1, 1);
        ConditionalSignalCounter atLeastThree = new ConditionalSignalCounter(0, 1L, ConditionalSignalCounter.atLeast(3));
        atLeastThree.setOutput(vetoGate);
        vetoGate.setInputCounters(new ConditionalSignalCounter[]{atLeastThree});
        List<SequencerMemory> starts = new ArrayList<>();
        seq0 = new Sequence(0, m -> starts.add(m.getSequencerMemory()), copyHistory, true, -1,
                            Step.of(new LogicCircuit(bGate, vetoGate)));
        seq0.setFilters(new Pattern[]{bpattern, cpattern});
        install();
        assertThat(vetoGate.isVetoInput()).isTrue();
        assertThat(atLeastThree.isVetoInput()).isTrue();
        assertThat(bGate.isVetoInput()).isFalse();

        session.insert(new CEvent(1, "c"));
        session.insert(new CEvent(2, "c"));
        assertThat(memoryOf(seq0).getHistorySize()).isZero();
        session.insert(new BEvent(1, "b"));

        assertThat(historiesAtOnEnd).containsExactly(List.of("b1"));
        assertThat(starts).as("not restarted").containsExactly(sequencerMemory);

        SequencerMemory secondRun = startAnotherRun();
        SequenceMemory secondRoot = secondRun.getSequenceMemory(seq0);
        session.insert(new CEvent(3, "c"));
        session.insert(new CEvent(4, "c"));
        assertThat(secondRoot.getHistorySize()).isZero();
        assertThat(starts).containsExactly(sequencerMemory, secondRun);

        session.insert(new CEvent(5, "c"));
        assertThat(starts).as("the third C restarted the second run").containsExactly(sequencerMemory, secondRun, secondRun);
        assertThat(secondRoot.getHistorySize()).isZero();
        assertThat(secondRoot.getCounterMemories()[0]).isZero();
    }

    @Test
    public void gateFeedingBothAVetoRootAndTheMainRootRecordsAndTheGateFeedingOnlyTheVetoRootDoesNot() {
        // 1-step recording sequence. shared (B, filter 0) fans out to the main root and to the veto root; vetoOnly
        // (C, filter 1) feeds the veto root only. Main root = AND(D on filter 2, shared); veto root = AND(vetoOnly, shared).
        LogicGate shared = new LogicGate(LogicGate.AND, 0, new int[]{0}, new int[]{0}, 0);
        LogicGate vetoOnly = new LogicGate(LogicGate.AND, 1, new int[]{1}, new int[]{1}, 0);
        LogicGate mainRoot = new LogicGate(LogicGate.AND, 2, new int[]{2}, new int[]{2}, 1);
        LogicGate vetoRoot = new LogicGate(LogicGate.AND, 3, new int[0], new int[0], 2);
        // The veto root is the last target, so it is delivered to first: the main root's completion cannot come before it.
        shared.setOutput(new LogicGateOutputSignalProcessor(SignalIndex.of(mainRoot, 2), SignalIndex.of(vetoRoot, 2)));
        vetoOnly.setOutput(new LogicGateOutputSignalProcessor(SignalIndex.of(vetoRoot, 1)));
        mainRoot.setInputGates(shared);
        mainRoot.setOutput(TerminatingSignalProcessor.get());
        vetoRoot.setInputGates(vetoOnly, shared);
        vetoRoot.setOutput(VetoSignalProcessor.get());
        seq0 = new Sequence(0, null, copyHistory, true, -1, Step.of(new LogicCircuit(shared, vetoOnly, mainRoot, vetoRoot)));
        seq0.setFilters(new Pattern[]{bpattern, cpattern, dpattern});

        assertThat(shared.isVetoInput()).isFalse();
        assertThat(vetoOnly.isVetoInput()).isTrue();
        assertThat(vetoRoot.isVetoInput()).isTrue();
        assertThat(mainRoot.isVetoInput()).isFalse();

        install();
        session.insert(new BEvent(1, "b"));
        session.insert(new DEvent(1, "d"));

        assertThat(historiesAtOnEnd).containsExactly(List.of("b1", "d1"));
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @Test
    public void historyOfARecordingChildIsEmptyAfterTheChildCompletes() {
        recordingChildOfTwoSteps();
        install();
        session.insert(new BEvent(1, "b"));
        SequenceMemory child = memoryOf(seq1);
        session.insert(new CEvent(1, "c"));
        session.insert(new DEvent(1, "d"));

        assertThat(historiesAtOnEnd).containsExactly(List.of("c1", "d1"));
        assertThat(memoryOf(seq0).getStep()).as("the child completed").isEqualTo(2);
        assertThat(child.getHistorySize()).isZero();
        assertThat(child.getHistory()[0]).isNull();
        assertThat(child.getHistory()[1]).isNull();
    }

    @Test
    public void historyOfARecordingChildIsEmptyAfterItFailsPartWayThroughAPass() {
        recordingChildOfTwoSteps();
        install();
        session.insert(new BEvent(1, "b"));
        SequenceMemory child = memoryOf(seq1);
        session.insert(new CEvent(1, "c"));
        assertThat(child.getHistorySize()).isEqualTo(1);

        child.getSequence().fail(child, FailureCause.DEADLINE, null, session);

        assertThat(sequencerMemory.getStackDepth()).isZero();
        assertThat(child.getHistorySize()).isZero();
        assertThat(child.getHistory()[0]).isNull();
        assertThat(historiesAtOnEnd).isEmpty();
    }

    @Test
    public void sequencerRejectsARootWithAnOutputSlotAndAcceptsARecordingRoot() {
        Sequence rootWithOutputSlot = new Sequence(0, null, null, false, 0, step(gate(0, 0)));
        assertThatThrownBy(() -> new Sequencer(rootWithOutputSlot))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The root sequence cannot have an output slot; got 0");

        Sequence recordingRoot = new Sequence(0, null, null, true, -1, step(gate(0, 0)));
        assertThatCode(() -> new Sequencer(recordingRoot)).doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "output slot {0}")
    @ValueSource(ints = {-2, 0, 3})
    public void sequencerRejectsAChildOutputSlotBelowTheFilterCountOfFour(int slot) {
        seq1 = new Sequence(1, null, null, false, slot, step(gate(0, 1)));
        seq0 = new Sequence(0, step(gate(0, 0)), Step.of(seq1));
        seq0.setFilters(new Pattern[]{bpattern, cpattern, dpattern, epattern});

        assertThatThrownBy(() -> new Sequencer(seq0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Sequence 1 has output slot " + slot + ", which is not -1 and is below the node's filter count 4");
    }

    @Test
    public void sequencerAcceptsAChildOutputSlotEqualToTheFilterCount() {
        seq1 = new Sequence(1, null, null, false, 4, step(gate(0, 1)));
        seq0 = new Sequence(0, step(gate(0, 0)), Step.of(seq1));
        seq0.setFilters(new Pattern[]{bpattern, cpattern, dpattern, epattern});

        assertThatCode(() -> new Sequencer(seq0)).doesNotThrowAnyException();
    }

    @Test
    public void sequencerRejectsTwoChildrenThatShareAnOutputSlot() {
        seq1 = new Sequence(1, null, null, false, OUTPUT_SLOT, step(gate(0, 1)));
        seq2 = new Sequence(2, null, null, false, OUTPUT_SLOT, step(gate(0, 2)));
        seq0 = new Sequence(0, Step.of(seq1), Step.of(seq2), step(gate(0, 0)));
        seq0.setFilters(new Pattern[]{bpattern, cpattern, dpattern, epattern});

        assertThatThrownBy(() -> new Sequencer(seq0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Sequences 1 and 2 share output slot 4");
    }

    @Test
    public void sequencerRejectsAGrandchildThatSharesItsParentsOutputSlot() {
        seq2 = new Sequence(2, null, null, false, OUTPUT_SLOT, step(gate(0, 2)));
        seq1 = new Sequence(1, null, null, false, OUTPUT_SLOT, step(gate(0, 1)), Step.of(seq2));
        seq0 = new Sequence(0, step(gate(0, 0)), Step.of(seq1));
        seq0.setFilters(new Pattern[]{bpattern, cpattern, dpattern, epattern});

        assertThatThrownBy(() -> new Sequencer(seq0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Sequences 1 and 2 share output slot 4");
    }

    @Test
    public void outputWrittenInPassOneOfALoopingChildIsReadInPassTwoAndARestartOfTheParentClearsIt() {
        // Root: B on filter 0, then the child. Child (output slot 4), looping for two passes: C on filter 1, then D on filter 2.
        List<Object> outputAtOnEnd = new ArrayList<>();
        seq1 = new Sequence(1, null, m -> {
            outputAtOnEnd.add(m.getOutput());
            m.setOutput("written in pass " + m.getCount());
        }, false, OUTPUT_SLOT, step(gate(0, 1)), step(gate(1, 2)));
        seq1.setController(new LoopController(m -> m.getCount() < 1));
        seq0 = new Sequence(0, step(gate(0, 0)), Step.of(seq1));
        seq0.setFilters(new Pattern[]{bpattern, cpattern, dpattern});
        install();
        SequenceMemory root = memoryOf(seq0);
        session.insert(new BEvent(0, "b"));
        SequenceMemory child = memoryOf(seq1);

        session.insert(new CEvent(1, "c"));
        session.insert(new DEvent(1, "d"));
        session.insert(new CEvent(2, "c"));
        assertThat(child.getOutput()).as("kept across the pass").isEqualTo("written in pass 0");
        session.insert(new DEvent(2, "d"));

        assertThat(outputAtOnEnd).containsExactly(null, "written in pass 0");
        assertThat(child.getOutput()).isEqualTo("written in pass 1");
        assertThat(sequencerMemory.getStackDepth()).as("the child completed").isEqualTo(1);

        seq0.restart(root, session);

        assertThat(root.getStep()).isZero();
        assertThat(child.getOutput()).isNull();
        assertThat(sequencerMemory.getData().getOrNull(OUTPUT_SLOT)).isNull();
    }

    @Test
    public void outputSlotFourOfANodeWithFourFiltersDoesNotOverwriteSlotZero() {
        // Root: B on filter 0, the child, E on filter 3. Child (output slot 4): C on filter 1, then D on filter 2.
        seq1 = new Sequence(1, null, m -> m.setOutput("child result"), false, OUTPUT_SLOT, step(gate(0, 1)), step(gate(1, 2)));
        seq0 = new Sequence(0, step(gate(0, 0)), Step.of(seq1), step(gate(1, 3)));
        seq0.setFilters(new Pattern[]{bpattern, cpattern, dpattern, epattern});
        install();

        session.insert(new BEvent(1, "b"));
        session.insert(new CEvent(1, "c"));
        session.insert(new DEvent(1, "d"));

        assertThat(memoryOf(seq0).getStep()).isEqualTo(2);
        assertThat(slotLabel(0)).isEqualTo("b1");
        assertThat(memoryOf(seq1).getOutput()).isEqualTo("child result");
        assertThat(sequencerMemory.getData().getOrNull(OUTPUT_SLOT)).isEqualTo("child result");
    }

    // Root: B on filter 0, then the child. Child (recording, output slot 4), looping for three passes: C on filter 1, then
    // a step of D on filter 2 beside a veto gate on E, filter 3.
    private void loopingChildWithVetoOnItsSecondStep(Consumer<SequenceMemory> onStart, Consumer<SequenceMemory> onEnd) {
        seq1 = new Sequence(1, onStart, onEnd, true, OUTPUT_SLOT,
                            step(gate(0, 1)), Step.of(new LogicCircuit(gate(1, 2), vetoGate(2, 3))));
        seq1.setController(new LoopController(m -> m.getCount() < 2));
        seq0 = new Sequence(0, step(gate(0, 0)), Step.of(seq1));
        seq0.setFilters(new Pattern[]{bpattern, cpattern, dpattern, epattern});
    }

    // Root: B on filter 0, the child, E on filter 3. Child (recording): C on filter 1, then D on filter 2.
    private void recordingChildOfTwoSteps() {
        seq1 = new Sequence(1, null, copyHistory, true, -1, step(gate(0, 1)), step(gate(1, 2)));
        seq0 = new Sequence(0, step(gate(0, 0)), Step.of(seq1), step(gate(1, 3)));
        seq0.setFilters(new Pattern[]{bpattern, cpattern, dpattern, epattern});
    }

    private void install() {
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
        createSession();
    }

    private SequencerMemory startAnotherRun() {
        InternalFactHandle a = (InternalFactHandle) session.insert(new A(1));
        session.fireAllRules();
        return (SequencerMemory) a.getFirstLeftTuple().getContextObject();
    }

    private void insertBCDE(int id) {
        session.insert(new BEvent(id, "b"));
        session.insert(new CEvent(id, "c"));
        session.insert(new DEvent(id, "d"));
        session.insert(new EEvent(id, "e"));
    }

    private SequenceMemory memoryOf(Sequence sequence) {
        return sequencerMemory.getSequenceMemory(sequence);
    }

    private static LogicGate gate(int index, int filter) {
        LogicGate gate = new LogicGate(LogicGate.AND, index, new int[]{filter}, new int[]{index}, 0);
        gate.setOutput(TerminatingSignalProcessor.get());
        return gate;
    }

    private static LogicGate vetoGate(int index, int filter) {
        LogicGate gate = new LogicGate(LogicGate.AND, index, new int[]{filter}, new int[]{index}, 0);
        gate.setOutput(VetoSignalProcessor.get());
        return gate;
    }

    private static StepFactory step(LogicGate gate) {
        return Step.of(new LogicCircuit(gate));
    }

    private static List<String> labels(SequenceMemory memory) {
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < memory.getHistorySize(); i++) {
            labels.add(label(((InternalFactHandle) memory.getHistory()[i]).getObject()));
        }
        return labels;
    }

    private String slotLabel(int slot) {
        Object handle = sequencerMemory.getData().getOrNull(slot);
        return handle == null ? null : label(((InternalFactHandle) handle).getObject());
    }

    private static String label(Object event) {
        if (event instanceof BEvent) {
            return "b" + ((BEvent) event).getObject();
        }
        if (event instanceof CEvent) {
            return "c" + ((CEvent) event).getObject();
        }
        if (event instanceof DEvent) {
            return "d" + ((DEvent) event).getObject();
        }
        if (event instanceof EEvent) {
            return "e" + ((EEvent) event).getObject();
        }
        return String.valueOf(event);
    }
}
