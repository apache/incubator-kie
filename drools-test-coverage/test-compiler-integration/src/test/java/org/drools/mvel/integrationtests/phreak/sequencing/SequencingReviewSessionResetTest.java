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
import org.drools.base.reteoo.sequencing.Sequence.TimeoutController;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor;
import org.drools.base.reteoo.sequencing.steps.Step;
import org.drools.base.rule.Pattern;
import org.drools.core.time.impl.DurationTimer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * What a session reset does to a running sequence: scheduled jobs are dropped, and a timer action that was
 * already queued when the reset ran does nothing.
 */
public class SequencingReviewSessionResetTest extends AbstractPhreakSequencerSubsequenceTest {

    @BeforeEach
    public void setup() {
        initKBaseWithEmptyRule();
        LogicGate step0 = new LogicGate(Gates::and, 0, new int[]{0}, new int[]{0}, 0);
        step0.setOutput(TerminatingSignalProcessor.get());
        LogicGate step1 = new LogicGate(Gates::and, 1, new int[]{1}, new int[]{1}, 0);
        step1.setOutput(TerminatingSignalProcessor.get());
        seq0 = new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1)));
        seq0.setFilters(new Pattern[]{bpattern, cpattern});
        seq0.setController(new TimeoutController(new DurationTimer(10_000L)));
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
