package seqbench;

import java.io.ObjectInput;
import java.io.ObjectOutput;

import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.BaseTuple;
import org.drools.base.reteoo.DynamicFilter;
import org.drools.base.reteoo.SignalAdapter;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.Sequencer;
import org.drools.base.reteoo.sequencing.SequencerMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.SignalIndex;
import org.drools.base.reteoo.sequencing.signalprocessors.SignalProcessor;
import org.drools.base.rule.ContextEntry;
import org.drools.base.rule.Declaration;
import org.drools.base.rule.constraint.AlphaNodeFieldConstraint;
import org.drools.base.rule.constraint.BetaConstraint;
import org.drools.base.util.CircularArrayList;
import org.kie.api.runtime.rule.FactHandle;

/** Stubs and prototype variants shared by the review benchmarks. Nothing here is production code. */
final class Support {
    private Support() { }

    // One for all memories, as the tuples of a node share theirs: with one per memory, betaFilterIndexed at 10,000 tuples reads 2.5 ns higher.
    private static final Sequence SEQUENCE = Sequence.builder(0)
                                                     .step(LogicCircuit.builder().root(LogicCircuit.gate(LogicGate.AND).input(LogicCircuit.filter(0))))
                                                     .build();

    static SequenceMemory memory(SequencerMemory sequencerMemory, int gates, int adapters) {
        return new SequenceMemory(sequencerMemory, SEQUENCE, new CircularArrayList<>(Object.class, 8),
                                  new SignalAdapter[adapters], new long[gates], new long[0]);
    }

    static final class KeyHandle implements FactHandle {
        final long key;
        KeyHandle(long key) { this.key = key; }
        public Object getObject() { return null; }
        public boolean isNegated() { return false; }
        public boolean isEvent() { return true; }
        public long getId() { return key; }
        public long getRecency() { return 0; }
        public <K> K as(Class<K> klass) { return klass.cast(this); }
        public boolean isValid() { return true; }

        public long getRegistrationStamp() { return -1L; }
        public String toExternalForm() { return "key:" + key; }
    }

    static final class KeyTuple implements BaseTuple {
        final long key;
        KeyTuple(long key) { this.key = key; }
        public FactHandle get(Declaration declaration) { return null; }
        public FactHandle get(int pattern) { return null; }
        public FactHandle getFactHandle() { return null; }
        public Object getObject(int pattern) { return null; }
        public Object getObject(Declaration declaration) { return null; }
        public int size() { return 1; }
        public Object[] toObjects() { return null; }
        public Object[] toObjects(boolean reverse) { return null; }
        public FactHandle[] toFactHandles() { return null; }
        public BaseTuple getParent() { return null; }
        public BaseTuple getTuple(int index) { return this; }
        public int getIndex() { return 0; }
        public Object getContextObject() { return null; }
        public BaseTuple skipEmptyHandles() { return this; }
    }

    static final class StubSequencerMemory implements SequencerMemory {
        final KeyTuple tuple;
        final DynamicFilter[] filters;
        StubSequencerMemory(long key, DynamicFilter[] filters) { this.tuple = new KeyTuple(key); this.filters = filters; }
        public BaseTuple getLeftTuple() { return tuple; }
        public CircularArrayList<Object> getData() { return null; }
        public Sequencer getSequencer() { return null; }
        public void pushSequence(SequenceMemory sequenceMemory) { }
        public SequenceMemory popSequence() { return null; }
        public SequenceMemory getCurrentSequence() { return null; }
        public int getStackDepth() { return 0; }
        public void clearStack() { }
        public SequenceMemory getParentSequence(SequenceMemory child) { return null; }
        public SequenceMemory getOrCreateSequenceMemory(Sequence sequence, CircularArrayList<Object> newData) { return null; }
        public SequenceMemory getSequenceMemory(Sequence sequence) { return null; }
        public boolean isValid() { return true; }

        public long getRegistrationStamp() { return -1L; }
        public void match(ValueResolver valueResolver) { }
        public DynamicFilter getActiveDynamicFilter(int filterIndex) { return filters[filterIndex]; }
    }

    /** Terminal sink: counts gate completions without transitioning a step. */
    static final class CountingSink extends SignalProcessor {
        long count;
        public void consume(SequenceMemory memory, ValueResolver valueResolver) { count++; }
        public void consume(long signalBitMask, SequenceMemory memory, ValueResolver valueResolver) { throw new UnsupportedOperationException(); }
        protected void reset(SequenceMemory memory, ValueResolver valueResolver) { }
    }

    static final class KeyContext implements ContextEntry {
        long key;
        public ContextEntry getNext() { return null; }
        public void setNext(ContextEntry entry) { }
        public void updateFromTuple(ValueResolver valueResolver, BaseTuple tuple) { key = ((KeyTuple) tuple).key; }
        public void updateFromFactHandle(ValueResolver valueResolver, FactHandle handle) { }
        public void resetTuple() { }
        public void resetFactHandle() { }
        public void writeExternal(ObjectOutput out) { }
        public void readExternal(ObjectInput in) { }
    }

    /** event.key == tuple.key, the cheapest possible correlation constraint. */
    static final class KeyConstraint implements AlphaNodeFieldConstraint, BetaConstraint<KeyContext> {
        private final Declaration[] required = new Declaration[1];
        public boolean isAllowed(FactHandle handle, ValueResolver valueResolver) { return true; }
        public Declaration[] getRequiredDeclarations() { return required; }
        public void replaceDeclaration(Declaration oldDecl, Declaration newDecl) { }
        public ConstraintType getType() { return ConstraintType.BETA; }
        public boolean isTemporal() { return false; }
        public KeyContext createContext() { return new KeyContext(); }
        public boolean isAllowedCachedLeft(KeyContext context, FactHandle handle) { return context.key == ((KeyHandle) handle).key; }
        public boolean isAllowedCachedRight(BaseTuple tuple, KeyContext context) { throw new UnsupportedOperationException(); }
        public KeyConstraint clone() { return this; }
        @SuppressWarnings("unchecked")
        public KeyConstraint cloneIfInUse() { return this; }
        public void writeExternal(ObjectOutput out) { }
        public void readExternal(ObjectInput in) { }
    }

    /** Output processor as sketched in Plan 1.1: a switch on the target count in front of every call. */
    static final class PlanSwitchOutput extends SignalProcessor {
        private final SignalIndex[] signalIndexes;
        private final int count;
        private final LogicGate gate1, gate2, gate3, gate4;
        private final long mask1, mask2, mask3, mask4;

        PlanSwitchOutput(SignalIndex... s) {
            this.signalIndexes = s;
            this.count = s.length;
            gate1 = s.length > 0 ? s[0].getGate() : null; mask1 = s.length > 0 ? 1L << (s[0].getBitIndex() - 1) : 0;
            gate2 = s.length > 1 ? s[1].getGate() : null; mask2 = s.length > 1 ? 1L << (s[1].getBitIndex() - 1) : 0;
            gate3 = s.length > 2 ? s[2].getGate() : null; mask3 = s.length > 2 ? 1L << (s[2].getBitIndex() - 1) : 0;
            gate4 = s.length > 3 ? s[3].getGate() : null; mask4 = s.length > 3 ? 1L << (s[3].getBitIndex() - 1) : 0;
        }

        public void consume(SequenceMemory memory, ValueResolver vr) {
            switch (count) {
                case 4: gate4.consume(mask4, memory, vr);
                case 3: gate3.consume(mask3, memory, vr);
                case 2: gate2.consume(mask2, memory, vr);
                case 1: gate1.consume(mask1, memory, vr); break;
                default: for (SignalIndex si : signalIndexes) si.getGate().consume(1L << (si.getBitIndex() - 1), memory, vr);
            }
        }

        public void consume(long signalBitMask, SequenceMemory memory, ValueResolver vr) { throw new UnsupportedOperationException(); }
        protected void reset(SequenceMemory memory, ValueResolver vr) { }
    }

    /** Output processor as proposed in finding PERF-7: the one-target call first, the rest out of line. */
    static final class FastPathOutput extends SignalProcessor {
        private final SignalIndex[] signalIndexes;
        private final LogicGate gate1, gate2;
        private final long mask1;

        FastPathOutput(SignalIndex... s) {
            this.signalIndexes = s;
            gate1 = s[0].getGate(); mask1 = 1L << (s[0].getBitIndex() - 1);
            gate2 = s.length > 1 ? s[1].getGate() : null;
        }

        public void consume(SequenceMemory memory, ValueResolver vr) {
            gate1.consume(mask1, memory, vr);
            if (gate2 == null) {
                return;
            }
            consumeRest(memory, vr);
        }

        private void consumeRest(SequenceMemory memory, ValueResolver vr) {
            for (int i = 1; i < signalIndexes.length; i++) {
                signalIndexes[i].getGate().consume(1L << (signalIndexes[i].getBitIndex() - 1), memory, vr);
            }
        }

        public void consume(long signalBitMask, SequenceMemory memory, ValueResolver vr) { throw new UnsupportedOperationException(); }
        protected void reset(SequenceMemory memory, ValueResolver vr) { }
    }
}
