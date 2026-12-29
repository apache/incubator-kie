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

import java.lang.reflect.Field;
import java.util.function.LongPredicate;

import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.ConditionalSignalCounter;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.LongBiPredicate;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.PropagationTimer;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.TimeoutTimer;
import org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor;
import org.drools.base.reteoo.sequencing.signalprocessors.VetoSignalProcessor;
import org.drools.base.reteoo.sequencing.steps.Step;
import org.drools.base.rule.Pattern;
import org.drools.core.time.impl.DurationTimer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.drools.base.reteoo.sequencing.signalprocessors.ConditionalSignalCounter.exactly;

public class PhreakSequencerBuilderTest extends AbstractPhreakSequencerSubsequenceTest {

    // ---- invariant 1: the builder and the constructor with setters give the same gate ----

    @Test
    public void builtAndGateHasTheSameAccessorValuesAsTheConstructedOne() {
        // AND gate 3 over filter 0 (adapter 0) and filter 1 (adapter 1), terminating output
        LogicGate constructed = new LogicGate(LogicGate.AND, 3, new int[] {0, 1}, new int[] {0, 1}, 0);
        constructed.setOutput(TerminatingSignalProcessor.get());

        LogicGate built = LogicGate.builder(3)
                                   .function(LogicGate.AND)
                                   .filterBinding(0, 0)
                                   .filterBinding(1, 1)
                                   .output(TerminatingSignalProcessor.get())
                                   .build();

        assertSameGate(built, constructed);
        assertThat(built.getAllMatched()).isEqualTo(0b11L);
        assertThat(built.getReversionOutput()).isNull();
        assertThat(built.getPropagationTimer()).isNull();
        assertThat(built.getInputCounters()).as("no counter: the shared empty array").isSameAs(constructed.getInputCounters());
    }

    @Test
    public void builtGateWithTimerReversionOutputAndInputCounterHasTheSameAccessorValuesAsTheConstructedOne() {
        // AND gate 1 over filter 2 (adapter 4, counted: exactly 3), filter 5 (adapter 6) and one child gate;
        // timeout timer and veto reversion output
        PropagationTimer timer = new TimeoutTimer(new DurationTimer(5_000L));
        LongPredicate threeEvents = exactly(3);

        LogicGate constructed = new LogicGate(LogicGate.AND, 1, new int[] {2, 5}, new int[] {4, 6}, 1);
        constructed.setOutput(TerminatingSignalProcessor.get());
        constructed.setPropagationTimer(timer);
        constructed.setReversionOutput(VetoSignalProcessor.get());
        ConditionalSignalCounter wiredCounter = new ConditionalSignalCounter(7, 1L << 3, threeEvents);
        wiredCounter.setOutput(constructed);
        constructed.setInputCounters(new ConditionalSignalCounter[] {wiredCounter, null});

        LogicGate built = LogicGate.builder(1)
                                   .function(LogicGate.AND)
                                   .filterBinding(2, 4)
                                   .filterBinding(5, 6)
                                   .inputGates(1)
                                   .output(TerminatingSignalProcessor.get())
                                   .timer(timer)
                                   .reversionOutput(VetoSignalProcessor.get())
                                   .counter(0, 7, 1L << 3, threeEvents)
                                   .build();

        assertSameGate(built, constructed);
        assertThat(built.getAllMatched()).as("two filter bindings and one input gate").isEqualTo(0b111L);
        assertThat(built.getPropagationTimer()).isSameAs(timer);
        assertThat(built.getReversionOutput()).isSameAs(VetoSignalProcessor.get());
    }

    @Test
    public void filterBindingsTakeTheirBitsInCallOrder() {
        LogicGate gate = LogicGate.builder(0)
                                  .function(LogicGate.OR)
                                  .filterBinding(5, 1)
                                  .filterBinding(3, 0)
                                  .filterBinding(9, 2)
                                  .output(TerminatingSignalProcessor.get())
                                  .build();

        assertThat(gate.getFilterIndexes()).containsExactly(5, 3, 9);
        assertThat(gate.getSignalAdapterIndexes()).containsExactly(1, 0, 2);
    }

    @Test
    public void builtGateWithAnInputCounterCompletesItsStepOnTheThirdEvent() {
        // one-step sequence: AND gate 0 over filter 0 (B), counted: exactly 3 Bs
        initKBaseWithEmptyRule();
        LogicGate countedGate = LogicGate.builder(0)
                                         .function(LogicGate.AND)
                                         .filterBinding(0, 0)
                                         .counter(0, 0, 1L, exactly(3))
                                         .output(TerminatingSignalProcessor.get())
                                         .build();
        Sequence seq = new Sequence(0, Step.of(new LogicCircuit(countedGate)));
        seq.setFilters(new Pattern[] {bpattern, cpattern});
        rule.addSequence(seq);
        kbase.addPackage(pkg);

        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq);

        session.insert(new BEvent(0, "b"));
        session.insert(new BEvent(1, "b"));
        assertThat(memory.getCounterMemories()[0]).isEqualTo(2);
        assertThat(memory.getLogicGateMemory()[0]).as("count 2 is not 3: the gate sees nothing").isZero();
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0);

        session.insert(new BEvent(2, "b"));
        assertThat(getCurrentStep(sequencerMemory)).as("the third B is forwarded and completes the step").isEqualTo(-1);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    // ---- invariant 2: the input counters ----

    @Test
    public void inputCounterOutputIsItsGateAndTheArrayHasOneElementPerFilterBindingNullWhereNoneWasAsked() {
        // OR gate over three filters, counter 2 (matched bit 4) on the middle one only
        LogicGate gate = LogicGate.builder(0)
                                  .function(LogicGate.OR)
                                  .filterBinding(0, 0)
                                  .filterBinding(1, 1)
                                  .filterBinding(2, 2)
                                  .counter(1, 2, 1L << 2, exactly(2))
                                  .output(TerminatingSignalProcessor.get())
                                  .build();

        ConditionalSignalCounter[] counters = gate.getInputCounters();
        assertThat(counters).hasSize(3);
        assertThat(counters[0]).isNull();
        assertThat(counters[2]).isNull();
        assertThat(counters[1].getOutput()).isSameAs(gate);
        assertThat(counters[1].getCounterIndex()).isEqualTo(2);
        assertThat(counters[1].getMatchedBit()).isEqualTo(1L << 2);
    }

    @Test
    public void countersOnEveryInputEachGetTheirGateAsOutput() {
        LogicGate gate = LogicGate.builder(0)
                                  .function(LogicGate.AND)
                                  .filterBinding(0, 0)
                                  .filterBinding(1, 1)
                                  .counter(1, 1, 2L, exactly(1))
                                  .counter(0, 0, 1L, exactly(4))
                                  .output(TerminatingSignalProcessor.get())
                                  .build();

        ConditionalSignalCounter[] counters = gate.getInputCounters();
        assertThat(counters).hasSize(2);
        assertThat(counters[0].getCounterIndex()).as("placed by input, not by call order").isEqualTo(0);
        assertThat(counters[1].getCounterIndex()).isEqualTo(1);
        assertThat(counters[0].getOutput()).isSameAs(gate);
        assertThat(counters[1].getOutput()).isSameAs(gate);
    }

    // ---- invariant 3 and the validation rules ----

    @Test
    public void buildWithoutAFunctionIsRejected() {
        LogicGate.Builder builder = LogicGate.builder(0).filterBinding(0, 0).output(TerminatingSignalProcessor.get());

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("function");
    }

    @Test
    public void nullCustomFunctionIsRejected() {
        LogicGate.Builder builder = LogicGate.builder(0).function((LongBiPredicate) null)
                                             .filterBinding(0, 0).output(TerminatingSignalProcessor.get());

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("function");
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, LogicGate.CUSTOM, 7})
    public void opOutsideAndToNandIsRejected(int op) {
        LogicGate.Builder builder = LogicGate.builder(0).function(op).filterBinding(0, 0).output(TerminatingSignalProcessor.get());

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("op " + op);
    }

    @Test
    public void buildWithoutAnOutputIsRejected() {
        LogicGate.Builder builder = LogicGate.builder(0).function(LogicGate.AND).filterBinding(0, 0);

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("output");
    }

    @Test
    public void gateWithNoInputIsRejected() {
        LogicGate.Builder builder = LogicGate.builder(0).function(LogicGate.NOR).output(TerminatingSignalProcessor.get());

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("got 0");
    }

    @Test
    public void gateWith65InputsIsRejected() {
        LogicGate.Builder builder = gateWithFilterBindings(64).inputGates(1);

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("got 65");
    }

    @Test
    public void gateWith64InputsBuildsWithEveryBitInAllMatched() {
        LogicGate gate = gateWithFilterBindings(63).inputGates(1).build();

        assertThat(gate.getAllMatched()).isEqualTo(-1L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"gate", "filter", "adapter"})
    public void negativeIndexIsRejected(String index) {
        LogicGate.Builder builder = LogicGate.builder("gate".equals(index) ? -1 : 0)
                                             .function(LogicGate.AND)
                                             .filterBinding(0, 0)
                                             .filterBinding("filter".equals(index) ? -1 : 1, "adapter".equals(index) ? -1 : 1)
                                             .output(TerminatingSignalProcessor.get());

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("-1");
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 2})
    public void counterOnAnInputThatIsNotAFilterBindingIsRejected(int input) {
        // two filter bindings (inputs 0 and 1) and one child gate: input 2 is the child gate's bit, which a counter cannot take
        LogicGate.Builder builder = LogicGate.builder(0).function(LogicGate.AND)
                                             .filterBinding(0, 0).filterBinding(1, 1).inputGates(1)
                                             .counter(input, 0, 1L, exactly(2))
                                             .output(TerminatingSignalProcessor.get());

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("counter on input " + input);
    }

    @Test
    public void twoCountersOnOneInputAreRejected() {
        LogicGate.Builder builder = LogicGate.builder(0).function(LogicGate.AND)
                                             .filterBinding(0, 0).filterBinding(1, 1)
                                             .counter(1, 0, 1L, exactly(2))
                                             .counter(1, 1, 2L, exactly(3))
                                             .output(TerminatingSignalProcessor.get());

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("two counters on input 1");
    }

    @Test
    public void counterWithoutAConstraintIsRejected() {
        LogicGate.Builder builder = LogicGate.builder(0).function(LogicGate.AND)
                                             .filterBinding(0, 0)
                                             .counter(0, 0, 1L, null)
                                             .output(TerminatingSignalProcessor.get());

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("no constraint");
    }

    // ---- statusCanRevert ----

    @ParameterizedTest
    @ValueSource(ints = {LogicGate.XOR, LogicGate.XNOR, LogicGate.NOR, LogicGate.NAND})
    public void xorXnorNorAndNandGatesAreRevertable(int op) {
        assertThat(gateWithOneFilterBinding().function(op).build().isStatusCanRevert()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(ints = {LogicGate.AND, LogicGate.OR})
    public void andAndOrGatesAreNotRevertable(int op) {
        assertThat(gateWithOneFilterBinding().function(op).build().isStatusCanRevert()).isFalse();
    }

    @Test
    public void customGateIsRevertableOnlyAfterRevertable() {
        LongBiPredicate and = Gates::and;

        LogicGate plain      = gateWithOneFilterBinding().function(and).build();
        LogicGate revertable = gateWithOneFilterBinding().function(and).revertable().build();

        assertThat(plain.isStatusCanRevert()).isFalse();
        assertThat(revertable.isStatusCanRevert()).isTrue();
        assertThat(revertable.getOp()).isEqualTo(LogicGate.CUSTOM);
        assertThat(revertable.getPredicate()).isSameAs(and);
    }

    @Test
    public void revertableMakesAnAndGateRevertable() {
        assertThat(gateWithOneFilterBinding().function(LogicGate.AND).revertable().build().isStatusCanRevert()).isTrue();
    }

    private static LogicGate.Builder gateWithOneFilterBinding() {
        return LogicGate.builder(0).filterBinding(0, 0).output(TerminatingSignalProcessor.get());
    }

    private static LogicGate.Builder gateWithFilterBindings(int count) {
        LogicGate.Builder builder = LogicGate.builder(0).function(LogicGate.AND).output(TerminatingSignalProcessor.get());
        for (int i = 0; i < count; i++) {
            builder.filterBinding(i, i);
        }
        return builder;
    }

    private static void assertSameGate(LogicGate built, LogicGate constructed) {
        assertThat(built.getGateIndex()).isEqualTo(constructed.getGateIndex());
        assertThat(built.getOp()).isEqualTo(constructed.getOp());
        assertThat(built.getPredicate()).isSameAs(constructed.getPredicate());
        assertThat(built.getFilterIndexes()).isEqualTo(constructed.getFilterIndexes());
        assertThat(built.getSignalAdapterIndexes()).isEqualTo(constructed.getSignalAdapterIndexes());
        assertThat(built.getAllMatched()).isEqualTo(constructed.getAllMatched());
        assertThat(built.isStatusCanRevert()).isEqualTo(constructed.isStatusCanRevert());
        assertThat(built.getOutput()).isSameAs(constructed.getOutput());
        assertThat(built.getReversionOutput()).isSameAs(constructed.getReversionOutput());
        assertThat(built.getPropagationTimer()).isSameAs(constructed.getPropagationTimer());
        assertThat(built.getInputGates()).isSameAs(constructed.getInputGates());
        assertThat(built.getMatchedBit()).isEqualTo(constructed.getMatchedBit());
        assertThat(built.isVetoInput()).isEqualTo(constructed.isVetoInput());

        ConditionalSignalCounter[] builtCounters       = built.getInputCounters();
        ConditionalSignalCounter[] constructedCounters = constructed.getInputCounters();
        assertThat(builtCounters).hasSameSizeAs(constructedCounters);
        for (int i = 0; i < builtCounters.length; i++) {
            if (constructedCounters[i] == null) {
                assertThat(builtCounters[i]).as("counter %d", i).isNull();
                continue;
            }
            assertThat(builtCounters[i].getCounterIndex()).isEqualTo(constructedCounters[i].getCounterIndex());
            assertThat(builtCounters[i].getMatchedBit()).isEqualTo(constructedCounters[i].getMatchedBit());
            assertThat(constraintOf(builtCounters[i])).isSameAs(constraintOf(constructedCounters[i]));
            assertThat(builtCounters[i].getOutput()).as("each counter's output is its own gate").isSameAs(built);
            assertThat(constructedCounters[i].getOutput()).isSameAs(constructed);
        }
    }

    private static Object constraintOf(ConditionalSignalCounter counter) {
        try {
            Field field = ConditionalSignalCounter.class.getDeclaredField("constraint");
            field.setAccessible(true);
            return field.get(counter);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
