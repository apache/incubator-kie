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
import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.BaseTuple;
import org.drools.base.reteoo.DynamicFilter;
import org.drools.base.reteoo.SignalAdapter;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.Sequence.SequenceTimerAction;
import org.drools.base.reteoo.sequencing.Sequence.SequenceTimerJobContext;
import org.drools.base.reteoo.sequencing.Sequence.TimeoutController;
import org.drools.base.reteoo.sequencing.SequencerMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.LogicGateTimerAction;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.LogicGateTimerJobContext;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.TimeoutTimer;
import org.drools.base.reteoo.sequencing.signalprocessors.SignalProcessor;
import org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor;
import org.drools.base.reteoo.sequencing.signalprocessors.VetoSignalProcessor;
import org.drools.base.reteoo.sequencing.steps.Step;
import org.drools.base.rule.ContextEntry;
import org.drools.base.rule.Declaration;
import org.drools.base.rule.MutableTypeConstraint;
import org.drools.base.rule.Pattern;
import org.drools.base.rule.consequence.Consequence;
import org.drools.base.rule.consequence.ConsequenceContext;
import org.drools.core.common.InternalFactHandle;
import org.drools.core.common.InternalWorkingMemoryEntryPoint;
import org.drools.core.time.impl.DurationTimer;
import org.drools.mvel.integrationtests.phreak.A;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.kie.api.conf.KieBaseMutabilityOption;
import org.kie.api.marshalling.Marshaller;
import org.kie.api.marshalling.ObjectMarshallingStrategy;
import org.kie.api.runtime.KieSession;
import org.kie.api.runtime.conf.ThreadSafeOption;
import org.kie.api.runtime.rule.FactHandle;
import org.kie.api.time.SessionPseudoClock;
import org.kie.internal.marshalling.MarshallerFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInput;
import java.io.ObjectOutput;
import java.lang.reflect.Field;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Regression tests for defects found in review of the sequencing engine. Each bug test failed before its fix, or
 * guards what the fix relies on; each defined test pins behaviour that is defined and is not a defect.
 */
public class SequencingReviewReproducerTest extends AbstractPhreakSequencerSubsequenceTest {

    private static Pattern bEventPattern(Predicate1<BEvent> predicate) {
        Pattern pattern = new Pattern(0, new ClassObjectType(BEvent.class), "b");
        pattern.addConstraint(new AlphaConstraint(predicate));
        return pattern;
    }

    private static LogicGate terminatingGate(LogicCircuit.LongBiPredicate predicate, int gateIndex, int[] filters, int[] adapters) {
        LogicGate gate = new LogicGate(predicate, gateIndex, filters, adapters, 0);
        gate.setOutput(TerminatingSignalProcessor.get());
        return gate;
    }

    private void install(Sequence sequence, Pattern... filters) {
        seq0 = sequence;
        seq0.setFilters(filters);
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
    }

    private SequenceMemory memoryOf(InternalFactHandle anchor) {
        SequencerMemory sequencerMemoryOfAnchor = (SequencerMemory) anchor.getFirstLeftTuple().getContextObject();
        return sequencerMemoryOfAnchor.getSequenceMemory(seq0);
    }

    /**
     * BUG-1. Two left tuples on one sequence: step 0 = or(F0, F1), step 1 = F2, step 2 = F3, all on BEvent.
     * The first tuple waits on F3 while the second is on step 0. One event matches F0 and F3.
     * Delivering to F0 empties F0 and F1; the adapter loop then stops before it reaches F3.
     */
    @Test
    public void bug1_eventReachesFilterListedAfterAnEmptiedFilter() {
        initKBaseWithEmptyRule();
        LogicGate step0 = terminatingGate(Gates::or, 0, new int[]{0, 1}, new int[]{0, 1});
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{2}, new int[]{2});
        LogicGate step2 = terminatingGate(Gates::and, 2, new int[]{3}, new int[]{3});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1)), Step.of(new LogicCircuit(step2))),
                bEventPattern(b -> b.getText().equals("go") || b.getText().equals("last")),
                bEventPattern(b -> b.getText().equals("never")),
                bEventPattern(b -> b.getText().equals("fin")),
                bEventPattern(b -> b.getText().equals("last")));

        createSession();                                   // first tuple, step 0
        SequenceMemory first = memoryOf(fhA0);

        session.insert(new BEvent(0, "go"));               // first tuple -> step 1
        session.fireAllRules();
        assertThat(first.getStep()).isEqualTo(1);

        InternalFactHandle fhA1 = (InternalFactHandle) session.insert(new A(1));   // second tuple, step 0
        session.fireAllRules();
        SequenceMemory second = memoryOf(fhA1);
        assertThat(second.getStep()).isEqualTo(0);

        session.insert(new BEvent(1, "fin"));              // first tuple -> step 2, now waiting on F3
        session.fireAllRules();
        assertThat(first.getStep()).isEqualTo(2);
        assertThat(second.getStep()).isEqualTo(0);

        session.insert(new BEvent(2, "last"));             // matches F0 (second tuple) and F3 (first tuple)
        session.fireAllRules();

        assertThat(second.getStep()).as("second tuple advanced on F0").isEqualTo(1);
        assertThat(first.getStep()).as("first tuple saw the event on F3 and completed").isEqualTo(3);
    }

    /**
     * BUG-2, per-step timeout. A timeout action built from the job scheduled at activation stands for an action
     * that the timer thread queued just before the matching event was processed. Run after the match, it must not
     * fail the sequence, which has already advanced.
     */
    @Test
    public void bug2_staleStepTimeoutActionDoesNotFailAnAdvancedSequence() {
        initKBaseWithEmptyRule();
        LogicGate step0 = terminatingGate(Gates::and, 0, new int[]{0}, new int[]{0});
        step0.setPropagationTimer(new TimeoutTimer(step0, new DurationTimer(5_000L)));
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1))), bpattern, cpattern);

        createSession();
        SequenceMemory memory = memoryOf(fhA0);
        LogicGateTimerAction queuedBeforeTheMatch = new LogicGateTimerAction(new LogicGateTimerJobContext(session, step0, memory));

        session.insert(new BEvent(0, "b"));                // step 0 matches within its deadline
        session.fireAllRules();
        assertThat(memory.getStep()).isEqualTo(1);

        queuedBeforeTheMatch.execute(session);

        assertThat(memory.getStep()).as("sequence still waiting on step 1").isEqualTo(1);
    }

    /**
     * BUG-2, whole-sequence deadline. The deadline action is queued, then the sequence restarts (what
     * VetoSignalProcessor does), which schedules a new deadline. The queued action must not fail the new run
     * or discard the new job handle.
     */
    @Test
    public void bug2_staleDeadlineActionDoesNotFailARestartedSequence() {
        initKBaseWithEmptyRule();
        LogicGate step0 = terminatingGate(Gates::and, 0, new int[]{0}, new int[]{0});
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        Sequence sequence = new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1)));
        sequence.setController(new TimeoutController(new DurationTimer(10_000L)));
        install(sequence, bpattern, cpattern);

        createSession();
        SequenceMemory memory = memoryOf(fhA0);
        SequenceTimerAction queuedBeforeTheRestart = new SequenceTimerAction(new SequenceTimerJobContext(session, memory));

        session.insert(new BEvent(0, "b"));
        session.fireAllRules();
        assertThat(memory.getStep()).isEqualTo(1);

        seq0.restart(memory, session);                     // same call VetoSignalProcessor.consume makes
        assertThat(memory.getStep()).isEqualTo(0);
        assertThat(memory.getJobHandle()).isNotNull();

        queuedBeforeTheRestart.execute(session);

        assertThat(memory.getStep()).as("restarted run still on step 0").isEqualTo(0);
        assertThat(memory.getJobHandle()).as("new deadline can still be cancelled").isNotNull();
    }

    /**
     * BUG-3. Deleting the left tuple stops the sequence; its whole-sequence deadline job must be cancelled.
     */
    @Test
    public void bug3_deletingTheLeftTupleCancelsTheDeadline() {
        initKBaseWithEmptyRule();
        LogicGate step0 = terminatingGate(Gates::and, 0, new int[]{0}, new int[]{0});
        Sequence sequence = new Sequence(0, Step.of(new LogicCircuit(step0)));
        sequence.setController(new TimeoutController(new DurationTimer(10_000L)));
        install(sequence, bpattern);

        createSession();
        assertThat(session.getTimerService().getTimeToNextJob()).isEqualTo(10_000L);

        session.delete(fhA0);
        session.fireAllRules();

        assertThat(session.getTimerService().getTimeToNextJob()).as("no live job after the tuple is gone").isEqualTo(-1L);
    }

    /**
     * BUG-4. A left-tuple update restarts the sequence; facts matched by the abandoned run must not remain.
     */
    @Test
    public void bug4_leftTupleUpdateClearsMatchedFacts() {
        initKBaseWithEmptyRule();
        LogicGate step0 = terminatingGate(Gates::and, 0, new int[]{0}, new int[]{0});
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1))), bpattern, cpattern);

        createSession();
        SequenceMemory memory = memoryOf(fhA0);

        session.insert(new BEvent(0, "b"));
        session.fireAllRules();
        assertThat(memory.getStep()).isEqualTo(1);
        assertThat(sequencerMemory.getData().getOrNull(0)).isNotNull();

        session.update(fhA0, fhA0.getObject());
        session.fireAllRules();

        assertThat(memory.getStep()).as("restarted").isEqualTo(0);
        assertThat(sequencerMemory.getData().getOrNull(0)).as("slot 0 of the abandoned run").isNull();
    }

    /**
     * BUG-7, first half. A sequence with no steps is accepted and fails when it starts.
     */
    @Test
    public void bug7_emptySequenceIsRejectedBeforeItStarts() {
        assertThatThrownBy(() -> new Sequence(0)).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * BUG-7, second half. A gate that is true with no inputs and restarts the sequence re-triggers itself
     * from inside its own activation.
     */
    @Test
    @Disabled("Not fixed yet: needs build-time validation of a step that completes with no event and restarts the sequence. The DSL already rejects such steps; the engine API does not.")
    public void bug7_selfTriggeringStepIsRejectedBeforeItStarts() {
        initKBaseWithEmptyRule();
        LogicGate trueWhenEmpty = new LogicGate(Gates::xnor, 0, new int[]{0}, new int[]{0}, 0);
        trueWhenEmpty.setOutput(VetoSignalProcessor.get());
        install(new Sequence(0, Step.of(new LogicCircuit(trueWhenEmpty))), bpattern);

        createSession();                                   // expected: rejected at build time, not unbounded recursion here
    }

    /**
     * BUG-10. Step 0 = and(F0, F1), step 1 = F2, step 2 = F3, all on BEvent. The first tuple leaves step 0 while
     * the second stays on it, so F0 and F1 stay linked ahead of F2. One event then matches F0 and F2: delivering
     * to F0 moves the second tuple to step 1, and the same event must not reach it again through F2.
     */
    @Test
    public void bug10_oneEventAdvancesATupleByOneStepOnly() {
        initKBaseWithEmptyRule();
        LogicGate step0 = terminatingGate(Gates::and, 0, new int[]{0, 1}, new int[]{0, 1});
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{2}, new int[]{2});
        LogicGate step2 = terminatingGate(Gates::and, 2, new int[]{3}, new int[]{3});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1)), Step.of(new LogicCircuit(step2))),
                bEventPattern(b -> b.getText().equals("a") || b.getText().equals("both")),
                bEventPattern(b -> b.getText().equals("b")),
                bEventPattern(b -> b.getText().equals("fin") || b.getText().equals("both")),
                bEventPattern(b -> b.getText().equals("end")));

        createSession();                                   // first tuple, step 0
        SequenceMemory first = memoryOf(fhA0);
        session.insert(new BEvent(0, "a"));                // first tuple has F0
        session.fireAllRules();

        InternalFactHandle fhA1 = (InternalFactHandle) session.insert(new A(1));   // second tuple, step 0
        session.fireAllRules();
        SequenceMemory second = memoryOf(fhA1);

        session.insert(new BEvent(1, "b"));                // first tuple -> step 1; second tuple has F1 and stays
        session.fireAllRules();
        assertThat(first.getStep()).isEqualTo(1);
        assertThat(second.getStep()).isEqualTo(0);

        session.insert(new BEvent(2, "both"));             // matches F0 (second tuple) and F2
        session.fireAllRules();

        assertThat(first.getStep()).as("first tuple advanced on F2").isEqualTo(2);
        assertThat(second.getStep()).as("second tuple advanced one step only").isEqualTo(1);
    }

    /**
     * BUG-10, filters that test the left tuple. Step 0 = F0, step 1 = F1, both true only for an event with the
     * key of the tuple's A. The first tuple advances alone, so F0 stays linked ahead of F1. One event with the
     * second tuple's key then matches F0 and F1.
     */
    @Test
    public void bug10_betaConstrainedStepDoesNotDoubleAdvance() {
        initKBaseWithEmptyRule();
        LogicGate step0 = terminatingGate(Gates::and, 0, new int[]{0}, new int[]{0});
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        LogicGate step2 = terminatingGate(Gates::and, 2, new int[]{2}, new int[]{2});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1)), Step.of(new LogicCircuit(step2))),
                bEventOfAnchorPattern(b -> b.getText().equals("go") || b.getText().equals("both")),
                bEventOfAnchorPattern(b -> b.getText().equals("fin") || b.getText().equals("both")),
                bEventPattern(b -> b.getText().equals("end")));

        createSession();                                   // first tuple, A(0), step 0
        SequenceMemory first = memoryOf(fhA0);
        InternalFactHandle fhA1 = (InternalFactHandle) session.insert(new A(1));   // second tuple, A(1), step 0
        session.fireAllRules();
        SequenceMemory second = memoryOf(fhA1);

        session.insert(new BEvent(0, "go"));               // first tuple only -> step 1
        session.fireAllRules();
        assertThat(first.getStep()).isEqualTo(1);
        assertThat(second.getStep()).isEqualTo(0);

        session.insert(new BEvent(1, "both"));             // second tuple only: matches F0 and F1
        session.fireAllRules();

        assertThat(first.getStep()).as("first tuple has another key").isEqualTo(1);
        assertThat(second.getStep()).as("second tuple advanced one step only").isEqualTo(1);
    }

    /**
     * BUG-10, one event of two object types. Step 0 is on BEvent and step 1 on its subclass, so a subclass event
     * is delivered to the node twice, once per object type. The second delivery must not advance the tuple again.
     */
    @Test
    public void bug10_eventMatchingTwoObjectTypesAdvancesOneStepOnly() {
        initKBaseWithEmptyRule();
        LogicGate step0 = terminatingGate(Gates::and, 0, new int[]{0}, new int[]{0});
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        LogicGate step2 = terminatingGate(Gates::and, 2, new int[]{2}, new int[]{2});
        Pattern subPattern = new Pattern(0, new ClassObjectType(SubBEvent.class), "sub");
        subPattern.addConstraint(new AlphaConstraint((Predicate1<SubBEvent>) s -> s.getText().equals("both")));
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1)), Step.of(new LogicCircuit(step2))),
                bEventPattern(b -> b.getText().equals("both")),
                subPattern,
                bEventPattern(b -> b.getText().equals("end")));

        createSession();
        SequenceMemory memory = memoryOf(fhA0);

        session.insert(new SubBEvent(0, "both"));          // a BEvent and a SubBEvent: matches F0 and F1
        session.fireAllRules();
        assertThat(memory.getStep()).as("advanced one step only").isEqualTo(1);

        session.insert(new SubBEvent(1, "both"));          // a second event does advance it
        session.fireAllRules();
        assertThat(memory.getStep()).isEqualTo(2);
    }

    /**
     * BUG-10, an event delivered again. The first tuple reaches step 1 on an event that also matches step 1's
     * filter; the second tuple registers on that filter later. The event's handle is then inserted again (what an
     * update of a disconnected handle does). That is a new delivery: it must reach both tuples, and what the
     * first tuple recorded when it registered must not hide it from either.
     */
    @Test
    public void bug10_redeliveredEventIsNotSwallowedByAStaleStamp() {
        initKBaseWithEmptyRule();
        LogicGate step0 = terminatingGate(Gates::and, 0, new int[]{0}, new int[]{0});
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        LogicGate step2 = terminatingGate(Gates::and, 2, new int[]{2}, new int[]{2});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1)), Step.of(new LogicCircuit(step2))),
                bEventPattern(b -> b.getText().equals("x") || b.getText().equals("y")),
                bEventPattern(b -> b.getText().equals("x")),
                bEventPattern(b -> b.getText().equals("end")));

        createSession();                                   // first tuple, step 0
        SequenceMemory first = memoryOf(fhA0);
        InternalFactHandle x = (InternalFactHandle) session.insert(new BEvent(0, "x"));   // matches F0 and F1
        session.fireAllRules();
        assertThat(first.getStep()).isEqualTo(1);

        InternalFactHandle fhA1 = (InternalFactHandle) session.insert(new A(1));   // second tuple, step 0
        session.fireAllRules();
        SequenceMemory second = memoryOf(fhA1);
        session.insert(new BEvent(1, "y"));                // second tuple -> step 1, on F1 after the first tuple
        session.fireAllRules();
        assertThat(first.getStep()).isEqualTo(1);
        assertThat(second.getStep()).isEqualTo(1);

        ((InternalWorkingMemoryEntryPoint) session.getDefaultEntryPoint()).insert(x);   // the same handle again
        session.fireAllRules();

        assertThat(second.getStep()).as("second tuple received the event").isEqualTo(2);
        assertThat(first.getStep()).as("first tuple received the event as a new delivery").isEqualTo(2);
    }

    /**
     * BUG-10, the order the filter mask fixes. Step 0 = F0, step 1 = F1, step 2 = F2, all on BEvent. The first
     * tuple is on step 1 and the second on step 0, so F1 became active before F0 did. One event passes F0 and F1.
     * The mask visits F0 first: the second tuple advances onto F1, which is still to be visited, and the event must
     * not reach it there. The linked list visited F1 first, which hid the case.
     */
    @Test
    public void bug10_fixedWalkOrderDoesNotDoubleAdvance() {
        initKBaseWithEmptyRule();
        LogicGate step0 = terminatingGate(Gates::and, 0, new int[]{0}, new int[]{0});
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        LogicGate step2 = terminatingGate(Gates::and, 2, new int[]{2}, new int[]{2});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1)), Step.of(new LogicCircuit(step2))),
                bEventPattern(b -> b.getText().equals("go") || b.getText().equals("both")),
                bEventPattern(b -> b.getText().equals("both")),
                bEventPattern(b -> b.getText().equals("end")));

        createSession();
        SequenceMemory first = memoryOf(fhA0);
        session.insert(new BEvent(0, "go"));
        session.fireAllRules();
        SequenceMemory second = memoryOf(insertAnchor(1));
        assertThat(first.getStep()).isEqualTo(1);
        assertThat(second.getStep()).isEqualTo(0);

        session.insert(new BEvent(1, "both"));
        session.fireAllRules();

        assertThat(first.getStep()).as("first tuple advanced on F1").isEqualTo(2);
        assertThat(second.getStep()).as("second tuple advanced on F0 only").isEqualTo(1);
    }

    /**
     * BUG-11, a filter emptied before a nested delivery. In a session that is not thread-safe an event inserted
     * by code running inside a delivery is delivered at once. Step 0 = F0, step 1 = F1, step 2 = F2, all on BEvent.
     * The first tuple waits on F2 and the second on F0, with F0 linked ahead of F2. One event matches F0 and F2:
     * the second tuple leaves F0 and its step inserts an event. When that inner delivery ends F0 must stay linked,
     * because the outer delivery has still to go from F0 to F2.
     */
    @Test
    public void bug11_filterEmptiedBeforeANestedDeliveryStaysLinkedForTheOuterDelivery() {
        initKBaseWithEmptyRule();
        TaskOutput output = new TaskOutput(false);
        LogicGate step0 = gate(output, 0);
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        LogicGate step2 = terminatingGate(Gates::and, 2, new int[]{2}, new int[]{2});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1)), Step.of(new LogicCircuit(step2))),
                bEventPattern(b -> b.getText().equals("go") || b.getText().equals("x")),
                bEventPattern(b -> b.getText().equals("fin")),
                bEventPattern(b -> b.getText().equals("x")));

        createSession();                                   // first tuple, step 0
        SequenceMemory first = memoryOf(fhA0);
        session.insert(new BEvent(0, "go"));               // first tuple -> step 1
        SequenceMemory second = memoryOf(insertAnchor(1)); // second tuple, step 0
        session.insert(new BEvent(1, "fin"));              // first tuple -> step 2, on F2 after F0
        session.fireAllRules();
        assertThat(first.getStep()).isEqualTo(2);
        assertThat(second.getStep()).isEqualTo(0);

        output.arm(() -> session.insert(new BEvent(2, "noise")));
        session.insert(new BEvent(3, "x"));                // matches F0 (second tuple) and F2 (first tuple)
        session.fireAllRules();

        assertThat(second.getStep()).as("second tuple advanced on F0").isEqualTo(1);
        assertThat(first.getStep()).as("first tuple saw the outer event on F2").isEqualTo(3);
    }

    /**
     * BUG-11, an adapter registered after a nested delivery has ended. The outer delivery is still in progress
     * then, and its event must not reach that adapter. The nested event is of the object type being delivered.
     */
    @Test
    public void bug11_adapterRegisteredAfterANestedDeliveryDoesNotReceiveTheOuterEvent() {
        adapterRegisteredAfterANestedDeliveryDoesNotReceiveTheOuterEvent(new BEvent(9, "noise"));
    }

    /**
     * BUG-11, as above with a nested event of another object type of the node, delivered through another adapter.
     */
    @Test
    public void bug11_adapterRegisteredAfterANestedDeliveryOfAnotherObjectTypeDoesNotReceiveTheOuterEvent() {
        adapterRegisteredAfterANestedDeliveryDoesNotReceiveTheOuterEvent(new CEvent(9, "noise"));
    }

    /**
     * Step 0 = F0 (BEvent with the key of the tuple's A), step 1 = F1 (BEvent), step 2 = F2 (CEvent), step 3 = F3.
     * A(0) waits on F2, A(1) on F1 and A(2) on F0, with F0 linked ahead of F1. One event matches F0 for A(2) and
     * F1. The step of A(2) inserts the nested event, which matches nothing, and only then advances A(2) onto F1.
     */
    private void adapterRegisteredAfterANestedDeliveryDoesNotReceiveTheOuterEvent(Object nested) {
        initKBaseWithEmptyRule();
        TaskOutput output = new TaskOutput(true);
        LogicGate step0 = gate(output, 0);
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        LogicGate step2 = terminatingGate(Gates::and, 2, new int[]{2}, new int[]{2});
        LogicGate step3 = terminatingGate(Gates::and, 3, new int[]{3}, new int[]{3});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1)),
                             Step.of(new LogicCircuit(step2)), Step.of(new LogicCircuit(step3))),
                bEventOfAnchorPattern(b -> b.getText().equals("a") || b.getText().equals("both")),
                bEventPattern(b -> b.getText().equals("both")),
                cpattern,
                bEventPattern(b -> b.getText().equals("end")));

        createSession();                                   // tuples of A(0), A(1) and A(2), all on step 0
        SequenceMemory parked = memoryOf(fhA0);
        SequenceMemory first = memoryOf(insertAnchor(1));
        SequenceMemory second = memoryOf(insertAnchor(2));

        session.insert(new BEvent(0, "a"));                // A(0) -> step 1
        session.insert(new BEvent(0, "both"));             // A(0) -> step 2: the CEvent filter is active
        session.insert(new BEvent(1, "a"));                // A(1) -> step 1: F1 is linked after F0
        session.fireAllRules();
        assertThat(parked.getStep()).isEqualTo(2);
        assertThat(first.getStep()).isEqualTo(1);
        assertThat(second.getStep()).isEqualTo(0);

        output.arm(() -> session.insert(nested));
        session.insert(new BEvent(2, "both"));             // matches F0 for A(2), and F1
        session.fireAllRules();

        assertThat(first.getStep()).as("A(1) advanced on F1").isEqualTo(2);
        assertThat(second.getStep()).as("A(2) advanced one step only").isEqualTo(1);
    }

    /**
     * BUG-11, an adapter registered by a nested delivery. Step 0 = F0, step 1 = F1 (both with the key of the
     * tuple's A), step 2 = F2, step 3 = F3. The first tuple waits on F2 and the second on F0, with F0 linked ahead
     * of F2. One event matches F0 for the second tuple, and F2. The second tuple advances on it to step 1 and its
     * step inserts an event that advances it to step 2, onto F2. The outer event, which has already advanced that
     * tuple once, must not advance it again through F2.
     */
    @Test
    public void bug11_adapterRegisteredByANestedDeliveryDoesNotReceiveTheOuterEvent() {
        initKBaseWithEmptyRule();
        TaskOutput output = new TaskOutput(false);
        LogicGate step0 = gate(output, 0);
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        LogicGate step2 = terminatingGate(Gates::and, 2, new int[]{2}, new int[]{2});
        LogicGate step3 = terminatingGate(Gates::and, 3, new int[]{3}, new int[]{3});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1)),
                             Step.of(new LogicCircuit(step2)), Step.of(new LogicCircuit(step3))),
                bEventOfAnchorPattern(b -> b.getText().equals("x")),
                bEventOfAnchorPattern(b -> b.getText().equals("inner")),
                bEventPattern(b -> b.getText().equals("x")),
                bEventPattern(b -> b.getText().equals("end")));

        createSession();                                   // first tuple, A(0), step 0
        SequenceMemory first = memoryOf(fhA0);
        SequenceMemory second = memoryOf(insertAnchor(1)); // second tuple, A(1), step 0
        session.insert(new BEvent(0, "x"));                // first tuple -> step 1
        session.insert(new BEvent(0, "inner"));            // first tuple -> step 2, on F2 after F0
        session.fireAllRules();
        assertThat(first.getStep()).isEqualTo(2);
        assertThat(second.getStep()).isEqualTo(0);

        output.arm(() -> session.insert(new BEvent(1, "inner")));
        session.insert(new BEvent(1, "x"));                // matches F0 for the second tuple, and F2
        session.fireAllRules();

        assertThat(first.getStep()).as("first tuple advanced on F2").isEqualTo(3);
        assertThat(second.getStep()).as("second tuple advanced once on each event").isEqualTo(2);
    }

    /**
     * BUG-11, an adapter removed by a nested delivery. Three tuples wait on F0. The outer event advances the
     * first, whose step inserts an event that advances the other two. The outer delivery must not then deliver
     * its event to the adapters those two have left.
     */
    @Test
    public void bug11_adapterRemovedByANestedDeliveryDoesNotReceiveTheOuterEvent() {
        initKBaseWithEmptyRule();
        TaskOutput output = new TaskOutput(false);
        LogicGate step0 = gate(output, 0);
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        LogicGate step2 = terminatingGate(Gates::and, 2, new int[]{2}, new int[]{2});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1)), Step.of(new LogicCircuit(step2))),
                bEventPattern(b -> b.getText().equals("x") || b.getText().equals("x2")),
                bEventPattern(b -> b.getText().equals("y")),
                bEventPattern(b -> b.getText().equals("end")));

        createSession();                                   // three tuples, all on step 0
        SequenceMemory first = memoryOf(fhA0);
        SequenceMemory second = memoryOf(insertAnchor(1));
        SequenceMemory third = memoryOf(insertAnchor(2));

        output.arm(() -> session.insert(new BEvent(1, "x2")));
        session.insert(new BEvent(0, "x"));
        session.fireAllRules();

        assertThat(first.getStep()).as("advanced on the outer event").isEqualTo(1);
        assertThat(second.getStep()).as("advanced on the nested event only").isEqualTo(1);
        assertThat(third.getStep()).as("advanced on the nested event only").isEqualTo(1);
    }

    /**
     * BUG-11, an adapter removed by a timeout that runs inside a delivery. Three tuples wait on F0, each with a
     * step timeout. The event advances the first, whose step moves the clock past the deadline: in a session that
     * is not thread-safe the timeout actions of the other two run at once and fail them. The delivery must not
     * then deliver the event to the adapters of the failed sequences.
     */
    @Test
    public void bug11_adapterRemovedByATimeoutInsideADeliveryDoesNotReceiveTheEvent() {
        initKBaseWithEmptyRule();
        TaskOutput output = new TaskOutput(true);
        LogicGate step0 = gate(output, 0);
        step0.setPropagationTimer(new TimeoutTimer(step0, new DurationTimer(5_000L)));
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1))),
                bEventPattern(b -> b.getText().equals("x")),
                bEventPattern(b -> b.getText().equals("y")));

        createSession();                                   // three tuples, all on step 0
        SequenceMemory first = memoryOf(fhA0);
        SequenceMemory second = memoryOf(insertAnchor(1));
        SequenceMemory third = memoryOf(insertAnchor(2));

        output.arm(() -> clock().advanceTime(6_000, TimeUnit.MILLISECONDS));
        session.insert(new BEvent(0, "x"));
        session.fireAllRules();

        assertThat(first.getStep()).as("matched before the clock moved").isEqualTo(1);
        assertThat(second.getStep()).as("failed by its timeout").isEqualTo(2);
        assertThat(third.getStep()).as("failed by its timeout").isEqualTo(2);
    }

    /**
     * BUG-11, the active filters changed under the outer walk by a nested delivery. Four single-filter steps on
     * BEvent: F0 and F1 with the key of the tuple's A, F2 and F3 without. The outer event passes F0, F2 and F3; the
     * nested event passes F1 and F2. One tuple is on step 0 and its step-0 output inserts the nested event after it
     * advances; the other is on step 2; F3 is inactive when the outer walk begins. The nested delivery advances the
     * first tuple onto F2 in place of the second, empties F1 and activates F3, by advancing the second tuple. The
     * outer walk then visits F2, where it reaches no adapter, and does not visit F3.
     */
    @Test
    public void bug11_nestedDeliveryChangesTheActiveFiltersUnderTheOuterWalk() {
        initKBaseWithEmptyRule();
        TaskOutput output = new TaskOutput(false);
        LogicGate step0 = gate(output, 0);
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        LogicGate step2 = terminatingGate(Gates::and, 2, new int[]{2}, new int[]{2});
        LogicGate step3 = terminatingGate(Gates::and, 3, new int[]{3}, new int[]{3});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1)),
                             Step.of(new LogicCircuit(step2)), Step.of(new LogicCircuit(step3))),
                bEventOfAnchorPattern(b -> b.getText().equals("s0") || b.getText().equals("outer")),
                bEventOfAnchorPattern(b -> b.getText().equals("s1") || b.getText().equals("inner")),
                bEventPattern(b -> b.getText().equals("outer") || b.getText().equals("inner")),
                bEventPattern(b -> b.getText().equals("outer")));

        createSession();                                   // A(0), step 0
        SequenceMemory onStep2 = memoryOf(fhA0);
        SequenceMemory onStep0 = memoryOf(insertAnchor(1)); // A(1), step 0
        session.insert(new BEvent(0, "s0"));               // A(0) -> step 1
        session.insert(new BEvent(0, "s1"));               // A(0) -> step 2: F0 (A(1)) and F2 (A(0)) active
        session.fireAllRules();
        assertThat(onStep0.getStep()).isEqualTo(0);
        assertThat(onStep2.getStep()).isEqualTo(2);

        output.arm(() -> session.insert(new BEvent(1, "inner")));
        session.insert(new BEvent(1, "outer"));
        session.fireAllRules();

        assertThat(onStep0.getStep()).as("advanced once on the outer event and once on the nested one").isEqualTo(2);
        assertThat(onStep2.getStep()).as("advanced on the nested event, and not again on F3").isEqualTo(3);

        session.insert(new BEvent(2, "outer"));            // F2 and F3 hold the adapters registered during the walk
        session.fireAllRules();
        assertThat(onStep0.getStep()).as("reached on F2").isEqualTo(3);
        assertThat(onStep2.getStep()).as("reached on F3 and completed").isEqualTo(4);
    }

    /**
     * BUG-12, an adapter that a nested delivery reached. Step 0 = and(F0, F1), F1 with the key of the tuple's A.
     * Three tuples wait on F0; the second and the third hold F1 already. The outer event passes F0: the first
     * tuple receives it and stays, the second completes the step and its step inserts an event that also passes
     * F0. That event reaches the first tuple and advances the third, which was next in the outer walk. The outer
     * walk goes on from there and must not deliver its event to the first tuple a second time.
     */
    @Test
    public void bug12_adapterReachedByANestedEventReceivesTheOuterEventOnce() {
        initKBaseWithEmptyRule();
        TaskOutput output = new TaskOutput(false);
        CountingGate step0 = new CountingGate(0, new int[]{0, 1}, new int[]{0, 1});
        step0.setOutput(output);
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{2}, new int[]{2});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1))),
                bEventPattern(b -> b.getText().equals("x") || b.getText().equals("x2")),
                bEventOfAnchorPattern(b -> b.getText().equals("k")),
                bEventPattern(b -> b.getText().equals("end")));

        createSession();                                   // three tuples, all on step 0
        SequenceMemory first = memoryOf(fhA0);
        SequenceMemory second = memoryOf(insertAnchor(1));
        SequenceMemory third = memoryOf(insertAnchor(2));
        session.insert(new BEvent(1, "k"));                // second tuple has F1
        session.insert(new BEvent(2, "k"));                // third tuple has F1
        session.fireAllRules();
        assertThat(step0.received(first)).isEqualTo(0);

        output.arm(() -> session.insert(new BEvent(9, "x2")));
        session.insert(new BEvent(9, "x"));
        session.fireAllRules();

        assertThat(second.getStep()).as("advanced on the outer event").isEqualTo(1);
        assertThat(third.getStep()).as("advanced on the nested event").isEqualTo(1);
        assertThat(first.getStep()).isEqualTo(0);
        assertThat(step0.received(first)).as("once for the outer event and once for the nested one").isEqualTo(2);
    }

    /**
     * BUG-12, the other side of its fix: an adapter that leaves its filter during a delivery leaves a freed slot,
     * and one registered again is appended. One step whose gate restarts the sequence; three tuples wait on its
     * filter. The event restarts the first, whose adapter leaves the filter and is registered on it again while the
     * walk is there. The walk must pass over the freed slot, go on to the other two, and not reach the appended
     * adapter, which carries a stamp the event must not reach.
     */
    @Test
    public void bug12_adapterRegisteredAgainInsideADeliveryDoesNotEndTheWalk() {
        initKBaseWithEmptyRule();
        CountingGate step0 = new CountingGate(0, new int[]{0}, new int[]{0});
        step0.setOutput(VetoSignalProcessor.get());
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1))),
                bEventPattern(b -> b.getText().equals("x")),
                bEventPattern(b -> b.getText().equals("y")));

        createSession();                                   // three tuples, all on step 0
        SequenceMemory first = memoryOf(fhA0);
        SequenceMemory second = memoryOf(insertAnchor(1));
        SequenceMemory third = memoryOf(insertAnchor(2));

        session.insert(new BEvent(0, "x"));
        session.fireAllRules();

        assertThat(step0.received(first)).as("restarted once").isEqualTo(1);
        assertThat(step0.received(second)).as("reached after the first was registered again").isEqualTo(1);
        assertThat(step0.received(third)).isEqualTo(1);
        assertThat(first.getStep()).isEqualTo(0);
        assertThat(second.getStep()).isEqualTo(0);
        assertThat(third.getStep()).isEqualTo(0);

        session.insert(new BEvent(0, "x"));                // the adapters registered again are reached by a later event
        session.fireAllRules();
        assertThat(step0.received(first)).isEqualTo(2);
        assertThat(step0.received(second)).isEqualTo(2);
        assertThat(step0.received(third)).isEqualTo(2);
    }

    @Test
    public void hundredLeftTuplesInOneStepAllReceiveTheEvent() {
        initKBaseWithEmptyRule();
        LogicGate step0 = terminatingGate(Gates::and, 0, new int[]{0}, new int[]{0});
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1))),
                bEventPattern(b -> b.getText().equals("go")),
                bEventPattern(b -> b.getText().equals("end")));

        createSession();                                   // A(0) to A(99), all on step 0
        SequenceMemory[] tuples = new SequenceMemory[100];
        tuples[0] = memoryOf(fhA0);
        for (int key = 1; key < tuples.length; key++) {
            tuples[key] = memoryOf(insertAnchor(key));
        }
        DynamicFilter step0Filter = nodeMemory.getFilters()[0];
        assertThat(step0Filter.slotsInUse()).isEqualTo(100);

        session.insert(new BEvent(0, "go"));
        session.fireAllRules();

        for (int key = 0; key < tuples.length; key++) {
            assertThat(tuples[key].getStep()).as("tuple of A(%d)", key).isEqualTo(1);
        }
        assertThat(step0Filter.isEmpty()).isTrue();
        assertThat(step0Filter.slotsInUse()).as("the 100 slots freed during the delivery are closed").isZero();
        assertThat(nodeMemory.getFilters()[1].slotsInUse()).isEqualTo(100);
    }

    @Test
    public void twoGatesOfOneStepOnOneFilterAdvanceTheTupleOneStepPerEvent() {
        initKBaseWithEmptyRule();
        LogicGate step0Left  = terminatingGate(Gates::and, 0, new int[]{0}, new int[]{0});
        LogicGate step0Right = terminatingGate(Gates::and, 1, new int[]{0}, new int[]{1});
        LogicGate step1Left  = terminatingGate(Gates::and, 2, new int[]{0}, new int[]{2});
        LogicGate step1Right = terminatingGate(Gates::and, 3, new int[]{0}, new int[]{3});
        LogicGate step2      = terminatingGate(Gates::and, 4, new int[]{1}, new int[]{4});
        install(new Sequence(0, Step.of(new LogicCircuit(step0Left, step0Right)),
                             Step.of(new LogicCircuit(step1Left, step1Right)),
                             Step.of(new LogicCircuit(step2))),
                bEventPattern(b -> b.getText().equals("x")),
                bEventPattern(b -> b.getText().equals("end")));

        createSession();
        SequenceMemory tuple = memoryOf(fhA0);
        DynamicFilter sharedFilter = nodeMemory.getFilters()[0];
        assertThat(sharedFilter.slotsInUse()).isEqualTo(2);

        session.insert(new BEvent(0, "x"));
        session.fireAllRules();
        assertThat(tuple.getStep()).as("one step on the first event").isEqualTo(1);
        assertThat(sharedFilter.slotsInUse()).as("the two adapters of step 1, moved down into the closed slots").isEqualTo(2);

        session.insert(new BEvent(1, "x"));
        session.fireAllRules();
        assertThat(tuple.getStep()).as("one step on the second event").isEqualTo(2);
        assertThat(sharedFilter.isEmpty()).isTrue();
    }

    @Test
    public void adapterAddedByARestartToTheSameStepDoesNotReceiveTheRestartingEvent() {
        initKBaseWithEmptyRule();
        CountingGate restartingGate = new CountingGate(0, new int[]{0}, new int[]{0});
        restartingGate.setOutput(VetoSignalProcessor.get());
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        install(new Sequence(0, Step.of(new LogicCircuit(restartingGate)), Step.of(new LogicCircuit(step1))),
                bEventPattern(b -> b.getText().equals("x")),
                bEventPattern(b -> b.getText().equals("y")));

        createSession();
        SequenceMemory tuple = memoryOf(fhA0);
        DynamicFilter filter = nodeMemory.getFilters()[0];
        int stepEpochBefore = tuple.getStepEpoch();

        session.insert(new BEvent(0, "x"));
        session.fireAllRules();

        assertThat(restartingGate.received(tuple)).as("not received again after the restart").isEqualTo(1);
        assertThat(tuple.getStepEpoch()).as("restarted once").isEqualTo(stepEpochBefore + 1);
        assertThat(tuple.getStep()).isZero();
        assertThat(filter.slotsInUse()).as("the freed slot is closed").isEqualTo(1);
        assertThat(filter.adapterAt(0).getAnchorTuple()).isSameAs(fhA0.getFirstLeftTuple());
    }

    @Test
    public void oneEventRestartsEachOfTwoTuplesOnceWhenTheirRestartingGatesShareAFilter() throws Exception {
        initKBaseWithEmptyRule();
        LogicGate leftGate = new LogicGate(Gates::and, 0, new int[]{0}, new int[]{0}, 0);
        leftGate.setOutput(VetoSignalProcessor.get());
        LogicGate rightGate = new LogicGate(Gates::and, 1, new int[]{0}, new int[]{1}, 0);
        rightGate.setOutput(VetoSignalProcessor.get());
        LogicGate step1 = terminatingGate(Gates::and, 2, new int[]{1}, new int[]{2});
        install(new Sequence(0, Step.of(new LogicCircuit(leftGate, rightGate)), Step.of(new LogicCircuit(step1))),
                bEventPattern(b -> b.getText().equals("x")),
                bEventPattern(b -> b.getText().equals("y")));

        createSession();                                   // two tuples, all on step 0
        SequenceMemory first = memoryOf(fhA0);
        SequenceMemory second = memoryOf(insertAnchor(1));
        DynamicFilter sharedFilter = nodeMemory.getFilters()[0];
        assertThat(sharedFilter.slotsInUse()).isEqualTo(4);
        int firstEpochBefore = first.getStepEpoch();
        int secondEpochBefore = second.getStepEpoch();

        session.insert(new BEvent(0, "x"));
        session.fireAllRules();

        assertThat(first.getStepEpoch()).as("first tuple restarted once").isEqualTo(firstEpochBefore + 1);
        assertThat(second.getStepEpoch()).as("second tuple restarted once").isEqualTo(secondEpochBefore + 1);
        assertSlotsClosed(sharedFilter, 4);
    }

    @Test
    public void bug11_slotFreedDuringADeliveryIsClosedWhenTheDeliveryEnds() throws Exception {
        initKBaseWithEmptyRule();
        CountingGate step0 = new CountingGate(0, new int[]{0, 1}, new int[]{0, 1});
        step0.setOutput(TerminatingSignalProcessor.get());
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{2}, new int[]{2});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1))),
                bEventPattern(b -> b.getText().equals("x")),
                bEventOfAnchorPattern(b -> b.getText().equals("k")),
                bEventPattern(b -> b.getText().equals("end")));

        createSession();                                   // three tuples, all on step 0
        SequenceMemory first = memoryOf(fhA0);
        SequenceMemory second = memoryOf(insertAnchor(1));
        InternalFactHandle thirdAnchor = insertAnchor(2);
        SequenceMemory third = memoryOf(thirdAnchor);
        session.insert(new BEvent(1, "k"));                // second tuple has F1
        session.fireAllRules();
        DynamicFilter f0 = nodeMemory.getFilters()[0];
        assertThat(f0.slotsInUse()).isEqualTo(3);

        session.insert(new BEvent(0, "x"));
        session.fireAllRules();

        assertThat(second.getStep()).as("completed step 0").isEqualTo(1);
        assertThat(first.getStep()).isZero();
        assertThat(third.getStep()).isZero();
        assertSlotsClosed(f0, 2);
        assertThat(f0.adapterAt(0).getAnchorTuple()).isSameAs(fhA0.getFirstLeftTuple());
        assertThat(f0.adapterAt(1).getAnchorTuple()).as("moved down from the last slot").isSameAs(thirdAnchor.getFirstLeftTuple());
        assertThat(step0.received(first)).isEqualTo(1);
        assertThat(step0.received(third)).isEqualTo(1);

        session.insert(new BEvent(0, "x"));
        session.fireAllRules();
        assertThat(step0.received(first)).as("reached by the second event").isEqualTo(2);
        assertThat(step0.received(third)).as("reached by the second event").isEqualTo(2);
    }

    @Test
    public void bug11_slotsFreedApartDuringADeliveryAreAllClosedWhenTheDeliveryEnds() throws Exception {
        initKBaseWithEmptyRule();
        LogicGate step0 = terminatingGate(Gates::and, 0, new int[]{0, 1}, new int[]{0, 1});
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{2}, new int[]{2});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1))),
                bEventPattern(b -> b.getText().equals("x")),
                bEventOfAnchorPattern(b -> b.getText().equals("k")),
                bEventPattern(b -> b.getText().equals("end")));

        createSession();                                   // five tuples, all on step 0
        insertAnchor(1);
        InternalFactHandle thirdAnchor = insertAnchor(2);
        insertAnchor(3);
        InternalFactHandle fifthAnchor = insertAnchor(4);
        session.insert(new BEvent(1, "k"));                // second tuple has F1
        session.insert(new BEvent(3, "k"));                // fourth tuple has F1
        session.fireAllRules();
        DynamicFilter f0 = nodeMemory.getFilters()[0];
        assertThat(f0.slotsInUse()).isEqualTo(5);

        session.insert(new BEvent(0, "x"));                // completes the second and the fourth
        session.fireAllRules();

        assertSlotsClosed(f0, 3);
        assertThat(f0.adapterAt(0).getAnchorTuple()).isSameAs(fhA0.getFirstLeftTuple());
        assertThat(f0.adapterAt(1).getAnchorTuple()).as("moved down from the last slot").isSameAs(fifthAnchor.getFirstLeftTuple());
        assertThat(f0.adapterAt(2).getAnchorTuple()).as("not moved").isSameAs(thirdAnchor.getFirstLeftTuple());
    }

    @Test
    public void bug11_slotsFreedAfterTheArrayGrewInsideADeliveryAreFreedForTheOuterWalk() {
        initKBaseWithEmptyRule();
        TaskOutput output = new TaskOutput(false);
        CountingGate step0 = new CountingGate(0, new int[]{0}, new int[]{0});
        step0.setOutput(output);
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{0}, new int[]{1});
        LogicGate step2 = terminatingGate(Gates::and, 2, new int[]{1}, new int[]{2});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1)), Step.of(new LogicCircuit(step2))),
                bEventPattern(b -> b.getText().equals("x") || b.getText().equals("x2")),
                bEventPattern(b -> b.getText().equals("end")));

        createSession();                                   // four tuples, all on step 0: F0's four slots in use
        SequenceMemory first = memoryOf(fhA0);
        SequenceMemory second = memoryOf(insertAnchor(1));
        SequenceMemory third = memoryOf(insertAnchor(2));
        SequenceMemory fourth = memoryOf(insertAnchor(3));
        assertThat(nodeMemory.getFilters()[0].slotsInUse()).isEqualTo(4);

        output.arm(() -> session.insert(new BEvent(1, "x2")));
        session.insert(new BEvent(0, "x"));
        session.fireAllRules();

        assertThat(first.getStep()).as("advanced on the outer event, then on the nested one on step 1").isEqualTo(2);
        assertThat(second.getStep()).as("advanced on the nested event only").isEqualTo(1);
        assertThat(third.getStep()).as("advanced on the nested event only").isEqualTo(1);
        assertThat(fourth.getStep()).as("advanced on the nested event only").isEqualTo(1);
        assertThat(step0.received(second)).as("the outer event did not reach the freed slot").isEqualTo(1);
        assertThat(step0.received(third)).as("the outer event did not reach the freed slot").isEqualTo(1);
        assertThat(step0.received(fourth)).as("the outer event did not reach the freed slot").isEqualTo(1);
    }

    @Test
    public void bug11_slotsFreedByANestedDeliveryStayFreedUntilTheOuterDeliveryEnds() {
        initKBaseWithEmptyRule();
        TaskOutput output = new TaskOutput(false);
        LogicGate step0 = gate(output, 0);
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        LogicGate step2 = terminatingGate(Gates::and, 2, new int[]{2}, new int[]{2});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1)), Step.of(new LogicCircuit(step2))),
                bEventPattern(b -> b.getText().equals("x") || b.getText().equals("x2")),
                bEventPattern(b -> b.getText().equals("y")),
                bEventPattern(b -> b.getText().equals("end")));

        createSession();                                   // three tuples, all on step 0
        SequenceMemory first = memoryOf(fhA0);
        SequenceMemory second = memoryOf(insertAnchor(1));
        SequenceMemory third = memoryOf(insertAnchor(2));
        DynamicFilter f0 = nodeMemory.getFilters()[0];
        int[] slotsInUseAfterTheNestedDelivery = {-1};
        int[] freedSlotsAfterTheNestedDelivery = {-1};

        output.arm(() -> {
            session.insert(new BEvent(1, "x2"));
            slotsInUseAfterTheNestedDelivery[0] = f0.slotsInUse();
            int freed = 0;
            for (int slot = 0; slot < f0.slotsInUse(); slot++) {
                if (f0.adapterAt(slot) == null) {
                    freed++;
                }
            }
            freedSlotsAfterTheNestedDelivery[0] = freed;
        });
        session.insert(new BEvent(0, "x"));
        session.fireAllRules();

        assertThat(first.getStep()).isEqualTo(1);
        assertThat(second.getStep()).isEqualTo(1);
        assertThat(third.getStep()).isEqualTo(1);
        assertThat(slotsInUseAfterTheNestedDelivery[0]).as("no slot closed while the outer delivery is in progress").isEqualTo(3);
        assertThat(freedSlotsAfterTheNestedDelivery[0]).as("every slot freed").isEqualTo(3);
        assertThat(f0.slotsInUse()).as("closed when the outer delivery ends").isZero();
    }

    @Test
    public void bug11_adapterRemovedOutsideADeliveryLeavesNoFreedSlot() throws Exception {
        initKBaseWithEmptyRule();
        LogicGate step0 = terminatingGate(Gates::and, 0, new int[]{0}, new int[]{0});
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1))),
                bEventPattern(b -> b.getText().equals("x")),
                bEventPattern(b -> b.getText().equals("y")));

        createSession();                                   // three tuples, all on step 0
        InternalFactHandle secondAnchor = insertAnchor(1);
        InternalFactHandle thirdAnchor = insertAnchor(2);
        DynamicFilter f0 = nodeMemory.getFilters()[0];
        assertThat(f0.slotsInUse()).isEqualTo(3);

        session.delete(fhA0);
        session.fireAllRules();

        assertSlotsClosed(f0, 2);
        assertThat(f0.adapterAt(0).getAnchorTuple()).as("moved from the last slot").isSameAs(thirdAnchor.getFirstLeftTuple());
        assertThat(f0.adapterAt(1).getAnchorTuple()).isSameAs(secondAnchor.getFirstLeftTuple());
    }

    @Test
    public void bug11_filterEmptiedDuringADeliveryIsInactiveBeforeItsSlotsAreClosed() {
        initKBaseWithEmptyRule();
        TaskOutput output = new TaskOutput(false);
        LogicGate step0 = gate(output, 0);
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1))),
                bEventPattern(b -> b.getText().equals("x")),
                bEventPattern(b -> b.getText().equals("end")));

        createSession();                                   // A(0), step 0: only F0 active
        SequenceMemory tuple = memoryOf(fhA0);
        DynamicFilter f0 = nodeMemory.getFilters()[0];
        assertThat(nodeMemory.getActiveFilterMask()[0]).isEqualTo(f0.getActiveBit());
        long[] maskInsideTheDelivery = {-1L};
        int[] f0SlotsInUseInsideTheDelivery = {-1};

        output.arm(() -> {
            maskInsideTheDelivery[0] = nodeMemory.getActiveFilterMask()[0];
            f0SlotsInUseInsideTheDelivery[0] = f0.slotsInUse();
        });
        session.insert(new BEvent(0, "x"));
        session.fireAllRules();

        DynamicFilter f1 = nodeMemory.getFilters()[1];
        assertThat(tuple.getStep()).isEqualTo(1);
        assertThat(f0SlotsInUseInsideTheDelivery[0]).as("F0's freed slot still open inside the delivery").isEqualTo(1);
        assertThat(maskInsideTheDelivery[0] & f0.getActiveBit()).as("F0 inactive inside the delivery").isZero();
        assertThat(maskInsideTheDelivery[0]).as("only F1, which step 1 activated").isEqualTo(f1.getActiveBit());
        assertThat(f0.slotsInUse()).as("closed when the delivery ends").isZero();
        assertThat(nodeMemory.getActiveFilterMask()[0]).isEqualTo(f1.getActiveBit());
    }

    private static void assertSlotsClosed(DynamicFilter filter, int slotsInUse) throws ReflectiveOperationException {
        assertThat(filter.slotsInUse()).isEqualTo(slotsInUse);
        for (int slot = 0; slot < slotsInUse; slot++) {
            assertThat(filter.adapterAt(slot)).as("slot %d", slot).isNotNull();
            assertThat(slotOf(filter.adapterAt(slot))).as("slot recorded by the adapter in slot %d", slot).isEqualTo(slot);
        }
    }

    // Reflection: SignalAdapter.slot is package-private and this test is in another package.
    private static int slotOf(SignalAdapter adapter) throws ReflectiveOperationException {
        Field slot = SignalAdapter.class.getDeclaredField("slot");
        slot.setAccessible(true);
        return slot.getInt(adapter);
    }

    /**
     * Nested delivery, session not thread-safe. An event inserted by code running inside a delivery is delivered
     * before the insert returns, and can advance the tuple the outer event has just advanced.
     */
    @Test
    public void defined_eventInsertedDuringADeliveryIsDeliveredBeforeTheInsertReturns() {
        initKBaseWithEmptyRule();
        int[] steps = stepsAroundAnInsertDuringADelivery(ThreadSafeOption.NO, bEventPattern(b -> b.getText().equals("inner")), new BEvent(1, "inner"));

        assertThat(steps).as("step before the nested insert, after it, and at the end").containsExactly(1, 2, 2);
    }

    /**
     * As above for a nested event of another object type of the node.
     */
    @Test
    public void defined_eventOfAnotherObjectTypeInsertedDuringADeliveryIsDeliveredBeforeTheInsertReturns() {
        initKBaseWithEmptyRule();
        int[] steps = stepsAroundAnInsertDuringADelivery(ThreadSafeOption.NO, cpattern, new CEvent(1, "c"));

        assertThat(steps).as("step before the nested insert, after it, and at the end").containsExactly(1, 2, 2);
    }

    /**
     * Thread-safe session. An insert is queued: nothing is delivered until the propagations are flushed, and an
     * event inserted by code running inside a delivery is delivered after that delivery has ended.
     */
    @Test
    public void defined_threadSafeSession_eventInsertedDuringADeliveryIsQueuedBehindIt() {
        initKBaseWithEmptyRule();
        int[] steps = stepsAroundAnInsertDuringADelivery(ThreadSafeOption.YES, bEventPattern(b -> b.getText().equals("inner")), new BEvent(1, "inner"));

        assertThat(steps).as("step before the nested insert, after it, and at the end").containsExactly(1, 1, 2);
    }

    /** Step 0 = F0 (bpattern), step 1 = the given pattern, step 2 = F2. The step-0 output inserts the nested event after it advances. */
    private int[] stepsAroundAnInsertDuringADelivery(ThreadSafeOption threadSafe, Pattern nestedPattern, Object nested) {
        TaskOutput output = new TaskOutput(false);
        LogicGate step0 = gate(output, 0);
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        LogicGate step2 = terminatingGate(Gates::and, 2, new int[]{2}, new int[]{2});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1)), Step.of(new LogicCircuit(step2))),
                bpattern, nestedPattern, bEventPattern(b -> b.getText().equals("end")));

        createSession(threadSafe);
        SequenceMemory memory = memoryOf(fhA0);
        int[] steps = new int[3];
        output.arm(() -> {
            steps[0] = memory.getStep();
            session.insert(nested);
            steps[1] = memory.getStep();
        });
        session.insert(new BEvent(0, "b"));
        if (threadSafe == ThreadSafeOption.YES) {
            assertThat(memory.getStep()).as("queued, not delivered").isEqualTo(0);
        }
        session.fireAllRules();
        steps[2] = memory.getStep();
        return steps;
    }

    /**
     * Thread-safe session, timeout against a queued insert. The event is inserted inside the deadline but is only
     * queued. The clock then passes the deadline while the session is not firing, so the timeout action runs at
     * once and fails the sequence; the event is delivered afterwards, to a failed sequence.
     */
    @Test
    public void defined_threadSafeSession_timeoutBeforeTheFlushFailsASequenceWhoseEventIsQueued() {
        initKBaseWithEmptyRule();
        LogicGate step0 = terminatingGate(Gates::and, 0, new int[]{0}, new int[]{0});
        step0.setPropagationTimer(new TimeoutTimer(step0, new DurationTimer(5_000L)));
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1))), bpattern, cpattern);

        createSession(ThreadSafeOption.YES);
        SequenceMemory memory = memoryOf(fhA0);

        session.insert(new BEvent(0, "b"));                // inside the deadline, queued
        clock().advanceTime(6_000, TimeUnit.MILLISECONDS);
        assertThat(memory.getStep()).as("failed by the timeout").isEqualTo(2);

        session.fireAllRules();                            // the event is delivered now
        assertThat(memory.getStep()).as("still failed").isEqualTo(2);
    }

    /**
     * Thread-safe session, timeout fired while the session is firing. Three tuples wait on F0, each with a step
     * timeout. The event advances the first, whose step moves the clock past the deadline. The timeout jobs of
     * the other two fire, but their actions are queued behind the delivery in progress; the event reaches both
     * gates first, which cancels jobs that have already fired, and the queued actions then find the step changed.
     */
    @Test
    public void defined_threadSafeSession_timeoutQueuedDuringADeliveryIsStaleOnceTheGateHasMatched() {
        initKBaseWithEmptyRule();
        TaskOutput output = new TaskOutput(true);
        LogicGate step0 = gate(output, 0);
        step0.setPropagationTimer(new TimeoutTimer(step0, new DurationTimer(5_000L)));
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1))),
                bEventPattern(b -> b.getText().equals("x")),
                bEventPattern(b -> b.getText().equals("y")));

        createSession(ThreadSafeOption.YES);               // three tuples, all on step 0
        SequenceMemory first = memoryOf(fhA0);
        SequenceMemory second = memoryOf(insertAnchor(1));
        SequenceMemory third = memoryOf(insertAnchor(2));

        output.arm(() -> clock().advanceTime(6_000, TimeUnit.MILLISECONDS));
        session.insert(new BEvent(0, "x"));
        session.fireAllRules();

        assertThat(first.getStep()).isEqualTo(1);
        assertThat(second.getStep()).as("matched before its queued timeout action ran").isEqualTo(1);
        assertThat(third.getStep()).as("matched before its queued timeout action ran").isEqualTo(1);
    }

    /**
     * One event, two inputs of one step, same object type. Step 0 = and(F0, F1), both on BEvent with overlapping
     * constraints. An event that passes both filters satisfies both inputs, and the step completes on it alone.
     */
    @Test
    public void defined_oneEventSatisfiesTwoInputsOfOneStep() {
        initKBaseWithEmptyRule();
        LogicGate step0 = terminatingGate(Gates::and, 0, new int[]{0, 1}, new int[]{0, 1});
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{2}, new int[]{2});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1))),
                bEventPattern(b -> b.getText().equals("a") || b.getText().equals("both")),
                bEventPattern(b -> b.getText().equals("b") || b.getText().equals("both")),
                bEventPattern(b -> b.getText().equals("end")));

        createSession();
        SequenceMemory memory = memoryOf(fhA0);

        InternalFactHandle both = (InternalFactHandle) session.insert(new BEvent(0, "both"));
        session.fireAllRules();

        assertThat(memory.getStep()).as("the step completed on one event").isEqualTo(1);
        assertThat(sequencerMemory.getData().getOrNull(0)).isSameAs(both);
        assertThat(sequencerMemory.getData().getOrNull(1)).isSameAs(both);
    }

    /**
     * One event, two inputs of one step, supertype and subtype. Step 0 = and(F0, F1) with F0 on BEvent and F1 on
     * its subclass. A subclass event is delivered once per object type and satisfies both inputs.
     */
    @Test
    public void defined_oneEventOfASubtypeSatisfiesSupertypeAndSubtypeInputsOfOneStep() {
        initKBaseWithEmptyRule();
        LogicGate step0 = terminatingGate(Gates::and, 0, new int[]{0, 1}, new int[]{0, 1});
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{2}, new int[]{2});
        Pattern subPattern = new Pattern(0, new ClassObjectType(SubBEvent.class), "sub");
        subPattern.addConstraint(new AlphaConstraint((Predicate1<SubBEvent>) s -> s.getText().equals("both")));
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1))),
                bEventPattern(b -> b.getText().equals("both")),
                subPattern,
                bEventPattern(b -> b.getText().equals("end")));

        createSession();
        SequenceMemory memory = memoryOf(fhA0);

        session.insert(new BEvent(0, "both"));             // the supertype input only
        session.fireAllRules();
        assertThat(memory.getStep()).isEqualTo(0);

        seq0.restart(memory, session);
        session.insert(new SubBEvent(1, "both"));          // both inputs
        session.fireAllRules();
        assertThat(memory.getStep()).as("the step completed on one event").isEqualTo(1);
    }

    /**
     * Update of a connected handle. The event is not delivered again: the node ignores modifications.
     */
    @Test
    public void defined_updateOfAnEventDoesNotDeliverItAgain() {
        SequenceMemory memory = sequenceOfTwoStepsOnTheSameEvent(KieBaseMutabilityOption.ALLOWED);

        InternalFactHandle x = (InternalFactHandle) session.insert(new BEvent(0, "x"));
        session.fireAllRules();
        assertThat(memory.getStep()).isEqualTo(1);
        assertThat(x.isDisconnected()).isFalse();

        session.update(x, x.getObject());
        session.fireAllRules();
        assertThat(memory.getStep()).as("the update is not a delivery").isEqualTo(1);
    }

    /**
     * Update of a disconnected handle. With KieBase mutability disabled, an event that no node holds a tuple for
     * is disconnected and dropped from the object store once it has been delivered; a sequence node holds none.
     * An update of such a handle inserts it again, and the node receives a new delivery of the event.
     */
    @Test
    public void defined_updateOfADisconnectedEventDeliversItAgain() {
        SequenceMemory memory = sequenceOfTwoStepsOnTheSameEvent(KieBaseMutabilityOption.DISABLED);

        InternalFactHandle x = (InternalFactHandle) session.insert(new BEvent(0, "x"));
        session.fireAllRules();
        assertThat(memory.getStep()).as("advanced one step only").isEqualTo(1);
        assertThat(x.isDisconnected()).isTrue();
        assertThat(session.getObjects().contains(x.getObject())).as("dropped from the object store").isFalse();

        session.update(x, x.getObject());
        session.fireAllRules();
        assertThat(memory.getStep()).as("the update delivered the event again").isEqualTo(2);
        assertThat(x.isDisconnected()).isTrue();
    }

    /** Step 0 = F0, step 1 = F1, both true for "x"; step 2 = F2. */
    private SequenceMemory sequenceOfTwoStepsOnTheSameEvent(KieBaseMutabilityOption mutability) {
        initKBaseWithEmptyRule(mutability);
        LogicGate step0 = terminatingGate(Gates::and, 0, new int[]{0}, new int[]{0});
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        LogicGate step2 = terminatingGate(Gates::and, 2, new int[]{2}, new int[]{2});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1)), Step.of(new LogicCircuit(step2))),
                bEventPattern(b -> b.getText().equals("x")),
                bEventPattern(b -> b.getText().equals("x")),
                bEventPattern(b -> b.getText().equals("end")));
        createSession();
        return memoryOf(fhA0);
    }

    /**
     * A sequence whose only step is complete when it is activated (a gate that is true with no input matched)
     * completes while its left tuple is being inserted, from inside the evaluation of the node. Each tuple
     * produces one match.
     */
    @Test
    public void defined_sequenceCompleteAtActivationMatchesOncePerTuple() {
        initKBaseWithEmptyRule();
        int[] fired = new int[1];
        rule.setConsequence(new Consequence() {
            @Override
            public String getName() {
                return "r1";
            }

            @Override
            public void evaluate(ConsequenceContext knowledgeHelper, ValueResolver valueResolver) {
                fired[0]++;
            }
        });
        LogicGate trueWhenEmpty = terminatingGate(Gates::xnor, 0, new int[]{0}, new int[]{0});
        install(new Sequence(0, Step.of(new LogicCircuit(trueWhenEmpty))), bpattern);

        createSession();
        assertThat(memoryOf(fhA0).getStep()).as("complete").isEqualTo(1);
        assertThat(fired[0]).isEqualTo(1);
        assertThat(nodeMemory.getStagedChildTuples().isEmpty()).isTrue();

        InternalFactHandle fhA1 = insertAnchor(1);
        assertThat(memoryOf(fhA1).getStep()).isEqualTo(1);
        assertThat(fired[0]).isEqualTo(2);

        session.insert(new BEvent(0, "b"));                // nothing is waiting for it
        assertThat(session.fireAllRules()).isEqualTo(0);

        session.update(fhA0, fhA0.getObject());            // restarts the sequence, which completes again at once
        assertThat(session.fireAllRules()).as("the new match fires, the old one is gone").isEqualTo(1);
        assertThat(fhA0.getFirstLeftTuple().getFirstChild().getHandleNext()).as("one match for the tuple").isNull();

        session.delete(fhA0);
        assertThat(session.fireAllRules()).isEqualTo(0);
        assertThat(fired[0]).isEqualTo(3);
    }

    /**
     * Marshalling, sequence progress. The protobuf marshaller writes nothing for a sequence node. The session it
     * reads back inserts the stored facts again, before any sequence has started, and its sequence then starts at
     * step 0: the progress is lost, and the event that made it, although still in the object store, does not
     * make it again.
     */
    @Test
    public void defined_marshalledSessionLosesSequenceProgress() throws Exception {
        initKBaseWithEmptyRule();
        LogicGate step0 = terminatingGate(Gates::and, 0, new int[]{0}, new int[]{0});
        LogicGate step1 = terminatingGate(Gates::and, 1, new int[]{1}, new int[]{1});
        install(new Sequence(0, Step.of(new LogicCircuit(step0)), Step.of(new LogicCircuit(step1))), bpattern, cpattern);
        createSession();
        session.insert(new BEvent(0, "b"));
        session.fireAllRules();
        assertThat(memoryOf(fhA0).getStep()).isEqualTo(1);

        Marshaller marshaller = identityMarshaller();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        marshaller.marshall(bytes, session);
        KieSession restored = marshaller.unmarshall(new ByteArrayInputStream(bytes.toByteArray()), kbase.getSessionConfiguration(), null);
        try {
            restored.fireAllRules();
            assertThat(restored.getObjects()).hasSize(2);
            InternalFactHandle anchor = (InternalFactHandle) restored.getFactHandles(object -> object instanceof A).iterator().next();
            assertThat(memoryOf(anchor).getStep()).as("started again").isEqualTo(0);
        } finally {
            restored.dispose();
        }
    }

    /**
     * Marshalling, pending timeout. The protobuf marshaller has no writer for the job of a sequence timeout, and
     * fails on a session that has one scheduled.
     */
    @Test
    public void defined_marshallingFailsWhileASequenceTimeoutIsScheduled() throws Exception {
        initKBaseWithEmptyRule();
        LogicGate step0 = terminatingGate(Gates::and, 0, new int[]{0}, new int[]{0});
        step0.setPropagationTimer(new TimeoutTimer(step0, new DurationTimer(5_000L)));
        install(new Sequence(0, Step.of(new LogicCircuit(step0))), bpattern);
        createSession();

        Marshaller marshaller = identityMarshaller();
        assertThatThrownBy(() -> marshaller.marshall(new ByteArrayOutputStream(), session)).isInstanceOf(NullPointerException.class);

        session.insert(new BEvent(0, "b"));                // the step matches: its timeout is cancelled
        session.fireAllRules();
        marshaller.marshall(new ByteArrayOutputStream(), session);
    }

    private Marshaller identityMarshaller() {
        return MarshallerFactory.newMarshaller(kbase, new ObjectMarshallingStrategy[]{MarshallerFactory.newIdentityMarshallingStrategy()});
    }

    private InternalFactHandle insertAnchor(int key) {
        InternalFactHandle handle = (InternalFactHandle) session.insert(new A(key));
        session.fireAllRules();
        return handle;
    }

    private SessionPseudoClock clock() {
        return (SessionPseudoClock) session.getSessionClock();
    }

    private static LogicGate gate(SignalProcessor output, int index) {
        LogicGate gate = new LogicGate(Gates::and, index, new int[]{index}, new int[]{index}, 0);
        gate.setOutput(output);
        return gate;
    }

    /** An AND gate that counts, for each sequence memory, the signals its filters deliver to it. */
    private static class CountingGate extends LogicGate {
        private final Map<SequenceMemory, Integer> received = new IdentityHashMap<>();

        CountingGate(int gateIndex, int[] filterIndexes, int[] signalAdapterIndexes) {
            super(Gates::and, gateIndex, filterIndexes, signalAdapterIndexes, 0);
        }

        int received(SequenceMemory memory) {
            return received.getOrDefault(memory, 0);
        }

        @Override
        public void consume(long signalBitMask, SequenceMemory memory, ValueResolver valueResolver) {
            received.merge(memory, 1, Integer::sum);
            super.consume(signalBitMask, memory, valueResolver);
        }
    }

    /** A gate output that advances the sequence and, once armed, runs a task one time from inside the delivery. */
    private static class TaskOutput extends SignalProcessor {
        private final boolean taskBeforeAdvance;
        private Runnable task;

        TaskOutput(boolean taskBeforeAdvance) {
            this.taskBeforeAdvance = taskBeforeAdvance;
        }

        void arm(Runnable task) {
            this.task = task;
        }

        @Override
        public void consume(SequenceMemory memory, ValueResolver valueResolver) {
            Runnable armed = task;
            task = null;
            if (armed != null && taskBeforeAdvance) {
                armed.run();
            }
            memory.getSequence().next(memory, valueResolver);
            if (armed != null && !taskBeforeAdvance) {
                armed.run();
            }
        }

        @Override
        public void consume(long signalBitMask, SequenceMemory memory, ValueResolver valueResolver) {
            throw new UnsupportedOperationException();
        }

        @Override
        protected void reset(SequenceMemory memory, ValueResolver valueResolver) {
            throw new UnsupportedOperationException();
        }
    }

    public static class SubBEvent extends BEvent {
        public SubBEvent(Object object, String text) {
            super(object, text);
        }
    }

    private static Pattern bEventOfAnchorPattern(Predicate1<BEvent> predicate) {
        Pattern pattern = new Pattern(0, new ClassObjectType(BEvent.class), "b");
        pattern.addConstraint(new AnchorKeyConstraint(predicate));
        return pattern;
    }

    /** True for a BEvent that passes the predicate and carries the same key as the A of the left tuple. */
    private static class AnchorKeyConstraint extends MutableTypeConstraint<ContextEntry> {
        private final Predicate1<BEvent> predicate;

        AnchorKeyConstraint(Predicate1<BEvent> predicate) {
            this.predicate = predicate;
        }

        @Override
        public Declaration[] getRequiredDeclarations() {
            return new Declaration[]{new Declaration()};   // not empty: the filter tests each left tuple
        }

        @Override
        public void replaceDeclaration(Declaration oldDecl, Declaration newDecl) {
        }

        @Override
        public MutableTypeConstraint clone() {
            return new AnchorKeyConstraint(predicate);
        }

        @Override
        public boolean isTemporal() {
            return false;
        }

        @Override
        public boolean isAllowed(FactHandle handle, ValueResolver valueResolver) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean isAllowedCachedLeft(ContextEntry context, FactHandle handle) {
            BEvent event = (BEvent) handle.getObject();
            A anchor = (A) ((AnchorContext) context).tuple.getFactHandle().getObject();
            return predicate.test(event) && anchor.getObject().equals(event.getObject());
        }

        @Override
        public boolean isAllowedCachedRight(BaseTuple tuple, ContextEntry context) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ContextEntry createContext() {
            return new AnchorContext();
        }
    }

    private static class AnchorContext implements ContextEntry {
        private BaseTuple tuple;

        @Override
        public ContextEntry getNext() {
            return null;
        }

        @Override
        public void setNext(ContextEntry entry) {
        }

        @Override
        public void updateFromTuple(ValueResolver valueResolver, BaseTuple tuple) {
            this.tuple = tuple;
        }

        @Override
        public void updateFromFactHandle(ValueResolver valueResolver, FactHandle handle) {
        }

        @Override
        public void resetTuple() {
            this.tuple = null;
        }

        @Override
        public void resetFactHandle() {
        }

        @Override
        public void writeExternal(ObjectOutput out) {
        }

        @Override
        public void readExternal(ObjectInput in) {
        }
    }
}
