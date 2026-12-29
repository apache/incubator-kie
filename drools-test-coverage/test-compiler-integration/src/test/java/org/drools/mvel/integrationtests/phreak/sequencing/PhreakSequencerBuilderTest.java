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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.LongPredicate;
import java.util.function.Supplier;

import org.drools.base.reteoo.DynamicFilter;
import org.drools.base.reteoo.DynamicFilterProto;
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
import org.drools.base.reteoo.sequencing.steps.ActionStep;
import org.drools.base.reteoo.sequencing.steps.AggregatorStep;
import org.drools.base.reteoo.sequencing.steps.LogicCircuitStep;
import org.drools.base.reteoo.sequencing.steps.SequenceStep;
import org.drools.base.reteoo.sequencing.steps.Step;
import org.drools.base.rule.Pattern;
import org.drools.base.rule.constraint.TrueConstraint;
import org.drools.core.time.impl.DurationTimer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.kie.api.time.SessionPseudoClock;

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
        LogicGate.Builder builder = LogicGate.builder(5).filterBinding(0, 0).output(TerminatingSignalProcessor.get());

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("LogicGate[5]: ").hasMessageContaining("function");
    }

    @Test
    public void nullCustomFunctionIsRejected() {
        LogicGate.Builder builder = LogicGate.builder(5).function((LongBiPredicate) null)
                                             .filterBinding(0, 0).output(TerminatingSignalProcessor.get());

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("LogicGate[5]: ").hasMessageContaining("function");
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, LogicGate.CUSTOM, 7})
    public void opOutsideAndToNandIsRejected(int op) {
        LogicGate.Builder builder = LogicGate.builder(5).function(op).filterBinding(0, 0).output(TerminatingSignalProcessor.get());

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("LogicGate[5]: ").hasMessageContaining("op " + op);
    }

    @Test
    public void buildWithoutAnOutputIsRejected() {
        LogicGate.Builder builder = LogicGate.builder(5).function(LogicGate.AND).filterBinding(0, 0);

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("LogicGate[5]: ").hasMessageContaining("output");
    }

    @Test
    public void gateWithNoInputIsRejected() {
        LogicGate.Builder builder = LogicGate.builder(5).function(LogicGate.NOR).output(TerminatingSignalProcessor.get());

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("LogicGate[5]: ").hasMessageContaining("got 0");
    }

    @Test
    public void gateWith65InputsIsRejected() {
        LogicGate.Builder builder = gateWithFilterBindings(64).inputGates(1);

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("LogicGate[0]: ").hasMessageContaining("got 65");
    }

    @Test
    public void gateWith64InputsBuildsWithEveryBitInAllMatched() {
        LogicGate gate = gateWithFilterBindings(63).inputGates(1).build();

        assertThat(gate.getAllMatched()).isEqualTo(-1L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"gate", "filter", "adapter"})
    public void negativeIndexIsRejected(String index) {
        LogicGate.Builder builder = LogicGate.builder("gate".equals(index) ? -1 : 5)
                                             .function(LogicGate.AND)
                                             .filterBinding(0, 0)
                                             .filterBinding("filter".equals(index) ? -1 : 1, "adapter".equals(index) ? -1 : 1)
                                             .output(TerminatingSignalProcessor.get());

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("gate".equals(index) ? "LogicGate[-1]: " : "LogicGate[5]: ")
                                                                                   .hasMessageContaining("-1");
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 2})
    public void counterOnAnInputThatIsNotAFilterBindingIsRejected(int input) {
        // two filter bindings (inputs 0 and 1) and one child gate: input 2 is the child gate's bit, which a counter cannot take
        LogicGate.Builder builder = LogicGate.builder(5).function(LogicGate.AND)
                                             .filterBinding(0, 0).filterBinding(1, 1).inputGates(1)
                                             .counter(input, 0, 1L, exactly(2))
                                             .output(TerminatingSignalProcessor.get());

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("LogicGate[5]: ").hasMessageContaining("counter on input " + input);
    }

    @Test
    public void twoCountersOnOneInputAreRejected() {
        LogicGate.Builder builder = LogicGate.builder(5).function(LogicGate.AND)
                                             .filterBinding(0, 0).filterBinding(1, 1)
                                             .counter(1, 0, 1L, exactly(2))
                                             .counter(1, 1, 2L, exactly(3))
                                             .output(TerminatingSignalProcessor.get());

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("LogicGate[5]: ").hasMessageContaining("two counters on input 1");
    }

    @Test
    public void counterWithoutAConstraintIsRejected() {
        LogicGate.Builder builder = LogicGate.builder(5).function(LogicGate.AND)
                                             .filterBinding(0, 0)
                                             .counter(0, 0, 1L, null)
                                             .output(TerminatingSignalProcessor.get());

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("LogicGate[5]: ").hasMessageContaining("no constraint");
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

        assertThatThrownBy(() -> custom.input(filter(0))).isInstanceOf(IllegalStateException.class)
                                                          .hasMessage("LogicCircuit: a custom gate takes its filter inputs before its child gates");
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

        assertThatThrownBy(builder::build).isInstanceOf(IllegalStateException.class).hasMessage("LogicCircuit: build may be called once");
        assertThatThrownBy(() -> builder.build(0, 0, 0)).isInstanceOf(IllegalStateException.class).hasMessage("LogicCircuit: build may be called once");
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

    @Test
    public void sequenceBuilderKeepsStepsInCallOrderWhateverTheirKinds() {
        // four steps: AND(filter 0), an action, a child sequence, an aggregated child that records into slot 4
        Sequence child = Sequence.builder(1).step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(1)))).build();
        Sequence aggregated = Sequence.builder(2)
                                      .recordsEvents()
                                      .outputSlot(4)
                                      .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(2))))
                                      .build();
        Pattern[] filters = new Pattern[4];

        Sequence seq = Sequence.builder(0)
                               .label("four-kinds")
                               .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))))
                               .action(memory -> {})
                               .step(child)
                               .aggregate(aggregated)
                               .filters(filters)
                               .build();

        assertThat(seq.getSteps()).extracting(Object::getClass)
                                  .containsExactly(LogicCircuitStep.class, ActionStep.class, SequenceStep.class, AggregatorStep.class);
        assertThat(((SequenceStep) seq.getSteps()[2]).getChildSequence()).isSameAs(child);
        assertThat(((SequenceStep) seq.getSteps()[3]).getChildSequence()).isSameAs(aggregated);
        assertThat(seq.getSequenceIndex()).isZero();
        assertThat(seq.getLabel()).isEqualTo("four-kinds");
        assertThat(seq.getFilters()).isSameAs(filters);
        assertThat(aggregated.isRecordsEvents()).isTrue();
        assertThat(aggregated.getOutputSlot()).isEqualTo(4);
        assertThat(child.isRecordsEvents()).isFalse();
        assertThat(child.getOutputSlot()).as("default").isEqualTo(-1);
        assertThat(child.getLabel()).as("default").isNull();
        assertThat(child.getFilters()).as("a child lists no filters").isNull();
    }

    @Test
    public void cloneOfABuiltSequenceCarriesItsLabel() {
        Sequence seq = Sequence.builder(0).label("payment-flow").step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0)))).build();

        assertThat(((Sequence) seq.clone()).getLabel()).isEqualTo("payment-flow");
    }

    @Test
    public void stepLabelsAreInStepOrderWithNullForEachStepAddedWithoutALabel() {
        // six steps, more than the builder's first array of four holds: a labelled and an unlabelled circuit builder,
        // a labelled built circuit, an unlabelled action, a labelled child, a labelled factory with its own handler
        Sequence child = Sequence.builder(1).step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(1)))).build();
        LogicCircuit givenBuilt = LogicCircuit.builder(2, 2, 0).root(gate(LogicGate.AND).input(filter(2))).build();
        LogicCircuit givenInFactory = LogicCircuit.builder(3, 3, 0).root(gate(LogicGate.AND).input(filter(3))).build();

        Sequence seq = Sequence.builder(0)
                               .label("payment-flow")
                               .step("await-payment", LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))))
                               .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(1))))
                               .step("validate", givenBuilt)
                               .action(memory -> {})
                               .step("refund", child)
                               .step("confirm", Step.of(givenInFactory).onFail((step, cause, source, memory, valueResolver) -> {}))
                               .build();

        assertThat(seq.getStepLabels()).containsExactly("await-payment", null, "validate", null, "refund", "confirm");
        assertThat(seq.getSteps()).extracting(Object::getClass)
                                  .containsExactly(LogicCircuitStep.class, LogicCircuitStep.class, LogicCircuitStep.class,
                                                   ActionStep.class, SequenceStep.class, LogicCircuitStep.class);
        assertThat(((LogicCircuitStep) seq.getSteps()[2]).getCircuit()).isSameAs(givenBuilt);
        assertThat(((SequenceStep) seq.getSteps()[4]).getChildSequence()).isSameAs(child);
        assertThat(((LogicCircuitStep) seq.getSteps()[5]).getCircuit()).isSameAs(givenInFactory);
        assertThat(child.getStepLabels()).as("a child built without step labels").containsExactly((String) null);
    }

    @Test
    public void labelledCircuitBuilderIsNumberedAsAnUnlabelledOne() {
        // step 0: AND(filter 0, filter 1), unlabelled; step 1: AND(filter 2), labelled
        Sequence seq = Sequence.builder(0)
                               .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0)).input(filter(1))))
                               .step("second", LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(2))))
                               .build();

        LogicGate secondGate = ((LogicCircuitStep) seq.getSteps()[1]).getCircuit().getGates()[0];
        assertThat(secondGate.getGateIndex()).as("after the one gate of step 0").isEqualTo(1);
        assertThat(secondGate.getSignalAdapterIndexes()).as("after the two adapters of step 0").containsExactly(2);
        assertThat(seq.getStepLabels()).containsExactly(null, "second");
    }

    @Test
    public void sequenceConstructedWithoutTheBuilderHasANullLabelForEveryStep() {
        Sequence seq = new Sequence(0,
                                    Step.of(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))).build()),
                                    Step.of(memory -> {}));

        assertThat(seq.getStepLabels()).containsExactly(null, null);
    }

    @Test
    public void cloneOfABuiltSequenceCarriesItsStepLabels() {
        Sequence seq = Sequence.builder(0).step("await-payment", LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0)))).build();

        assertThat(((Sequence) seq.clone()).getStepLabels()).containsExactly("await-payment");
    }

    @Test
    public void sequenceToStringNamesItsLabelAndItsStepLabels() {
        Sequence seq = Sequence.builder(0)
                               .label("payment-flow")
                               .step("await-payment", LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))))
                               .action(memory -> {})
                               .build();

        assertThat(seq.toString()).contains("label=payment-flow").contains("stepLabels=[await-payment, null]");
    }

    @Test
    public void dynamicFilterToStringNamesTheLabelOfItsProto() {
        DynamicFilterProto labelled = new DynamicFilterProto(TrueConstraint.INSTANCE, 0, "org.example.Payment");
        DynamicFilterProto unlabelled = new DynamicFilterProto(TrueConstraint.INSTANCE, 0);

        assertThat(labelled.getLabel()).isEqualTo("org.example.Payment");
        assertThat(new DynamicFilter(labelled, new long[1], 1L).toString()).isEqualTo("DynamicFilter{org.example.Payment}");
        assertThat(unlabelled.getLabel()).isNull();
        assertThat(new DynamicFilter(unlabelled, new long[1], 1L).toString()).isEqualTo("DynamicFilter{null}");
    }

    @Test
    public void eachFilterOfASequenceNodeIsLabelledWithTheClassNameOfItsPatternsType() {
        // step 0: AND(filter 0 = B); step 1: AND(filter 1 = C)
        initKBaseWithEmptyRule();
        Sequence seq = Sequence.builder(0)
                               .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))))
                               .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(1))))
                               .filters(bpattern, cpattern)
                               .build();
        rule.addSequence(seq);
        kbase.addPackage(pkg);
        createSession();

        assertThat(snode.getDynamicFilters()).extracting(DynamicFilterProto::getLabel)
                                             .containsExactly(BEvent.class.getName(), CEvent.class.getName());
        assertThat(nodeMemory.getActiveDynamicFilter(0).toString()).as("the filter step 0 waits on")
                                                                   .isEqualTo("DynamicFilter{" + BEvent.class.getName() + "}");
    }

    @Test
    public void sequenceWithNeitherLoopNorDeadlineGetsTheDefaultController() {
        Sequence seq = oneStepSequence().build();

        assertThat(seq.getController()).isSameAs(Sequence.DefaultController.getInstance());
    }

    @Test
    public void sequenceWithALoopOnlyGetsALoopController() {
        Sequence seq = oneStepSequence().loop(memory -> memory.getCount() < 2).build();

        assertThat(seq.getController()).isExactlyInstanceOf(Sequence.LoopController.class);
    }

    @Test
    public void sequenceWithADeadlineOnlyGetsATimeoutController() {
        Sequence seq = oneStepSequence().completeWithin(new DurationTimer(10_000L)).build();

        assertThat(seq.getController()).isExactlyInstanceOf(Sequence.TimeoutController.class);
    }

    @Test
    public void sequenceWithALoopAndADeadlineGetsACompositeOfALoopControllerAndOneTimeoutController() {
        Sequence seq = oneStepSequence().loop(memory -> memory.getCount() < 2).completeWithin(new DurationTimer(10_000L)).build();

        assertThat(seq.getController()).isExactlyInstanceOf(Sequence.CompositeController.class);
        assertThat(fieldOf(seq.getController(), "primary")).isExactlyInstanceOf(Sequence.LoopController.class);
        Object[] modifiers = (Object[]) fieldOf(seq.getController(), "modifiers");
        assertThat(modifiers).hasSize(1);
        assertThat(modifiers[0]).isExactlyInstanceOf(Sequence.TimeoutController.class);
    }

    @Test
    public void builtSequenceWithADeadlineFailsAtTheDeadlineAsTheOneBuiltWithTheConstructorAndSetters() {
        // two steps: AND(B), then AND(C); whole-sequence deadline 10 s. Events: C (ignored), B, then 11 s pass.
        Runnable[] drive = {
                () -> session.insert(new CEvent(0, "c")),
                () -> session.insert(new BEvent(1, "b")),
                () -> advance(11_000L)};

        List<String> built = trace(() -> Sequence.builder(0)
                                                 .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))))
                                                 .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(1))))
                                                 .completeWithin(new DurationTimer(10_000L))
                                                 .filters(bpattern, cpattern)
                                                 .build(), drive);
        List<String> constructed = trace(() -> {
            Sequence seq = new Sequence(0, Step.of(new LogicCircuit(andGate(0, 0, 0))), Step.of(new LogicCircuit(andGate(1, 1, 1))));
            seq.setFilters(new Pattern[] {bpattern, cpattern});
            seq.setController(new Sequence.TimeoutController(new DurationTimer(10_000L)));
            return seq;
        }, drive);

        assertThat(built).containsExactly("step 0, depth 1, jobs 1, fired 0",
                                          "step 0, depth 1, jobs 1, fired 0",
                                          "step 1, depth 1, jobs 1, fired 0",
                                          "step 2, depth 0, jobs 0, fired 0")
                         .isEqualTo(constructed);
    }

    @Test
    public void builtLoopWithADeadlineCompletesAfterTwoPassesAsTheOneBuiltWithTheConstructorAndSetters() {
        // two steps: AND(B), then AND(C); loops while fewer than one pass has ended; deadline 10 s. Events: B, C, B, C.
        Runnable[] drive = {
                () -> session.insert(new BEvent(0, "b")),
                () -> session.insert(new CEvent(1, "c")),
                () -> session.insert(new BEvent(2, "b")),
                () -> session.insert(new CEvent(3, "c"))};

        List<String> built = trace(() -> Sequence.builder(0)
                                                 .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))))
                                                 .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(1))))
                                                 .loop(memory -> memory.getCount() < 1)
                                                 .completeWithin(new DurationTimer(10_000L))
                                                 .filters(bpattern, cpattern)
                                                 .build(), drive);
        List<String> constructed = trace(() -> {
            Sequence seq = new Sequence(0, Step.of(new LogicCircuit(andGate(0, 0, 0))), Step.of(new LogicCircuit(andGate(1, 1, 1))));
            seq.setFilters(new Pattern[] {bpattern, cpattern});
            seq.setController(new Sequence.CompositeController(new Sequence.LoopController(memory -> memory.getCount() < 1),
                                                               new Sequence.TimeoutController[] {new Sequence.TimeoutController(new DurationTimer(10_000L))}));
            return seq;
        }, drive);

        assertThat(built).containsExactly("step 0, depth 1, jobs 1, fired 0",
                                          "step 1, depth 1, jobs 1, fired 0",
                                          "step 0, depth 1, jobs 1, fired 0",
                                          "step 1, depth 1, jobs 1, fired 0",
                                          "step 2, depth 1, jobs 0, fired 1")
                         .isEqualTo(constructed);
    }

    @Test
    public void threeCircuitBuildersGetTheIndexesOfHandThreadedCircuits() {
        LogicCircuit.Builder hand0 = circuitOfStep(0, LogicCircuit.builder());
        LogicCircuit handCircuit0 = hand0.build();
        LogicCircuit.Builder hand1 = circuitOfStep(1, LogicCircuit.builder(hand0.nextGateIndex(), hand0.nextAdapterIndex(), hand0.nextCounterIndex()));
        LogicCircuit handCircuit1 = hand1.build();
        LogicCircuit.Builder hand2 = circuitOfStep(2, LogicCircuit.builder(hand1.nextGateIndex(), hand1.nextAdapterIndex(), hand1.nextCounterIndex()));
        LogicCircuit handCircuit2 = hand2.build();
        LogicCircuit[] hand = {handCircuit0, handCircuit1, handCircuit2};

        Sequence seq = Sequence.builder(0)
                               .step(circuitOfStep(0, LogicCircuit.builder()))
                               .step(circuitOfStep(1, LogicCircuit.builder()))
                               .step(circuitOfStep(2, LogicCircuit.builder()))
                               .build();

        for (int i = 0; i < 3; i++) {
            LogicCircuit built = ((LogicCircuitStep) seq.getSteps()[i]).getCircuit();
            assertThat(gateIndexes(built)).as("gates of step %d", i).isEqualTo(gateIndexes(hand[i]));
            assertThat(adapterIndexes(built)).as("adapters of step %d", i).isEqualTo(adapterIndexes(hand[i]));
            assertThat(counterIndexes(built)).as("counters of step %d", i).isEqualTo(counterIndexes(hand[i]));
            assertThat(counterMatchedBits(built)).as("counter bits of step %d", i).isEqualTo(counterMatchedBits(hand[i]));
        }
        LogicCircuit step1 = ((LogicCircuitStep) seq.getSteps()[1]).getCircuit();
        LogicCircuit step2 = ((LogicCircuitStep) seq.getSteps()[2]).getCircuit();
        assertThat(gateIndexes(step1)).containsExactly(3, 4);
        assertThat(adapterIndexes(step1)).containsExactly(4, 3);
        assertThat(counterIndexes(step1)).as("the child's input counter, then its output counter").containsExactly(1, 2);
        assertThat(gateIndexes(step2)).containsExactly(5);
        assertThat(adapterIndexes(step2)).containsExactly(5, 6);
        assertThat(counterIndexes(step2)).as("after step 1's two counters").containsExactly(3);
    }

    @Test
    public void circuitGivenBuiltIsFollowedByABuilderCircuitNumberedAfterIt() {
        // step 0 built by the caller from 0: AND(filter 0 counted, OR(filter 1)); step 1 a builder: AND(filter 2)
        LogicCircuit given = LogicCircuit.builder()
                                         .root(gate(LogicGate.AND).input(filter(0).counter(atLeast(2))).input(gate(LogicGate.OR).input(filter(1))))
                                         .build();

        Sequence seq = Sequence.builder(0)
                               .step(given)
                               .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(2).counter(atLeast(1)))))
                               .build();

        LogicCircuit second = ((LogicCircuitStep) seq.getSteps()[1]).getCircuit();
        assertThat(((LogicCircuitStep) seq.getSteps()[0]).getCircuit()).isSameAs(given);
        assertThat(gateIndexes(second)).containsExactly(2);
        assertThat(adapterIndexes(second)).containsExactly(2);
        assertThat(counterIndexes(second)).containsExactly(1);
    }

    @Test
    public void circuitGivenBuiltInAStepFactoryAdvancesTheIndexesAndAChildSequenceAndAnActionDoNot() {
        // step 0: a built AND(filter 0 counted, filter 1) with its own handler; step 1: a child; step 2: an action;
        // step 3: a builder AND(filter 2 counted)
        LogicCircuit given = LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0).counter(atLeast(2))).input(filter(1))).build();
        Sequence child = Sequence.builder(1).step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(3)))).build();

        Sequence seq = Sequence.builder(0)
                               .step(Step.of(given).onFail((step, cause, source, memory, valueResolver) -> {}))
                               .step(child)
                               .action(memory -> {})
                               .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(2).counter(atLeast(1)))))
                               .build();

        LogicCircuit last = ((LogicCircuitStep) seq.getSteps()[3]).getCircuit();
        assertThat(gateIndexes(last)).containsExactly(1);
        assertThat(adapterIndexes(last)).containsExactly(2);
        assertThat(counterIndexes(last)).containsExactly(1);
        assertThat(gateIndexes(((LogicCircuitStep) child.getSteps()[0]).getCircuit())).as("a child numbers from 0").containsExactly(0);
    }

    @Test
    public void sequenceBuilderBuildsOnce() {
        Sequence.Builder builder = oneStepSequence();
        builder.build();

        assertThatThrownBy(builder::build).isInstanceOf(IllegalStateException.class).hasMessage("Sequence 0: build may be called once");
    }

    @Test
    public void aggregateOfAChildThatDoesNotRecordEventsIsRejected() {
        Sequence child = Sequence.builder(1).outputSlot(4).step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(1)))).build();
        Sequence.Builder parent = oneStepSequence().aggregate(child);

        assertThatThrownBy(parent::build).isInstanceOf(IllegalArgumentException.class)
                                         .hasMessageContaining("must record events");
    }

    @Test
    public void stepWithItsOwnFailureHandlerCallsItWhenItsGateTimesOut() {
        // two steps: AND(B) with a 1 s TimeoutTimer and its own handler, then AND(C); no B arrives
        initKBaseWithEmptyRule();
        List<String> calls = new ArrayList<>();
        Sequence[] failedSequence = new Sequence[1];
        LogicCircuit timedCircuit = LogicCircuit.builder()
                                                .root(gate(LogicGate.AND).input(filter(0)).timer(new TimeoutTimer(new DurationTimer(1_000L))))
                                                .build();
        LogicGate timedGate = timedCircuit.getGates()[0];
        Sequence seq = Sequence.builder(0)
                               .step(Step.of(timedCircuit).onFail((step, cause, source, memory, valueResolver) -> {
                                   failedSequence[0] = memory.getSequence();
                                   calls.add(cause + " from gate " + ((LogicGate) source).getGateIndex() + " at step " + memory.getStep() +
                                             (step == memory.getSequence().getSteps()[0] ? " (the timed step)" : " (another step)"));
                               }))
                               .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(1))))
                               .filters(bpattern, cpattern)
                               .build();
        rule.addSequence(seq);
        kbase.addPackage(pkg);
        createSession();

        assertThat(seq.getSteps()[0]).isExactlyInstanceOf(LogicCircuitStep.class);
        assertThat(((LogicCircuitStep) seq.getSteps()[1]).getCircuit().getGates()[0].getGateIndex()).as("numbered after the timed step").isEqualTo(1);
        assertThat(jobs()).as("the step's timeout").isEqualTo(1);

        advance(2_000L);

        assertThat(calls).containsExactly("STEP_TIMEOUT from gate " + timedGate.getGateIndex() + " at step 0 (the timed step)");
        assertThat(failedSequence[0]).isSameAs(seq);
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq);
        assertThat(memory.getStep()).as("the handler did not stop the sequence").isZero();
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
        assertThat(jobs()).isZero();
    }

    private Sequence.Builder oneStepSequence() {
        return Sequence.builder(0).step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))));
    }

    // Step 0: veto(filter 2), AND(filter 0 counted, OR(filter 1)); step 1: AND(filter 0, AND(filter 2 counted) with an
    // output counter); step 2: OR(filter 3 counted, filter 1).
    private static LogicCircuit.Builder circuitOfStep(int step, LogicCircuit.Builder builder) {
        switch (step) {
            case 0:
                return builder.vetoGate(filter(2))
                              .root(gate(LogicGate.AND).input(filter(0).counter(atLeast(2))).input(gate(LogicGate.OR).input(filter(1))));
            case 1:
                return builder.root(gate(LogicGate.AND).input(filter(0))
                                                       .input(gate(LogicGate.AND).input(filter(2).counter(atLeast(1))).outputCounter(atLeast(1))));
            default:
                return builder.root(gate(LogicGate.OR).input(filter(3).counter(atLeast(1))).input(filter(1)));
        }
    }

    private static LogicGate andGate(int gateIndex, int filterIndex, int adapterIndex) {
        LogicGate gate = new LogicGate(LogicGate.AND, gateIndex, new int[] {filterIndex}, new int[] {adapterIndex}, 0);
        gate.setOutput(TerminatingSignalProcessor.get());
        return gate;
    }

    private List<String> trace(Supplier<Sequence> sequence, Runnable[] actions) {
        initKBaseWithEmptyRule();
        snode = null;
        Sequence seq = sequence.get();
        rule.addSequence(seq);
        kbase.addPackage(pkg);
        createSession();
        List<String> states = new ArrayList<>();
        states.add(stateOf(seq, 0));
        for (Runnable action : actions) {
            action.run();
            states.add(stateOf(seq, session.fireAllRules()));
        }
        session.dispose();
        session = null;
        return states;
    }

    private String stateOf(Sequence seq, int fired) {
        return "step " + sequencerMemory.getSequenceMemory(seq).getStep() + ", depth " + sequencerMemory.getStackDepth() +
               ", jobs " + jobs() + ", fired " + fired;
    }

    private void advance(long millis) {
        ((SessionPseudoClock) session.getSessionClock()).advanceTime(millis, TimeUnit.MILLISECONDS);
        session.fireAllRules();
    }

    private int jobs() {
        return session.getTimerService().getTimerJobInstances(0).size();
    }

    private static long[] counterMatchedBits(LogicCircuit circuit) {
        long[] bits = new long[0];
        for (LogicGate gate : circuit.getGates()) {
            for (ConditionalSignalCounter counter : gate.getInputCounters()) {
                if (counter != null) {
                    bits = Arrays.copyOf(bits, bits.length + 1);
                    bits[bits.length - 1] = counter.getMatchedBit();
                }
            }
            if (gate.getOutput() instanceof ConditionalSignalCounter) {
                bits = Arrays.copyOf(bits, bits.length + 1);
                bits[bits.length - 1] = ((ConditionalSignalCounter) gate.getOutput()).getMatchedBit();
            }
        }
        return bits;
    }

    private static Object fieldOf(Object target, String name) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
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
