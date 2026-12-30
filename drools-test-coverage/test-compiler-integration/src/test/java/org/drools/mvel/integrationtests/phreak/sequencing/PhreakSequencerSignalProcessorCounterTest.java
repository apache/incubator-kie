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

import java.io.ObjectInput;
import java.io.ObjectOutput;

import org.drools.base.base.ClassObjectType;
import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.BaseTuple;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.ConditionalSignalCounter;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.GateSpec;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor;
import org.drools.base.rule.ContextEntry;
import org.drools.base.rule.Declaration;
import org.drools.base.rule.MutableTypeConstraint;
import org.drools.base.rule.Pattern;
import org.drools.core.common.InternalFactHandle;
import org.drools.mvel.integrationtests.phreak.A;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kie.api.runtime.rule.FactHandle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.drools.base.reteoo.sequencing.signalprocessors.ConditionalSignalCounter.ANY;
import static org.drools.base.reteoo.sequencing.signalprocessors.ConditionalSignalCounter.atLeast;
import static org.drools.base.reteoo.sequencing.signalprocessors.ConditionalSignalCounter.exactly;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.filter;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.gate;

public class PhreakSequencerSignalProcessorCounterTest extends AbstractPhreakSequencerSubsequenceTest {

    @BeforeEach
    public void setup() {
        initKBaseWithEmptyRule();
    }

    // ---- ported from the original (5fd8820e67c) ----

    @Test
    public void testEventCountEqual() {
        Sequence seq = Sequence.builder(0)
                               .step(LogicCircuit.builder().root(gate(Gates::and).input(filter(0).counter(c -> c == 3))))
                               .filters(bpattern, cpattern)
                               .build();
        rule.addSequence(seq);
        kbase.addPackage(pkg);

        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq);

        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0);
        InternalFactHandle fhB0 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(memory.getCounterMemories()[0]).isEqualTo(1);
        assertThat(memory.getLogicGateMemory()[0]).as("count 1 is not 3: the gate sees nothing").isZero();

        InternalFactHandle fhB1 = (InternalFactHandle) session.insert(new BEvent(1, "b"));
        assertThat(memory.getCounterMemories()[0]).isEqualTo(2);
        assertThat(memory.getLogicGateMemory()[0]).isZero();
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0);

        InternalFactHandle fhB2 = (InternalFactHandle) session.insert(new BEvent(2, "b"));
        assertThat(getCurrentStep(sequencerMemory)).as("the third B is forwarded and completes the step").isEqualTo(-1);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @Test
    public void testEventCountLessThan() {
        Sequence seq = Sequence.builder(0)
                               .step(LogicCircuit.builder().root(gate(Gates::and).input(filter(0).counter(c -> c < 3)).input(filter(1))))
                               .filters(bpattern, cpattern)
                               .build();
        rule.addSequence(seq);
        kbase.addPackage(pkg);

        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq);
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0);
        InternalFactHandle fhB0 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(memory.getCounterMemories()[0]).isEqualTo(1);
        assertThat(memory.getLogicGateMemory()[0]).as("count 1 < 3: forwarded on the first B").isEqualTo(0b01L);

        InternalFactHandle fhB1 = (InternalFactHandle) session.insert(new BEvent(1, "b"));
        assertThat(memory.getCounterMemories()[0]).isEqualTo(2);
        assertThat(memory.getLogicGateMemory()[0]).isEqualTo(0b01L);

        InternalFactHandle fhC0 = (InternalFactHandle) session.insert(new CEvent(0, "c"));
        assertThat(getCurrentStep(sequencerMemory)).as("B and C: completed before the third B").isEqualTo(-1);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);

        InternalFactHandle fhB2 = (InternalFactHandle) session.insert(new BEvent(2, "b"));
        assertThat(sequencerMemory.getStackDepth()).as("a B after completion cannot fail the sequence").isEqualTo(1);
        assertThat(session.fireAllRules()).isEqualTo(1);

        createSession(); // fail
        memory = sequencerMemory.getSequenceMemory(seq);
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0);
        fhB0 = (InternalFactHandle) session.insert(new BEvent(0, "b"));

        fhB1 = (InternalFactHandle) session.insert(new BEvent(1, "b"));
        assertThat(memory.getLogicGateMemory()[0]).isEqualTo(0b01L);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);

        fhB2 = (InternalFactHandle) session.insert(new BEvent(2, "b"));
        assertThat(sequencerMemory.getStackDepth()).as("count 3 is not < 3: the counter fails the sequence").isZero();
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(-1);
        assertThat(session.fireAllRules()).isZero();
    }


    @Test
    public void testEventCountBetween() {
        Sequence seq = Sequence.builder(0)
                               .step(LogicCircuit.builder().root(gate(Gates::and).input(filter(0).counter(c -> c > 1 && c < 3)).input(filter(1))))
                               .filters(bpattern, cpattern)
                               .build();
        rule.addSequence(seq);
        kbase.addPackage(pkg);

        createSession(); // pass
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq);

        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0);
        InternalFactHandle fhB0 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(memory.getCounterMemories()[0]).isEqualTo(1);
        assertThat(memory.getLogicGateMemory()[0]).as("count 1 is not in (1, 3): the gate sees nothing").isZero();

        InternalFactHandle fhB1 = (InternalFactHandle) session.insert(new BEvent(1, "b"));
        assertThat(memory.getCounterMemories()[0]).isEqualTo(2);
        assertThat(memory.getLogicGateMemory()[0]).as("count 2 is in (1, 3): forwarded").isEqualTo(0b01L);

        InternalFactHandle fhC0 = (InternalFactHandle) session.insert(new CEvent(0, "c"));
        assertThat(getCurrentStep(sequencerMemory)).as("B and C: completed before the third B").isEqualTo(-1);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);

        InternalFactHandle fhB2 = (InternalFactHandle) session.insert(new BEvent(2, "b"));
        assertThat(sequencerMemory.getStackDepth()).as("a B after completion cannot fail the sequence").isEqualTo(1);
        assertThat(session.fireAllRules()).isEqualTo(1);

        createSession(); // fail
        memory = sequencerMemory.getSequenceMemory(seq);
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0);
        fhB0 = (InternalFactHandle) session.insert(new BEvent(0, "b"));

        fhB1 = (InternalFactHandle) session.insert(new BEvent(1, "b"));
        assertThat(memory.getLogicGateMemory()[0]).isEqualTo(0b01L);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);

        fhB2 = (InternalFactHandle) session.insert(new BEvent(2, "b"));
        assertThat(sequencerMemory.getStackDepth()).as("count 3 leaves (1, 3): the counter fails the sequence").isZero();
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(-1);
        assertThat(session.fireAllRules()).isZero();
    }

    @Test
    public void testSingleOutputCounter() {
        Sequence seq = Sequence.builder(0)
                               .step(LogicCircuit.builder().root(gate(Gates::and).input(filter(0)).input(filter(1)).outputCounter(c -> c == 3)))
                               .filters(bpattern, cpattern)
                               .build();
        ConditionalSignalCounter counter = (ConditionalSignalCounter) seq.getGates()[0].getOutput();
        rule.addSequence(seq);
        kbase.addPackage(pkg);

        createSession(); // pass

        SequenceMemory sequenceMemory = sequencerMemory.getSequenceMemory(seq);

        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0);
        assertThat(sequenceMemory.getCounterMemories()[counter.getCounterIndex()]).isEqualTo(0);
        InternalFactHandle fhB0 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        InternalFactHandle fhB1 = (InternalFactHandle) session.insert(new BEvent(1, "b"));
        InternalFactHandle fhC0 = (InternalFactHandle) session.insert(new CEvent(0, "c"));

        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0);
        assertThat(sequenceMemory.getCounterMemories()[counter.getCounterIndex()]).isEqualTo(1);
        InternalFactHandle fhC1 = (InternalFactHandle) session.insert(new CEvent(0, "c"));
        InternalFactHandle fhC2 = (InternalFactHandle) session.insert(new CEvent(0, "c"));
        InternalFactHandle fhB3 = (InternalFactHandle) session.insert(new BEvent(1, "b"));

        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0);
        assertThat(sequenceMemory.getCounterMemories()[counter.getCounterIndex()]).isEqualTo(2);
        InternalFactHandle fhB4 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        InternalFactHandle fhB5 = (InternalFactHandle) session.insert(new BEvent(1, "b"));
        InternalFactHandle fhC3 = (InternalFactHandle) session.insert(new CEvent(0, "c"));

        // now attempts next step, which is finished
        // the original read 3: the counter is reset when its step is deactivated (Plan 2.1, "Reset")
        assertThat(sequenceMemory.getCounterMemories()[counter.getCounterIndex()]).isEqualTo(0);
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(-1); // terminated
    }

    @Test
    public void testCompositeInputAndOutputCounters() {
        GateSpec bAndC = gate(Gates::and).input(filter(0)).input(filter(1)).outputCounter(c -> c == 2);
        Sequence seq = Sequence.builder(0)
                               .step(LogicCircuit.builder().root(gate(Gates::and).input(filter(2)).input(bAndC).outputCounter(c -> c == 2)))
                               .filters(bpattern, cpattern, dpattern)
                               .build();
        ConditionalSignalCounter counter1 = (ConditionalSignalCounter) seq.getGates()[0].getOutput();
        ConditionalSignalCounter counter2 = (ConditionalSignalCounter) seq.getGates()[1].getOutput();
        rule.addSequence(seq);
        kbase.addPackage(pkg);

        // D First
        createSession();
        SequenceMemory sequenceMemory = sequencerMemory.getSequenceMemory(seq);

        InternalFactHandle fhD0 = (InternalFactHandle) session.insert(new DEvent(0, "d"));
        assertThat(sequenceMemory.getCounterMemories()[counter1.getCounterIndex()]).isEqualTo(0);

        InternalFactHandle fhB0 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        InternalFactHandle fhC0 = (InternalFactHandle) session.insert(new CEvent(0, "c"));
        assertThat(sequenceMemory.getCounterMemories()[counter1.getCounterIndex()]).isEqualTo(1);
        assertThat(sequenceMemory.getCounterMemories()[counter2.getCounterIndex()]).isEqualTo(0);

        InternalFactHandle fhB1 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        InternalFactHandle fhC1 = (InternalFactHandle) session.insert(new CEvent(0, "c"));
        assertThat(sequenceMemory.getCounterMemories()[counter1.getCounterIndex()]).isEqualTo(0);
        assertThat(sequenceMemory.getCounterMemories()[counter2.getCounterIndex()]).isEqualTo(1);

        InternalFactHandle fhB2 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        InternalFactHandle fhC2 = (InternalFactHandle) session.insert(new CEvent(0, "c"));
        assertThat(sequenceMemory.getCounterMemories()[counter1.getCounterIndex()]).isEqualTo(1);
        assertThat(sequenceMemory.getCounterMemories()[counter2.getCounterIndex()]).isEqualTo(1);

        InternalFactHandle fhB3 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        InternalFactHandle fhC = (InternalFactHandle) session.insert(new CEvent(0, "c"));
        assertThat(sequenceMemory.getCounterMemories()[counter1.getCounterIndex()]).isEqualTo(2);
        assertThat(sequenceMemory.getCounterMemories()[counter2.getCounterIndex()]).isEqualTo(1);

        // Needs a final D to terminate
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0);
        InternalFactHandle fhD1 = (InternalFactHandle) session.insert(new DEvent(0, "d"));
        assertThat(sequenceMemory.getCounterMemories()[counter1.getCounterIndex()]).isEqualTo(0);
        // the original read 2: the counter is reset when its step is deactivated (Plan 2.1, "Reset")
        assertThat(sequenceMemory.getCounterMemories()[counter2.getCounterIndex()]).isEqualTo(0);
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(-1); // terminated
    }

    // ---- new (Plan 2.1, "Tests") ----

    @Test
    public void exactlyTwoOnAnInputHandsTheGateItsBitOnTheSecondEventAndFailsTheSequenceOnTheThird() {
        // 1-step sequence: AND gate over filter 0 (B, counted by exactly(2)) and filter 1 (C), which never arrives
        install(Sequence.builder(0).step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0).counter(exactly(2))).input(filter(1)))),
                bpattern, cpattern);
        ConditionalSignalCounter twoBs = seq0.getGates()[0].getInputCounters()[0];
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        session.insert(new BEvent(0, "b"));
        assertThat(memory.getCounterMemories()[0]).isEqualTo(1);
        assertThat(memory.isCounterMatched(twoBs)).isFalse();
        assertThat(memory.getLogicGateMemory()[0]).as("the first B does not reach the gate").isZero();

        session.insert(new BEvent(1, "b"));
        assertThat(memory.getCounterMemories()[0]).isEqualTo(2);
        assertThat(memory.isCounterMatched(twoBs)).isTrue();
        assertThat(memory.getLogicGateMemory()[0]).as("the second B sets the gate's B input").isEqualTo(0b01L);

        session.insert(new BEvent(2, "b"));
        assertThat(memory.getStep()).as("failed: terminal step, no match").isEqualTo(1);
        assertThat(session.fireAllRules()).isZero();
        assertThat(nodeMemory.getActiveFilterMask()).as("no adapter registered").containsOnly(0L);
        assertThat(memory.getCounterMemories()[0]).as("reset when the failure deactivated the step").isZero();
        assertThat(memory.isCounterMatched(twoBs)).isFalse();
    }

    @Test
    public void gateWithACounterOnInputZeroOnlyReceivesInputOneOnItsFirstEvent() {
        // 1-step sequence: AND gate over filter 0 (B, counted by atLeast(2)) and filter 1 (C, not counted)
        install(Sequence.builder(0).step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0).counter(atLeast(2))).input(filter(1)))),
                bpattern, cpattern);
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        session.insert(new CEvent(0, "c"));
        assertThat(memory.getLogicGateMemory()[0]).as("C reaches the gate directly").isEqualTo(0b10L);
        assertThat(memory.getCounterMemories()[0]).as("C is not counted").isZero();

        session.insert(new BEvent(0, "b"));
        assertThat(memory.getCounterMemories()[0]).isEqualTo(1);
        assertThat(memory.getLogicGateMemory()[0]).isEqualTo(0b10L);

        session.insert(new BEvent(1, "b"));
        assertThat(memory.getStep()).isEqualTo(1);
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @Test
    public void restartAfterOneOfTwoCountedEventsStartsTheCountFromZero() {
        // 1-step sequence: AND gate over filter 0 (B, counted by atLeast(2)) and filter 1 (C, counted by ANY)
        install(Sequence.builder(0).step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0).counter(atLeast(2))).input(filter(1).counter(ANY)))),
                bpattern, cpattern);
        ConditionalSignalCounter twoBs = seq0.getGates()[0].getInputCounters()[0];
        ConditionalSignalCounter anyC = seq0.getGates()[0].getInputCounters()[1];
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        session.insert(new BEvent(0, "b"));
        session.insert(new CEvent(0, "c"));
        assertThat(memory.getCounterMemories()).containsExactly(1L, 1L);
        assertThat(memory.isCounterMatched(anyC)).isTrue();
        assertThat(memory.getLogicGateMemory()[0]).isEqualTo(0b10L);

        seq0.restart(memory, session);

        assertThat(memory.getStep()).isZero();
        assertThat(memory.getCounterMemories()).containsExactly(0L, 0L);
        assertThat(memory.isCounterMatched(twoBs)).isFalse();
        assertThat(memory.isCounterMatched(anyC)).isFalse();
        assertThat(memory.getLogicGateMemory()[0]).isZero();

        session.insert(new BEvent(1, "b"));
        assertThat(memory.getCounterMemories()[0]).as("one B since the restart").isEqualTo(1);
        assertThat(memory.getLogicGateMemory()[0]).as("a carried count would have set the B input").isZero();
    }

    @Test
    public void betaConstrainedInputWithACounterCountsOnlyTheEventsThatPassTheConstraint() {
        // 1-step sequence: AND gate over filter 0 (B with the anchor's key, counted by atLeast(2)) and filter 1 (C)
        Pattern bOfAnchorPattern = new Pattern(0, new ClassObjectType(BEvent.class), "b");
        bOfAnchorPattern.addConstraint(new KeyOfAnchorConstraint());
        install(Sequence.builder(0).step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0).counter(atLeast(2))).input(filter(1)))),
                bOfAnchorPattern, cpattern);
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);
        assertThat(((A) fhA0.getObject()).getObject()).isEqualTo(0);

        session.insert(new BEvent(1, "b"));
        assertThat(memory.getCounterMemories()[0]).as("key 1 is not the anchor's").isZero();

        session.insert(new BEvent(0, "b"));
        session.insert(new BEvent(1, "b"));
        assertThat(memory.getCounterMemories()[0]).isEqualTo(1);
        assertThat(memory.getLogicGateMemory()[0]).isZero();

        session.insert(new BEvent(0, "b"));
        assertThat(memory.getCounterMemories()[0]).isEqualTo(2);
        assertThat(memory.getLogicGateMemory()[0]).isEqualTo(0b01L);

        session.insert(new CEvent(0, "c"));
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @Test
    public void inputCounterOfALeafGateCountsFromZeroAgainAfterTheLeafPropagatesToItsParent() {
        // 1-step sequence: and(bLeaf, cLeaf); bLeaf over filter 0 (B, counted by exactly(2)), cLeaf over filter 1 (C)
        install(Sequence.builder(0).step(LogicCircuit.builder().root(gate(LogicGate.AND)
                                         .input(gate(LogicGate.AND).input(filter(0).counter(exactly(2))))
                                         .input(gate(LogicGate.AND).input(filter(1))))),
                bpattern, cpattern);
        LogicGate andGate = seq0.getGates()[2];
        ConditionalSignalCounter twoBs = seq0.getGates()[0].getInputCounters()[0];
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        session.insert(new BEvent(0, "b"));
        session.insert(new BEvent(1, "b"));
        assertThat(memory.getLogicGateMemory()[andGate.getGateIndex()]).as("bLeaf matched on the second B").isEqualTo(0b01L);
        assertThat(memory.getCounterMemories()[0]).as("reset when bLeaf propagated").isZero();
        assertThat(memory.isCounterMatched(twoBs)).isFalse();

        session.insert(new BEvent(2, "b"));
        assertThat(memory.getCounterMemories()[0]).isEqualTo(1);
        assertThat(memory.getStep()).as("a third B is the first of a new count, not a failure").isZero();

        session.insert(new CEvent(0, "c"));
        assertThat(memory.getStep()).isEqualTo(1);
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @Test
    public void countersOfTwoStepsShareMatchedBitOneAndEachStepCountsFromZero() {
        // 2-step sequence on filter 0 (B): each step one gate whose input is counted by atLeast(2); both counters have
        // bit 1, their position in their step, and their own slot in the sequence's counter memory
        install(Sequence.builder(0)
                        .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0).counter(atLeast(2)))))
                        .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0).counter(atLeast(2))))),
                bpattern);
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);
        assertThat(memory.getCounterMemories()).hasSize(2);

        session.insert(new BEvent(0, "b"));
        session.insert(new BEvent(1, "b"));
        assertThat(memory.getStep()).isEqualTo(1);
        // the B that completed step 0 was not delivered to step 1's adapter, registered during its delivery
        assertThat(memory.getCounterMemories()).containsExactly(0L, 0L);

        session.insert(new BEvent(2, "b"));
        assertThat(memory.getStep()).isEqualTo(1);
        assertThat(memory.getCounterMemories()).containsExactly(0L, 1L);

        session.insert(new BEvent(3, "b"));
        assertThat(memory.getStep()).isEqualTo(2);
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @Test
    public void circuitWithSixtyFiveCountersIsRejected() {
        // one gate with 64 counted filter inputs and a counter on its output
        LogicCircuit.Builder circuit = LogicCircuit.builder().root(gateWithCountedInputs(64).outputCounter(ANY));

        assertThatThrownBy(circuit::build)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("LogicCircuit: supports at most 64 counters; got 65");
    }

    @Test
    public void circuitWithSixtyFourCountersInBothPositionsIsAccepted() {
        LogicCircuit circuit = LogicCircuit.builder().root(gateWithCountedInputs(63).outputCounter(ANY)).build();

        assertThat(circuit.getGates()[0].getMatchedBit()).isEqualTo(1L);
    }

    @Test
    public void inputCounterOnAnInputThatIsNotAFilterInputIsRejected() {
        LogicGate.Builder bAndCGate = LogicGate.builder(0)
                                               .function(LogicGate.AND)
                                               .filterBinding(0, 0)
                                               .filterBinding(1, 1)
                                               .counter(2, 0, 1L, ANY)
                                               .output(TerminatingSignalProcessor.get());

        assertThatThrownBy(bAndCGate::build)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("LogicGate[0]: counter on input 2, which is not a filter binding (0 to 1)");
    }

    @Test
    public void countedInputOfARevertingXorKeepsItsCountThroughTheReversionAndFailsTheSequenceOnTheThirdEvent() {
        // 1-step sequence, and(xor(B, C), D): a revertable XOR gate over filter 0 (B, counted by exactly(2)) and
        // filter 1 (C), feeding bit 2 of an AND gate whose bit 1 is filter 2 (D), which never arrives
        install(Sequence.builder(0).step(LogicCircuit.builder().root(gate(LogicGate.AND)
                                         .input(filter(2))
                                         .input(gate(LogicGate.XOR).input(filter(0).counter(exactly(2))).input(filter(1))))),
                bpattern, cpattern, dpattern);
        LogicGate xorGate = seq0.getGates()[0];
        LogicGate andGate = seq0.getGates()[1];
        ConditionalSignalCounter twoBs = xorGate.getInputCounters()[0];
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        session.insert(new CEvent(0, "c"));
        assertThat(memory.isLogicGateMatched(xorGate)).as("C alone matches the XOR").isTrue();
        assertThat(memory.getLogicGateMemory()[andGate.getGateIndex()]).as("the XOR's bit in the AND").isEqualTo(0b10L);

        session.insert(new BEvent(0, "b"));
        assertThat(memory.getCounterMemories()[0]).isEqualTo(1);
        assertThat(memory.getLogicGateMemory()[xorGate.getGateIndex()]).as("the first B does not reach the XOR").isEqualTo(0b10L);

        session.insert(new BEvent(1, "b"));
        assertThat(memory.isCounterMatched(twoBs)).isTrue();
        assertThat(memory.getLogicGateMemory()[xorGate.getGateIndex()]).as("the second B sets the XOR's B input").isEqualTo(0b11L);
        assertThat(memory.isLogicGateMatched(xorGate)).as("two inputs: the XOR reverts").isFalse();
        assertThat(memory.getLogicGateMemory()[andGate.getGateIndex()]).as("the reversion cleared the XOR's bit").isZero();
        // the XOR reverted and did not propagate, so resetPrior did not zero the count, and reversion does not decrement it
        assertThat(memory.getCounterMemories()[0]).isEqualTo(2);
        assertThat(memory.getStep()).isZero();

        session.insert(new BEvent(2, "b"));
        assertThat(memory.getStep()).as("failed: terminal step").isEqualTo(1);
        assertThat(sequencerMemory.getStackDepth()).as("failed, not completed").isZero();
        assertThat(session.fireAllRules()).isZero();
        assertThat(nodeMemory.getActiveFilterMask()).as("no adapter registered").containsOnly(0L);
    }

    private static GateSpec gateWithCountedInputs(int inputs) {
        GateSpec gate = gate(LogicGate.AND);
        for (int i = 0; i < inputs; i++) {
            gate.input(filter(i).counter(ANY));
        }
        return gate;
    }

    private void install(Sequence.Builder sequence, Pattern... filters) {
        seq0 = sequence.filters(filters).build();
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
    }

    /** True for a BEvent whose key is the key of the A of the left tuple. */
    private static final class KeyOfAnchorConstraint extends MutableTypeConstraint<ContextEntry> {
        @Override
        public Declaration[] getRequiredDeclarations() {
            return new Declaration[]{new Declaration()};   // not empty: the filter tests each left tuple
        }

        @Override
        public void replaceDeclaration(Declaration oldDecl, Declaration newDecl) {
        }

        @Override
        public MutableTypeConstraint clone() {
            return new KeyOfAnchorConstraint();
        }

        @Override
        public boolean isTemporal() {
            return false;
        }

        @Override
        public boolean isAllowed(FactHandle handle, ValueResolver valueResolver) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean isAllowedCachedLeft(ContextEntry context, FactHandle handle) {
            A anchor = (A) ((AnchorContext) context).tuple.getFactHandle().getObject();
            return anchor.getObject().equals(((BEvent) handle.getObject()).getObject());
        }

        @Override
        public boolean isAllowedCachedRight(BaseTuple tuple, ContextEntry context) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ContextEntry createContext() {
            return new AnchorContext();
        }
    }

    private static final class AnchorContext implements ContextEntry {
        private BaseTuple tuple;

        @Override
        public void updateFromTuple(ValueResolver valueResolver, BaseTuple tuple) {
            this.tuple = tuple;
        }

        @Override
        public void resetTuple() {
            tuple = null;
        }

        @Override
        public void updateFromFactHandle(ValueResolver valueResolver, FactHandle handle) {
        }

        @Override
        public void resetFactHandle() {
        }

        @Override
        public ContextEntry getNext() {
            return null;
        }

        @Override
        public void setNext(ContextEntry entry) {
        }

        @Override
        public void writeExternal(ObjectOutput out) {
        }

        @Override
        public void readExternal(ObjectInput in) {
        }
    }
}
