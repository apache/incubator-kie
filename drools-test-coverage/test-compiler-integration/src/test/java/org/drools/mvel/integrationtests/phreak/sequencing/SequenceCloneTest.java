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
import org.drools.base.reteoo.sequencing.Sequence.TimeoutController;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.rule.Pattern;
import org.drools.base.rule.RuleConditionElement;
import org.drools.core.time.impl.DurationTimer;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.filter;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.gate;

public class SequenceCloneTest {

    @Test
    public void cloneDoesNotThrow() {
        Sequence original = Sequence.builder(0).step(LogicCircuit.builder().root(gate(Gates::and).input(filter(0)))).build();

        RuleConditionElement clone = original.clone();

        assertThat(clone).isNotNull();
        assertThat(clone).isNotSameAs(original);
    }

    @Test
    public void clonePreservesDescriptors() {
        Sequence original = Sequence.builder(0)
                                    .step(LogicCircuit.builder().root(gate(Gates::and).input(filter(0))))
                                    .completeWithin(new DurationTimer(10_000L))
                                    .filters(new Pattern(0, new ClassObjectType(BEvent.class)))
                                    .build();

        Sequence clone = (Sequence) original.clone();

        assertThat(clone.getSteps()).isSameAs(original.getSteps());
        assertThat(clone.getGates()).isSameAs(original.getGates());
        assertThat(clone.getFilters()).isSameAs(original.getFilters()).isNotNull();
        assertThat(clone.getController()).isSameAs(original.getController()).isInstanceOf(TimeoutController.class);
        assertThat(clone).isNotSameAs(original);
    }

    @Test
    public void cloneHasTheOwnedSlotsOfItsOriginal() {
        // 2 steps: step 0 is AND over filters 0 and 1, step 1 is AND over filters 1 and 2 (filter 1 on both steps)
        Sequence original = Sequence.builder(0)
                                    .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0)).input(filter(1))))
                                    .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(1)).input(filter(2))))
                                    .build();

        Sequence clone = (Sequence) original.clone();

        assertThat(original.getOwnedSlots()).containsExactly(0, 1, 1, 2);
        assertThat(clone.getOwnedSlots()).isSameAs(original.getOwnedSlots());
    }
}
