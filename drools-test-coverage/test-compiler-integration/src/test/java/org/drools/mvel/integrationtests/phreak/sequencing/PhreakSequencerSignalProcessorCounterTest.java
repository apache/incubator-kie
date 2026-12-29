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
import java.util.function.LongPredicate;

import org.drools.base.base.ClassObjectType;
import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.BaseTuple;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.ConditionalSignalCounter;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGateOutputSignalProcessor;
import org.drools.base.reteoo.sequencing.signalprocessors.SignalIndex;
import org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor;
import org.drools.base.reteoo.sequencing.steps.Step;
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

public class PhreakSequencerSignalProcessorCounterTest extends AbstractPhreakSequencerSubsequenceTest {

    @BeforeEach
    public void setup() {
        initKBaseWithEmptyRule();
    }

    // ---- ported from the original (5fd8820e67c) ----

    @Test
    public void testEventCountEqual() {
        LogicGate gate1 = new LogicGate((inputMask, sourceMask) -> Gates.and(inputMask, sourceMask),0,
                                        new int[] {0}, // B
                                        new int[] {0},
                                        0);

        gate1.setOutput(TerminatingSignalProcessor.get());

        ConditionalSignalCounter counter = new ConditionalSignalCounter(0, 1L << 0, c -> c == 3);
        counter.setOutput(gate1);
        gate1.setInputCounters(new ConditionalSignalCounter[] {counter});

        LogicCircuit circuit1 = new LogicCircuit(gate1);

        Sequence seq = new Sequence(0, Step.of(circuit1));
        seq.setFilters(new Pattern[]{bpattern, cpattern});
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
        LogicGate gate1 = new LogicGate((inputMask, sourceMask) -> Gates.and(inputMask, sourceMask),0,
                                        new int[] {0, 1}, // B, C
                                        new int[] {0, 1},
                                        0);

        gate1.setOutput(TerminatingSignalProcessor.get());

        ConditionalSignalCounter counter = new ConditionalSignalCounter(0, 1L << 0, c -> c < 3);
        counter.setOutput(gate1);
        gate1.setInputCounters(new ConditionalSignalCounter[] {counter, null});

        LogicCircuit circuit1 = new LogicCircuit(gate1);

        Sequence seq = new Sequence(0, Step.of(circuit1));
        seq.setFilters(new Pattern[]{bpattern, cpattern});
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
        LogicGate gate1 = new LogicGate((inputMask, sourceMask) -> Gates.and(inputMask, sourceMask),0,
                                        new int[] {0, 1}, // B, C
                                        new int[] {0, 1},
                                        0);

        gate1.setOutput(TerminatingSignalProcessor.get());

        ConditionalSignalCounter counter = new ConditionalSignalCounter(0, 1L << 0, c -> c > 1 && c < 3);
        counter.setOutput(gate1);
        gate1.setInputCounters(new ConditionalSignalCounter[] {counter, null});

        LogicCircuit circuit1 = new LogicCircuit(gate1);

        Sequence seq = new Sequence(0, Step.of(circuit1));
        seq.setFilters(new Pattern[]{bpattern, cpattern});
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
        LogicGate gate1 = new LogicGate((inputMask, sourceMask) -> Gates.and(inputMask, sourceMask),0,
                                        new int[] {0, 1}, // B, C
                                        new int[] {0, 1},
                                        0);

        ConditionalSignalCounter counter = new ConditionalSignalCounter(0, 1L << 0, c -> c == 3);
        counter.setOutput(TerminatingSignalProcessor.get());
        gate1.setOutput(counter);

        LogicCircuit circuit1 = new LogicCircuit(gate1);

        Sequence seq = new Sequence(0, Step.of(circuit1));
        seq.setFilters(new Pattern[]{bpattern, cpattern});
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
        LogicGate gate1 = new LogicGate((inputMask, sourceMask) -> Gates.and(inputMask, sourceMask),0,
                                        new int[] {0, 1}, // B and C
                                        new int[] {0, 1}, // Each SignalAdapter must be in a unique index  for the Sequence
                                        0);

        LogicGate gate2 = new LogicGate((inputMask, sourceMask) -> Gates.and(inputMask, sourceMask),1,
                                        new int[] {2}, // D
                                        new int[] {2}, // D
                                        1);

        ConditionalSignalCounter counter1 = new ConditionalSignalCounter(0, 1L << 0, c -> c == 2);
        counter1.setOutput(new LogicGateOutputSignalProcessor(SignalIndex.of(gate2, 2)));
        gate1.setOutput(counter1);
        gate2.setInputGates(gate1);

        ConditionalSignalCounter counter2 = new ConditionalSignalCounter(1, 1L << 1, c -> c == 2);
        counter2.setOutput(TerminatingSignalProcessor.get());
        gate2.setOutput(counter2);

        LogicCircuit circuit1 = new LogicCircuit(gate1, gate2);

        Sequence seq = new Sequence(0, Step.of(circuit1));
        seq.setFilters(new Pattern[]{bpattern, cpattern, dpattern});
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
        LogicGate bAndCGate = new LogicGate(LogicGate.AND, 0, new int[]{0, 1}, new int[]{0, 1}, 0);
        ConditionalSignalCounter twoBs = inputCounter(bAndCGate, 0, 1L, exactly(2));
        bAndCGate.setInputCounters(new ConditionalSignalCounter[]{twoBs, null});
        bAndCGate.setOutput(TerminatingSignalProcessor.get());
        install(new Sequence(0, Step.of(new LogicCircuit(bAndCGate))), bpattern, cpattern);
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
        LogicGate bAndCGate = new LogicGate(LogicGate.AND, 0, new int[]{0, 1}, new int[]{0, 1}, 0);
        ConditionalSignalCounter twoBs = inputCounter(bAndCGate, 0, 1L, atLeast(2));
        bAndCGate.setInputCounters(new ConditionalSignalCounter[]{twoBs, null});
        bAndCGate.setOutput(TerminatingSignalProcessor.get());
        install(new Sequence(0, Step.of(new LogicCircuit(bAndCGate))), bpattern, cpattern);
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
        LogicGate bAndCGate = new LogicGate(LogicGate.AND, 0, new int[]{0, 1}, new int[]{0, 1}, 0);
        ConditionalSignalCounter twoBs = inputCounter(bAndCGate, 0, 1L, atLeast(2));
        ConditionalSignalCounter anyC = inputCounter(bAndCGate, 1, 1L << 1, ANY);
        bAndCGate.setInputCounters(new ConditionalSignalCounter[]{twoBs, anyC});
        bAndCGate.setOutput(TerminatingSignalProcessor.get());
        install(new Sequence(0, Step.of(new LogicCircuit(bAndCGate))), bpattern, cpattern);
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
        LogicGate bAndCGate = new LogicGate(LogicGate.AND, 0, new int[]{0, 1}, new int[]{0, 1}, 0);
        ConditionalSignalCounter twoBs = inputCounter(bAndCGate, 0, 1L, atLeast(2));
        bAndCGate.setInputCounters(new ConditionalSignalCounter[]{twoBs, null});
        bAndCGate.setOutput(TerminatingSignalProcessor.get());
        install(new Sequence(0, Step.of(new LogicCircuit(bAndCGate))), bOfAnchorPattern, cpattern);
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
        LogicGate bLeaf = new LogicGate(LogicGate.AND, 0, new int[]{0}, new int[]{0}, 0);
        LogicGate cLeaf = new LogicGate(LogicGate.AND, 1, new int[]{1}, new int[]{1}, 0);
        LogicGate andGate = new LogicGate(LogicGate.AND, 2, new int[0], new int[0], 2);
        ConditionalSignalCounter twoBs = inputCounter(bLeaf, 0, 1L, exactly(2));
        bLeaf.setInputCounters(new ConditionalSignalCounter[]{twoBs});
        andGate.setInputGates(bLeaf, cLeaf);
        bLeaf.setOutput(new LogicGateOutputSignalProcessor(SignalIndex.of(andGate, 1)));
        cLeaf.setOutput(new LogicGateOutputSignalProcessor(SignalIndex.of(andGate, 2)));
        andGate.setOutput(TerminatingSignalProcessor.get());
        install(new Sequence(0, Step.of(new LogicCircuit(bLeaf, cLeaf, andGate))), bpattern, cpattern);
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
        LogicGate stepZeroGate = new LogicGate(LogicGate.AND, 0, new int[]{0}, new int[]{0}, 0);
        stepZeroGate.setInputCounters(new ConditionalSignalCounter[]{inputCounter(stepZeroGate, 0, 1L, atLeast(2))});
        stepZeroGate.setOutput(TerminatingSignalProcessor.get());
        LogicGate stepOneGate = new LogicGate(LogicGate.AND, 1, new int[]{0}, new int[]{1}, 0);
        stepOneGate.setInputCounters(new ConditionalSignalCounter[]{inputCounter(stepOneGate, 1, 1L, atLeast(2))});
        stepOneGate.setOutput(TerminatingSignalProcessor.get());
        install(new Sequence(0, Step.of(new LogicCircuit(stepZeroGate)), Step.of(new LogicCircuit(stepOneGate))), bpattern);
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
        LogicGate gate = gateWithCountedInputs(64);
        gate.setOutput(new ConditionalSignalCounter(64, 1L << 63, ANY));

        assertThatThrownBy(() -> new LogicCircuit(gate))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("LogicCircuit: supports at most 64 counters; got 65");
        assertThat(gate.getMatchedBit()).as("rejected before any bit is assigned").isZero();
    }

    @Test
    public void circuitWithSixtyFourCountersInBothPositionsIsAccepted() {
        LogicGate gate = gateWithCountedInputs(63);
        gate.setOutput(new ConditionalSignalCounter(63, 1L << 63, ANY));

        new LogicCircuit(gate);

        assertThat(gate.getMatchedBit()).isEqualTo(1L);
    }

    @Test
    public void inputCounterArrayThatIsNotOnePerFilterInputIsRejected() {
        LogicGate bAndCGate = new LogicGate(LogicGate.AND, 0, new int[]{0, 1}, new int[]{0, 1}, 0);
        ConditionalSignalCounter counter = inputCounter(bAndCGate, 0, 1L, ANY);

        assertThatThrownBy(() -> bAndCGate.setInputCounters(new ConditionalSignalCounter[]{counter}))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("LogicGate 0 has 2 filter inputs; got 1 input counters");
        assertThat(bAndCGate.getInputCounters()).isEmpty();
    }

    @Test
    public void countedInputOfARevertingXorKeepsItsCountThroughTheReversionAndFailsTheSequenceOnTheThirdEvent() {
        // 1-step sequence, and(xor(B, C), D): a revertable XOR gate over filter 0 (B, counted by exactly(2)) and
        // filter 1 (C), feeding bit 2 of an AND gate whose bit 1 is filter 2 (D), which never arrives
        LogicGate xorGate = new LogicGate(LogicGate.XOR, 0, new int[]{0, 1}, new int[]{0, 1}, 0, true);
        LogicGate andGate = new LogicGate(LogicGate.AND, 1, new int[]{2}, new int[]{2}, 1);
        ConditionalSignalCounter twoBs = inputCounter(xorGate, 0, 1L, exactly(2));
        xorGate.setInputCounters(new ConditionalSignalCounter[]{twoBs, null});
        xorGate.setOutput(new LogicGateOutputSignalProcessor(SignalIndex.of(andGate, 2)));
        andGate.setInputGates(xorGate);
        andGate.setOutput(TerminatingSignalProcessor.get());
        install(new Sequence(0, Step.of(new LogicCircuit(xorGate, andGate))), bpattern, cpattern, dpattern);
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

    private static ConditionalSignalCounter inputCounter(LogicGate gate, int counterIndex, long matchedBit,
                                                         LongPredicate constraint) {
        ConditionalSignalCounter counter = new ConditionalSignalCounter(counterIndex, matchedBit, constraint);
        counter.setOutput(gate);
        return counter;
    }

    private static LogicGate gateWithCountedInputs(int inputs) {
        int[] filterIndexes = new int[inputs];
        ConditionalSignalCounter[] counters = new ConditionalSignalCounter[inputs];
        for (int i = 0; i < inputs; i++) {
            filterIndexes[i] = i;
        }
        LogicGate gate = new LogicGate(LogicGate.AND, 0, filterIndexes, filterIndexes.clone(), 0);
        for (int i = 0; i < inputs; i++) {
            counters[i] = inputCounter(gate, i, 1L << i, ANY);
        }
        gate.setInputCounters(counters);
        return gate;
    }

    private void install(Sequence sequence, Pattern... filters) {
        seq0 = sequence;
        seq0.setFilters(filters);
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
