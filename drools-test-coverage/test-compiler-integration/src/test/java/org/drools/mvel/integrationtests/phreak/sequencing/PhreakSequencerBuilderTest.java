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
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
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
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGateOutputSignalProcessor;
import org.drools.base.reteoo.sequencing.signalprocessors.SignalIndex;
import org.drools.base.reteoo.sequencing.signalprocessors.SignalProcessor;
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
import static org.drools.base.reteoo.sequencing.signalprocessors.ConditionalSignalCounter.atLeast;
import static org.drools.base.reteoo.sequencing.signalprocessors.ConditionalSignalCounter.exactly;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.filter;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.gate;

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

    @Test
    public void circuitBuilderNumbersAVetoGateAndAnAndOverAnOrByTheNumberingTable() {
        // veto over filter 3; main tree and(filter 0, or(filter 1, filter 2))
        LogicCircuit circuit = LogicCircuit.builder()
                                           .vetoGate(filter(3))
                                           .root(gate(LogicGate.AND)
                                                         .input(filter(0))
                                                         .input(gate(LogicGate.OR).input(filter(1)).input(filter(2))))
                                           .build();

        LogicGate[] gates = circuit.getGates();
        assertThat(gates).hasSize(3);
        LogicGate veto = gates[0];
        LogicGate or   = gates[1];
        LogicGate and  = gates[2];

        assertThat(veto.getGateIndex()).as("veto trees first").isEqualTo(0);
        assertThat(veto.getFilterIndexes()).containsExactly(3);
        assertThat(veto.getSignalAdapterIndexes()).containsExactly(0);
        assertThat(veto.getAllMatched()).isEqualTo(0b1L);

        assertThat(or.getGateIndex()).as("post-order: the child before its parent").isEqualTo(1);
        assertThat(or.getOp()).isEqualTo(LogicGate.OR);
        assertThat(or.getFilterIndexes()).containsExactly(1, 2);
        assertThat(or.getSignalAdapterIndexes()).as("numbered where the child appears, after the root's filter 0").containsExactly(2, 3);
        assertThat(or.getAllMatched()).isEqualTo(0b11L);

        assertThat(and.getGateIndex()).isEqualTo(2);
        assertThat(and.getFilterIndexes()).containsExactly(0);
        assertThat(and.getSignalAdapterIndexes()).containsExactly(1);
        assertThat(and.getAllMatched()).as("filter 0 on bit 1, the OR on bit 2").isEqualTo(0b11L);
        assertThat(and.getOutput()).as("the default root output").isSameAs(TerminatingSignalProcessor.get());

        assertThat(new long[] {veto.getMatchedBit(), or.getMatchedBit(), and.getMatchedBit()}).containsExactly(1L, 2L, 4L);
    }

    @Test
    public void childGateOutputRoutesToItsBitInTheParent() {
        LogicCircuit circuit = LogicCircuit.builder()
                                           .root(gate(LogicGate.AND)
                                                         .input(filter(0))
                                                         .input(gate(LogicGate.OR).input(filter(1)).input(filter(2))))
                                           .build();
        LogicGate or  = circuit.getGates()[0];
        LogicGate and = circuit.getGates()[1];

        assertThat(or.getOutput()).isInstanceOf(LogicGateOutputSignalProcessor.class);
        SignalIndex[] targets = targetsOf(or.getOutput());
        assertThat(targets).hasSize(1);
        assertThat(targets[0].getGate()).isSameAs(and);
        assertThat(targets[0].getBitIndex()).as("after the AND's one filter input").isEqualTo(2);
    }

    @Test
    public void inputGatesHoldOnlyTheChildGatesAndAreWiredOnce() throws Exception {
        LogicCircuit circuit = LogicCircuit.builder()
                                           .root(gate(LogicGate.AND)
                                                         .input(filter(0))
                                                         .input(gate(LogicGate.OR).input(filter(1)).input(filter(2))))
                                           .build();
        LogicGate or  = circuit.getGates()[0];
        LogicGate and = circuit.getGates()[1];

        assertThat(and.getInputGates()).containsExactly(or);

        Method wireInputs = LogicGate.class.getDeclaredMethod("wireInputs", LogicGate[].class);
        wireInputs.setAccessible(true);
        assertThatThrownBy(() -> invoke(wireInputs, and, new LogicGate[] {or})).isInstanceOf(IllegalStateException.class);
        assertThat(and.getInputGates()).containsExactly(or);
    }

    @Test
    public void gateWithNoChildGatesKeepsTheSharedEmptyInputGates() {
        LogicCircuit circuit = LogicCircuit.builder()
                                           .vetoGate(filter(3))
                                           .root(gate(LogicGate.AND)
                                                         .input(filter(0))
                                                         .input(gate(LogicGate.OR).input(filter(1)).input(filter(2))))
                                           .build();
        LogicGate[] sharedEmpty = new LogicGate(LogicGate.AND, 0, new int[] {0}, new int[] {0}, 0).getInputGates();

        assertThat(circuit.getGates()[0].getInputGates()).as("veto gate").isSameAs(sharedEmpty);
        assertThat(circuit.getGates()[1].getInputGates()).as("OR gate").isSameAs(sharedEmpty);
    }

    @Test
    public void secondCircuitBuiltFromTheFirstsNextIndexesSharesNoIndexWithIt() {
        LogicCircuit.Builder first = LogicCircuit.builder()
                                                 .vetoGate(filter(2))
                                                 .root(gate(LogicGate.AND).input(filter(0).counter(atLeast(2)))
                                                                          .input(gate(LogicGate.OR).input(filter(1))));
        LogicCircuit firstCircuit = first.build();
        assertThat(new int[] {first.nextGateIndex(), first.nextAdapterIndex(), first.nextCounterIndex()}).containsExactly(3, 3, 1);

        LogicCircuit.Builder second = LogicCircuit.builder(first.nextGateIndex(), first.nextAdapterIndex(), first.nextCounterIndex())
                                                  .root(gate(LogicGate.OR).input(filter(3).counter(atLeast(1))).input(filter(4)));
        LogicCircuit secondCircuit = second.build();

        assertThat(gateIndexes(secondCircuit)).containsExactly(3);
        assertThat(adapterIndexes(secondCircuit)).containsExactly(3, 4);
        assertThat(counterIndexes(secondCircuit)).containsExactly(1);
        assertThat(gateIndexes(firstCircuit)).containsExactly(0, 1, 2);
        assertThat(adapterIndexes(firstCircuit)).containsExactly(0, 2, 1);
        assertThat(counterIndexes(firstCircuit)).containsExactly(0);
        assertThat(new int[] {second.nextGateIndex(), second.nextAdapterIndex(), second.nextCounterIndex()}).containsExactly(4, 5, 2);
    }

    @Test
    public void vetoGateComesFirstFeedsTheVetoProcessorAndIsNoGatesInput() {
        LogicCircuit circuit = LogicCircuit.builder()
                                           .vetoGate(filter(3))
                                           .root(gate(LogicGate.AND).input(filter(0)).input(gate(LogicGate.OR).input(filter(1))))
                                           .build();
        LogicGate veto = circuit.getGates()[0];

        assertThat(veto.getOutput()).isSameAs(VetoSignalProcessor.get());
        assertThat(veto.isVetoInput()).isTrue();
        for (LogicGate gate : circuit.getGates()) {
            assertThat(gate.getInputGates()).doesNotContain(veto);
        }
    }

    @Test
    public void vetoGateOfAFilterBuildsTheSameGateAsAVetoAndGateOverIt() {
        LogicGate shorthand = LogicCircuit.builder(2, 5, 0).vetoGate(filter(3)).root(gate(LogicGate.AND).input(filter(0))).build().getGates()[0];
        LogicGate written   = LogicCircuit.builder(2, 5, 0).vetoGate(gate(LogicGate.AND).input(filter(3)))
                                          .root(gate(LogicGate.AND).input(filter(0))).build().getGates()[0];

        assertThat(shorthand.getGateIndex()).isEqualTo(2).isEqualTo(written.getGateIndex());
        assertThat(shorthand.getSignalAdapterIndexes()).containsExactly(5).isEqualTo(written.getSignalAdapterIndexes());
        assertThat(shorthand.getFilterIndexes()).isEqualTo(written.getFilterIndexes());
        assertThat(shorthand.getOp()).isEqualTo(LogicGate.AND).isEqualTo(written.getOp());
        assertThat(shorthand.getOutput()).isSameAs(VetoSignalProcessor.get()).isSameAs(written.getOutput());
        assertThat(shorthand.getMatchedBit()).isEqualTo(written.getMatchedBit());
    }

    @Test
    public void vetoTreeOfAnAndOverTwoFiltersRestartsTheSequenceOnlyOnceBothHaveBeenSeen() {
        // step 0: B; step 1: C, with a veto tree and(D, E) that restarts the sequence
        initKBaseWithEmptyRule();
        LogicCircuit.Builder step0 = LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0)));
        LogicCircuit step0Circuit = step0.build();
        LogicCircuit step1Circuit = LogicCircuit.builder(step0.nextGateIndex(), step0.nextAdapterIndex(), step0.nextCounterIndex())
                                                .vetoGate(gate(LogicGate.AND).input(filter(2)).input(filter(3)))
                                                .root(gate(LogicGate.AND).input(filter(1)))
                                                .build();
        LogicGate vetoGate = step1Circuit.getGates()[0];
        assertThat(vetoGate.getFilterIndexes()).as("the veto tree's gate is before the main tree's").containsExactly(2, 3);

        Sequence seq = new Sequence(0, Step.of(step0Circuit), Step.of(step1Circuit));
        seq.setFilters(new Pattern[] {bpattern, cpattern, dpattern, epattern});
        rule.addSequence(seq);
        kbase.addPackage(pkg);
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq);

        session.insert(new BEvent(0, "b"));
        assertThat(memory.getStep()).isEqualTo(1);

        session.insert(new DEvent(1, "d"));
        assertThat(memory.getStep()).as("D alone does not match the veto AND").isEqualTo(1);
        assertThat(memory.getLogicGateMemory()[vetoGate.getGateIndex()]).isEqualTo(0b01L);

        session.insert(new EEvent(2, "e"));
        assertThat(memory.getStep()).as("D then E: the veto restarts the sequence").isEqualTo(0);
        assertThat(memory.getLogicGateMemory()[vetoGate.getGateIndex()]).isZero();
        assertThat(session.fireAllRules()).isZero();
    }

    @Test
    public void customGateRejectsAFilterInputAfterAChildGate() {
        LogicCircuit.GateSpec custom = gate((LongBiPredicate) Gates::and).input(gate(LogicGate.AND).input(filter(1)));

        assertThatThrownBy(() -> custom.input(filter(0))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    public void customGateKeepsItsInputsInTheBitsTheyWereWrittenIn() {
        LongBiPredicate onlyTheChild = (current, all) -> current == 0b10L;
        LogicCircuit circuit = LogicCircuit.builder()
                                           .root(gate(onlyTheChild).input(filter(0)).input(gate(LogicGate.AND).input(filter(1))))
                                           .build();
        LogicGate child  = circuit.getGates()[0];
        LogicGate custom = circuit.getGates()[1];

        assertThat(custom.getOp()).isEqualTo(LogicGate.CUSTOM);
        assertThat(custom.getPredicate()).isSameAs(onlyTheChild);
        assertThat(custom.getFilterIndexes()).as("filter 0 on bit 1").containsExactly(0);
        assertThat(targetsOf(child.getOutput())[0].getBitIndex()).as("the child gate on bit 2").isEqualTo(2);
    }

    @Test
    public void builderBuildsOnce() {
        LogicCircuit.Builder builder = LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0)));
        builder.build();

        assertThatThrownBy(builder::build).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> builder.build(0, 0, 0)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    public void buildWithFirstIndexesNumbersFromThem() {
        LogicCircuit.Builder builder = LogicCircuit.builder()
                                                   .vetoGate(filter(5))
                                                   .root(gate(LogicGate.AND).input(filter(0).counter(atLeast(2))).input(filter(1)));
        LogicCircuit circuit = builder.build(4, 7, 2);

        assertThat(gateIndexes(circuit)).containsExactly(4, 5);
        assertThat(adapterIndexes(circuit)).containsExactly(7, 8, 9);
        assertThat(counterIndexes(circuit)).containsExactly(2);
        assertThat(circuit.getGates()[1].getInputCounters()[0].getMatchedBit()).as("bits count from 0 within the circuit").isEqualTo(1L);
        assertThat(new int[] {builder.nextGateIndex(), builder.nextAdapterIndex(), builder.nextCounterIndex()}).containsExactly(6, 10, 3);
    }

    @Test
    public void gateGivenToTwoParentsIsBuiltOnceWithOneProcessorTargetingTheLowerGateIndexLast() {
        // or(and(filter 2, shared), and(filter 3, shared)), shared = xor(filter 0, filter 1)
        LogicCircuit.GateSpec shared = gate(LogicGate.XOR).input(filter(0)).input(filter(1));
        LogicCircuit circuit = LogicCircuit.builder()
                                           .root(gate(LogicGate.OR)
                                                         .input(gate(LogicGate.AND).input(filter(2)).input(shared))
                                                         .input(gate(LogicGate.AND).input(filter(3)).input(shared)))
                                           .build();
        LogicGate[] gates = circuit.getGates();
        assertThat(gates).hasSize(4);
        LogicGate xor        = gates[0];
        LogicGate firstAnd   = gates[1];
        LogicGate secondAnd  = gates[2];

        assertThat(xor.getSignalAdapterIndexes()).as("numbered where first reached, under the first AND").containsExactly(1, 2);
        assertThat(secondAnd.getSignalAdapterIndexes()).containsExactly(3);
        assertThat(firstAnd.getInputGates()).containsExactly(xor);
        assertThat(secondAnd.getInputGates()).containsExactly(xor);

        SignalIndex[] targets = targetsOf(xor.getOutput());
        assertThat(targets).hasSize(2);
        assertThat(targets[0].getGate()).as("delivered last: the higher gate index").isSameAs(secondAnd);
        assertThat(targets[1].getGate()).as("delivered first").isSameAs(firstAnd);
        assertThat(targets[0].getBitIndex()).isEqualTo(2);
        assertThat(targets[1].getBitIndex()).isEqualTo(2);
    }

    @Test
    public void gateSharedByAVetoTreeAndTheMainTreeFeedsBoth() {
        // veto and(filter 2, shared); main and(filter 0, shared); shared = or(filter 1): numbered in the veto tree
        LogicCircuit.GateSpec shared = gate(LogicGate.OR).input(filter(1));
        LogicCircuit circuit = LogicCircuit.builder()
                                           .vetoGate(gate(LogicGate.AND).input(filter(2)).input(shared))
                                           .root(gate(LogicGate.AND).input(filter(0)).input(shared))
                                           .build();
        LogicGate[] gates = circuit.getGates();
        LogicGate sharedGate = gates[0];
        LogicGate vetoRoot   = gates[1];
        LogicGate mainRoot   = gates[2];

        assertThat(vetoRoot.getOutput()).isSameAs(VetoSignalProcessor.get());
        SignalIndex[] targets = targetsOf(sharedGate.getOutput());
        assertThat(targets[0].getGate()).isSameAs(mainRoot);
        assertThat(targets[1].getGate()).isSameAs(vetoRoot);
        assertThat(sharedGate.isVetoInput()).as("it is also an input of the match").isFalse();
        assertThat(vetoRoot.isVetoInput()).isTrue();
    }

    @Test
    public void gateGivenTwiceToOneParentTargetsTheHigherBitFirstInTheProcessor() {
        LogicCircuit.GateSpec twice = gate(LogicGate.AND).input(filter(0));
        LogicCircuit circuit = LogicCircuit.builder().root(gate(LogicGate.AND).input(twice).input(twice)).build();

        SignalIndex[] targets = targetsOf(circuit.getGates()[0].getOutput());
        assertThat(targets).hasSize(2);
        assertThat(targets[0].getBitIndex()).as("delivered last").isEqualTo(2);
        assertThat(targets[1].getBitIndex()).as("delivered first").isEqualTo(1);
    }

    @Test
    public void revertableSubGateSharedByTwoParentsSetsAndClearsItsBitInBoth() {
        // or(and(D, xor), and(E, xor)), xor = xor(B, C) and revertable
        initKBaseWithEmptyRule();
        LogicCircuit.GateSpec xor = gate(LogicGate.XOR).input(filter(0)).input(filter(1));
        LogicCircuit circuit = LogicCircuit.builder()
                                           .root(gate(LogicGate.OR)
                                                         .input(gate(LogicGate.AND).input(filter(2)).input(xor))
                                                         .input(gate(LogicGate.AND).input(filter(3)).input(xor)))
                                           .build();
        LogicGate firstAnd  = circuit.getGates()[1];
        LogicGate secondAnd = circuit.getGates()[2];
        Sequence seq = new Sequence(0, Step.of(circuit));
        seq.setFilters(new Pattern[] {bpattern, cpattern, dpattern, epattern});
        rule.addSequence(seq);
        kbase.addPackage(pkg);
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq);

        session.insert(new BEvent(0, "b"));
        assertThat(memory.getLogicGateMemory()[firstAnd.getGateIndex()]).as("XOR on bit 2 of the first AND").isEqualTo(0b10L);
        assertThat(memory.getLogicGateMemory()[secondAnd.getGateIndex()]).as("and of the second").isEqualTo(0b10L);

        session.insert(new CEvent(1, "c"));
        assertThat(memory.getLogicGateMemory()[firstAnd.getGateIndex()]).as("B and C: the XOR reverted").isZero();
        assertThat(memory.getLogicGateMemory()[secondAnd.getGateIndex()]).isZero();
        assertThat(memory.getStep()).isEqualTo(0);
    }

    @Test
    public void inputCounterAndOutputCounterAreNumberedInGateArrayOrder() {
        // and(filter 0 counted atLeast(2), child), child = and(filter 1) with an output counter exactly(3)
        LongPredicate threeMatches = exactly(3);
        LogicCircuit circuit = LogicCircuit.builder()
                                           .root(gate(LogicGate.AND)
                                                         .input(filter(0).counter(atLeast(2)))
                                                         .input(gate(LogicGate.AND).input(filter(1)).outputCounter(threeMatches)))
                                           .build();
        LogicGate child = circuit.getGates()[0];
        LogicGate root  = circuit.getGates()[1];

        assertThat(child.getOutput()).isInstanceOf(ConditionalSignalCounter.class);
        ConditionalSignalCounter outputCounter = (ConditionalSignalCounter) child.getOutput();
        assertThat(outputCounter.getCounterIndex()).as("the child is first in the gate array").isEqualTo(0);
        assertThat(outputCounter.getMatchedBit()).isEqualTo(1L);
        assertThat(constraintOf(outputCounter)).isSameAs(threeMatches);
        assertThat(targetsOf(outputCounter.getOutput())[0].getGate()).as("the counter feeds the parent").isSameAs(root);

        ConditionalSignalCounter inputCounter = root.getInputCounters()[0];
        assertThat(inputCounter.getCounterIndex()).isEqualTo(1);
        assertThat(inputCounter.getMatchedBit()).isEqualTo(2L);
        assertThat(inputCounter.getOutput()).isSameAs(root);
    }

    @Test
    public void gatesInputCountersAreNumberedBeforeItsOutputCounter() {
        LogicCircuit circuit = LogicCircuit.builder()
                                           .root(gate(LogicGate.OR).input(filter(0)).input(filter(1).counter(atLeast(2)))
                                                                   .outputCounter(exactly(2)))
                                           .build();
        LogicGate root = circuit.getGates()[0];

        assertThat(root.getInputCounters()[0]).isNull();
        assertThat(root.getInputCounters()[1].getMatchedBit()).isEqualTo(1L);
        ConditionalSignalCounter outputCounter = (ConditionalSignalCounter) root.getOutput();
        assertThat(outputCounter.getMatchedBit()).isEqualTo(2L);
        assertThat(outputCounter.getOutput()).isSameAs(TerminatingSignalProcessor.get());
    }

    @Test
    public void andGateOverAnXorChildIsRevertableAndOverAnAndChildIsNot() {
        LogicCircuit overXor = LogicCircuit.builder()
                                           .root(gate(LogicGate.AND).input(filter(0)).input(gate(LogicGate.XOR).input(filter(1)).input(filter(2))))
                                           .build();
        LogicCircuit overAnd = LogicCircuit.builder()
                                           .root(gate(LogicGate.AND).input(filter(0)).input(gate(LogicGate.AND).input(filter(1))))
                                           .build();

        assertThat(overXor.getGates()[1].isStatusCanRevert()).isTrue();
        assertThat(overAnd.getGates()[1].isStatusCanRevert()).isFalse();
    }

    private static SignalIndex[] targetsOf(SignalProcessor output) {
        try {
            Field field = LogicGateOutputSignalProcessor.class.getDeclaredField("signalIndexes");
            field.setAccessible(true);
            return (SignalIndex[]) field.get(output);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void invoke(Method method, Object target, Object argument) throws Throwable {
        try {
            method.invoke(target, argument);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static int[] gateIndexes(LogicCircuit circuit) {
        LogicGate[] gates = circuit.getGates();
        int[] indexes = new int[gates.length];
        for (int i = 0; i < gates.length; i++) {
            indexes[i] = gates[i].getGateIndex();
        }
        return indexes;
    }

    private static int[] adapterIndexes(LogicCircuit circuit) {
        int[] indexes = new int[0];
        for (LogicGate gate : circuit.getGates()) {
            int n = indexes.length;
            indexes = Arrays.copyOf(indexes, n + gate.getSignalAdapterIndexes().length);
            System.arraycopy(gate.getSignalAdapterIndexes(), 0, indexes, n, gate.getSignalAdapterIndexes().length);
        }
        return indexes;
    }

    private static int[] counterIndexes(LogicCircuit circuit) {
        int[] indexes = new int[0];
        for (LogicGate gate : circuit.getGates()) {
            for (ConditionalSignalCounter counter : gate.getInputCounters()) {
                if (counter != null) {
                    indexes = Arrays.copyOf(indexes, indexes.length + 1);
                    indexes[indexes.length - 1] = counter.getCounterIndex();
                }
            }
            if (gate.getOutput() instanceof ConditionalSignalCounter) {
                indexes = Arrays.copyOf(indexes, indexes.length + 1);
                indexes[indexes.length - 1] = ((ConditionalSignalCounter) gate.getOutput()).getCounterIndex();
            }
        }
        return indexes;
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
