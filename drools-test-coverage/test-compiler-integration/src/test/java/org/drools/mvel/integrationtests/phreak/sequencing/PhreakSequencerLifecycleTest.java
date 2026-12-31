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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.drools.base.reteoo.SignalAdapter;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.SequencerMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.TimeoutTimer;
import org.drools.base.reteoo.sequencing.steps.AbstractStep.StepFailureHandler;
import org.drools.base.reteoo.sequencing.steps.Step;
import org.drools.core.common.InternalFactHandle;
import org.drools.core.time.impl.DurationTimer;
import org.drools.mvel.integrationtests.phreak.A;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.kie.api.time.SessionPseudoClock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.drools.base.reteoo.sequencing.signalprocessors.ConditionalSignalCounter.atLeast;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.filter;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.gate;

public class PhreakSequencerLifecycleTest extends AbstractPhreakSequencerSubsequenceTest {

    private static final long DEADLINE_MILLIS     = 10_000L;
    private static final long STEP_TIMEOUT_MILLIS = 5_000L;

    private static final String COMPLETION   = "completion";
    private static final String DEADLINE     = "whole-sequence deadline";
    private static final String STEP_TIMEOUT = "step timeout";

    private static final String FACT_UPDATE  = "update of the driving fact";
    private static final String VETO_RESTART = "veto restart";

    @BeforeEach
    public void setup() {
        // two steps under a 10 s TimeoutController: step 0 = AND(B); step 1 = AND(C) with a 5 s TimeoutTimer
        initKBaseWithEmptyRule();
        seq0 = Sequence.builder(0)
                       .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))))
                       .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(1)).timer(new TimeoutTimer(new DurationTimer(STEP_TIMEOUT_MILLIS)))))
                       .completeWithin(new DurationTimer(DEADLINE_MILLIS))
                       .filters(bpattern, cpattern)
                       .build();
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

    @ParameterizedTest(name = "on a start by {0}")
    @ValueSource(strings = {FACT_UPDATE, VETO_RESTART})
    public void onStartThatStopsTheSequenceCallsNoFailureHandlerLeavesNoJobAndDoesNotTouchAnotherTuple(String start) {
        // step 0 = AND(B counted by atLeast(1)) with a 5 s timeout; step 1 = AND(C) with a veto on D; a 10 s deadline.
        // Step 0 has every kind of state that a deactivation resets: an adapter, a job, a gate register and a counter.
        List<String> failures = new ArrayList<>();
        StepFailureHandler recording = (step, cause, source, memory, valueResolver) -> failures.add(cause + " on step " + memory.getStep());
        LogicCircuit countedAndTimed = LogicCircuit.builder()
                .root(gate(LogicGate.AND).input(filter(0).counter(atLeast(1))).timer(new TimeoutTimer(new DurationTimer(STEP_TIMEOUT_MILLIS))))
                .build();
        LogicCircuit vetoed = LogicCircuit.builder(1, 1, 1).vetoGate(filter(2)).root(gate(LogicGate.AND).input(filter(1))).build();
        SequenceMemory[] toStop = new SequenceMemory[1];
        install(Sequence.builder(0)
                        .step(Step.of(countedAndTimed).onFail(recording))
                        .step(Step.of(vetoed).onFail(recording))
                        .onStart(memory -> stopIf(memory == toStop[0], memory))
                        .completeWithin(new DurationTimer(DEADLINE_MILLIS)));
        SequenceMemory first = root();
        session.insert(new BEvent(0, "b"));
        assertThat(first.getStep()).isEqualTo(1);
        InternalFactHandle secondAnchor = (InternalFactHandle) session.insert(new A(1));
        session.fireAllRules();
        SequencerMemory secondSequencer = (SequencerMemory) secondAnchor.getFirstLeftTuple().getContextObject();
        SequenceMemory second = secondSequencer.getSequenceMemory(seq0);
        assertThat(scheduledJobs()).as("two deadlines and the second tuple's step timeout").isEqualTo(3);

        toStop[0] = first;
        if (FACT_UPDATE.equals(start)) {
            session.update(fhA0, fhA0.getObject());
        } else {
            session.insert(new DEvent(0, "d"));
        }
        assertThat(session.fireAllRules()).isZero();

        assertThat(sequencerMemory.getStackDepth()).isZero();
        assertThat(first.isFinished()).isTrue();
        assertThat(first.getSignalAdapters()).allMatch(adapter -> adapter == null || !adapter.isActive());
        assertThat(second.getStep()).isZero();
        assertThat(second.getSignalAdapters()[0].isActive()).as("the second tuple still waits for B").isTrue();
        assertThat(nodeMemory.getFilters()[0].slotsInUse()).as("only the second tuple's slot on filter B").isEqualTo(1);
        assertThat(scheduledJobs()).as("the second tuple's deadline and step timeout").isEqualTo(2);

        session.insert(new BEvent(1, "b"));
        session.insert(new CEvent(1, "c"));
        assertThat(session.fireAllRules()).as("the second tuple completes, the stopped one does not").isEqualTo(1);
        assertThat(second.isFinished()).isTrue();
        assertThat(sequencerMemory.getStackDepth()).isZero();
        assertNoAdapterRegistered(first);
        assertNoJobScheduled();
        assertThat(failures).isEmpty();
    }

    @Test
    public void onStartThatStopsTheStackWhenAChildWhoseFirstStepIsASequenceIsEnteredAgainLeavesEveryLevelTerminal() {
        // root: one step, the middle sequence, in a loop; middle: one step, the inner sequence; inner: AND(B)
        SequenceMemory[] toStop = new SequenceMemory[1];
        Sequence inner = Sequence.builder(2).step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0)))).build();
        Sequence middle = Sequence.builder(1).step(inner).onStart(memory -> stopIf(memory == toStop[0], memory)).build();
        install(Sequence.builder(0).step(middle).loop(memory -> true).completeWithin(new DurationTimer(DEADLINE_MILLIS)));
        SequenceMemory root = root();
        SequenceMemory middleMemory = sequencerMemory.getSequenceMemory(middle);
        SequenceMemory innerMemory = sequencerMemory.getSequenceMemory(inner);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(3);

        toStop[0] = middleMemory;
        session.insert(new BEvent(0, "b"));

        assertThat(root.getCount()).as("stopped on entry to the second pass").isEqualTo(1);
        assertThat(sequencerMemory.getStackDepth()).isZero();
        assertThat(root.isFinished()).isTrue();
        assertThat(middleMemory.isFinished()).isTrue();
        assertThat(innerMemory.isFinished()).isTrue();
        assertNoAdapterRegistered(innerMemory);
        assertNoJobScheduled();
        assertThat(session.fireAllRules()).isZero();
    }

    @Test
    public void failureHandlerThatRestartsAtTheEndOfAPassStartsTheSequenceAgainAtStepZeroAndFurtherEventsCompleteIt() {
        // step 0 = AND(B); step 1 = AND(C), whose handler restarts the sequence; the first onEnd outlasts the 10 s deadline
        List<String> calls = new ArrayList<>();
        StepFailureHandler restarting = (step, cause, source, memory, valueResolver) -> {
            calls.add(cause + " at step " + memory.getStep());
            memory.getSequence().restart(memory, valueResolver);
        };
        LogicCircuit second = LogicCircuit.builder(1, 1, 0).root(gate(LogicGate.AND).input(filter(1))).build();
        install(Sequence.builder(0)
                        .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))))
                        .step(Step.of(second).onFail(restarting))
                        .onStart(memory -> calls.add("onStart at step " + memory.getStep()))
                        .onEnd(memory -> {
                            calls.add("onEnd at step " + memory.getStep());
                            if (calls.size() == 2) {
                                clock().advanceTime(DEADLINE_MILLIS + 1_000, TimeUnit.MILLISECONDS);
                            }
                        })
                        .completeWithin(new DurationTimer(DEADLINE_MILLIS)));
        SequenceMemory root = root();

        session.insert(new BEvent(0, "b"));
        session.insert(new CEvent(0, "c"));

        assertThat(calls).containsExactly("onStart at step 0", "onEnd at step 2", "DEADLINE at step 2", "onStart at step 0");
        assertThat(session.fireAllRules()).as("the pass that outlasted the deadline does not complete").isZero();
        assertThat(root.getStep()).isZero();
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
        assertThat(root.getSignalAdapters()[0].isActive()).as("waits for B").isTrue();
        assertThat(root.getSignalAdapters()[1].isActive()).as("does not wait for C").isFalse();
        assertThat(scheduledJobs()).as("the new attempt's deadline").isEqualTo(1);

        session.insert(new BEvent(1, "b"));
        session.insert(new CEvent(1, "c"));

        assertThat(calls).hasSize(5).endsWith("onEnd at step 2");
        assertThat(session.fireAllRules()).isEqualTo(1);
        assertThat(root.isFinished()).isTrue();
        assertNoAdapterRegistered(root);
        assertNoJobScheduled();
    }

    // In place of the sequence of setup().
    private void install(Sequence.Builder sequence) {
        initKBaseWithEmptyRule();
        snode = null;
        seq0 = sequence.filters(bpattern, cpattern, dpattern).build();
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
        createSession();
    }

    private void stopIf(boolean stop, SequenceMemory memory) {
        if (stop) {
            SequencerMemory stack = memory.getSequencerMemory();
            stack.getSequencer().stop(stack, session);
        }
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
