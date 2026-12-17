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
import java.util.function.Consumer;

import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.LoopController;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor;
import org.drools.base.reteoo.sequencing.steps.AbstractStep.FailStackFailureHandler;
import org.drools.base.reteoo.sequencing.steps.AggregatorStep;
import org.drools.base.reteoo.sequencing.steps.Step;
import org.drools.base.rule.Pattern;
import org.drools.base.util.CircularArrayList;
import org.drools.core.common.InternalFactHandle;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kie.api.runtime.rule.FactHandle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class PhreakSequencerAggregatorTest extends AbstractPhreakSequencerSubsequenceTest {

    private static final int OUTPUT_SLOT = 3;

    private final List<Object> recorder = new ArrayList<>();

    @BeforeEach
    public void setup() {
        initKBaseWithEmptyRule();
    }

    private void parentWithALoopingAggregatorChild(Consumer<SequenceMemory> aggregator) {
        // Parent: B on filter 0, the aggregator child, D on filter 2. Child: two C steps on filter 1, three passes, result in slot 3.
        LogicCircuit circuit1 = getLogicCircuit(0, 0, 0);
        LogicCircuit circuit2 = getLogicCircuit(0, 1, 0);
        LogicCircuit circuit3 = getLogicCircuit(1, 1, 1);
        LogicCircuit circuit4 = getLogicCircuit(1, 2, 1);

        seq1 = new Sequence(1, null, aggregator, true, OUTPUT_SLOT, Step.of(circuit2), Step.of(circuit3));
        seq1.setController(new LoopController(m -> m.getCount() < 2));

        seq0 = new Sequence(0, Step.of(circuit1), Step.aggregate(seq1), Step.of(circuit4));
        seq0.setFilters(new Pattern[]{bpattern, cpattern, dpattern});
        rule.addSequence(seq0);
        kbase.addPackage(pkg);

        createSession();
    }

    private LogicCircuit getLogicCircuit(int gateIndex, int filterIndex, int adapterIndex) {
        LogicGate gate1 = get1InputLogicGate(gateIndex, filterIndex, adapterIndex);
        gate1.setOutput(TerminatingSignalProcessor.get());
        LogicCircuit circuit1 = new LogicCircuit(gate1);
        return circuit1;
    }

    private static LogicGate get1InputLogicGate(int gateIndex, int filterIndex, int adapterIndex) {
        LogicGate gate1 = new LogicGate((inputMask, sourceMask) -> Gates.and(inputMask, sourceMask), gateIndex,
                                        new int[]{filterIndex},
                                        new int[]{adapterIndex},
                                        0);
        return gate1;
    }

    @Test
    public void testSequenceEventsMemory() {
        Consumer<SequenceMemory> aggregator = memory -> {
            List<Object> r = (List<Object>) memory.getOutput();
            if (r == null) {
                memory.setOutput(recorder);
                r = (List<Object>) memory.getOutput();
            }

            Object[] history = memory.getHistory();
            int end = memory.getHistorySize();
            for (int i = 0; i < end; i++) {
                r.add(((FactHandle) history[i]).getObject());
            }
        };
        parentWithALoopingAggregatorChild(aggregator);

        CircularArrayList<Object> events = sequencerMemory.getData();
        assertThat(events.size()).isEqualTo(0);
        InternalFactHandle fhB0 = (InternalFactHandle) session.insert(b(0));
        assertThat(recorder.isEmpty()).isTrue();
        InternalFactHandle fhC1 = (InternalFactHandle) session.insert(c(1));
        assertThat(recorder.isEmpty()).isTrue();
        InternalFactHandle fhC2 = (InternalFactHandle) session.insert(c(2));
        assertThat(recorder).containsExactly(c(1, 2));
        InternalFactHandle fhC3 = (InternalFactHandle) session.insert(c(3));
        assertThat(recorder).containsExactly(c(1, 2));
        InternalFactHandle fhC4 = (InternalFactHandle) session.insert(c(4));
        assertThat(recorder).containsExactly(c(1, 2, 3, 4));
        InternalFactHandle fhC5 = (InternalFactHandle) session.insert(c(5));
        assertThat(recorder).containsExactly(c(1, 2, 3, 4));
        InternalFactHandle fhC6 = (InternalFactHandle) session.insert(c(6));
        assertThat(recorder).containsExactly(c(1, 2, 3, 4, 5, 6));
        InternalFactHandle fhD7 = (InternalFactHandle) session.insert(d(7));

        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(-1); // terminated
        assertThat(recorder).containsExactly(c(1, 2, 3, 4, 5, 6));
        InternalFactHandle fhD8 = (InternalFactHandle) session.insert(d(8));
        assertThat(recorder).containsExactly(c(1, 2, 3, 4, 5, 6));

        assertThat(((FactHandle)events.get(0)).getObject()).isEqualTo(b(0));
        assertThat(events.get(OUTPUT_SLOT)).isSameAs(recorder);
        assertThat(((FactHandle)events.get(2)).getObject()).isEqualTo(d(7));
    }

    public BEvent b(int i) {
        return new BEvent(i, "b");
    }

    public CEvent c(int i) {
        return new CEvent(i, "c");
    }

    public CEvent[] c(int... nums) {
        CEvent[] cs = new CEvent[nums.length];
        for (int i = 0; i < nums.length; i++) {
            cs[i] = new CEvent(nums[i], "c");
        }

        return cs;
    }

    public DEvent d(int i) {
        return new DEvent(i, "d");
    }

    private static Sequence childOfOneCStep(boolean recordsEvents, int outputSlot) {
        LogicGate gate = get1InputLogicGate(0, 1, 0);
        gate.setOutput(TerminatingSignalProcessor.get());
        return new Sequence(1, null, null, recordsEvents, outputSlot, Step.of(new LogicCircuit(gate)));
    }

    @Test
    public void aggregatorStepRejectsAChildThatDoesNotRecordEvents() {
        Sequence child = childOfOneCStep(false, OUTPUT_SLOT);

        assertThatThrownBy(() -> new AggregatorStep(child, FailStackFailureHandler.getInstance()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must record events and have an output slot");
    }

    @Test
    public void aggregatorStepRejectsAChildWithoutAnOutputSlot() {
        Sequence child = childOfOneCStep(true, -1);

        assertThatThrownBy(() -> new AggregatorStep(child, FailStackFailureHandler.getInstance()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must record events and have an output slot");
    }

    @Test
    public void stepAggregateOverAChildThatDoesNotRecordFailsWhenTheParentIsBuilt() {
        Sequence child = childOfOneCStep(false, OUTPUT_SLOT);

        assertThatThrownBy(() -> new Sequence(0, Step.aggregate(child)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must record events and have an output slot");
    }

    @Test
    public void stepAggregateOverARecordingChildWithAnOutputSlotBuildsAnAggregatorStepThatOwnsNothingOfItsOwn() {
        Sequence child = childOfOneCStep(true, OUTPUT_SLOT);

        Sequence parent = new Sequence(0, Step.aggregate(child));

        assertThat(parent.getSteps()[0]).isInstanceOf(AggregatorStep.class);
        assertThat(((AggregatorStep) parent.getSteps()[0]).getChildSequence()).isSameAs(child);
        assertThat(parent.getOwnedSlots()).as("the child's filter slot, then its output slot").containsExactly(1, OUTPUT_SLOT);
    }

    @Test
    public void restartOfTheParentAfterPassTwoClearsTheOutputSlotAndTheChildsNextActivationStartsANewResult() {
        List<Object> outputSeenAtOnEnd = new ArrayList<>();
        List<List<Object>> results = new ArrayList<>();
        parentWithALoopingAggregatorChild(memory -> {
            List<Object> result = (List<Object>) memory.getOutput();
            outputSeenAtOnEnd.add(result);
            if (result == null) {
                result = new ArrayList<>();
                results.add(result);
                memory.setOutput(result);
            }
            for (int i = 0; i < memory.getHistorySize(); i++) {
                result.add(((FactHandle) memory.getHistory()[i]).getObject());
            }
        });
        session.insert(b(0));
        session.insert(c(1));
        session.insert(c(2));
        session.insert(c(3));
        session.insert(c(4));
        List<Object> firstResult = results.get(0);
        assertThat(outputSeenAtOnEnd).containsExactly(null, firstResult);
        assertThat(firstResult).containsExactly(c(1, 2, 3, 4));
        SequenceMemory child = sequencerMemory.getSequenceMemory(seq1);
        assertThat(child.getCount()).as("two passes ended, the child waits in its third").isEqualTo(2);
        assertThat(sequencerMemory.getData().getOrNull(OUTPUT_SLOT)).isSameAs(firstResult);

        SequenceMemory root = sequencerMemory.getSequenceMemory(seq0);
        seq0.restart(root, session);

        assertThat(sequencerMemory.getData().getOrNull(OUTPUT_SLOT)).as("the parent owns its child's output slot").isNull();
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
        assertThat(root.getStep()).isZero();
        assertThat(child.getStep()).as("the child was aborted").isEqualTo(seq1.getSteps().length);

        session.insert(b(5));
        session.insert(c(6));
        session.insert(c(7));
        assertThat(outputSeenAtOnEnd).as("the first pass after the restart finds no result").containsExactly(null, firstResult, null);
        assertThat(results).hasSize(2);
        assertThat(results.get(1)).containsExactly(c(6, 7));
        assertThat(firstResult).as("the discarded result is not touched again").containsExactly(c(1, 2, 3, 4));

        session.insert(c(8));
        session.insert(c(9));
        session.insert(c(10));
        session.insert(c(11));
        session.insert(d(12));
        assertThat(session.fireAllRules()).isEqualTo(1);
        assertThat(sequencerMemory.getData().getOrNull(OUTPUT_SLOT)).isSameAs(results.get(1));
        assertThat(results.get(1)).containsExactly(c(6, 7, 8, 9, 10, 11));
    }
}
