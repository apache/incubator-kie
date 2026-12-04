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
import org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor;
import org.drools.base.reteoo.sequencing.signalprocessors.VetoSignalProcessor;
import org.drools.base.reteoo.sequencing.steps.Step;
import org.drools.base.rule.ContextEntry;
import org.drools.base.rule.Declaration;
import org.drools.base.rule.MutableTypeConstraint;
import org.drools.base.rule.Pattern;
import org.drools.core.common.InternalFactHandle;
import org.drools.core.common.InternalWorkingMemoryEntryPoint;
import org.drools.core.time.impl.DurationTimer;
import org.drools.mvel.integrationtests.phreak.A;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.kie.api.runtime.rule.FactHandle;

import java.io.ObjectInput;
import java.io.ObjectOutput;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Regression tests for defects found in review of the sequencing engine. Each test failed before its fix.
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
