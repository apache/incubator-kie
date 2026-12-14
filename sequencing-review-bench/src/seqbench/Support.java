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
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.LongBiPredicate;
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

    static SequenceMemory memory(SequencerMemory sequencerMemory, int gates, int adapters) {
        return new SequenceMemory(sequencerMemory, null, new CircularArrayList<>(Object.class, 8),
                                  new SignalAdapter[adapters], new SignalAdapter[adapters], new long[gates], new long[0]);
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
        public SequenceMemory getChildSequenceMemory() { return null; }
        public void setChildSequenceMemory(SequenceMemory childSequenceMemory) { }
        public SequenceMemory getOrCreateSequenceMemory(Sequence sequence, CircularArrayList<Object> newData) { return null; }
        public SequenceMemory getSequenceMemory(Sequence sequence) { return null; }
        public boolean isValid() { return true; }

        public long getRegistrationStamp() { return -1L; }
        public void match(ValueResolver valueResolver) { }
        public DynamicFilter getActiveDynamicFilter(int filterIndex) { return filters[filterIndex]; }
        public void removeActiveFilter(DynamicFilter filter) { }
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

    /** Line-for-line copy of the PR's LogicGate.consume/propagate/resetPrior, used to validate SwitchGate's baseline. */
    static final class PredicateGate extends SignalProcessor {
        private static final PredicateGate[] EMPTY = new PredicateGate[0];
        long allMatched;
        SignalProcessor output;
        private SignalProcessor reversionOutput;
        private final LongBiPredicate predicate;
        private final int gateIndex;
        private PredicateGate[] inputGates = EMPTY;
        private boolean statusCanRevert;
        private Object propagationTimer;

        PredicateGate(LongBiPredicate predicate, int gateIndex, int inputs) {
            this.predicate = predicate;
            this.gateIndex = gateIndex;
            for (int i = 0; i < inputs; i++) {
                allMatched = allMatched | (1L << i);
            }
        }

        public void consume(SequenceMemory memory, ValueResolver valueResolver) { throw new UnsupportedOperationException(); }

        public void consume(long signalBitIndex, SequenceMemory memory, ValueResolver valueResolver) {
            long currentMatched = memory.getLogicGateMemory()[gateIndex] | (1L << (signalBitIndex - 1));
            memory.getLogicGateMemory()[gateIndex] = currentMatched;

            boolean matched = predicate.test(currentMatched, allMatched);

            if (matched && !memory.isLogicGateMatched(gateIndex)) {
                memory.setLogicGateMatched(gateIndex, true);
                if (propagationTimer != null) {
                    throw new IllegalStateException();
                } else {
                    propagate(memory, valueResolver);
                }
            } else if (!matched && statusCanRevert) {
                if (memory.isLogicGateMatched(gateIndex)) {
                    memory.setLogicGateMatched(gateIndex, false);
                    if (reversionOutput != null) {
                        reversionOutput.consume(memory, valueResolver);
                    }
                }
            }
        }

        void propagate(SequenceMemory memory, ValueResolver valueResolver) {
            resetPrior(memory, valueResolver);
            output.consume(memory, valueResolver);
        }

        void resetPrior(SequenceMemory memory, ValueResolver valueResolver) {
            for (PredicateGate gate : inputGates) {
                gate.reset(memory, valueResolver);
            }
            if (!statusCanRevert) {
                memory.resetLogicGateMemory(gateIndex, valueResolver);
            }
        }

        protected void reset(SequenceMemory memory, ValueResolver valueResolver) {
            resetPrior(memory, valueResolver);
        }
    }

    /** PredicateGate with the predicate call replaced by an opcode switch (finding PERF-1). */
    static final class SwitchGate extends SignalProcessor {
        static final int AND = 0, OR = 1, XOR = 2, XNOR = 3;
        private static final SwitchGate[] EMPTY = new SwitchGate[0];
        long allMatched;
        SignalProcessor output;
        private SignalProcessor reversionOutput;
        private final int op;
        private final int gateIndex;
        private SwitchGate[] inputGates = EMPTY;
        private boolean statusCanRevert;
        private Object propagationTimer;

        SwitchGate(int op, int gateIndex, int inputs) {
            this.op = op;
            this.gateIndex = gateIndex;
            for (int i = 0; i < inputs; i++) {
                allMatched = allMatched | (1L << i);
            }
        }

        public void consume(SequenceMemory memory, ValueResolver valueResolver) { throw new UnsupportedOperationException(); }

        public void consume(long signalBitIndex, SequenceMemory memory, ValueResolver valueResolver) {
            long currentMatched = memory.getLogicGateMemory()[gateIndex] | (1L << (signalBitIndex - 1));
            memory.getLogicGateMemory()[gateIndex] = currentMatched;

            boolean matched;
            switch (op) {
                case AND:  matched = currentMatched == allMatched; break;
                case OR:   matched = currentMatched != 0L; break;
                case XOR:  matched = currentMatched != 0L && (currentMatched & (currentMatched - 1)) == 0L; break;
                default:   matched = currentMatched == 0L || currentMatched == allMatched; break;
            }

            if (matched && !memory.isLogicGateMatched(gateIndex)) {
                memory.setLogicGateMatched(gateIndex, true);
                if (propagationTimer != null) {
                    throw new IllegalStateException();
                } else {
                    propagate(memory, valueResolver);
                }
            } else if (!matched && statusCanRevert) {
                if (memory.isLogicGateMatched(gateIndex)) {
                    memory.setLogicGateMatched(gateIndex, false);
                    if (reversionOutput != null) {
                        reversionOutput.consume(memory, valueResolver);
                    }
                }
            }
        }

        void propagate(SequenceMemory memory, ValueResolver valueResolver) {
            resetPrior(memory, valueResolver);
            output.consume(memory, valueResolver);
        }

        void resetPrior(SequenceMemory memory, ValueResolver valueResolver) {
            for (SwitchGate gate : inputGates) {
                gate.reset(memory, valueResolver);
            }
            if (!statusCanRevert) {
                memory.resetLogicGateMemory(gateIndex, valueResolver);
            }
        }

        protected void reset(SequenceMemory memory, ValueResolver valueResolver) {
            resetPrior(memory, valueResolver);
        }
    }

    /** Output processor as sketched in Plan 1.1: a switch on the target count in front of every call. */
    static final class PlanSwitchOutput extends SignalProcessor {
        private final SignalIndex[] signalIndexes;
        private final int count;
        private final LogicGate gate1, gate2, gate3, gate4;
        private final int index1, index2, index3, index4;

        PlanSwitchOutput(SignalIndex... s) {
            this.signalIndexes = s;
            this.count = s.length;
            gate1 = s.length > 0 ? s[0].getGate() : null; index1 = s.length > 0 ? s[0].getBitIndex() : 0;
            gate2 = s.length > 1 ? s[1].getGate() : null; index2 = s.length > 1 ? s[1].getBitIndex() : 0;
            gate3 = s.length > 2 ? s[2].getGate() : null; index3 = s.length > 2 ? s[2].getBitIndex() : 0;
            gate4 = s.length > 3 ? s[3].getGate() : null; index4 = s.length > 3 ? s[3].getBitIndex() : 0;
        }

        public void consume(SequenceMemory memory, ValueResolver vr) {
            switch (count) {
                case 4: gate4.consume(index4, memory, vr);
                case 3: gate3.consume(index3, memory, vr);
                case 2: gate2.consume(index2, memory, vr);
                case 1: gate1.consume(index1, memory, vr); break;
                default: for (SignalIndex si : signalIndexes) si.getGate().consume(si.getBitIndex(), memory, vr);
            }
        }

        public void consume(long signalBitMask, SequenceMemory memory, ValueResolver vr) { throw new UnsupportedOperationException(); }
        protected void reset(SequenceMemory memory, ValueResolver vr) { }
    }

    /** Output processor as proposed in finding PERF-7: the one-target call first, the rest out of line. */
    static final class FastPathOutput extends SignalProcessor {
        private final SignalIndex[] signalIndexes;
        private final LogicGate gate1, gate2;
        private final int index1;

        FastPathOutput(SignalIndex... s) {
            this.signalIndexes = s;
            gate1 = s[0].getGate(); index1 = s[0].getBitIndex();
            gate2 = s.length > 1 ? s[1].getGate() : null;
        }

        public void consume(SequenceMemory memory, ValueResolver vr) {
            gate1.consume(index1, memory, vr);
            if (gate2 == null) {
                return;
            }
            consumeRest(memory, vr);
        }

        private void consumeRest(SequenceMemory memory, ValueResolver vr) {
            for (int i = 1; i < signalIndexes.length; i++) {
                signalIndexes[i].getGate().consume(signalIndexes[i].getBitIndex(), memory, vr);
            }
        }

        public void consume(long signalBitMask, SequenceMemory memory, ValueResolver vr) { throw new UnsupportedOperationException(); }
        protected void reset(SequenceMemory memory, ValueResolver vr) { }
    }

    /** Adapter that holds its filter and its own active flag (finding PERF-8). */
    static final class FilterAdapter extends SignalAdapter {
        final DynamicFilter filter;
        boolean active;

        FilterAdapter(SignalProcessor output, int signalBitIndex, int filterIndex, SequenceMemory memory, DynamicFilter filter) {
            super(output, signalBitIndex, filterIndex, memory);
            this.filter = filter;
        }
    }
}
