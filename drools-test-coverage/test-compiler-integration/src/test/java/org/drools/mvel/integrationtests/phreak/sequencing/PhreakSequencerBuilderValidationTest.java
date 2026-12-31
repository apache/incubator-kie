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

import java.util.concurrent.TimeUnit;

import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.ConditionalSignalCounter;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.GateSpec;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.InputSpec;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.DelayFromActivatedTimer;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.DelayFromMatchTimer;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.PropagationTimer;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.TimeoutTimer;
import org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor;
import org.drools.base.reteoo.sequencing.signalprocessors.VetoSignalProcessor;
import org.drools.core.time.impl.DurationTimer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.kie.api.time.SessionPseudoClock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.drools.base.reteoo.sequencing.signalprocessors.ConditionalSignalCounter.atLeast;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.filter;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.gate;

public class PhreakSequencerBuilderValidationTest extends AbstractPhreakSequencerSubsequenceTest {

    private static final long DELAY = 1_000L;

    // ---- one main tree plus veto trees, each spec built once ----

    @Test
    public void circuitWithoutRootIsRejected() {
        assertRejected(LogicCircuit.builder().vetoGate(filter(0)), "LogicCircuit: root must be called exactly once, with a gate; called 0 times");
    }

    @Test
    public void circuitWithRootCalledTwiceIsRejected() {
        assertRejected(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))).root(gate(LogicGate.AND).input(filter(1))),
                       "LogicCircuit: root must be called exactly once, with a gate; called 2 times");
    }

    @Test
    public void filterInputUsedByTwoGatesIsRejected() {
        InputSpec shared = filter(0);
        assertRejected(LogicCircuit.builder().root(gate(LogicGate.AND).input(shared).input(gate(LogicGate.OR).input(shared))),
                       "LogicCircuit: the input of filter 0 is used twice, or was built by an earlier build");
    }

    @Test
    public void twoGatesThatAreInputsOfEachOtherAreRejected() {
        GateSpec first  = gate(LogicGate.AND).input(filter(0));
        GateSpec second = gate(LogicGate.OR).input(filter(1));
        first.input(second);
        second.input(first);
        assertRejected(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(2)).input(first)), "LogicCircuit: a gate is an input of itself");
    }

    @Test
    public void vetoRootThatIsAlsoAnInputOfAGateIsRejected() {
        GateSpec veto = gate(LogicGate.AND).input(filter(1));
        assertRejected(LogicCircuit.builder().vetoGate(veto).root(gate(LogicGate.AND).input(filter(0)).input(veto)),
                       "LogicCircuit: the root of a tree is an input of a gate");
    }

    @Test
    public void specThatIsTheRootOfAVetoTreeAndOfTheMainTreeIsRejected() {
        GateSpec both = gate(LogicGate.AND).input(filter(0));
        assertRejected(LogicCircuit.builder().vetoGate(both).root(both), "LogicCircuit: a gate is the root of two trees");
    }

    @Test
    public void specBuiltByAnEarlierBuilderIsRejected() {
        GateSpec child = gate(LogicGate.AND).input(filter(0));
        LogicCircuit.builder().root(gate(LogicGate.OR).input(child)).build();

        assertRejected(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(1)).input(child)), "LogicCircuit: a gate was built by an earlier build, as gate[0]");
    }

    // ---- 64 gates and 64 counters, enforced by LogicCircuit's constructor ----

    @Test
    public void circuitOfSixtyFiveGatesIsRejected() {
        LogicCircuit.Builder builder = LogicCircuit.builder();
        for (int i = 0; i < 64; i++) {
            builder.vetoGate(filter(i + 1));
        }
        assertRejected(builder.root(gate(LogicGate.AND).input(filter(0))), "LogicCircuit: supports at most 64 gates; got 65");
    }

    @Test
    public void circuitOfSixtyFiveCountersIsRejected() {
        GateSpec root = gate(LogicGate.AND);
        for (int i = 0; i < 64; i++) {
            root.input(filter(i).counter(atLeast(1)));
        }
        assertRejected(LogicCircuit.builder().root(root.outputCounter(atLeast(1))), "LogicCircuit: supports at most 64 counters; got 65");
    }

    // ---- a TimeoutTimer may be on any gate ----

    @Test
    public void timeoutTimerOnAChildGateIsAccepted() {
        assertAccepted(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0)).input(gate(LogicGate.OR).input(filter(1)).timer(timer("timeout")))));
    }

    @Test
    public void timeoutTimerOnAVetoRootIsAccepted() {
        assertAccepted(LogicCircuit.builder().vetoGate(gate(LogicGate.AND).input(filter(1)).timer(timer("timeout")))
                                   .root(gate(LogicGate.AND).input(filter(0))));
    }

    @Test
    public void timeoutTimerOnAChildGateOfAVetoTreeIsAccepted() {
        assertAccepted(LogicCircuit.builder().vetoGate(gate(LogicGate.AND).input(filter(1)).input(gate(LogicGate.OR).input(filter(2)).timer(timer("timeout"))))
                                   .root(gate(LogicGate.AND).input(filter(0))));
    }

    @Test
    public void timeoutTimerOnTheMainRootIsAccepted() {
        assertAccepted(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0)).timer(timer("timeout"))));
    }

    // ---- a NOR or NAND gate needs a holding timer or a positive sibling under an AND ----

    @ParameterizedTest
    @ValueSource(ints = {LogicGate.NOR, LogicGate.NAND})
    public void norOrNandRootWithoutATimerIsRejected(int op) {
        assertRejected(LogicCircuit.builder().root(gate(op).input(filter(0)).input(filter(1))), "LogicCircuit: gate[0]" + " is a NOR or NAND gate and needs a timer that holds its match, or an AND parent with an input that is false at activation");
    }

    @Test
    public void norGateWithADelayFromActivatedTimerIsAccepted() {
        assertAccepted(LogicCircuit.builder().root(gate(LogicGate.NOR).input(filter(0)).timer(timer("delayFromActivated"))));
    }

    @Test
    public void norGateUnderAnAndWithAFilterSiblingIsAccepted() {
        assertAccepted(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(2)).input(gate(LogicGate.NOR).input(filter(0)).input(filter(1)))));
    }

    // ---- a gate that feeds a veto does not propagate at activation ----

    @Test
    public void xnorRootOverOneFilterWithAVetoOutputIsRejected() {
        assertRejected(LogicCircuit.builder().root(gate(LogicGate.XNOR).input(filter(0))).output(VetoSignalProcessor.get()),
                       "LogicCircuit: gate[0] is the root, its output is a veto, and it propagates at activation");
    }

    @Test
    public void vetoTreeWhoseRootIsAnXnorOverOneFilterIsRejected() {
        assertRejected(LogicCircuit.builder().vetoGate(gate(LogicGate.XNOR).input(filter(1))).root(gate(LogicGate.AND).input(filter(0))),
                       "LogicCircuit: gate[0] is the root of a veto tree and propagates at activation");
    }

    @Test
    public void xorOverAnXnorChildWithAVetoReversionOutputIsAccepted() {
        assertAccepted(LogicCircuit.builder().root(gate(LogicGate.XOR).input(filter(0))
                                                                      .input(gate(LogicGate.XNOR).input(filter(1)).input(filter(2)))
                                                                      .reversionOutput(VetoSignalProcessor.get())));
    }

    // ---- a timer or an output counter, not both ----

    @ParameterizedTest
    @ValueSource(strings = {"timeout", "delayFromActivated", "delayFromMatch"})
    public void gateWithAnOutputCounterAndATimerIsRejected(String timer) {
        assertRejected(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0)).input(gate(LogicGate.OR).input(filter(1))
                                                                                                    .outputCounter(atLeast(2)).timer(timer(timer)))),
                       "LogicCircuit: gate[0] has both a timer and an output counter");
    }

    @Test
    public void timedRootWhoseBuilderOutputIsACounterIsRejected() {
        ConditionalSignalCounter counted = new ConditionalSignalCounter(0, 1L, atLeast(2));
        assertRejected(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0)).timer(timer("timeout"))).output(counted),
                       "LogicCircuit: gate[0] has both a timer and an output counter");
    }

    @Test
    public void timeoutTimerOnAGateWhoseFilterInputHasAnInputCounterIsAccepted() {
        assertAccepted(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0).counter(atLeast(3))).timer(timer("timeout"))));
    }

    // ---- an output counter on a revertable gate only on the root of a tree ----

    @Test
    public void countedRevertableXnorUnderAnAndIsRejected() {
        assertRejected(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(2))
                                                                      .input(gate(LogicGate.XNOR).input(filter(0)).input(filter(1)).outputCounter(atLeast(1)))),
                       "LogicCircuit: gate[0] is revertable and not the root of a tree, so it cannot have an output counter");
    }

    @Test
    public void countedAndOverAnXorChildUnderAnOrIsRejected() {
        GateSpec countedAnd = gate(LogicGate.AND).input(filter(0)).input(gate(LogicGate.XOR).input(filter(1)).input(filter(3))).outputCounter(atLeast(1));
        assertRejected(LogicCircuit.builder().root(gate(LogicGate.OR).input(filter(2)).input(countedAnd)),
                       "LogicCircuit: gate[1] is revertable and not the root of a tree, so it cannot have an output counter");
    }

    @Test
    public void countedRevertableXnorAsTheMainRootCompletesItsStepOnItsSecondMatch() {
        // step 0: XNOR(B, C) counted atLeast(2) as the root; step 1: AND(B)
        initKBaseWithEmptyRule();
        LogicCircuit counted = LogicCircuit.builder().root(gate(LogicGate.XNOR).input(filter(0)).input(filter(1)).outputCounter(atLeast(2))).build();
        Sequence seq = Sequence.builder(0).step(counted).step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))))
                               .filters(bpattern, cpattern).build();
        SequenceMemory memory = install(seq);
        ConditionalSignalCounter counter = (ConditionalSignalCounter) counted.getGates()[0].getOutput();

        assertThat(memory.getStep()).as("matched at activation, count 1").isZero();
        assertThat(memory.getCounterMemories()[counter.getCounterIndex()]).isEqualTo(1L);

        session.insert(new BEvent(0, "b"));                         // XNOR reverts: one of two
        session.fireAllRules();
        assertThat(memory.getStep()).isZero();
        assertThat(memory.getCounterMemories()[counter.getCounterIndex()]).isEqualTo(1L);

        session.insert(new CEvent(1, "c"));                         // XNOR matches again: count 2
        session.fireAllRules();
        assertThat(memory.getStep()).as("the second match passes the counter").isEqualTo(1);
    }

    // ---- a TimeoutTimer on a gate that matches at activation ----

    @Test
    public void timedXnorRootOverTwoFiltersAdvancesItsStepAtActivationAndLeavesNoJob() {
        // step 0: XNOR(B, C) with a TimeoutTimer; step 1: AND(B)
        initKBaseWithEmptyRule();
        LogicCircuit timed = LogicCircuit.builder().root(gate(LogicGate.XNOR).input(filter(0)).input(filter(1)).timer(timer("timeout"))).build();
        assertThat(timed.isCompletesAtActivation()).isTrue();
        LogicGate timedGate = timed.getGates()[0];
        Sequence seq = Sequence.builder(0).step(timed).step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))))
                               .filters(bpattern, cpattern).build();
        SequenceMemory memory = install(seq);

        assertThat(memory.getStep()).as("advanced at activation").isEqualTo(1);
        assertThat(memory.hasJobHandle(timedGate.getGateIndex())).isFalse();
        assertThat(jobs()).isZero();

        advance(2 * DELAY);
        assertThat(memory.getStep()).as("nothing failed").isEqualTo(1);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
    }

    @Test
    public void timedXnorChildOfAnAndWithAFilterSiblingIsAccepted() {
        assertAccepted(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(2))
                                                                      .input(gate(LogicGate.XNOR).input(filter(0)).input(filter(1)).timer(timer("timeout")))));
    }

    // ---- a held match that reverts through a veto reversion output ----

    @ParameterizedTest
    @ValueSource(strings = {"delayFromActivated", "delayFromMatch"})
    public void heldMatchOfAnXorWithAVetoReversionOutputRestartsTheSequenceWhenItReverts(String timer) {
        // Accepted, for both delay timers. Step 0: XOR(B, C), delay timer, veto reversion
        // output; step 1: AND(B)
        initKBaseWithEmptyRule();
        int[] starts = new int[1];
        LogicCircuit xorStep = LogicCircuit.builder().root(gate(LogicGate.XOR).input(filter(0)).input(filter(1))
                                                                              .timer(timer(timer)).reversionOutput(VetoSignalProcessor.get())).build();
        LogicGate xor = xorStep.getGates()[0];
        Sequence seq = Sequence.builder(0)
                               .onStart(memory -> starts[0]++)
                               .step(xorStep)
                               .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))))
                               .filters(bpattern, cpattern).build();
        SequenceMemory memory = install(seq);
        assertThat(starts[0]).isEqualTo(1);

        session.insert(new BEvent(0, "b"));                         // XOR matches; the delay holds the match
        session.fireAllRules();
        assertThat(memory.getStep()).isZero();
        assertThat(memory.isLogicGateMatched(xor)).as("held").isTrue();
        assertThat(starts[0]).isEqualTo(1);

        session.insert(new CEvent(1, "c"));                         // over-match inside the delay: XOR reverts
        session.fireAllRules();
        assertThat(starts[0]).as("the reversion vetoed: the sequence restarted").isEqualTo(2);
        assertThat(memory.getStep()).isZero();
        assertThat(memory.getLogicGateMemory()[xor.getGateIndex()]).as("the restart cleared B and C").isZero();
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
        assertThat(jobs()).as("only a delay from activation schedules on the new activation").isEqualTo(timer.equals("delayFromActivated") ? 1 : 0);
    }

    // ---- at least one step ----

    @Test
    public void sequenceWithoutStepsIsRejected() {
        assertThatThrownBy(() -> Sequence.builder(0).build()).isInstanceOf(IllegalArgumentException.class)
                                                         .hasMessage("Sequence 0: a sequence needs at least one step");
    }

    // ---- the root checks the slots of its whole tree ----

    @Test
    public void gateThatReadsAFilterIndexEqualToTheNumberOfFiltersIsRejected() {
        initKBaseWithEmptyRule();
        Sequence.Builder builder = Sequence.builder(0).step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(2)))).filters(bpattern, cpattern);
        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class)
                                          .hasMessage("Sequence 0, step 0: gate[0] reads filter 2 but the node has 2 filters");
    }

    @Test
    public void childOutputSlotThatIsAFilterSlotIsRejected() {
        initKBaseWithEmptyRule();
        Sequence child = Sequence.builder(1).outputSlot(1).step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(1)))).build();
        Sequence.Builder root = Sequence.builder(0).step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))))
                                        .step(child).filters(bpattern, cpattern);
        assertThatThrownBy(root::build).isInstanceOf(IllegalArgumentException.class)
                                       .hasMessage("Sequence 0, step 1: sequence 1 has output slot 1, one of the 2 filter slots");
    }

    @Test
    public void twoChildrenWithTheSameOutputSlotAreRejected() {
        initKBaseWithEmptyRule();
        Sequence first  = Sequence.builder(1).outputSlot(2).step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0)))).build();
        Sequence second = Sequence.builder(2).outputSlot(2).step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(1)))).build();
        Sequence.Builder root = Sequence.builder(0).step(first).step(second).filters(bpattern, cpattern);
        assertThatThrownBy(root::build).isInstanceOf(IllegalArgumentException.class)
                                       .hasMessage("Sequence 0, step 1: sequence 2 has output slot 2, which another sequence of the tree has");
    }

    @Test
    public void rootWithFiltersAndAnOutputSlotIsRejected() {
        initKBaseWithEmptyRule();
        Sequence.Builder root = Sequence.builder(0).outputSlot(2).step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))))
                                        .filters(bpattern, cpattern);
        assertThatThrownBy(root::build).isInstanceOf(IllegalArgumentException.class)
                                       .hasMessage("Sequence 0: the root sequence has no output slot; got 2");
    }

    // ---- gate, adapter and counter indexes are 0 to n-1 over the sequence's circuits ----

    @Test
    public void twoCircuitsEachNumberedFromZeroAreRejected() {
        LogicCircuit first  = LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0).counter(atLeast(1)))).build();
        LogicCircuit second = LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(1).counter(atLeast(1)))).build();
        assertThatThrownBy(() -> Sequence.builder(0).step(first).step(second).build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Sequence 0, step 1: the gate indexes of a sequence must be 0 to 1, none repeated; found gate index 0");
    }

    @Test
    public void twoCircuitsNumberedByHandWithAGapAreRejected() {
        LogicCircuit first  = LogicCircuit.builder(0, 0, 0).root(gate(LogicGate.AND).input(filter(0))).build();
        LogicCircuit second = LogicCircuit.builder(2, 2, 0).root(gate(LogicGate.AND).input(filter(1))).build();
        assertThatThrownBy(() -> Sequence.builder(0).step(first).step(second).build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Sequence 0, step 1: the gate indexes of a sequence must be 0 to 1, none repeated; found gate index 2");
    }

    @Test
    public void twoCircuitsGivenAsBuildersAreNumberedOneAfterTheOther() {
        Sequence seq = Sequence.builder(0)
                               .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0).counter(atLeast(1)))))
                               .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(1).counter(atLeast(1)))))
                               .build();
        LogicGate[] gates = seq.getGates();
        assertThat(gates[0].getGateIndex()).isZero();
        assertThat(gates[1].getGateIndex()).isEqualTo(1);
        assertThat(gates[1].getSignalAdapterIndexes()).containsExactly(1);
        assertThat(gates[1].getInputCounters()[0].getCounterIndex()).isEqualTo(1);
    }

    // ---- a looping or vetoing sequence has a step that waits for an event ----

    @Test
    public void loopingSequenceOfTwoActionStepsIsRejected() {
        Sequence.Builder builder = Sequence.builder(0).action(memory -> { }).action(memory -> { }).loop(memory -> memory.getCount() < 2);
        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class)
                                          .hasMessage("Sequence 0: a sequence that loops or has a veto gate needs a step that waits for an event");
    }

    @Test
    public void loopingSequenceOfAnActionAndAChildOfOneActionIsRejected() {
        Sequence child = Sequence.builder(1).action(memory -> { }).build();
        assertThat(child.isCompletesWithoutEvent()).isTrue();
        Sequence.Builder builder = Sequence.builder(0).action(memory -> { }).step(child).loop(memory -> memory.getCount() < 2);
        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class)
                                          .hasMessage("Sequence 0: a sequence that loops or has a veto gate needs a step that waits for an event");
    }

    @Test
    public void loopingSequenceOfAnActionAndAPatternStepRunsThreePasses() {
        // step 0: an action; step 1: AND(B); three passes
        initKBaseWithEmptyRule();
        int[] actions = new int[1];
        Sequence seq = Sequence.builder(0)
                               .action(memory -> actions[0]++)
                               .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))))
                               .loop(memory -> memory.getCount() < 2)
                               .filters(bpattern).build();
        assertThat(seq.isCompletesWithoutEvent()).isFalse();
        SequenceMemory memory = install(seq);

        int fired = 0;
        for (int pass = 1; pass <= 3; pass++) {
            assertThat(actions[0]).as("action of pass " + pass).isEqualTo(pass);
            assertThat(memory.getStep()).isEqualTo(1);
            session.insert(new BEvent(pass, "b"));
            fired += session.fireAllRules();
        }
        assertThat(fired).as("the rule fires once, after the third pass").isEqualTo(1);
        assertThat(memory.getCount()).isEqualTo(3);
        assertThat(actions[0]).isEqualTo(3);
    }

    @Test
    public void labelledStepOfALabelledSequenceThatReadsAFilterBeyondTheNodeNamesBothLabels() {
        initKBaseWithEmptyRule();
        Sequence.Builder builder = Sequence.builder(0).label("payment-flow")
                                           .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))))
                                           .step("validate", LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(9))))
                                           .filters(bpattern, cpattern);

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class)
                                          .hasMessage("Sequence 'payment-flow', step 1 ('validate'): gate[1] reads filter 9 but the node has 2 filters");
    }

    @Test
    public void childGateThatReadsAFilterBeyondTheNodeIsNamedWithItsChildAndTheRootStepThatHoldsIt() {
        initKBaseWithEmptyRule();
        Sequence child = Sequence.builder(1).label("refund").step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(5)))).build();
        Sequence.Builder root = Sequence.builder(0)
                                        .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))))
                                        .step("on-refund", child)
                                        .filters(bpattern, cpattern);

        assertThatThrownBy(root::build).isInstanceOf(IllegalArgumentException.class)
                                       .hasMessage("Sequence 0, step 1 ('on-refund'): sequence 'refund' gate[0] reads filter 5 but the node has 2 filters");
    }

    @Test
    public void labelledSequenceBuilderBuiltTwiceNamesItsLabel() {
        Sequence.Builder builder = Sequence.builder(0).label("payment-flow").step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))));
        builder.build();

        assertThatThrownBy(builder::build).isInstanceOf(IllegalStateException.class)
                                          .hasMessage("Sequence 'payment-flow': build may be called once");
    }

    @Test
    public void circuitRuleBrokenInALabelledStepKeepsTheCircuitBuildersMessageWithTheSequencesGateIndex() {
        // step 0: AND(filter 0), gate 0; step 1: NOR(filter 1) alone, gate 1
        Sequence.Builder builder = Sequence.builder(0).label("payment-flow")
                                           .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))))
                                           .step("validate", LogicCircuit.builder().root(gate(LogicGate.NOR).input(filter(1))));

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class)
                                          .hasMessage("LogicCircuit: gate[1]" + " is a NOR or NAND gate and needs a timer that holds its match, " +
                                                      "or an AND parent with an input that is false at activation");
    }

    @Test
    public void gateRuleBrokenInsideACircuitOfASequenceKeepsTheGateBuildersMessage() {
        // step 0: AND(filter 0), gate 0; step 1: AND(filter 1, OR()), the OR without inputs is gate 1
        Sequence.Builder builder = Sequence.builder(0).label("payment-flow")
                                           .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))))
                                           .step("validate", LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(1)).input(gate(LogicGate.OR))));

        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class)
                                          .hasMessage("LogicGate[1]: a gate must have 1 to 64 inputs; got 0");
    }

    @Test
    public void negativeNumberOfInputGatesIsRejected() {
        // the two filter bindings leave a sum of 1 input, which is a valid number
        assertThatThrownBy(twoFilterAnd().inputGates(-1)::build).isInstanceOf(IllegalArgumentException.class)
                                                                .hasMessage("LogicGate[5]: the number of input gates must be at least 0; got -1");
    }

    @Test
    public void zeroInputGatesBuildsAGateOfItsFilterInputsOnly() {
        LogicGate gate = twoFilterAnd().inputGates(0).build();

        assertThat(gate.getAllMatched()).isEqualTo(0b11L);
        assertThat(gate.getInputGates()).isEmpty();
    }

    private static LogicGate.Builder twoFilterAnd() {
        return LogicGate.builder(5).function(LogicGate.AND).filterBinding(0, 0).filterBinding(1, 1).output(TerminatingSignalProcessor.get());
    }

    private SequenceMemory install(Sequence seq) {
        rule.addSequence(seq);
        kbase.addPackage(pkg);
        createSession();
        return sequencerMemory.getSequenceMemory(seq);
    }

    private static void assertRejected(LogicCircuit.Builder builder, String message) {
        assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class).hasMessage(message);
    }

    private static void assertAccepted(LogicCircuit.Builder builder) {
        assertThatCode(builder::build).doesNotThrowAnyException();
    }

    private static PropagationTimer timer(String kind) {
        switch (kind) {
            case "timeout":            return new TimeoutTimer(new DurationTimer(DELAY));
            case "delayFromActivated": return new DelayFromActivatedTimer(new DurationTimer(DELAY));
            default:                   return new DelayFromMatchTimer(new DurationTimer(DELAY));
        }
    }

    private void advance(long millis) {
        ((SessionPseudoClock) session.getSessionClock()).advanceTime(millis, TimeUnit.MILLISECONDS);
        session.fireAllRules();
    }

    private int jobs() {
        return session.getTimerService().getTimerJobInstances(0).size();
    }
}
