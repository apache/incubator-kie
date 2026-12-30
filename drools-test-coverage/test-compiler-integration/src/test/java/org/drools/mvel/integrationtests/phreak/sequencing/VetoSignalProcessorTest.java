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

import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.VetoSignalProcessor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.filter;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.gate;

public class VetoSignalProcessorTest extends AbstractPhreakSequencerSubsequenceTest {

    private SequenceMemory sequenceMemory;

    @BeforeEach
    public void setup() {
        initKBaseWithEmptyRule();

        seq0 = Sequence.builder(0)
                       .step(LogicCircuit.builder().root(gate(Gates::and).input(filter(0))))
                       .filters(bpattern)
                       .build();
        rule.addSequence(seq0);
        kbase.addPackage(pkg);

        createSession();
        sequenceMemory = sequencerMemory.getSequenceMemory(seq0);
    }

    @Test
    public void vetoProcessorResetsSequenceToStep0() {
        // consume() deactivates the current step, resets to step 0, and re-activates it.
        VetoSignalProcessor.get().consume(sequenceMemory, session);

        assertThat(sequenceMemory.getStep()).isEqualTo(0);
    }

    @Test
    public void vetoProcessorIntOverloadThrows() {
        assertThatThrownBy(() -> VetoSignalProcessor.get().consume(1, sequenceMemory, session))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    public void vetoProcessorIntOverloadExceptionExplainsWhy() {
        assertThatThrownBy(() -> VetoSignalProcessor.get().consume(1, sequenceMemory, session))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("VetoSignalProcessor");
    }
}
