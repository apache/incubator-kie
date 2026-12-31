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

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.SignalAdapter;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.LongBiPredicate;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGateOutputSignalProcessor;
import org.drools.base.reteoo.sequencing.signalprocessors.SignalIndex;
import org.drools.base.reteoo.sequencing.signalprocessors.SignalProcessor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

public class PhreakSequencerOutputFanOutTest {

    private static final int CHILD_GATE = 0;

    @Test
    public void oneOutputFeedingTwoParentGatesSetsItsBitInEachAndClearParentBitClearsBoth() {
        // child gate 0 (one adapter input) → one output → bit 1 of AND gate 1 and bit 2 of AND gate 2;
        // each parent has two inputs, so one bit does not match it
        SequenceMemory memory = memoryForGates(3);
        List<Integer> propagated = new ArrayList<>();
        LogicGate leftParent  = parent(Gates::and, 1, 2, propagated);
        LogicGate rightParent = parent(Gates::and, 2, 2, propagated);
        LogicGateOutputSignalProcessor output = new LogicGateOutputSignalProcessor(SignalIndex.of(leftParent, 1),
                                                                                   SignalIndex.of(rightParent, 2));
        LogicGate child = child(output);
        assignMatchedBits(child, leftParent, rightParent);

        child.consume(1, memory, null);

        assertThat(memory.getLogicGateMemory()[1]).isEqualTo(0b01L);
        assertThat(memory.getLogicGateMemory()[2]).isEqualTo(0b10L);
        assertThat(memory.isLogicGateMatched(leftParent)).isFalse();
        assertThat(memory.isLogicGateMatched(rightParent)).isFalse();
        assertThat(propagated).isEmpty();

        output.clearParentBit(memory, null);

        assertThat(memory.getLogicGateMemory()[1]).isZero();
        assertThat(memory.getLogicGateMemory()[2]).isZero();
        assertThat(propagated).isEmpty();
    }

    @Test
    public void outputWithTwoTargetsDeliversToItsLastConstructorArgumentFirst() {
        assertThat(consumeOrder(2)).containsExactly(2, 1);
    }

    @Test
    public void outputWithFiveTargetsDeliversToItsLastConstructorArgumentFirst() {
        assertThat(consumeOrder(5)).containsExactly(5, 4, 3, 2, 1);
    }

    @ParameterizedTest(name = "{0} targets")
    @ValueSource(ints = {1, 2, 3, 4, 5, 6})
    public void everyUnrolledCountAndTheLoopDeliverLastToFirst(int targets) {
        assertThat(consumeOrder(targets)).containsExactlyElementsOf(lastToFirst(targets));
    }

    @ParameterizedTest(name = "{0} targets")
    @ValueSource(ints = {1, 2, 3, 4, 5, 6})
    public void everyUnrolledCountAndTheLoopClearParentBitsLastToFirst(int targets) {
        // NOR parents with one input: the delivered bit unmatches each, clearing it matches and propagates
        SequenceMemory memory = memoryForGates(targets + 1);
        List<Integer> propagated = new ArrayList<>();
        LogicGate[] parents = parents(Gates::nor, targets, propagated);
        LogicGateOutputSignalProcessor output = fanOut(parents);
        LogicGate child = child(output);
        assignMatchedBits(child, parents);

        child.consume(1, memory, null);
        for (int gate = 1; gate <= targets; gate++) {
            assertThat(memory.getLogicGateMemory()[gate]).as("parent gate %d", gate).isEqualTo(1L);
        }
        assertThat(propagated).isEmpty();

        output.clearParentBit(memory, null);

        assertThat(propagated).containsExactlyElementsOf(lastToFirst(targets));
        // a parent without statusCanRevert resets its own register when it propagates
        for (int gate = 1; gate <= targets; gate++) {
            assertThat(memory.getLogicGateMemory()[gate]).as("parent gate %d", gate).isZero();
            assertThat(memory.isLogicGateMatched(parents[gate - 1])).as("parent gate %d", gate).isFalse();
        }
    }

    private static List<Integer> consumeOrder(int targets) {
        SequenceMemory memory = memoryForGates(targets + 1);
        List<Integer> propagated = new ArrayList<>();
        LogicGate[] parents = parents(Gates::or, targets, propagated);
        LogicGate child = child(fanOut(parents));
        assignMatchedBits(child, parents);

        child.consume(1, memory, null);

        return propagated;
    }

    private static LogicGate[] parents(LongBiPredicate predicate, int targets, List<Integer> propagated) {
        LogicGate[] parents = new LogicGate[targets];
        for (int i = 0; i < targets; i++) {
            parents[i] = parent(predicate, i + 1, 1, propagated);
        }
        return parents;
    }

    private static LogicGateOutputSignalProcessor fanOut(LogicGate[] parents) {
        SignalIndex[] signalIndexes = new SignalIndex[parents.length];
        for (int i = 0; i < parents.length; i++) {
            signalIndexes[i] = SignalIndex.of(parents[i], 1);
        }
        return new LogicGateOutputSignalProcessor(signalIndexes);
    }

    // Reflection: only a circuit assigns the bits, and its builder allows a recording output on the root alone.
    // Without a bit, isLogicGateMatched is false for a gate whatever the gate does.
    private static void assignMatchedBits(LogicGate child, LogicGate... parents) {
        try {
            Method assignMatchedBit = LogicGate.class.getDeclaredMethod("assignMatchedBit", long.class);
            assignMatchedBit.setAccessible(true);
            assignMatchedBit.invoke(child, 1L);
            for (int i = 0; i < parents.length; i++) {
                assignMatchedBit.invoke(parents[i], 1L << (i + 1));
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static LogicGate parent(LongBiPredicate predicate,
                                    int gateIndex, int inputs, List<Integer> propagated) {
        return LogicGate.builder(gateIndex)
                        .function(predicate)
                        .inputGates(inputs)
                        .output(new RecordingOutput(gateIndex, propagated))
                        .build();
    }

    private static LogicGate child(LogicGateOutputSignalProcessor output) {
        return LogicGate.builder(CHILD_GATE).function(Gates::and).filterBinding(0, 0).output(output).build();
    }

    private static SequenceMemory memoryForGates(int gates) {
        return new SequenceMemory(null, null, null, new SignalAdapter[1], new long[gates], new long[0]);
    }

    private static List<Integer> lastToFirst(int targets) {
        return IntStream.iterate(targets, gate -> gate - 1).limit(targets).boxed().toList();
    }

    private static final class RecordingOutput extends SignalProcessor {
        private final int           gateIndex;
        private final List<Integer> propagated;

        RecordingOutput(int gateIndex, List<Integer> propagated) {
            this.gateIndex  = gateIndex;
            this.propagated = propagated;
        }

        @Override
        public void consume(SequenceMemory memory, ValueResolver valueResolver) {
            propagated.add(gateIndex);
        }

        @Override
        public void consume(long signalBitMask, SequenceMemory memory, ValueResolver valueResolver) {
            throw new UnsupportedOperationException();
        }

        @Override
        protected void reset(SequenceMemory memory, ValueResolver valueResolver) {
        }
    }
}
