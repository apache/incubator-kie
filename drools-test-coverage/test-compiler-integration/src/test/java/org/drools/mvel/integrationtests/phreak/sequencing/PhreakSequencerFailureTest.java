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

import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.SignalAdapter;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.FailureCause;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.Sequence.TimeoutController;
import org.drools.base.reteoo.sequencing.signalprocessors.ConditionalSignalCounter;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.DelayFromActivatedTimer;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.DelayFromMatchTimer;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.TimeoutTimer;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGateOutputSignalProcessor;
import org.drools.base.reteoo.sequencing.signalprocessors.SignalIndex;
import org.drools.base.reteoo.sequencing.signalprocessors.SignalProcessor;
import org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor;
import org.drools.base.reteoo.sequencing.signalprocessors.VetoSignalProcessor;
import org.drools.base.reteoo.sequencing.steps.AbstractStep.FailStackFailureHandler;
import org.drools.base.reteoo.sequencing.steps.AbstractStep.StepFailureHandler;
import org.drools.base.reteoo.sequencing.steps.Step;
import org.drools.base.reteoo.sequencing.steps.Step.StepFactory;
import org.drools.base.rule.Pattern;
import org.drools.core.time.impl.DurationTimer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.kie.api.time.SessionPseudoClock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.drools.base.reteoo.sequencing.signalprocessors.ConditionalSignalCounter.exactly;

public class PhreakSequencerFailureTest extends AbstractPhreakSequencerSubsequenceTest {

    private static final long TIMER_MILLIS = 1_000L;

    private SignalProcessor failingSource;

    @BeforeEach
    public void setup() {
        initKBaseWithEmptyRule();
    }

    // Root: step 0 is the child, step 1 is E (filter 3). Child: step 0 fails by the site's cause, step 1 is D (filter 2).
    // DEADLINE: the child is under a TimeoutController of 1 s and step 0 is AND(B) with no B.
    // STEP_TIMEOUT / DELAY: step 0 is AND(B) with a TimeoutTimer / DelayFromActivatedTimer of 1 s and no B.
    // COUNTER: step 0 is AND(B counted by exactly(2), C) with no C; the third B fails it.
    private void childFailingBy(FailureCause cause, StepFailureHandler childStepHandler) {
        LogicGate failingGate;
        if (cause == FailureCause.COUNTER) {
            failingGate = new LogicGate(LogicGate.AND, 0, new int[]{0, 1}, new int[]{0, 1}, 0);
            ConditionalSignalCounter twoBs = new ConditionalSignalCounter(0, 1L, exactly(2));
            twoBs.setOutput(failingGate);
            failingGate.setInputCounters(new ConditionalSignalCounter[]{twoBs, null});
            failingSource = twoBs;
        } else {
            failingGate = new LogicGate(LogicGate.AND, 0, new int[]{0}, new int[]{0}, 0);
            if (cause == FailureCause.STEP_TIMEOUT) {
                failingGate.setPropagationTimer(new TimeoutTimer(new DurationTimer(TIMER_MILLIS)));
            } else if (cause == FailureCause.DELAY) {
                failingGate.setPropagationTimer(new DelayFromActivatedTimer(new DurationTimer(TIMER_MILLIS)));
            }
            failingSource = cause == FailureCause.DEADLINE ? null : failingGate;
        }
        failingGate.setOutput(TerminatingSignalProcessor.get());
        StepFactory failingStep = Step.of(new LogicCircuit(failingGate));
        if (childStepHandler != null) {
            failingStep = failingStep.onFail(childStepHandler);
        }

        seq1 = new Sequence(1, failingStep, step(gate(1, 2, 2)));
        if (cause == FailureCause.DEADLINE) {
            seq1.setController(new TimeoutController(new DurationTimer(TIMER_MILLIS)));
        }
        seq0 = new Sequence(0, Step.of(seq1), step(gate(0, 3, 0)));
        install(bpattern, cpattern, dpattern, epattern);
        assertThat(sequencerMemory.getStackDepth()).as("the child is active").isEqualTo(2);
    }

    private void fail(FailureCause cause) {
        if (cause == FailureCause.COUNTER) {
            session.insert(new BEvent(0, "b"));
            session.insert(new BEvent(1, "b"));
            session.insert(new BEvent(2, "b"));
        } else {
            advance(2 * TIMER_MILLIS);
        }
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(FailureCause.class)
    public void failureInsideAChildWithTheDefaultHandlerStopsTheWholeStack(FailureCause cause) {
        childFailingBy(cause, null);
        SequenceMemory root = memoryOf(seq0);
        SequenceMemory child = memoryOf(seq1);

        fail(cause);

        assertThat(sequencerMemory.getStackDepth()).isZero();
        assertThat(root.getStep()).isEqualTo(seq0.getSteps().length);
        assertThat(child.getStep()).isEqualTo(seq1.getSteps().length);
        assertNoAdapterRegistered(root, child);
        assertNoJobScheduled();
        assertThat(session.fireAllRules()).isZero();
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(FailureCause.class)
    public void failureInsideAChildCallsTheHandlerOfTheChildsStepOnceWithTheSitesCauseAndSource(FailureCause cause) {
        RecordingHandler handler = new RecordingHandler(true);
        childFailingBy(cause, handler);
        SequenceMemory child = memoryOf(seq1);

        fail(cause);
        advance(10 * TIMER_MILLIS);

        assertThat(handler.calls).hasSize(1);
        handler.assertCall(0, seq1.getSteps()[0], cause, failingSource, child);
        assertThat(handler.calls.get(0).stepOfMemory).as("the failing step was current").isZero();
        assertThat(sequencerMemory.getStackDepth()).as("the handler passed on to the default").isZero();
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(FailureCause.class)
    public void failureInsideAChildWithAHandlerThatDoesNothingLeavesTheChildWaitingOnTheSameStep(FailureCause cause) {
        RecordingHandler handler = new RecordingHandler(false);
        childFailingBy(cause, handler);
        SequenceMemory root = memoryOf(seq0);
        SequenceMemory child = memoryOf(seq1);

        fail(cause);

        assertThat(handler.calls).hasSize(1);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);
        assertThat(sequencerMemory.getCurrentSequence()).isSameAs(child);
        assertThat(root.getStep()).isZero();
        assertThat(child.getStep()).isZero();
        int[] adapterIndexes = cause == FailureCause.COUNTER ? new int[]{0, 1} : new int[]{0};
        for (int adapter : adapterIndexes) {
            assertThat(child.getSignalAdapters()[adapter].isActive()).as("adapter %d of the step", adapter).isTrue();
        }
        assertThat(nodeMemory.getActiveFilterMask()[0]).as("filter B is still listened to").isNotZero();
        assertThat(session.fireAllRules()).isZero();
    }

    // ---- the parent's deadline while a child is active ----

    @Test
    public void parentsDeadlineWhileItsChildIsActiveCallsTheHandlerOfTheParentsSequenceStepAndNotTheChilds() {
        RecordingHandler parentHandler = new RecordingHandler(false);
        RecordingHandler childHandler = new RecordingHandler(false);
        seq1 = new Sequence(1, step(gate(0, 0, 0)).onFail(childHandler));
        seq0 = new Sequence(0, Step.of(seq1).onFail(parentHandler), step(gate(0, 1, 0)));
        seq0.setController(new TimeoutController(new DurationTimer(TIMER_MILLIS)));
        install(bpattern, cpattern);
        SequenceMemory root = memoryOf(seq0);

        advance(2 * TIMER_MILLIS);

        assertThat(parentHandler.calls).hasSize(1);
        parentHandler.assertCall(0, seq0.getSteps()[0], FailureCause.DEADLINE, null, root);
        assertThat(childHandler.calls).isEmpty();
        assertThat(sequencerMemory.getStackDepth()).as("the handler did nothing").isEqualTo(2);
        assertNoJobScheduled();
    }

    // ---- a step timeout, then the sequence's deadline, on one step ----

    @Test
    public void handlerThatDoesNothingOnATimedStepIsCalledForTheStepTimeoutAndThenForTheSequencesDeadline() {
        RecordingHandler handler = new RecordingHandler(false);
        // two steps: AND(B) with a TimeoutTimer of 1 s, then AND(C); the sequence's deadline is 10 s
        LogicGate timedGate = gate(0, 0, 0);
        timedGate.setPropagationTimer(new TimeoutTimer(new DurationTimer(TIMER_MILLIS)));
        seq0 = new Sequence(0, step(timedGate).onFail(handler), step(gate(1, 1, 1)));
        seq0.setController(new TimeoutController(new DurationTimer(10 * TIMER_MILLIS)));
        install(bpattern, cpattern);
        SequenceMemory root = memoryOf(seq0);
        assertThat(scheduledJobs()).as("the step's timeout and the deadline").isEqualTo(2);

        advance(2 * TIMER_MILLIS);
        assertThat(handler.calls).hasSize(1);
        handler.assertCall(0, seq0.getSteps()[0], FailureCause.STEP_TIMEOUT, timedGate, root);
        assertThat(scheduledJobs()).as("the deadline only").isEqualTo(1);

        advance(9 * TIMER_MILLIS);
        assertThat(handler.calls).hasSize(2);
        handler.assertCall(1, seq0.getSteps()[0], FailureCause.DEADLINE, null, root);
        assertThat(root.getStep()).as("the same step").isZero();
        assertThat(root.getSignalAdapters()[0].isActive()).as("the step is still active").isTrue();
        assertNoJobScheduled();
    }

    // ---- the source names the gate ----

    @Test
    public void handlerIsToldWhichTimedGateFiredFirstTheVetoTreesGateThenTheMainRoot() {
        RecordingHandler handler = new RecordingHandler(false);
        // step 0 = vetoGate AND(D) → VetoSignalProcessor, timed 1 s, and mainRoot AND(B) → terminates, timed 2 s; step 1 = AND(C)
        LogicGate vetoGate = new LogicGate(LogicGate.AND, 0, new int[]{1}, new int[]{1}, 0);
        vetoGate.setOutput(VetoSignalProcessor.get());
        vetoGate.setPropagationTimer(new TimeoutTimer(new DurationTimer(TIMER_MILLIS)));
        LogicGate mainRoot = gate(1, 0, 0);
        mainRoot.setPropagationTimer(new TimeoutTimer(new DurationTimer(2 * TIMER_MILLIS)));
        seq0 = new Sequence(0, Step.of(new LogicCircuit(vetoGate, mainRoot)).onFail(handler), step(gate(2, 2, 2)));
        install(bpattern, dpattern, cpattern);
        SequenceMemory root = memoryOf(seq0);

        advance(1_500);
        assertThat(handler.calls).hasSize(1);
        handler.assertCall(0, seq0.getSteps()[0], FailureCause.STEP_TIMEOUT, vetoGate, root);

        advance(1_000);
        assertThat(handler.calls).hasSize(2);
        handler.assertCall(1, seq0.getSteps()[0], FailureCause.STEP_TIMEOUT, mainRoot, root);
        assertThat(root.getStep()).isZero();
    }

    @Test
    public void delayFromMatchGateThatMatchedAndRevertedCallsNoHandlerWhenItsDelayPasses() {
        RecordingHandler handler = new RecordingHandler(false);
        // two steps: step 0 = XNOR(B, D), revertable, true at activation, with a DelayFromMatchTimer of 1 s; step 1 = AND(C)
        LogicGate timedGate = new LogicGate(LogicGate.XNOR, 0, new int[]{0, 1}, new int[]{0, 1}, 0, true);
        timedGate.setOutput(TerminatingSignalProcessor.get());
        timedGate.setPropagationTimer(new DelayFromMatchTimer(new DurationTimer(TIMER_MILLIS)));
        seq0 = new Sequence(0, step(timedGate).onFail(handler), step(gate(1, 2, 2)));
        install(bpattern, dpattern, cpattern);
        SequenceMemory root = memoryOf(seq0);
        assertThat(root.isLogicGateMatched(timedGate)).as("matched at activation").isTrue();
        assertThat(scheduledJobs()).as("the match's delay").isEqualTo(1);

        advance(200);
        session.insert(new BEvent(0, "b"));
        assertThat(root.isLogicGateMatched(timedGate)).as("reverted").isFalse();

        advance(2 * TIMER_MILLIS);

        assertThat(handler.calls).isEmpty();
        assertThat(root.getStep()).isZero();
        assertNoJobScheduled();
    }

    @Test
    public void childsHandlerThatFailsItsParentReachesTheParentsSequenceStepWithTheChildsCauseAndSource() {
        RecordingHandler parentHandler = new RecordingHandler(false);
        StepFailureHandler handToParent = (step, cause, source, memory, valueResolver) -> {
            SequenceMemory parent = memory.getSequencerMemory().getParentSequence(memory);
            parent.getSequence().fail(parent, cause, source, valueResolver);
        };
        LogicGate timedGate = gate(0, 0, 0);
        timedGate.setPropagationTimer(new TimeoutTimer(new DurationTimer(TIMER_MILLIS)));
        seq1 = new Sequence(1, step(timedGate).onFail(handToParent));
        seq0 = new Sequence(0, Step.of(seq1).onFail(parentHandler), step(gate(0, 1, 0)));
        install(bpattern, cpattern);
        SequenceMemory root = memoryOf(seq0);
        assertThat(sequencerMemory.getParentSequence(root)).isNull();

        advance(2 * TIMER_MILLIS);

        assertThat(parentHandler.calls).hasSize(1);
        parentHandler.assertCall(0, seq0.getSteps()[0], FailureCause.STEP_TIMEOUT, timedGate, root);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);
        assertThat(memoryOf(seq1).getStep()).isZero();
    }

    @Test
    public void counterThatStopsMatchingUnderAHandlerThatDoesNothingLeavesItsBitInTheGateAndFailsOnlyOnce() {
        RecordingHandler handler = new RecordingHandler(false);
        // Plan 4.2's and(xor(A, B), C) in one step: A is filter 0 (BEvent) counted by exactly(2), B is filter 1 (CEvent),
        // C is filter 2 (DEvent). xorGate is revertable and is input bit 2 of andGate.
        LogicGate xorGate = new LogicGate(LogicGate.XOR, 0, new int[]{0, 1}, new int[]{0, 1}, 0, true);
        ConditionalSignalCounter twoAs = new ConditionalSignalCounter(0, 1L, exactly(2));
        twoAs.setOutput(xorGate);
        xorGate.setInputCounters(new ConditionalSignalCounter[]{twoAs, null});
        LogicGate andGate = new LogicGate(LogicGate.AND, 1, new int[]{2}, new int[]{2}, 1);
        andGate.setInputGates(xorGate);
        andGate.setOutput(TerminatingSignalProcessor.get());
        xorGate.setOutput(new LogicGateOutputSignalProcessor(SignalIndex.of(andGate, 2)));
        seq0 = new Sequence(0, Step.of(new LogicCircuit(xorGate, andGate)).onFail(handler));
        install(bpattern, cpattern, dpattern);
        SequenceMemory root = memoryOf(seq0);

        session.insert(new CEvent(0, "c"));
        assertThat(root.getLogicGateMemory()[1]).as("B matched the XOR: its bit is set in the AND").isEqualTo(0b10L);
        session.insert(new BEvent(0, "b"));
        session.insert(new BEvent(1, "b"));
        assertThat(root.isCounterMatched(twoAs)).isTrue();
        assertThat(root.getLogicGateMemory()[1]).as("the XOR reverted").isZero();
        assertThat(handler.calls).isEmpty();

        session.insert(new BEvent(2, "b"));
        assertThat(handler.calls).hasSize(1);
        handler.assertCall(0, seq0.getSteps()[0], FailureCause.COUNTER, twoAs, root);
        assertThat(root.isCounterMatched(twoAs)).isFalse();
        assertThat(root.getLogicGateMemory()[0] & 0b01L).as("A's bit stays set in the XOR").isEqualTo(0b01L);
        assertThat(root.getStep()).isZero();

        session.insert(new BEvent(3, "b"));
        assertThat(handler.calls).as("not matched before, not matched now: no second failure").hasSize(1);
        assertThat(root.getCounterMemories()[0]).isEqualTo(4);
    }

    // The Verify scenarios reach the counter through consume(long, ...), from its adapter; an output counter is
    // reached through consume(memory, vr), the other overload of the site.
    @Test
    public void outputCounterThatStopsMatchingCallsTheHandlerWithTheCounterAsSource() {
        RecordingHandler handler = new RecordingHandler(false);
        // one step: bGate AND(B) → output counter exactly(1) → bit 2 of parent AND(C, bGate); no C arrives
        LogicGate bGate = gate(0, 0, 0);
        ConditionalSignalCounter oneB = new ConditionalSignalCounter(0, 1L, exactly(1));
        bGate.setOutput(oneB);
        LogicGate parent = new LogicGate(LogicGate.AND, 1, new int[]{1}, new int[]{1}, 1);
        parent.setInputGates(bGate);
        parent.setOutput(TerminatingSignalProcessor.get());
        oneB.setOutput(new LogicGateOutputSignalProcessor(SignalIndex.of(parent, 2)));
        seq0 = new Sequence(0, Step.of(new LogicCircuit(bGate, parent)).onFail(handler));
        install(bpattern, cpattern);
        SequenceMemory root = memoryOf(seq0);

        session.insert(new BEvent(0, "b"));
        assertThat(root.isCounterMatched(oneB)).isTrue();
        assertThat(handler.calls).isEmpty();

        session.insert(new BEvent(1, "b"));
        assertThat(handler.calls).hasSize(1);
        handler.assertCall(0, seq0.getSteps()[0], FailureCause.COUNTER, oneB, root);
        assertThat(root.getStep()).isZero();
    }

    @Test
    public void delayThatElapsesUnderAHandlerThatDoesNothingLeavesNoJobAndALaterMatchAdvancesAtOnce() {
        RecordingHandler handler = new RecordingHandler(false);
        // two steps: AND(B) with a DelayFromActivatedTimer of 1 s, then AND(C)
        LogicGate timedGate = gate(0, 0, 0);
        timedGate.setPropagationTimer(new DelayFromActivatedTimer(new DurationTimer(TIMER_MILLIS)));
        seq0 = new Sequence(0, step(timedGate).onFail(handler), step(gate(1, 1, 1)));
        install(bpattern, cpattern);
        SequenceMemory root = memoryOf(seq0);

        advance(2 * TIMER_MILLIS);
        assertThat(handler.calls).hasSize(1);
        handler.assertCall(0, seq0.getSteps()[0], FailureCause.DELAY, timedGate, root);
        assertNoJobScheduled();

        session.insert(new BEvent(0, "b"));
        assertThat(root.getStep()).as("not held: advanced at once").isEqualTo(1);
        assertNoJobScheduled();
    }

    @Test
    public void deadlineThatExpiresInOnEndCallsTheLastStepsHandlerAtStepsLengthAndTheRuleStillFires() {
        RecordingHandler handler = new RecordingHandler(false);
        // two steps, AND(B) then AND(C) with the handler; the deadline is 10 s and onEnd moves the clock 11 s
        seq0 = new Sequence(0, null, m -> clock().advanceTime(11 * TIMER_MILLIS, TimeUnit.MILLISECONDS),
                            step(gate(0, 0, 0)), step(gate(1, 1, 1)).onFail(handler));
        seq0.setController(new TimeoutController(new DurationTimer(10 * TIMER_MILLIS)));
        install(bpattern, cpattern);
        SequenceMemory root = memoryOf(seq0);

        session.insert(new BEvent(0, "b"));
        session.insert(new CEvent(0, "c"));

        assertThat(handler.calls).hasSize(1);
        handler.assertCall(0, seq0.getSteps()[1], FailureCause.DEADLINE, null, root);
        assertThat(handler.calls.get(0).stepOfMemory).as("no step was current").isEqualTo(seq0.getSteps().length);
        assertThat(session.fireAllRules()).isEqualTo(1);
        assertNoJobScheduled();
    }

    // ---- installing a handler ----

    @Test
    public void onFailRejectsANullHandler() {
        StepFactory factory = step(gate(0, 0, 0));

        assertThatThrownBy(() -> factory.onFail(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void onFailReturnsANewFactoryWithTheHandlerAndLeavesTheFirstWithTheDefault() {
        RecordingHandler handler = new RecordingHandler(false);
        StepFactory first = step(gate(0, 0, 0));

        StepFactory withHandler = first.onFail(handler);

        assertThat(withHandler).isNotSameAs(first);
        Step handled = withHandler.createStep();
        handled.onFail(FailureCause.DEADLINE, null, null, null);
        assertThat(handler.calls).hasSize(1);
        assertThat(handler.calls.get(0).step).isSameAs(handled);

        seq0 = new Sequence(0, first);
        seq0.setController(new TimeoutController(new DurationTimer(TIMER_MILLIS)));
        install(bpattern);
        SequenceMemory root = memoryOf(seq0);
        advance(2 * TIMER_MILLIS);
        assertThat(handler.calls).as("the first factory's step does not have it").hasSize(1);
        assertThat(sequencerMemory.getStackDepth()).as("the default handler stopped the stack").isZero();
        assertThat(root.getStep()).isEqualTo(seq0.getSteps().length);
    }

    private static final class RecordingHandler implements StepFailureHandler {
        private final boolean passOnToTheDefault;
        private final List<Call> calls = new ArrayList<>();

        private RecordingHandler(boolean passOnToTheDefault) {
            this.passOnToTheDefault = passOnToTheDefault;
        }

        @Override
        public void onFail(Step step, FailureCause cause, SignalProcessor source, SequenceMemory memory, ValueResolver valueResolver) {
            calls.add(new Call(step, cause, source, memory, memory == null ? -1 : memory.getStep()));
            if (passOnToTheDefault) {
                FailStackFailureHandler.getInstance().onFail(step, cause, source, memory, valueResolver);
            }
        }

        private void assertCall(int i, Step step, FailureCause cause, SignalProcessor source, SequenceMemory memory) {
            Call call = calls.get(i);
            assertThat(call.step).as("step of call %d", i).isSameAs(step);
            assertThat(call.cause).as("cause of call %d", i).isEqualTo(cause);
            assertThat(call.source).as("source of call %d", i).isSameAs(source);
            assertThat(call.memory).as("memory of call %d", i).isSameAs(memory);
        }
    }

    private static final class Call {
        private final Step           step;
        private final FailureCause   cause;
        private final SignalProcessor source;
        private final SequenceMemory memory;
        private final int            stepOfMemory;

        private Call(Step step, FailureCause cause, SignalProcessor source, SequenceMemory memory, int stepOfMemory) {
            this.step         = step;
            this.cause        = cause;
            this.source       = source;
            this.memory       = memory;
            this.stepOfMemory = stepOfMemory;
        }
    }

    private static LogicGate gate(int index, int filter, int adapter) {
        LogicGate gate = new LogicGate(LogicGate.AND, index, new int[]{filter}, new int[]{adapter}, 0);
        gate.setOutput(TerminatingSignalProcessor.get());
        return gate;
    }

    private static StepFactory step(LogicGate gate) {
        return Step.of(new LogicCircuit(gate));
    }

    private void install(Pattern... filters) {
        seq0.setFilters(filters);
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
        createSession();
    }

    private void advance(long millis) {
        clock().advanceTime(millis, TimeUnit.MILLISECONDS);
        session.fireAllRules();
    }

    private SequenceMemory memoryOf(Sequence sequence) {
        return sequencerMemory.getSequenceMemory(sequence);
    }

    private void assertNoAdapterRegistered(SequenceMemory... memories) {
        assertThat(nodeMemory.getActiveFilterMask()).containsOnly(0L);
        for (SequenceMemory memory : memories) {
            for (SignalAdapter adapter : memory.getSignalAdapters()) {
                assertThat(adapter == null || !adapter.isActive()).as("%s", memory).isTrue();
            }
        }
    }

    private void assertNoJobScheduled() {
        assertThat(session.getTimerService().getTimeToNextJob()).isEqualTo(-1);
        assertThat(scheduledJobs()).isZero();
    }

    private int scheduledJobs() {
        return session.getTimerService().getTimerJobInstances(0).size();
    }

    private SessionPseudoClock clock() {
        return (SessionPseudoClock) session.getSessionClock();
    }
}
