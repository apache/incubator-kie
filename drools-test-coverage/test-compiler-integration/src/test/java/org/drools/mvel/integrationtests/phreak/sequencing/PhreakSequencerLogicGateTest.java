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

import org.drools.base.rule.Pattern;
import org.drools.core.common.InternalFactHandle;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGateOutputSignalProcessor;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.signalprocessors.SignalIndex;
import org.drools.base.reteoo.sequencing.steps.Step;
import org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor;
import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.DelayFromMatchTimer;
import org.drools.base.reteoo.sequencing.signalprocessors.SignalProcessor;
import org.drools.base.reteoo.sequencing.signalprocessors.VetoSignalProcessor;
import org.drools.core.time.impl.DurationTimer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kie.api.time.SessionPseudoClock;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

public class PhreakSequencerLogicGateTest extends AbstractPhreakSequencerSubsequenceTest {

    @BeforeEach
    public void setup() {
        initKBaseWithEmptyRule();
    }

    @Test
    public void testAnd() {
        LogicGate gate1 = new LogicGate((inputMask, sourceMask) -> Gates.and(inputMask, sourceMask),0,
                                        new int[] {0, 1}, // B and C
                                        new int[] {0, 1}, // Each SignalAdapter must be in a unique index  for the Sequence
                                        0);

        gate1.setOutput(TerminatingSignalProcessor.get());

        LogicCircuit circuit1 = new LogicCircuit(gate1);

        Sequence seq = new Sequence(0, Step.of(circuit1));
        seq.setFilters(new Pattern[]{bpattern, cpattern, dpattern, epattern});
        rule.addSequence(seq);
        kbase.addPackage(pkg);

        createSession();
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0); // step 0
        session.insert(new BEvent(0, "b"));
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0); // step 0
         session.insert(new CEvent(0, "c"));
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(-1); // terminated

        // reverse B and C
        createSession();
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0); // step 0
        session.insert(new CEvent(0, "c"));

        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0); // step 0
        session.insert(new BEvent(0, "b"));
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(-1); // terminated
    }

    @Test
    public void testOr() {
        LogicGate gate1 = new LogicGate((inputMask, sourceMask) -> Gates.or(inputMask, sourceMask),0,
                                        new int[] {0, 1}, // B and C
                                        new int[] {0, 1}, // Each SignalAdapter must be in a unique index  for the Sequence
                                        0);

        gate1.setOutput(TerminatingSignalProcessor.get());

        LogicCircuit circuit1 = new LogicCircuit(gate1);

        Sequence seq = new Sequence(0, Step.of(circuit1));
        seq.setFilters(new Pattern[]{bpattern, cpattern, dpattern, epattern});
        rule.addSequence(seq);
        kbase.addPackage(pkg);

        createSession();
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0); // step 0
        session.insert(new BEvent(0, "b"));

        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(-1); // terminated

        // reverse B and C
        createSession();
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0); // step 0
        InternalFactHandle fhC0 = (InternalFactHandle) session.insert(new CEvent(0, "c"));

        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(-1); // terminated
    }


    @Test
    public void testComposite() {
        LogicGate gate1 = new LogicGate((inputMask, sourceMask) -> Gates.and(inputMask, sourceMask),0,
                                        new int[] {0, 1}, // B and C
                                        new int[] {0, 1}, // Each SignalAdapter must be in a unique index  for the Sequence
                                        0);

        LogicGate gate2 = new LogicGate((inputMask, sourceMask) -> Gates.and(inputMask, sourceMask),1,
                                        new int[] {2}, // D
                                        new int[] {2}, // D
                                        1);

        gate1.setOutput(new LogicGateOutputSignalProcessor(SignalIndex.of(gate2, 2))); // gate bits must come after signals
        gate2.setOutput(TerminatingSignalProcessor.get());
        gate2.setInputGates(gate1);

        LogicCircuit circuit1 = new LogicCircuit(gate1, gate2);

        Sequence seq = new Sequence(0, Step.of(circuit1));
        seq.setFilters(new Pattern[]{bpattern, cpattern, dpattern, epattern});
        rule.addSequence(seq);
        kbase.addPackage(pkg);

        // D last
        createSession();
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0); // step 0
        session.insert(new BEvent(0, "b"));
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0); // step 0
        session.insert(new CEvent(0, "c"));
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0); // step 0

        // now it'll transition
        session.insert(new DEvent(0, "d"));
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(-1); // terminated

        // change order, D first
        createSession();
        session.insert(new DEvent(0, "d"));
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0); // step 0

        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0); // step 0
        session.insert(new BEvent(0, "b"));
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0); // step 0

        // now it'll transition
        session.insert(new CEvent(0, "c"));
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(-1); // terminated
    }

    @Test
    public void orGateHoldingADelayedMatchIgnoresAnEventOnItsOtherInputAndKeepsItsOneJobAndDueTime() {
        // step 0: OR of B (filter 0) and C (filter 1) under a 1000 ms DelayFromMatchTimer; step 1: D (filter 2)
        LogicGate orGate = new LogicGate(LogicGate.OR, 0, new int[] {0, 1}, new int[] {0, 1}, 0);
        orGate.setPropagationTimer(new DelayFromMatchTimer(new DurationTimer(1000)));
        orGate.setOutput(TerminatingSignalProcessor.get());
        LogicGate dGate = new LogicGate(LogicGate.AND, 0, new int[] {2}, new int[] {2}, 0);
        dGate.setOutput(TerminatingSignalProcessor.get());

        seq0 = new Sequence(0, Step.of(new LogicCircuit(orGate)), Step.of(new LogicCircuit(dGate)));
        seq0.setFilters(new Pattern[]{bpattern, cpattern, dpattern});
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);
        SessionPseudoClock clock = (SessionPseudoClock) session.getSessionClock();

        session.insert(new BEvent(0, "b"));
        assertThat(memory.isLogicGateMatched(orGate)).as("match held").isTrue();
        assertThat(scheduledJobs()).isEqualTo(1);
        assertThat(session.getTimerService().getTimeToNextJob()).isEqualTo(1000);

        clock.advanceTime(400, TimeUnit.MILLISECONDS);
        session.insert(new CEvent(0, "c"));
        assertThat(memory.getLogicGateMemory()[0]).as("C's bit is stored").isEqualTo(0b11L);
        assertThat(scheduledJobs()).as("not rescheduled").isEqualTo(1);
        assertThat(session.getTimerService().getTimeToNextJob()).as("due time not moved").isEqualTo(600);
        assertThat(memory.getStep()).isEqualTo(0);

        clock.advanceTime(600, TimeUnit.MILLISECONDS);
        session.fireAllRules();
        assertThat(memory.getStep()).as("released at the first match's due time").isEqualTo(1);
        assertThat(scheduledJobs()).isEqualTo(0);
    }

    @Test
    public void xorWithAVetoReversionOutputThatStopsMatchingThroughClearInputBitClearsItsParentBitAndDoesNotRestart() {
        // One step: AND(E, XOR(D, XNOR(B, C))). XNOR gate 0 on B (filter 0) and C (filter 1); XOR gate 1 on D (filter 2)
        // at bit 1 and the XNOR at bit 2, reversion output the veto; AND gate 2 on E (filter 3) at bit 1 and the XOR at bit 2.
        LogicGate xnorGate = new LogicGate(LogicGate.XNOR, 0, new int[] {0, 1}, new int[] {0, 1}, 0, true);
        LogicGate xorGate  = new LogicGate(LogicGate.XOR, 1, new int[] {2}, new int[] {2}, 1, true);
        LogicGate andGate  = new LogicGate(LogicGate.AND, 2, new int[] {3}, new int[] {3}, 1, true);
        xnorGate.setOutput(new LogicGateOutputSignalProcessor(SignalIndex.of(xorGate, 2)));
        xorGate.setInputGates(xnorGate);
        xorGate.setReversionOutput(VetoSignalProcessor.get());
        xorGate.setOutput(new LogicGateOutputSignalProcessor(SignalIndex.of(andGate, 2)));
        andGate.setInputGates(xorGate);
        andGate.setOutput(TerminatingSignalProcessor.get());

        seq0 = new Sequence(0, Step.of(new LogicCircuit(xnorGate, xorGate, andGate)));
        seq0.setFilters(new Pattern[]{bpattern, cpattern, dpattern, epattern});
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        // XNOR of no inputs is true at activation and carries the XOR, which sets the AND's bit 2
        assertThat(memory.isLogicGateMatched(xnorGate)).isTrue();
        assertThat(memory.isLogicGateMatched(xorGate)).isTrue();
        assertThat(memory.getLogicGateMemory()[2]).isEqualTo(0b10L);

        session.insert(new BEvent(0, "b"));

        assertThat(memory.isLogicGateMatched(xnorGate)).as("XNOR reverted").isFalse();
        assertThat(memory.isLogicGateMatched(xorGate)).as("XOR lost its match through clearInputBit").isFalse();
        assertThat(memory.getLogicGateMemory()[2]).as("AND's bit for the XOR cleared").isEqualTo(0L);
        assertThat(sequencerMemory.getData().getOrNull(0)).as("not restarted: B's slot is still set").isNotNull();
        assertThat(memory.getStep()).isEqualTo(0);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
    }

    @Test
    public void gateWithNoTimerThatCannotRevertNeverSetsItsMatchedBitWhenItMatchesAndPropagates() {
        // One step: AND of B (filter 0) and C (filter 1), not revertable, no timer; its output records what it sees.
        LogicGate andGate = new LogicGate(LogicGate.AND, 0, new int[] {0, 1}, new int[] {0, 1}, 0);
        List<Boolean> matchedSeenByOutput = new ArrayList<>();
        List<Long> registerSeenByOutput = new ArrayList<>();
        andGate.setOutput(new SignalProcessor() {
            @Override
            public void consume(SequenceMemory memory, ValueResolver valueResolver) {
                matchedSeenByOutput.add(memory.isLogicGateMatched(andGate));
                registerSeenByOutput.add(memory.getLogicGateMemory()[0]);
            }

            @Override
            public void consume(long signalBitMask, SequenceMemory memory, ValueResolver valueResolver) {
                throw new UnsupportedOperationException();
            }

            @Override
            protected void reset(SequenceMemory memory, ValueResolver valueResolver) {
            }
        });
        LogicCircuit circuit = new LogicCircuit(andGate);
        assertThat(andGate.getMatchedBit()).as("in a circuit, so its bit can be seen").isEqualTo(1L);

        seq0 = new Sequence(0, Step.of(circuit));
        seq0.setFilters(new Pattern[]{bpattern, cpattern});
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        session.insert(new BEvent(0, "b"));
        session.insert(new CEvent(0, "c"));
        session.insert(new BEvent(1, "b"));
        session.insert(new CEvent(1, "c"));

        assertThat(matchedSeenByOutput).as("propagated twice, bit never set").containsExactly(false, false);
        assertThat(registerSeenByOutput).as("register zeroed before the output").containsExactly(0L, 0L);
        assertThat(memory.isLogicGateMatched(andGate)).isFalse();
        assertThat(memory.getStep()).as("the recording output ends no step").isEqualTo(0);
    }

    private int scheduledJobs() {
        return session.getTimerService().getTimerJobInstances(0).size();
    }
}
