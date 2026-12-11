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

import org.drools.base.base.ClassObjectType;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor;
import org.drools.base.reteoo.sequencing.steps.Step;
import org.drools.base.rule.Pattern;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The active filters of one object type are the bits of one long, at the filter's position among the filters of
 * its type: at most 64 filters per type in a sequence node.
 */
public class PhreakSequencerFilterMaskTest extends AbstractPhreakSequencerSubsequenceTest {

    private static Pattern bEventPattern(String text) {
        Pattern pattern = new Pattern(0, new ClassObjectType(BEvent.class), "b");
        pattern.addConstraint(new AlphaConstraint((Predicate1<BEvent>) b -> b.getText().equals(text)));
        return pattern;
    }

    // One step over the last filter; every other filter is on BEvent and is never active.
    private Sequence sequenceOverLastOf(Pattern[] filters) {
        int last = filters.length - 1;
        LogicGate gate = new LogicGate(Gates::and, 0, new int[]{last}, new int[]{0}, 0);
        gate.setOutput(TerminatingSignalProcessor.get());
        Sequence sequence = new Sequence(0, Step.of(new LogicCircuit(gate)));
        sequence.setFilters(filters);
        return sequence;
    }

    private static Pattern[] bEventFilters(int count) {
        Pattern[] filters = new Pattern[count];
        for (int i = 0; i < count; i++) {
            filters[i] = bEventPattern(i == count - 1 ? "last" : "never");
        }
        return filters;
    }

    @Test
    public void sixtyFiveFiltersOnOneTypeAreRejectedAtBuildTime() {
        initKBaseWithEmptyRule();
        seq0 = sequenceOverLastOf(bEventFilters(65));
        rule.addSequence(seq0);

        assertThatThrownBy(() -> kbase.addPackage(pkg))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("more than 64 filters")
                .hasMessageContaining(BEvent.class.getName());
    }

    @Test
    public void sixtyFourthFilterOnOneTypeIsBit63AndReceivesItsEvent() {
        initKBaseWithEmptyRule();
        seq0 = sequenceOverLastOf(bEventFilters(64));
        rule.addSequence(seq0);
        kbase.addPackage(pkg);

        createSession();
        assertThat(nodeMemory.getActiveFilterMask()).containsExactly(Long.MIN_VALUE);   // bit 63, the sign bit
        assertThat(nodeMemory.getFilters()[63].getActiveBit()).isEqualTo(Long.MIN_VALUE);

        session.insert(new BEvent(0, "never"));
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(0);

        session.insert(new BEvent(1, "last"));
        assertThat(getCurrentStep(sequencerMemory)).as("completed").isEqualTo(-1);
        assertThat(nodeMemory.getActiveFilterMask()).containsExactly(0L);
    }

    @Test
    public void filtersOfInterleavedTypesTakeTheirPositionWithinTheirOwnType() {
        initKBaseWithEmptyRule();
        // Filters B, C, B: the second B filter is position 1 of the BEvent adapter, the C filter position 0 of its own.
        // Step 0 = and(filter 2), step 1 = and(filter 1).
        LogicGate onSecondB = new LogicGate(Gates::and, 0, new int[]{2}, new int[]{0}, 0);
        onSecondB.setOutput(TerminatingSignalProcessor.get());
        LogicGate onC = new LogicGate(Gates::and, 1, new int[]{1}, new int[]{1}, 0);
        onC.setOutput(TerminatingSignalProcessor.get());
        seq0 = new Sequence(0, Step.of(new LogicCircuit(onSecondB)), Step.of(new LogicCircuit(onC)));
        seq0.setFilters(new Pattern[]{bEventPattern("never"), cpattern, bEventPattern("b")});
        rule.addSequence(seq0);
        kbase.addPackage(pkg);

        createSession();
        assertThat(nodeMemory.getActiveFilterMask()).containsExactly(0b10L, 0L);

        session.insert(new BEvent(0, "b"));
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(1);
        assertThat(nodeMemory.getActiveFilterMask()).containsExactly(0L, 0b1L);

        session.insert(new CEvent(0, "c"));
        assertThat(getCurrentStep(sequencerMemory)).as("completed").isEqualTo(-1);
        assertThat(nodeMemory.getActiveFilterMask()).containsExactly(0L, 0L);
    }
}
