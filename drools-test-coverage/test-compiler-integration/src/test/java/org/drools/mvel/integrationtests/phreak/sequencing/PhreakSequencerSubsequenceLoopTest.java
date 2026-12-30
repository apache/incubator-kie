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

import org.drools.core.common.InternalFactHandle;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.Sequence;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.filter;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.gate;

public class PhreakSequencerSubsequenceLoopTest extends AbstractPhreakSequencerSubsequenceTest {

    @BeforeEach
    public void setup() {
        initKBaseWithEmptyRule();

        seq1 = Sequence.builder(1).step(andOverB()).step(andOverB()).loop(m -> m.getCount() < 2).build();
        seq2 = Sequence.builder(2).step(andOverB()).step(andOverB()).loop(m -> m.getCount() < 2).build();
        seq0 = Sequence.builder(0).step(seq1).step(seq2).filters(bpattern).build();
        rule.addSequence(seq0);
    }

    private static LogicCircuit.Builder andOverB() {
        return LogicCircuit.builder().root(gate(Gates::and).input(filter(0)));
    }

    @Test
    public void testSubSequence() {
        kbase.addPackage(pkg);

        createSession();

        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);

        assertThat(sequencerMemory.getParentSequence(sequencerMemory.getCurrentSequence()).getSequence()).isSameAs(seq0);
        assertThat(sequencerMemory.getCurrentSequence().getSequence()).isSameAs(seq1);
        assertThat(sequencerMemory.getCurrentSequence().getSequence()).isSameAs(seq1);

        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(0);
        InternalFactHandle fhB10 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(1);
        InternalFactHandle fhB11 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(0); // looped back to first step, but still seq1
        assertThat(sequencerMemory.getSequenceMemory(seq1).getCount()).isEqualTo(1); // first loop
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);
        assertThat(sequencerMemory.getCurrentSequence().getSequence()).isSameAs(seq1);

        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(0);
        InternalFactHandle fhB12 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(1);
        InternalFactHandle fhB13 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(0); // looped back to first step, but still seq1
        assertThat(sequencerMemory.getSequenceMemory(seq1).getCount()).isEqualTo(2); // second loop
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);
        assertThat(sequencerMemory.getCurrentSequence().getSequence()).isSameAs(seq1);

        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(0);
        InternalFactHandle fhB14 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(1);
        InternalFactHandle fhB15 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(0); // looped back to first step, but now seq2
        assertThat(sequencerMemory.getSequenceMemory(seq1).getCount()).isEqualTo(3);

        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);
        assertThat(sequencerMemory.getParentSequence(sequencerMemory.getCurrentSequence()).getSequence()).isSameAs(seq0);
        assertThat(sequencerMemory.getCurrentSequence().getSequence()).isSameAs(seq2); // now on subsequence seq2

        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(0);
        InternalFactHandle fhB20 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(1);
        InternalFactHandle fhB21 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(0); // looped back to first step, but still seq1
        assertThat(sequencerMemory.getSequenceMemory(seq2).getCount()).isEqualTo(1); // second loop
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);
        assertThat(sequencerMemory.getCurrentSequence().getSequence()).isSameAs(seq2);

        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(0);
        InternalFactHandle fhB22 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(1);
        InternalFactHandle fhB23 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(0); // looped back to first step, but still seq1
        assertThat(sequencerMemory.getSequenceMemory(seq2).getCount()).isEqualTo(2); // second loop
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);
        assertThat(sequencerMemory.getCurrentSequence().getSequence()).isSameAs(seq2);

        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(0);
        InternalFactHandle fhB24 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(1);
        InternalFactHandle fhB25 = (InternalFactHandle) session.insert(new BEvent(0, "b")); // it finishes after this

        // check its all finished
        assertThat(getCurrentSequenceStep(sequencerMemory)).isEqualTo(-1);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
        assertThat(sequencerMemory.getSequenceMemory(seq0).getStep()).isEqualTo(seq0.getSteps().length);
    }

}
