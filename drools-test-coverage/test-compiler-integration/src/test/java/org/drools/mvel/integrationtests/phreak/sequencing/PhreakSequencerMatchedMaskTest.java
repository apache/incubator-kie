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

import org.drools.base.reteoo.SignalAdapter;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.GateSpec;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.VetoSignalProcessor;
import org.drools.base.rule.Pattern;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.filter;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.gate;

public class PhreakSequencerMatchedMaskTest extends AbstractPhreakSequencerSubsequenceTest {

    @Test
    public void oneOfThatRevertsRestartsTheSequenceSoTheLaterPatternDoesNotAdvanceIt() {
        // One step, and(oneOf(B, C), D), wired as KiePackagesBuilder wires it:
        //   bLeaf (filter 0) and cLeaf (filter 1) → XOR gate, statusCanRevert, reversion output VetoSignalProcessor
        //   XOR gate and dLeaf (filter 2) → AND gate, statusCanRevert because its XOR input can revert → terminates
        initKBaseWithEmptyRule();
        GateSpec oneOfBAndC = gate(LogicGate.XOR)
                .input(gate(LogicGate.AND).input(filter(0)))
                .input(gate(LogicGate.AND).input(filter(1)))
                .reversionOutput(VetoSignalProcessor.get());
        install(Sequence.builder(0).step(LogicCircuit.builder().root(gate(LogicGate.AND).input(oneOfBAndC).input(gate(LogicGate.AND).input(filter(2))))),
                bpattern, cpattern, dpattern);
        LogicGate xorGate = seq0.getGates()[2];
        LogicGate andGate = seq0.getGates()[4];
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        session.insert(new BEvent(0, "b"));
        assertThat(session.fireAllRules()).isZero();
        // the XOR gate's bit survives the reset of its inputs when it propagates
        assertThat(memory.isLogicGateMatched(xorGate)).isTrue();
        assertThat(memory.getLogicGateMemory()[andGate.getGateIndex()]).isEqualTo(0b01L);

        session.insert(new CEvent(0, "c"));
        assertThat(session.fireAllRules()).isZero();
        // the XOR gate reverted and vetoed: the restart deactivated and reactivated step 0, clearing every register
        assertThat(memory.getStep()).isZero();
        assertThat(memory.isLogicGateMatched(xorGate)).isFalse();
        assertThat(memory.getLogicGateMemory()).containsOnly(0L);

        session.insert(new DEvent(0, "d"));
        assertThat(session.fireAllRules()).isZero();
        assertThat(memory.getStep()).isZero();
        assertThat(memory.getLogicGateMemory()[andGate.getGateIndex()]).isEqualTo(0b10L);
        assertThat(memory.isLogicGateMatched(andGate)).isFalse();
    }

    @Test
    public void circuitOfSixtyFiveGatesIsRejected() {
        LogicCircuit.Builder circuit = circuitOf(Long.SIZE + 1);

        assertThatThrownBy(circuit::build)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("LogicCircuit: supports at most 64 gates; got 65");
    }

    @Test
    public void circuitOfSixtyFourGatesGivesEachGateItsPositionAsItsBitUpToTheSignBit() {
        LogicGate[] gates = gates(Long.SIZE);

        assertThat(gates).hasSize(Long.SIZE);
        for (int i = 0; i < gates.length; i++) {
            assertThat(gates[i].getMatchedBit()).as("gate at position %d", i).isEqualTo(1L << i);
        }
        assertThat(gates[63].getMatchedBit()).isEqualTo(Long.MIN_VALUE);
    }

    @Test
    public void sequenceOfOneHundredGatesOverFiftyStepsRunsToCompletion() {
        // 50 steps, each a circuit of two gates: a leaf on filter 0 (B) → a one-input AND gate → terminates.
        // Gate indexes run 0..99 across the sequence; the matched bits are 1 and 2 in every step.
        initKBaseWithEmptyRule();
        int steps = 50;
        Sequence.Builder sequence = Sequence.builder(0);
        for (int step = 0; step < steps; step++) {
            sequence.step(LogicCircuit.builder().root(gate(LogicGate.AND).input(gate(LogicGate.AND).input(filter(0)))));
        }
        install(sequence, bpattern);
        LogicGate firstLeaf = seq0.getGates()[0];
        LogicGate leafOfStepForty = seq0.getGates()[80];
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        assertThat(seq0.getGates()).hasSize(100);
        assertThat(leafOfStepForty.getGateIndex()).isEqualTo(80);
        assertThat(leafOfStepForty.getMatchedBit()).isEqualTo(firstLeaf.getMatchedBit()).isEqualTo(1L);

        for (int event = 0; event < steps - 1; event++) {
            session.insert(new BEvent(event, "b"));
            assertThat(session.fireAllRules()).as("event %d", event).isZero();
            assertThat(memory.getStep()).as("event %d", event).isEqualTo(event + 1);
        }

        session.insert(new BEvent(steps - 1, "b"));
        assertThat(session.fireAllRules()).isEqualTo(1);
        assertThat(memory.getStep()).isEqualTo(steps);
    }

    @Test
    public void gateMatchedInStepZeroIsNotReportedMatchedAfterTheStepAdvances() {
        // Step 0: a revertible OR gate on filter 0 (B), which keeps its bit when it propagates.
        // Step 1: an AND gate on filter 1 (C) at the same position in its circuit, so with the same bit.
        initKBaseWithEmptyRule();
        install(Sequence.builder(0)
                        .step(LogicCircuit.builder().root(gate(LogicGate.OR).input(filter(0)).revertable()))
                        .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(1)))),
                bpattern, cpattern);
        LogicGate stepZeroGate = seq0.getGates()[0];
        LogicGate stepOneGate = seq0.getGates()[1];
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);
        assertThat(stepOneGate.getMatchedBit()).isEqualTo(stepZeroGate.getMatchedBit());

        session.insert(new BEvent(0, "b"));
        assertThat(session.fireAllRules()).isZero();

        assertThat(memory.getStep()).isEqualTo(1);
        assertThat(memory.isLogicGateMatched(stepZeroGate)).isFalse();
        assertThat(memory.isLogicGateMatched(stepOneGate)).isFalse();

        // were the step 1 gate seen as matched already, its first match would not propagate
        session.insert(new CEvent(0, "c"));
        assertThat(session.fireAllRules()).isEqualTo(1);
        assertThat(memory.getStep()).isEqualTo(2);
    }

    @Test
    public void incrementStepClearsTheMatchedBitOfEveryGate() {
        LogicGate[] gates = gates(Long.SIZE);
        SequenceMemory memory = memoryForGates(gates.length);
        setAllMatched(memory, gates);

        memory.incrementStep();

        assertNoneMatched(memory, gates);
    }

    @Test
    public void setStepClearsTheMatchedBitOfEveryGate() {
        LogicGate[] gates = gates(Long.SIZE);
        SequenceMemory memory = memoryForGates(gates.length);
        setAllMatched(memory, gates);

        memory.setStep(0);

        assertNoneMatched(memory, gates);
    }

    @Test
    public void resetLogicGateMemoryClearsOnlyThatGatesBitAndRegister() {
        // the first and the last position of a full circuit: bit 0 and the sign bit
        LogicGate[] gates = gates(Long.SIZE);
        LogicGate first = gates[0];
        LogicGate last = gates[63];
        SequenceMemory memory = memoryForGates(gates.length);
        memory.setLogicGateMatched(first, true);
        memory.setLogicGateMatched(last, true);
        memory.getLogicGateMemory()[first.getGateIndex()] = 0b11L;
        memory.getLogicGateMemory()[last.getGateIndex()] = 0b11L;

        memory.resetLogicGateMemory(last);

        assertThat(memory.isLogicGateMatched(last)).isFalse();
        assertThat(memory.getLogicGateMemory()[last.getGateIndex()]).isZero();
        assertThat(memory.isLogicGateMatched(first)).isTrue();
        assertThat(memory.getLogicGateMemory()[first.getGateIndex()]).isEqualTo(0b11L);
    }

    @Test
    public void setLogicGateMatchedFalseClearsOnlyThatGate() {
        LogicGate[] gates = gates(3);
        SequenceMemory memory = memoryForGates(gates.length);
        setAllMatched(memory, gates);

        memory.setLogicGateMatched(gates[1], false);

        assertThat(memory.isLogicGateMatched(gates[0])).isTrue();
        assertThat(memory.isLogicGateMatched(gates[1])).isFalse();
        assertThat(memory.isLogicGateMatched(gates[2])).isTrue();
    }

    private void install(Sequence.Builder sequence, Pattern... filters) {
        seq0 = sequence.filters(filters).build();
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
    }

    private static LogicGate[] gates(int count) {
        return circuitOf(count).build().getGates();
    }

    // Unconnected gates, each on filter 0: every gate but the last is a veto gate, the last is the root.
    private static LogicCircuit.Builder circuitOf(int gates) {
        LogicCircuit.Builder circuit = LogicCircuit.builder();
        for (int i = 0; i < gates - 1; i++) {
            circuit.vetoGate(filter(0));
        }
        return circuit.root(gate(LogicGate.AND).input(filter(0)));
    }

    private static SequenceMemory memoryForGates(int gates) {
        return new SequenceMemory(null, null, null, new SignalAdapter[1], new long[gates], new long[0]);
    }

    private static void setAllMatched(SequenceMemory memory, LogicGate[] gates) {
        for (LogicGate gate : gates) {
            memory.setLogicGateMatched(gate, true);
        }
        for (LogicGate gate : gates) {
            assertThat(memory.isLogicGateMatched(gate)).isTrue();
        }
    }

    private static void assertNoneMatched(SequenceMemory memory, LogicGate[] gates) {
        for (int i = 0; i < gates.length; i++) {
            assertThat(memory.isLogicGateMatched(gates[i])).as("gate at position %d", i).isFalse();
        }
    }
}
