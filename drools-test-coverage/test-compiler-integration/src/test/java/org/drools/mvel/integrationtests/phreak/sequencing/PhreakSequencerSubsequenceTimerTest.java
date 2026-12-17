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
import org.drools.base.time.JobHandle;
import org.drools.core.common.InternalFactHandle;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.Sequence.TimeoutController;
import org.drools.base.reteoo.sequencing.steps.Step;
import org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor;
import org.drools.core.time.impl.DurationTimer;
import org.drools.core.time.impl.PseudoClockScheduler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

public class PhreakSequencerSubsequenceTimerTest extends AbstractPhreakSequencerSubsequenceTest {

    @BeforeEach
    public void setup() {
        initKBaseWithEmptyRule();

        LogicGate gate1 = new LogicGate((inputMask, sourceMask) -> Gates.and(inputMask, sourceMask),0,
                                        new int[] {0}, // B
                                        new int[] {0}, //
                                        0);
        gate1.setOutput(TerminatingSignalProcessor.get());
        LogicCircuit circuit1 = new LogicCircuit(gate1);

        LogicGate gate2 = new LogicGate((inputMask, sourceMask) -> Gates.and(inputMask, sourceMask),1,
                                        new int[] {0}, // B
                                        new int[] {1}, //
                                        0);
        gate2.setOutput(TerminatingSignalProcessor.get());
        LogicCircuit circuit2 = new LogicCircuit(gate2);

        LogicGate gate3 = new LogicGate((inputMask, sourceMask) -> Gates.and(inputMask, sourceMask),0,
                                        new int[] {0}, // B
                                        new int[] {0}, //
                                        0);
        gate3.setOutput(TerminatingSignalProcessor.get());
        LogicCircuit circuit3 = new LogicCircuit(gate3);

        LogicGate gate4 = new LogicGate((inputMask, sourceMask) -> Gates.and(inputMask, sourceMask),1,
                                        new int[] {0}, // B
                                        new int[] {1}, //
                                        0);
        gate4.setOutput(TerminatingSignalProcessor.get());
        LogicCircuit circuit4 = new LogicCircuit(gate4);

        seq1 = new Sequence(1, Step.of(circuit1), Step.of(circuit2));
        seq2 = new Sequence(2, Step.of(circuit3), Step.of(circuit4));

        seq0 = new Sequence(0, Step.of(seq1), Step.of(seq2));
        seq0.setFilters(new Pattern[]{bpattern});
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
    }

    @Test
    public void testSubSequenceFailSeq1() {
        seq1.setController(new TimeoutController(new DurationTimer(1000)));
        createSession();

        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);

        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(0);
        InternalFactHandle fhB10 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(sequencerMemory.getCurrentSequence().getSequence()).isEqualTo(seq1);
        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(1);
        PseudoClockScheduler pseudo = (PseudoClockScheduler) session.getTimerService();
        pseudo.advanceTime(2000, TimeUnit.MILLISECONDS);
        session.fireAllRules();

        // check it's all finished
        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(-1);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(0);
    }

    @Test
    public void testSubSequenceFailSeq2() {
        seq1.setController(new TimeoutController(new DurationTimer(1000)));
        seq2.setController(new TimeoutController(new DurationTimer(1000)));
        createSession();

        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);

        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(0);
        InternalFactHandle fhB10 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        SequenceMemory     seq1Memory = sequencerMemory.getSequenceMemory(seq1);
        JobHandle jh1 = seq1Memory.getJobHandle();
        assertThat(jh1).isNotNull();
        assertThat(jh1.isCancel()).isFalse();
        InternalFactHandle fhB20 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        InternalFactHandle fhB30 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(sequencerMemory.getCurrentSequence().getSequence()).isEqualTo(seq2);
        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(1);
        assertThat(seq1Memory.getJobHandle()).isNull();
        assertThat(jh1.isCancel()).isTrue();

        PseudoClockScheduler pseudo = (PseudoClockScheduler) session.getTimerService();
        pseudo.advanceTime(2000, TimeUnit.MILLISECONDS);
        session.fireAllRules();

        // check its all finished
        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(-1);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(0);
    }

    @Test
    public void testSubSequenceComplete() {
        seq1.setController(new TimeoutController(new DurationTimer(1000)));
        seq2.setController(new TimeoutController(new DurationTimer(1000)));
        createSession();

        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);

        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(0);
        InternalFactHandle fhB10 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        SequenceMemory     seq1Memory = sequencerMemory.getSequenceMemory(seq1);
        JobHandle jh1 = seq1Memory.getJobHandle();
        InternalFactHandle fhB20 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        InternalFactHandle fhB30 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        SequenceMemory seq2Memory = sequencerMemory.getSequenceMemory(seq2);
        JobHandle jh2 = seq2Memory.getJobHandle();
        InternalFactHandle fhB40 = (InternalFactHandle) session.insert(new BEvent(0, "b"));

        assertThat(seq1Memory.getJobHandle()).isNull();
        assertThat(jh1.isCancel()).isTrue();

        assertThat(seq2Memory.getJobHandle()).isNull();
        assertThat(jh2.isCancel()).isTrue();

        // check its all finished
        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(-1);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
        assertThat(sequencerMemory.getSequenceMemory(seq0).getStep()).isEqualTo(seq0.getSteps().length);
    }

}
