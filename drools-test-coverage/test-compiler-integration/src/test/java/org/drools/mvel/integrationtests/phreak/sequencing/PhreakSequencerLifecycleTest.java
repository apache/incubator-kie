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

import org.drools.base.reteoo.SignalAdapter;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.Sequence.TimeoutController;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.TimeoutTimer;
import org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor;
import org.drools.base.reteoo.sequencing.steps.Step;
import org.drools.base.rule.Pattern;
import org.drools.core.time.impl.DurationTimer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.kie.api.time.SessionPseudoClock;

import static org.assertj.core.api.Assertions.assertThat;

public class PhreakSequencerLifecycleTest extends AbstractPhreakSequencerSubsequenceTest {

    private static final long DEADLINE_MILLIS     = 10_000L;
    private static final long STEP_TIMEOUT_MILLIS = 5_000L;

    private static final String COMPLETION   = "completion";
    private static final String DEADLINE     = "whole-sequence deadline";
    private static final String STEP_TIMEOUT = "step timeout";

    @BeforeEach
    public void setup() {
        // two steps under a 10 s TimeoutController: step 0 = AND(B); step 1 = AND(C) with a 5 s TimeoutTimer
        initKBaseWithEmptyRule();
        LogicGate bGate = new LogicGate(LogicGate.AND, 0, new int[]{0}, new int[]{0}, 0);
        bGate.setOutput(TerminatingSignalProcessor.get());
        LogicGate timedCGate = new LogicGate(LogicGate.AND, 1, new int[]{1}, new int[]{1}, 0);
        timedCGate.setOutput(TerminatingSignalProcessor.get());
        timedCGate.setPropagationTimer(new TimeoutTimer(new DurationTimer(STEP_TIMEOUT_MILLIS)));

        seq0 = new Sequence(0, Step.of(new LogicCircuit(bGate)), Step.of(new LogicCircuit(timedCGate)));
        seq0.setFilters(new Pattern[]{bpattern, cpattern});
        seq0.setController(new TimeoutController(new DurationTimer(DEADLINE_MILLIS)));
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
        createSession();
    }

    @Test
    public void completionFiresTheRuleOnceAndLeavesTheRootOnTheStackWithNoAdapterAndNoJob() {
        SequenceMemory root = root();
        assertThat(scheduledJobs()).as("the deadline").isEqualTo(1);

        session.insert(new BEvent(0, "b"));
        assertThat(scheduledJobs()).as("the deadline and step 1's timeout").isEqualTo(2);
        session.insert(new CEvent(0, "c"));

        assertThat(session.fireAllRules()).isEqualTo(1);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
        assertThat(sequencerMemory.getCurrentSequence()).isSameAs(root);
        assertThat(root.getStep()).isEqualTo(seq0.getSteps().length);
        assertNoAdapterRegistered(root);
        assertNoJobScheduled();

        clock().advanceTime(DEADLINE_MILLIS * 2, TimeUnit.MILLISECONDS);
        assertThat(session.fireAllRules()).as("no late failure and no second match").isZero();
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
    }

    @ParameterizedTest(name = "failure by the {0}")
    @ValueSource(strings = {DEADLINE, STEP_TIMEOUT})
    public void failureEmptiesTheStackLeavesTheRootTerminalAndALaterMatchingEventChangesNothing(String failure) {
        SequenceMemory root = root();

        int stepAtFailure = failBy(failure);

        assertThat(sequencerMemory.getStackDepth()).isZero();
        assertThat(sequencerMemory.getCurrentSequence()).isNull();
        assertThat(sequencerMemory.getSequenceMemory(seq0)).isSameAs(root);
        assertThat(root.getStep()).isEqualTo(seq0.getSteps().length);
        assertNoAdapterRegistered(root);
        assertNoJobScheduled();

        int stepEpoch = root.getStepEpoch();
        session.insert(stepAtFailure == 0 ? new BEvent(1, "b") : new CEvent(1, "c"));
        assertThat(session.fireAllRules()).isZero();
        assertThat(root.getStep()).isEqualTo(seq0.getSteps().length);
        assertThat(root.getStepEpoch()).as("no step change").isEqualTo(stepEpoch);
        assertThat(sequencerMemory.getStackDepth()).isZero();
        assertNoAdapterRegistered(root);
    }

    @ParameterizedTest(name = "after {0}")
    @ValueSource(strings = {COMPLETION, DEADLINE, STEP_TIMEOUT})
    public void deletingTheDrivingFactAfterTheSequenceEndedEmptiesTheStackWithoutThrowing(String end) {
        SequenceMemory root = root();
        if (COMPLETION.equals(end)) {
            session.insert(new BEvent(0, "b"));
            session.insert(new CEvent(0, "c"));
            assertThat(session.fireAllRules()).isEqualTo(1);
        } else {
            failBy(end);
        }
        int stepEpoch = root.getStepEpoch();

        session.delete(fhA0);
        assertThat(session.fireAllRules()).isZero();

        assertThat(sequencerMemory.getStackDepth()).isZero();
        assertThat(sequencerMemory.getCurrentSequence()).isNull();
        assertThat(root.getStep()).isEqualTo(seq0.getSteps().length);
        assertThat(root.getStepEpoch()).as("the stop deactivated nothing").isEqualTo(stepEpoch);
        assertNoAdapterRegistered(root);
        assertNoJobScheduled();
    }

    @ParameterizedTest(name = "after failure by the {0}")
    @ValueSource(strings = {DEADLINE, STEP_TIMEOUT})
    public void updatingTheDrivingFactAfterAFailureRestartsTheRootAtStepZeroWithOneDeadline(String failure) {
        SequenceMemory root = root();
        failBy(failure);

        session.update(fhA0, fhA0.getObject());
        assertThat(session.fireAllRules()).isZero();

        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
        assertThat(sequencerMemory.getCurrentSequence()).isSameAs(root);
        assertThat(root.getStep()).isZero();
        assertThat(scheduledJobs()).isEqualTo(1);
        assertThat(session.getTimerService().getTimeToNextJob()).as("a full new deadline").isEqualTo(DEADLINE_MILLIS);
        SignalAdapter[] adapters = root.getSignalAdapters();
        assertThat(adapters[0].isActive()).as("step 0's adapter").isTrue();

        session.insert(new BEvent(2, "b"));
        session.insert(new CEvent(2, "c"));
        assertThat(session.fireAllRules()).as("the restarted run completes").isEqualTo(1);
    }

    @Test
    public void secondAbortOfTheSameMemoryOnlyAdvancesTheRunEpoch() {
        SequenceMemory root = root();
        session.insert(new BEvent(0, "b"));
        assertThat(session.fireAllRules()).isZero();
        assertThat(root.getStep()).isEqualTo(1);

        seq0.abort(root, session);
        assertThat(root.getStep()).isEqualTo(seq0.getSteps().length);
        assertNoAdapterRegistered(root);
        assertNoJobScheduled();
        assertThat(sequencerMemory.getStackDepth()).as("abort leaves the stack to stop").isEqualTo(1);
        int stepEpoch = root.getStepEpoch();
        int runEpoch = root.getRunEpoch();

        seq0.abort(root, session);

        assertThat(root.getStep()).isEqualTo(seq0.getSteps().length);
        assertThat(root.getStepEpoch()).as("no step deactivated or set").isEqualTo(stepEpoch);
        assertThat(root.getRunEpoch()).isEqualTo(runEpoch + 1);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
        assertNoAdapterRegistered(root);
        assertNoJobScheduled();
        assertThat(session.fireAllRules()).isZero();
    }

    private int failBy(String failure) {
        if (DEADLINE.equals(failure)) {
            clock().advanceTime(DEADLINE_MILLIS + 1_000, TimeUnit.MILLISECONDS);
            assertThat(session.fireAllRules()).isZero();
            return 0;
        }
        clock().advanceTime(1_000, TimeUnit.MILLISECONDS);
        session.insert(new BEvent(0, "b"));
        assertThat(session.fireAllRules()).isZero();
        assertThat(root().getStep()).isEqualTo(1);
        clock().advanceTime(STEP_TIMEOUT_MILLIS + 1_000, TimeUnit.MILLISECONDS);   // past step 1's timeout, before the deadline
        assertThat(session.fireAllRules()).isZero();
        return 1;
    }

    private SequenceMemory root() {
        return sequencerMemory.getSequenceMemory(seq0);
    }

    private void assertNoAdapterRegistered(SequenceMemory root) {
        assertThat(nodeMemory.getActiveFilterMask()).containsOnly(0L);
        for (SignalAdapter adapter : root.getSignalAdapters()) {
            assertThat(adapter == null || !adapter.isActive()).isTrue();
        }
    }

    private void assertNoJobScheduled() {
        assertThat(session.getTimerService().getTimeToNextJob()).isEqualTo(-1);
        assertThat(scheduledJobs()).isZero();
    }

    private SessionPseudoClock clock() {
        return (SessionPseudoClock) session.getSessionClock();
    }

    private int scheduledJobs() {
        return session.getTimerService().getTimerJobInstances(0).size();
    }
}
