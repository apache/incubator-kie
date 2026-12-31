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

import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.Sequence.SequenceTimerAction;
import org.drools.base.reteoo.sequencing.Sequence.SequenceTimerJobContext;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.core.time.impl.DurationTimer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.filter;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.gate;

/**
 * What a session reset does to a running sequence: scheduled jobs are dropped, and a timer action that was
 * already queued when the reset ran does nothing.
 */
public class SequencingReviewSessionResetTest extends AbstractPhreakSequencerSubsequenceTest {

    @BeforeEach
    public void setup() {
        initKBaseWithEmptyRule();
        seq0 = Sequence.builder(0)
                       .step(LogicCircuit.builder().root(gate(Gates::and).input(filter(0))))
                       .step(LogicCircuit.builder().root(gate(Gates::and).input(filter(1))))
                       .completeWithin(new DurationTimer(10_000L))
                       .filters(bpattern, cpattern)
                       .build();
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
    }

    /** The session reset clears the timer service after the node memories, so no scheduled job survives. */
    @Test
    public void bug8_sessionResetDropsScheduledJobs() {
        createSession();
        assertThat(session.getTimerService().getTimeToNextJob()).isEqualTo(10_000L);

        session.reset();

        assertThat(session.getTimerService().getTimeToNextJob()).isEqualTo(-1L);
    }

    /**
     * A deadline action that was already queued when the session was reset stands for a job that fired on the
     * timer thread during the reset. Running it afterwards must be a no-op.
     */
    @Test
    public void bug8_deadlineActionQueuedBeforeAResetIsHarmless() {
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);
        SequenceTimerAction queuedBeforeTheReset = new SequenceTimerAction(new SequenceTimerJobContext(session, memory));

        session.reset();

        assertThatCode(() -> queuedBeforeTheReset.execute(session)).doesNotThrowAnyException();
    }
}
