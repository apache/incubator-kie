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

import java.io.ObjectInput;
import java.io.ObjectOutput;
import java.lang.reflect.Field;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.BiPredicate;

import org.drools.base.base.ClassObjectType;
import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.BaseTuple;
import org.drools.base.reteoo.DynamicFilter;
import org.drools.base.reteoo.SignalAdapter;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.SequencerMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.SignalProcessor;
import org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor;
import org.drools.base.reteoo.sequencing.signalprocessors.VetoSignalProcessor;
import org.drools.base.reteoo.sequencing.steps.Step;
import org.drools.base.rule.ContextEntry;
import org.drools.base.rule.Declaration;
import org.drools.base.rule.MutableTypeConstraint;
import org.drools.base.rule.Pattern;
import org.drools.core.common.InternalFactHandle;
import org.drools.mvel.integrationtests.phreak.A;
import org.junit.jupiter.api.Test;
import org.kie.api.runtime.rule.FactHandle;

import static org.assertj.core.api.Assertions.assertThat;

public class PhreakSequencerDynamicFilterTest extends AbstractPhreakSequencerSubsequenceTest {

    @Test
    public void restartOfABetaStepToItselfDoesNotDeliverTheRestartingEventToTheNewAdapter() {
        // Step 0: F0, true for a BEvent "x" with the key of the tuple's A, into a gate whose output restarts the
        // sequence. Step 1: F1, never reached. Two tuples, A(0) and A(1), wait on F0.
        initKBaseWithEmptyRule();
        CountingGate restartingGate = new CountingGate(0, new int[]{0}, new int[]{0});
        restartingGate.setOutput(VetoSignalProcessor.get());
        LogicGate step1Gate = terminatingGate(1, 1);
        install(new Sequence(0, Step.of(new LogicCircuit(restartingGate)), Step.of(new LogicCircuit(step1Gate))),
                betaPattern((anchor, event) -> event.getText().equals("x") && anchor.getObject().equals(event.getObject())),
                betaPattern((anchor, event) -> false));

        createSession();
        SequenceMemory first = memoryOf(fhA0);
        SequenceMemory second = memoryOf(insertAnchor(1));
        DynamicFilter f0 = nodeMemory.getFilters()[0];
        SignalAdapter firstAdapter = first.getSignalAdapters()[0];
        long stampBefore = firstAdapter.getRegistrationStamp();
        int stepEpochBefore = first.getStepEpoch();

        session.insert(new BEvent(0, "x"));
        session.fireAllRules();

        assertThat(restartingGate.received(first)).as("the restarting event reached the first tuple once").isEqualTo(1);
        assertThat(restartingGate.received(second)).as("the event has the first tuple's key").isZero();
        assertThat(first.getStep()).as("restarted to the same step").isZero();
        assertThat(first.getStepEpoch()).as("one restart, not a second one from the new adapter").isEqualTo(stepEpochBefore + 1);
        assertThat(firstAdapter.isActive()).isTrue();
        assertThat(firstAdapter.getRegistrationStamp()).as("registered again during the delivery").isGreaterThan(stampBefore);
        assertThat(f0.slotsInUse()).isEqualTo(2);
        assertThat(f0.isEmpty()).isFalse();

        session.insert(new BEvent(0, "x"));                // the adapter registered again is reached by a later event
        session.fireAllRules();
        assertThat(restartingGate.received(first)).isEqualTo(2);
        assertThat(restartingGate.received(second)).isZero();
        assertThat(first.getStepEpoch()).isEqualTo(stepEpochBefore + 2);
    }

    @Test
    public void eventThatPassesTheBetaTestOfTwoTuplesReachesTheSecondOnceAfterTheFirstLeftTheFilter() {
        // Step 0: F0, true for a BEvent "go" whatever the tuple, tested per tuple all the same. Step 1: F1, "end".
        // Two tuples, A(0) in slot 0 and A(1) in slot 1, wait on F0.
        initKBaseWithEmptyRule();
        DynamicFilter[] f0 = new DynamicFilter[1];
        SignalAdapter[] slot0WhenTheSecondWasTested = new SignalAdapter[1];
        boolean[] secondTested = new boolean[1];
        CountingGate step0Gate = new CountingGate(0, new int[]{0}, new int[]{0});
        step0Gate.setOutput(TerminatingSignalProcessor.get());
        LogicGate step1Gate = terminatingGate(1, 1);
        install(new Sequence(0, Step.of(new LogicCircuit(step0Gate)), Step.of(new LogicCircuit(step1Gate))),
                betaPattern((anchor, event) -> {
                    if (anchor.getObject().equals(1)) {
                        secondTested[0] = true;
                        slot0WhenTheSecondWasTested[0] = f0[0].adapterAt(0);
                    }
                    return event.getText().equals("go");
                }),
                betaPattern((anchor, event) -> event.getText().equals("end")));

        createSession();
        SequenceMemory first = memoryOf(fhA0);
        SequenceMemory second = memoryOf(insertAnchor(1));
        f0[0] = nodeMemory.getFilters()[0];
        assertThat(f0[0].adapterAt(0)).isSameAs(first.getSignalAdapters()[0]);
        assertThat(f0[0].adapterAt(1)).isSameAs(second.getSignalAdapters()[0]);

        session.insert(new BEvent(0, "go"));
        session.fireAllRules();

        assertThat(secondTested[0]).isTrue();
        assertThat(slot0WhenTheSecondWasTested[0]).as("the first tuple had left F0, its slot freed in place").isNull();
        assertThat(step0Gate.received(first)).isEqualTo(1);
        assertThat(step0Gate.received(second)).as("the second tuple received the event once").isEqualTo(1);
        assertThat(first.getStep()).isEqualTo(1);
        assertThat(second.getStep()).isEqualTo(1);
        assertThat(f0[0].slotsInUse()).as("both slots closed when the delivery ended").isZero();
        assertThat(nodeMemory.getFilters()[1].slotsInUse()).isEqualTo(2);
    }

    @Test
    public void nestedDeliveryToAThirdTupleLeavesItsSlotFreedForTheOuterBetaWalk() throws ReflectiveOperationException {
        // Step 0: F0, true for a BEvent "x" with the key of the tuple's A, into a gate whose output advances the
        // sequence and then, once armed, inserts an event. Step 1: F1, "y". Three tuples, A(0), A(1) and A(2), wait
        // on F0 in slots 0, 1 and 2.
        initKBaseWithEmptyRule();
        TaskOutput output = new TaskOutput();
        CountingGate step0Gate = new CountingGate(0, new int[]{0}, new int[]{0});
        step0Gate.setOutput(output);
        LogicGate step1Gate = terminatingGate(1, 1);
        install(new Sequence(0, Step.of(new LogicCircuit(step0Gate)), Step.of(new LogicCircuit(step1Gate))),
                betaPattern((anchor, event) -> event.getText().equals("x") && anchor.getObject().equals(event.getObject())),
                betaPattern((anchor, event) -> event.getText().equals("y")));

        createSession();
        SequenceMemory first = memoryOf(fhA0);
        SequenceMemory second = memoryOf(insertAnchor(1));
        SequenceMemory third = memoryOf(insertAnchor(2));
        DynamicFilter f0 = nodeMemory.getFilters()[0];
        assertThat(f0.slotsInUse()).isEqualTo(3);

        int[] slotsInUseAfterTheInnerDelivery = new int[1];
        boolean[] freedSlots = new boolean[3];
        output.arm(() -> {
            session.insert(new BEvent(2, "x"));            // delivered before insert returns: the session is not thread-safe
            slotsInUseAfterTheInnerDelivery[0] = f0.slotsInUse();
            for (int slot = 0; slot < freedSlots.length; slot++) {
                freedSlots[slot] = f0.adapterAt(slot) == null;
            }
        });
        session.insert(new BEvent(0, "x"));
        session.fireAllRules();

        assertThat(slotsInUseAfterTheInnerDelivery[0]).as("no slot closed inside the outer delivery").isEqualTo(3);
        assertThat(freedSlots).as("first and third tuples' slots freed in place").containsExactly(true, false, true);
        assertThat(step0Gate.received(first)).isEqualTo(1);
        assertThat(step0Gate.received(second)).as("neither event has the second tuple's key").isZero();
        assertThat(step0Gate.received(third)).as("the inner event only").isEqualTo(1);
        assertThat(first.getStep()).isEqualTo(1);
        assertThat(second.getStep()).isZero();
        assertThat(third.getStep()).isEqualTo(1);

        SignalAdapter secondAdapter = second.getSignalAdapters()[0];
        assertThat(f0.slotsInUse()).as("freed slots closed when the outer delivery ended").isEqualTo(1);
        assertThat(f0.adapterAt(0)).isSameAs(secondAdapter);
        assertThat(slotOf(secondAdapter)).isZero();
        assertThat(nodeMemory.getFilters()[1].slotsInUse()).isEqualTo(2);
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

    private InternalFactHandle insertAnchor(int key) {
        InternalFactHandle handle = (InternalFactHandle) session.insert(new A(key));
        session.fireAllRules();
        return handle;
    }

    private static LogicGate terminatingGate(int gateIndex, int filterIndex) {
        LogicGate gate = new LogicGate(Gates::and, gateIndex, new int[]{filterIndex}, new int[]{gateIndex}, 0);
        gate.setOutput(TerminatingSignalProcessor.get());
        return gate;
    }

    private static Pattern betaPattern(BiPredicate<A, BEvent> test) {
        Pattern pattern = new Pattern(0, new ClassObjectType(BEvent.class), "b");
        pattern.addConstraint(new AnchorConstraint(test));
        return pattern;
    }

    // Reflection: SignalAdapter.slot is package-private and this test is in another package.
    private static int slotOf(SignalAdapter adapter) throws ReflectiveOperationException {
        Field slot = SignalAdapter.class.getDeclaredField("slot");
        slot.setAccessible(true);
        return slot.getInt(adapter);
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

    /** A gate output that advances the sequence and then, once armed, runs a task one time inside the delivery. */
    private static class TaskOutput extends SignalProcessor {
        private Runnable task;

        void arm(Runnable task) {
            this.task = task;
        }

        @Override
        public void consume(SequenceMemory memory, ValueResolver valueResolver) {
            Runnable armed = task;
            task = null;
            memory.getSequence().next(memory, valueResolver);
            if (armed != null) {
                armed.run();
            }
        }

        @Override
        public void consume(long signalBitMask, SequenceMemory memory, ValueResolver valueResolver) {
            throw new UnsupportedOperationException();
        }

        @Override
        protected void reset(SequenceMemory memory, ValueResolver valueResolver) {
        }
    }

    /** A constraint that tests the event against the A of each waiting left tuple. */
    private static class AnchorConstraint extends MutableTypeConstraint<ContextEntry> {
        private final BiPredicate<A, BEvent> test;

        AnchorConstraint(BiPredicate<A, BEvent> test) {
            this.test = test;
        }

        @Override
        public Declaration[] getRequiredDeclarations() {
            return new Declaration[]{new Declaration()};   // not empty: the filter takes the beta path
        }

        @Override
        public void replaceDeclaration(Declaration oldDecl, Declaration newDecl) {
        }

        @Override
        public MutableTypeConstraint clone() {
            return new AnchorConstraint(test);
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
            A anchor = (A) ((AnchorContext) context).tuple.getFactHandle().getObject();
            return test.test(anchor, (BEvent) handle.getObject());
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
