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
import java.lang.management.ManagementFactory;

import org.drools.base.base.ClassObjectType;
import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.BaseTuple;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.LoopController;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.ConditionalSignalCounter;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor;
import org.drools.base.reteoo.sequencing.steps.Step;
import org.drools.base.rule.ContextEntry;
import org.drools.base.rule.Declaration;
import org.drools.base.rule.EntryPointId;
import org.drools.base.rule.MutableTypeConstraint;
import org.drools.base.rule.Pattern;
import org.drools.base.rule.accessor.PatternExtractor;
import org.drools.base.rule.constraint.CombinedConstraint;
import org.drools.base.rule.constraint.NegConstraint;
import org.drools.core.common.InternalFactHandle;
import org.drools.core.common.PhreakPropagationContext;
import org.drools.core.reteoo.ObjectSink;
import org.drools.core.reteoo.ObjectTypeNode;
import org.drools.core.reteoo.SequenceNode.AlphaAdapter;
import org.drools.mvel.integrationtests.phreak.A;
import org.junit.jupiter.api.Test;
import org.kie.api.runtime.rule.FactHandle;

import static org.assertj.core.api.Assertions.assertThat;

public class ZeroAllocationTest extends AbstractPhreakSequencerSubsequenceTest {

    private static final int WARM_UP_SIGNALS   = 500_000;
    private static final int MEASURED_SIGNALS  = 100_000;

    private static final int WARM_UP_COMPLETIONS  = 20_000;
    private static final int MEASURED_COMPLETIONS = 20_000;

    // Measured on the PR base with the three fix commits (chunk 0.2, JDK 21.0.12, the same in three runs): session.insert
    // of one BEvent, built beforehand, that completes a one-step sequence, including the fact handle and the rule match.
    private static final long PR_BASE_BYTES_PER_INSERT_AND_COMPLETE = 512;

    private static final com.sun.management.ThreadMXBean THREADS =
            (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();

    // Every call is its own delivery (Plan 1.6, "Defined behaviour" items 5 and 6): a repeated number would be taken
    // for the second walk of one event. The counter is a primitive field, so the context allocates nothing per call.
    private static final class CountingPropagationContext extends PhreakPropagationContext {
        private long propagationNumber;

        @Override
        public long getPropagationNumber() {
            return ++propagationNumber;
        }
    }

    @Test
    public void alphaSignalsThatDoNotCompleteAStepAllocateNothing() {
        initKBaseWithEmptyRule();

        LogicGate bAndCGate = new LogicGate((inputMask, sourceMask) -> Gates.and(inputMask, sourceMask), 0,
                                            new int[] {0, 1},
                                            new int[] {0, 1},
                                            0);
        bAndCGate.setOutput(TerminatingSignalProcessor.get());
        seq0 = new Sequence(0, Step.of(new LogicCircuit(bAndCGate)));
        seq0.setFilters(new Pattern[] {bpattern, cpattern});
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
        createSession();

        SequenceMemory sequenceMemory = sequencerMemory.getSequenceMemory(seq0);
        InternalFactHandle bHandle = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        AlphaAdapter bAdapter = alphaAdapterOf(BEvent.class);
        CountingPropagationContext pctx = new CountingPropagationContext();

        assertThat(sequenceMemory.getStep()).isEqualTo(0);
        assertThat(sequenceMemory.getLogicGateMemory()[0]).isEqualTo(0b01L);

        for (int i = 0; i < WARM_UP_SIGNALS; i++) {
            bAdapter.assertObject(bHandle, pctx, session);
        }
        System.gc();

        // The fixture's AlphaConstraint.getRequiredDeclarations() returns a new empty array, and DynamicFilter calls it
        // on every delivery: C2 removes it, C1 alone measures 16 bytes per signal. The engine's own path allocates nothing.
        long before = THREADS.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < MEASURED_SIGNALS; i++) {
            bAdapter.assertObject(bHandle, pctx, session);
        }
        long after = THREADS.getCurrentThreadAllocatedBytes();

        assertThat(after - before).as("bytes allocated by %d alpha signals", MEASURED_SIGNALS).isZero();

        // The adapter reads the number only when it has an active filter to walk, so every call was a delivery.
        assertThat(pctx.propagationNumber).isEqualTo(WARM_UP_SIGNALS + MEASURED_SIGNALS);
        assertThat(sequenceMemory.getStep()).isEqualTo(0);
        assertThat(sequenceMemory.getLogicGateMemory()[0]).isEqualTo(0b01L);
        assertThat(sequenceMemory.getHistory()).as("a sequence that does not record has no history").isNull();
    }

    @Test
    public void signalsOfARecordingLoopAllocateNothingOnceTheHistoryHasGrownToTheLongestPass() {
        initKBaseWithEmptyRule();

        // 1-step recording sequence under a loop that never ends: one gate over filter 0 (B) behind an atLeast(20) input
        // counter, so every pass records 20 signals. The first pass grows the history from 8 to 16 to 32.
        int passLength = 20;
        LogicGate bGate = new LogicGate(LogicGate.AND, 0, new int[] {0}, new int[] {0}, 0);
        ConditionalSignalCounter bCounter = new ConditionalSignalCounter(0, 1L, ConditionalSignalCounter.atLeast(passLength));
        bCounter.setOutput(bGate);
        bGate.setInputCounters(new ConditionalSignalCounter[] {bCounter});
        bGate.setOutput(TerminatingSignalProcessor.get());
        seq0 = new Sequence(0, null, null, true, -1, Step.of(new LogicCircuit(bGate)));
        seq0.setController(new LoopController(m -> true));
        seq0.setFilters(new Pattern[] {bpattern});
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
        createSession();

        SequenceMemory sequenceMemory = sequencerMemory.getSequenceMemory(seq0);
        InternalFactHandle bHandle = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        AlphaAdapter bAdapter = alphaAdapterOf(BEvent.class);
        CountingPropagationContext pctx = new CountingPropagationContext();

        for (int i = 0; i < WARM_UP_SIGNALS; i++) {
            bAdapter.assertObject(bHandle, pctx, session);
        }
        System.gc();
        Object[] warmHistory = sequenceMemory.getHistory();

        long before = THREADS.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < MEASURED_SIGNALS; i++) {
            bAdapter.assertObject(bHandle, pctx, session);
        }
        long after = THREADS.getCurrentThreadAllocatedBytes();

        assertThat(after - before).as("bytes allocated by %d recorded signals", MEASURED_SIGNALS).isZero();

        int signals = 1 + WARM_UP_SIGNALS + MEASURED_SIGNALS;
        assertThat(pctx.propagationNumber).isEqualTo(WARM_UP_SIGNALS + MEASURED_SIGNALS);
        assertThat(sequenceMemory.getCount()).as("one pass per %d signals", passLength).isEqualTo(signals / passLength);
        assertThat(sequenceMemory.getHistorySize()).isEqualTo(signals % passLength);
        assertThat(sequenceMemory.getHistory()).as("not grown after warm-up").isSameAs(warmHistory).hasSize(32);
    }

    @Test
    public void alphaSignalsThroughAnInputCounterThatNeverMatchesAllocateNothing() {
        initKBaseWithEmptyRule();

        // 1-step sequence: one AND gate over filter 0 (B, counted by atLeast(1_000_000), so the counter never hands the
        // gate its bit) and filter 1 (C), which never arrives. Every signal goes through the counter's count.
        LogicGate bAndCGate = new LogicGate(LogicGate.AND, 0, new int[] {0, 1}, new int[] {0, 1}, 0);
        ConditionalSignalCounter bCounter = new ConditionalSignalCounter(0, 1L, ConditionalSignalCounter.atLeast(1_000_000));
        bCounter.setOutput(bAndCGate);
        bAndCGate.setInputCounters(new ConditionalSignalCounter[] {bCounter, null});
        bAndCGate.setOutput(TerminatingSignalProcessor.get());
        seq0 = new Sequence(0, Step.of(new LogicCircuit(bAndCGate)));
        seq0.setFilters(new Pattern[] {bpattern, cpattern});
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
        createSession();

        SequenceMemory sequenceMemory = sequencerMemory.getSequenceMemory(seq0);
        InternalFactHandle bHandle = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        AlphaAdapter bAdapter = alphaAdapterOf(BEvent.class);
        CountingPropagationContext pctx = new CountingPropagationContext();

        assertThat(sequenceMemory.getCounterMemories()[0]).isEqualTo(1);
        assertThat(sequenceMemory.getLogicGateMemory()[0]).isZero();

        for (int i = 0; i < WARM_UP_SIGNALS; i++) {
            bAdapter.assertObject(bHandle, pctx, session);
        }
        System.gc();

        long before = THREADS.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < MEASURED_SIGNALS; i++) {
            bAdapter.assertObject(bHandle, pctx, session);
        }
        long after = THREADS.getCurrentThreadAllocatedBytes();

        assertThat(after - before).as("bytes allocated by %d signals through an input counter", MEASURED_SIGNALS).isZero();

        assertThat(pctx.propagationNumber).isEqualTo(WARM_UP_SIGNALS + MEASURED_SIGNALS);
        assertThat(sequenceMemory.getCounterMemories()[0]).isEqualTo(1 + WARM_UP_SIGNALS + MEASURED_SIGNALS);
        assertThat(sequenceMemory.isCounterMatched(bCounter)).isFalse();
        assertThat(sequenceMemory.getStep()).isEqualTo(0);
        assertThat(sequenceMemory.getLogicGateMemory()[0]).isZero();
    }

    @Test
    public void betaSignalsThroughATwoConstraintStepThatDoNotCompleteItAllocateNothing() {
        initKBaseWithEmptyRule();

        // 1-step sequence: one AND gate over filter 0 (B, two constraints, so the node wraps them in a CombinedConstraint)
        // and filter 1 (C), which never arrives. NegConstraint(false) passes every fact handle that is not negated and is
        // not a BetaConstraint, so it is the alpha child; keyOfAnchor tests each left tuple, so the filter takes the beta path.
        KeyOfAnchorConstraint keyOfAnchor = new KeyOfAnchorConstraint();
        Pattern bOfAnchorPattern = new Pattern(0, new ClassObjectType(BEvent.class), "b");
        bOfAnchorPattern.addConstraint(new NegConstraint(false));
        bOfAnchorPattern.addConstraint(keyOfAnchor);

        LogicGate bAndCGate = new LogicGate((inputMask, sourceMask) -> Gates.and(inputMask, sourceMask), 0,
                                            new int[] {0, 1},
                                            new int[] {0, 1},
                                            0);
        bAndCGate.setOutput(TerminatingSignalProcessor.get());
        seq0 = new Sequence(0, Step.of(new LogicCircuit(bAndCGate)));
        seq0.setFilters(new Pattern[] {bOfAnchorPattern, cpattern});
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
        createSession();

        assertThat(snode.getDynamicFilters()[0].getConstraint()).isInstanceOf(CombinedConstraint.class);
        SequenceMemory sequenceMemory = sequencerMemory.getSequenceMemory(seq0);

        session.insert(new BEvent(1, "b"));
        assertThat(keyOfAnchor.evaluations).as("the tuple's A(0) was tested against key 1").isEqualTo(1);
        assertThat(sequenceMemory.getLogicGateMemory()[0]).as("key 1 is not the tuple's key").isEqualTo(0L);

        InternalFactHandle bHandle = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        AlphaAdapter bAdapter = alphaAdapterOf(BEvent.class);
        CountingPropagationContext pctx = new CountingPropagationContext();

        assertThat(keyOfAnchor.evaluations).isEqualTo(2);
        assertThat(sequenceMemory.getStep()).isEqualTo(0);
        assertThat(sequenceMemory.getLogicGateMemory()[0]).as("key 0 is the tuple's key").isEqualTo(0b01L);

        for (int i = 0; i < WARM_UP_SIGNALS; i++) {
            bAdapter.assertObject(bHandle, pctx, session);
        }
        System.gc();

        long before = THREADS.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < MEASURED_SIGNALS; i++) {
            bAdapter.assertObject(bHandle, pctx, session);
        }
        long after = THREADS.getCurrentThreadAllocatedBytes();

        assertThat(after - before).as("bytes allocated by %d beta signals", MEASURED_SIGNALS).isZero();

        assertThat(pctx.propagationNumber).isEqualTo(WARM_UP_SIGNALS + MEASURED_SIGNALS);
        // The beta child runs after the alpha child passes, so every signal went through both, with the cached context.
        assertThat(keyOfAnchor.evaluations).isEqualTo(2 + WARM_UP_SIGNALS + MEASURED_SIGNALS);
        assertThat(keyOfAnchor.context.tuple).as("the filter does not keep the last left tuple after a delivery").isNull();
        assertThat(sequenceMemory.getStep()).isEqualTo(0);
        assertThat(sequenceMemory.getLogicGateMemory()[0]).isEqualTo(0b01L);
    }

    @Test
    public void signalsThatCompleteAChildInsideALoopAndActivateItAgainAllocateNothing() {
        initKBaseWithEmptyRule();

        // Root of one step, a child sequence of one step (one gate over filter 0, B), under a loop that never ends: every B
        // completes the child, pops it, ends the root's pass, and the next pass activates the child again on the same memory.
        LogicGate bGate = new LogicGate(LogicGate.AND, 0, new int[] {0}, new int[] {0}, 0);
        bGate.setOutput(TerminatingSignalProcessor.get());
        seq1 = new Sequence(1, Step.of(new LogicCircuit(bGate)));
        seq0 = new Sequence(0, Step.of(seq1));
        seq0.setController(new LoopController(m -> true));
        seq0.setFilters(new Pattern[] {bpattern});
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
        createSession();

        SequenceMemory root = sequencerMemory.getSequenceMemory(seq0);
        SequenceMemory child = sequencerMemory.getSequenceMemory(seq1);
        InternalFactHandle bHandle = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        AlphaAdapter bAdapter = alphaAdapterOf(BEvent.class);
        CountingPropagationContext pctx = new CountingPropagationContext();

        assertThat(root.getCount()).as("the insert ended one pass").isEqualTo(1);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);

        for (int i = 0; i < WARM_UP_SIGNALS; i++) {
            bAdapter.assertObject(bHandle, pctx, session);
        }
        System.gc();

        long before = THREADS.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < MEASURED_SIGNALS; i++) {
            bAdapter.assertObject(bHandle, pctx, session);
        }
        long after = THREADS.getCurrentThreadAllocatedBytes();

        assertThat(after - before).as("bytes allocated by %d child completions and activations", MEASURED_SIGNALS).isZero();

        assertThat(pctx.propagationNumber).isEqualTo(WARM_UP_SIGNALS + MEASURED_SIGNALS);
        assertThat(root.getCount()).as("one pass per signal").isEqualTo(1 + WARM_UP_SIGNALS + MEASURED_SIGNALS);
        assertThat(sequencerMemory.getSequenceMemory(seq1)).as("the child's memory is reused").isSameAs(child);
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(2);
        assertThat(sequencerMemory.getCurrentSequence()).isSameAs(child);
        assertThat(child.getStep()).isEqualTo(0);
    }

    @Test
    public void insertThatCompletesAOneStepSequenceAllocatesNoMoreThanOnThePrBase() {
        initKBaseWithEmptyRule();

        // 1-step sequence: one gate over filter 0 (B) alone, so each BEvent completes it; an update of A restarts it.
        LogicGate bGate = new LogicGate((inputMask, sourceMask) -> Gates.and(inputMask, sourceMask), 0,
                                        new int[] {0},
                                        new int[] {0},
                                        0);
        bGate.setOutput(TerminatingSignalProcessor.get());
        seq0 = new Sequence(0, Step.of(new LogicCircuit(bGate)));
        seq0.setFilters(new Pattern[] {bpattern});
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
        createSession();

        A a = (A) fhA0.getObject();
        for (int i = 0; i < WARM_UP_COMPLETIONS; i++) {
            completeAndRestart(a);
        }
        System.gc();

        long insertBytes = 0;
        for (int i = 0; i < MEASURED_COMPLETIONS; i++) {
            BEvent completingEvent = new BEvent(i, "b");
            long before = THREADS.getCurrentThreadAllocatedBytes();
            FactHandle bHandle = session.insert(completingEvent);
            long after = THREADS.getCurrentThreadAllocatedBytes();
            insertBytes += after - before;

            assertThat(getCurrentStep(sequencerMemory)).as("completed by insert %d", i).isEqualTo(-1);
            restart(a, bHandle);
            assertThat(getCurrentStep(sequencerMemory)).as("restarted after insert %d", i).isEqualTo(0);
        }

        long bytesPerInsertAndComplete = insertBytes / MEASURED_COMPLETIONS;
        assertThat(bytesPerInsertAndComplete).as("bytes per insert that completes the sequence")
                                             .isLessThanOrEqualTo(PR_BASE_BYTES_PER_INSERT_AND_COMPLETE);
    }

    private void completeAndRestart(A a) {
        restart(a, session.insert(new BEvent(0, "b")));
    }

    // The event is deleted so that the session holds the same facts at every pass and the measured insert does not
    // pay for the object store growing.
    private void restart(A a, FactHandle bHandle) {
        session.fireAllRules();
        session.delete(bHandle);
        session.update(fhA0, a);
        session.fireAllRules();
    }

    private static final class KeyOfAnchorConstraint extends MutableTypeConstraint<ContextEntry> {
        // CombinedConstraint hashes its children's declarations, so this one has the pattern and accessor hashCode() reads.
        private final Declaration[] requiredDeclarations = {
                new Declaration("a", new PatternExtractor(new ClassObjectType(A.class)), new Pattern(0, new ClassObjectType(A.class)))};
        private int evaluations;
        private AnchorContext context;

        @Override
        public Declaration[] getRequiredDeclarations() {
            return requiredDeclarations;
        }

        @Override
        public void replaceDeclaration(Declaration oldDecl, Declaration newDecl) {
        }

        @Override
        public MutableTypeConstraint clone() {
            return new KeyOfAnchorConstraint();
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
            evaluations++;
            A anchor = (A) ((AnchorContext) context).tuple.getFactHandle().getObject();
            return anchor.getObject().equals(((BEvent) handle.getObject()).getObject());
        }

        @Override
        public boolean isAllowedCachedRight(BaseTuple tuple, ContextEntry context) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ContextEntry createContext() {
            context = new AnchorContext();
            return context;
        }
    }

    private static final class AnchorContext implements ContextEntry {
        private BaseTuple tuple;

        @Override
        public void updateFromTuple(ValueResolver valueResolver, BaseTuple tuple) {
            this.tuple = tuple;
        }

        @Override
        public void resetTuple() {
            tuple = null;
        }

        @Override
        public void updateFromFactHandle(ValueResolver valueResolver, FactHandle handle) {
        }

        @Override
        public void resetFactHandle() {
        }

        @Override
        public ContextEntry getNext() {
            return null;
        }

        @Override
        public void setNext(ContextEntry entry) {
        }

        @Override
        public void writeExternal(ObjectOutput out) {
        }

        @Override
        public void readExternal(ObjectInput in) {
        }
    }

    private AlphaAdapter alphaAdapterOf(Class<?> eventClass) {
        ObjectTypeNode otn = kbase.getRete().getEntryPointNode(EntryPointId.DEFAULT)
                                  .getObjectTypeNodes().get(new ClassObjectType(eventClass));
        for (ObjectSink sink : otn.getObjectSinkPropagator().getSinks()) {
            if (sink instanceof AlphaAdapter) {
                return (AlphaAdapter) sink;
            }
        }
        throw new IllegalStateException("no sequence alpha adapter below the object type node of " + eventClass);
    }
}
