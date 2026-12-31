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

import java.util.stream.Stream;

import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.LongBiPredicate;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class GatesTest {

    // AND gate: matched when current == allMatched (all bits set)
    @Test
    public void testAndAllSet() {
        assertThat(Gates.and(0b111L, 0b111L)).isTrue();
        assertThat(Gates.and(0b110L, 0b111L)).isFalse();
    }

    // OR gate: matched when at least one bit of allMatched is set in current
    @Test
    public void testOrBasic() {
        assertThat(Gates.or(0b001L, 0b111L)).isTrue();
        assertThat(Gates.or(0b100L, 0b111L)).isTrue();
        assertThat(Gates.or(0b000L, 0b111L)).isFalse();
    }

    @Test
    public void testOrBit63() {
        long bit63 = Long.MIN_VALUE; // 0x8000_0000_0000_0000 — only sign bit set
        // OR gate: allMatched = bit63, current = bit63 → should match
        assertThat(Gates.or(bit63, bit63)).isTrue();
    }

    @Test
    public void testLogicGateTooManyInputsThrows() {
        assertThatThrownBy(() -> gateOf(65, 0).function((a, b) -> a == b).build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("64");
    }

    @Test
    public void testLogicGateExactly64InputsAllowed() {
        // 32 signal adapters + 32 input gates = 64 total — should not throw.
        gateOf(32, 32).function((a, b) -> a == b).build();
    }
    // XOR: true when exactly one bit of allMatched is set in currentMatched.
    @Test
    public void testXorNoneMatched() {
        assertThat(Gates.xor(0b00L, 0b11L)).isFalse();
    }

    @Test
    public void testXorOneMatchedLow() {
        assertThat(Gates.xor(0b01L, 0b11L)).isTrue();
    }

    @Test
    public void testXorOneMatchedHigh() {
        assertThat(Gates.xor(0b10L, 0b11L)).isTrue();
    }

    @Test
    public void testXorBothMatched() {
        assertThat(Gates.xor(0b11L, 0b11L)).isFalse();
    }

    @Test
    public void testXorThreeInputsExactlyOne() {
        assertThat(Gates.xor(0b001L, 0b111L)).isTrue();
        assertThat(Gates.xor(0b010L, 0b111L)).isTrue();
        assertThat(Gates.xor(0b100L, 0b111L)).isTrue();
        assertThat(Gates.xor(0b011L, 0b111L)).isFalse();
        assertThat(Gates.xor(0b111L, 0b111L)).isFalse();
    }

    @Test
    public void testXnorTruthTable() {
        // 2 inputs: allMatched = 0b11L
        assertThat(Gates.xnor(0b00L, 0b11L)).isTrue();  // none matched
        assertThat(Gates.xnor(0b01L, 0b11L)).isFalse(); // exactly one matched
        assertThat(Gates.xnor(0b10L, 0b11L)).isFalse(); // exactly one matched
        assertThat(Gates.xnor(0b11L, 0b11L)).isTrue();  // all matched

        // 3 inputs: allMatched = 0b111L
        assertThat(Gates.xnor(0b000L, 0b111L)).isTrue();  // none
        assertThat(Gates.xnor(0b001L, 0b111L)).isFalse(); // exactly one
        assertThat(Gates.xnor(0b010L, 0b111L)).isFalse(); // exactly one
        assertThat(Gates.xnor(0b100L, 0b111L)).isFalse(); // exactly one
        assertThat(Gates.xnor(0b011L, 0b111L)).isFalse(); // exactly two
        assertThat(Gates.xnor(0b111L, 0b111L)).isTrue();  // all
    }

    // Plan 1.3 truth table; nand's (a & b) != b assumes allMatched is non-zero, i.e. the gate has an input
    static Stream<Arguments> norNandTruthTable() {
        return Stream.of(
                Arguments.of("1 input, none matched",      0b0L,           0b1L,  true,  true),
                Arguments.of("1 input, matched",           0b1L,           0b1L,  false, false),
                Arguments.of("2 inputs, none matched",     0b00L,          0b11L, true,  true),
                Arguments.of("2 inputs, low matched",      0b01L,          0b11L, false, true),
                Arguments.of("2 inputs, high matched",     0b10L,          0b11L, false, true),
                Arguments.of("2 inputs, both matched",     0b11L,          0b11L, false, false),
                Arguments.of("64 inputs, none matched",    0L,             -1L,   true,  true),
                Arguments.of("64 inputs, bit 0 only",      1L,             -1L,   false, true),
                Arguments.of("64 inputs, bit 63 only",     Long.MIN_VALUE, -1L,   false, true),
                Arguments.of("64 inputs, all matched",     -1L,            -1L,   false, false));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("norNandTruthTable")
    public void norIsTrueOnlyWhenNoInputMatched(String inputs, long matched, long allMatched, boolean nor, boolean nand) {
        assertThat(Gates.nor(matched, allMatched)).isEqualTo(nor);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("norNandTruthTable")
    public void nandIsTrueUnlessEveryInputMatched(String inputs, long matched, long allMatched, boolean nor, boolean nand) {
        assertThat(Gates.nand(matched, allMatched)).isEqualTo(nand);
    }

    // Each built-in op beside the Gates function it must agree with (Plan 6.20)
    static Stream<Arguments> opsAndTheirReferenceFunctions() {
        return Stream.of(
                Arguments.of("AND",  LogicGate.AND,  (LongBiPredicate) Gates::and),
                Arguments.of("OR",   LogicGate.OR,   (LongBiPredicate) Gates::or),
                Arguments.of("XOR",  LogicGate.XOR,  (LongBiPredicate) Gates::xor),
                Arguments.of("XNOR", LogicGate.XNOR, (LongBiPredicate) Gates::xnor),
                Arguments.of("NOR",  LogicGate.NOR,  (LongBiPredicate) Gates::nor),
                Arguments.of("NAND", LogicGate.NAND, (LongBiPredicate) Gates::nand));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("opsAndTheirReferenceFunctions")
    public void opSwitchAgreesWithGatesFunctionForEveryInputOfAThreeInputGate(String name, int op, LongBiPredicate reference) {
        LogicGate threeInputGate = gateOf(3, 0).function(op).build();
        long allMatched = 0b111L;

        for (long current = 0L; current <= allMatched; current++) {
            assertThat(threeInputGate.matches(current))
                    .as("%s on inputs %s", name, Long.toBinaryString(current))
                    .isEqualTo(reference.test(current, allMatched));
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("opsAndTheirReferenceFunctions")
    public void opSwitchAgreesWithGatesFunctionAtTheEdgesOfASixtyFourInputGate(String name, int op, LongBiPredicate reference) {
        // 32 signal adapters + 32 input gates: allMatched is every bit of the long, -1L
        LogicGate sixtyFourInputGate = gateOf(32, 32).function(op).build();
        long allMatched = -1L;

        for (long current : new long[]{0L, 1L, Long.MIN_VALUE, Long.MAX_VALUE, -1L}) {
            assertThat(sixtyFourInputGate.matches(current))
                    .as("%s on inputs %s", name, Long.toHexString(current))
                    .isEqualTo(reference.test(current, allMatched));
        }
    }

    @Test
    public void gateBuiltWithAPredicateIsCustomAndEvaluatesItsPredicate() {
        // true only for inputs 1 and 3 of 3 together, which no built-in op computes
        LogicGate customGate = gateOf(3, 0).function((current, all) -> current == 0b101L).build();

        assertThat(customGate.matches(0b101L)).isTrue();
        assertThat(customGate.matches(0b111L)).isFalse();
        assertThat(customGate.matches(0b001L)).isFalse();
    }

    @Test
    public void opOfABuiltGateMayNotBeCustomOrOutOfRange() {
        for (int op : new int[]{LogicGate.CUSTOM, -1, LogicGate.CUSTOM + 1}) {
            assertThatThrownBy(() -> gateOf(1, 0).function(op).build())
                    .as("op %d", op)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("got op " + op);
            assertThatThrownBy(() -> gateOf(1, 0).function(op).revertable().build())
                    .as("op %d with statusCanRevert", op)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("got op " + op);
        }
    }

    private static LogicGate.Builder gateOf(int filterInputs, int inputGates) {
        LogicGate.Builder gate = LogicGate.builder(0).inputGates(inputGates).output(TerminatingSignalProcessor.get());
        for (int i = 0; i < filterInputs; i++) {
            gate.filterBinding(i, i);
        }
        return gate;
    }
}
