package seqbench;

import java.util.concurrent.TimeUnit;

import org.drools.base.reteoo.DynamicFilter;
import org.drools.base.reteoo.DynamicFilterProto;
import org.drools.base.reteoo.SignalAdapter;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.SequencerMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.LongBiPredicate;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGateOutputSignalProcessor;
import org.drools.base.reteoo.sequencing.signalprocessors.SignalIndex;
import org.drools.base.reteoo.sequencing.signalprocessors.SignalProcessor;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OperationsPerInvocation;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import seqbench.Support.CountingSink;
import seqbench.Support.FastPathOutput;
import seqbench.Support.FilterAdapter;
import seqbench.Support.KeyConstraint;
import seqbench.Support.KeyHandle;
import seqbench.Support.PlanSwitchOutput;
import seqbench.Support.PredicateGate;
import seqbench.Support.StubSequencerMemory;
import seqbench.Support.SwitchGate;

/**
 * Micro-benchmarks behind the "needs measurement" findings in SEQUENCING-REVIEW-FINDINGS.md.
 * Each benchmark names its finding. Variants that are not in the PR are prototypes in Support.java.
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(2)
public class ReviewBenchmarks {

    // Each method reference below is its own call-site-specific class, as in KiePackagesBuilder.
    static LongBiPredicate predicateType(int i) {
        switch (i & 3) {
            case 0:  return Gates::and;
            case 1:  return Gates::or;
            case 2:  return Gates::xor;
            default: return Gates::xnor;
        }
    }

    /** PERF-1: the gate predicate call site with 1, 2 and 4 predicate classes, and the opcode-switch prototype. */
    @State(Scope.Thread)
    public static class GatePredicate {
        static final int GATES = 8;

        @Param({"real-1type", "real-2types", "real-4types", "real-4ops", "copy-4types", "switch-4ops"})
        public String variant;

        SignalProcessor[] gates;
        SequenceMemory memory;
        CountingSink sink;

        @Setup
        public void setup() {
            sink = new CountingSink();
            memory = Support.memory(new StubSequencerMemory(0, null), GATES, GATES);
            gates = new SignalProcessor[GATES];
            for (int i = 0; i < GATES; i++) {
                switch (variant) {
                    case "real-1type":
                    case "real-2types":
                    case "real-4types": {
                        int types = variant.equals("real-1type") ? 1 : variant.equals("real-2types") ? 2 : 4;
                        LogicGate gate = new LogicGate(predicateType(i % types), i, new int[]{i}, new int[]{i}, 0);
                        gate.setOutput(sink);
                        gates[i] = gate;
                        break;
                    }
                    case "real-4ops": {
                        LogicGate gate = new LogicGate(i & 3, i, new int[]{i}, new int[]{i}, 0);
                        gate.setOutput(sink);
                        gates[i] = gate;
                        break;
                    }
                    case "copy-4types": {
                        PredicateGate gate = new PredicateGate(predicateType(i), i, 1);
                        gate.output = sink;
                        gates[i] = gate;
                        break;
                    }
                    default: {
                        SwitchGate gate = new SwitchGate(i & 3, i, 1);
                        gate.output = sink;
                        gates[i] = gate;
                    }
                }
            }
        }
    }

    @Benchmark
    @OperationsPerInvocation(GatePredicate.GATES)
    public long gatePredicate(GatePredicate s) {
        SignalProcessor[] gates = s.gates;
        for (int i = 0; i < gates.length; i++) {
            gates[i].consume(1L, s.memory, null);
        }
        return s.sink.count;
    }

    /** PERF-2: and(A, B) built as the DSL builds it (a leaf gate per pattern) and with the patterns as direct inputs. */
    @State(Scope.Thread)
    public static class LeafGates {
        @Param({"leaf-per-pattern", "direct-inputs"})
        public String variant;

        SignalAdapter a;
        SignalAdapter b;
        KeyHandle handle = new KeyHandle(1);
        CountingSink sink;

        @Setup
        public void setup() {
            sink = new CountingSink();
            SequenceMemory memory = Support.memory(new StubSequencerMemory(0, null), 3, 2);
            if (variant.equals("leaf-per-pattern")) {
                LogicGate leafA = new LogicGate(Gates::and, 0, new int[]{0}, new int[]{0}, 0);
                LogicGate leafB = new LogicGate(Gates::and, 1, new int[]{1}, new int[]{1}, 0);
                LogicGate parent = new LogicGate(predicateType(0), 2, new int[0], new int[0], 2);
                parent.setInputGates(leafA, leafB);
                leafA.setOutput(new LogicGateOutputSignalProcessor(SignalIndex.of(parent, 1)));
                leafB.setOutput(new LogicGateOutputSignalProcessor(SignalIndex.of(parent, 2)));
                parent.setOutput(sink);
                a = new SignalAdapter(leafA, 1, 0, memory);
                b = new SignalAdapter(leafB, 1, 1, memory);
            } else {
                LogicGate gate = new LogicGate(predicateType(0), 0, new int[]{0, 1}, new int[]{0, 1}, 0);
                gate.setOutput(sink);
                a = new SignalAdapter(gate, 1, 0, memory);
                b = new SignalAdapter(gate, 2, 1, memory);
            }
        }
    }

    @Benchmark
    @OperationsPerInvocation(2)
    public long leafGates(LeafGates s) {
        s.a.receive(null, s.handle);
        s.b.receive(null, s.handle);
        return s.sink.count;
    }

    /** ACC-11 / PERF-7: one-target output dispatch as in the PR, as in Plan 1.1, and with the one-target call first. */
    @State(Scope.Thread)
    public static class OutputDispatch {
        @Param({"pr-single", "plan-switch", "fastpath"})
        public String variant;

        LogicGate child;
        SequenceMemory memory;
        CountingSink sink;

        @Setup
        public void setup() {
            sink = new CountingSink();
            memory = Support.memory(new StubSequencerMemory(0, null), 2, 1);
            child = new LogicGate(Gates::and, 0, new int[]{0}, new int[]{0}, 0);
            LogicGate parent = new LogicGate(predicateType(0), 1, new int[0], new int[0], 1);
            parent.setInputGates(child);
            parent.setOutput(sink);
            SignalIndex target = SignalIndex.of(parent, 1);
            switch (variant) {
                case "pr-single":   child.setOutput(new LogicGateOutputSignalProcessor(target)); break;
                case "plan-switch": child.setOutput(new PlanSwitchOutput(target)); break;
                default:            child.setOutput(new FastPathOutput(target));
            }
        }
    }

    @Benchmark
    public long outputDispatch(OutputDispatch s) {
        s.child.consume(1L, s.memory, null);
        return s.sink.count;
    }

    /** PERF-4: one beta-constrained filter with N waiting left tuples; the PR's linear scan and a keyed-table prototype. */
    @State(Scope.Thread)
    public static class BetaFilter {
        @Param({"1", "100", "10000"})
        public int tuples;

        DynamicFilter filter;
        KeyHandle[] events;
        long[] keys;
        SignalAdapter[] byKey;
        int tableMask;
        int next;
        long epoch;
        CountingSink sink;

        @Setup
        public void setup() {
            sink = new CountingSink();
            filter = new DynamicFilter(new DynamicFilterProto(new KeyConstraint(), 0), 1L);
            LogicGate gate = new LogicGate(Gates::and, 0, new int[]{0}, new int[]{0}, 0);
            gate.setOutput(sink);

            int capacity = Integer.highestOneBit(Math.max(tuples * 2, 2) - 1) << 1;
            tableMask = capacity - 1;
            keys = new long[capacity];
            byKey = new SignalAdapter[capacity];
            events = new KeyHandle[tuples];
            for (int i = 0; i < tuples; i++) {
                SequencerMemory sequencerMemory = new StubSequencerMemory(i, null);
                SignalAdapter adapter = new SignalAdapter(gate, 1, 0, Support.memory(sequencerMemory, 1, 1));
                filter.addSignalAdapter(adapter, -1L);
                int slot = slot(i);
                while (byKey[slot] != null) {
                    slot = (slot + 1) & tableMask;
                }
                keys[slot] = i;
                byKey[slot] = adapter;
                events[i] = new KeyHandle(i);
            }
        }

        int slot(long key) {
            return (int) (key * 0x9E3779B97F4A7C15L >>> 40) & tableMask;
        }

        KeyHandle nextEvent() {
            next = (next + 7919) % tuples;
            return events[next];
        }
    }

    @Benchmark
    public long betaFilterLinear(BetaFilter s) {
        s.filter.assertObject(s.nextEvent(), null, ++s.epoch);
        return s.sink.count;
    }

    @Benchmark
    public long betaFilterIndexed(BetaFilter s) {
        KeyHandle event = s.nextEvent();
        int slot = s.slot(event.key);
        SignalAdapter adapter;
        while ((adapter = s.byKey[slot]) != null) {
            if (s.keys[slot] == event.key) {
                adapter.receive(null, event);
                break;
            }
            slot = (slot + 1) & s.tableMask;
        }
        return s.sink.count;
    }

    /** PERF-8: activating and deactivating a two-adapter step, as in the PR and with the adapter holding its filter. */
    @State(Scope.Thread)
    public static class StepTransition {
        @Param({"pr", "adapter-holds-filter"})
        public String variant;

        SequenceMemory memory;
        StubSequencerMemory sequencerMemory;
        LogicGate gate;
        FilterAdapter[] adapters;

        @Setup
        public void setup() {
            DynamicFilter[] filters = {
                new DynamicFilter(new DynamicFilterProto(new KeyConstraint(), 0), 1L),
                new DynamicFilter(new DynamicFilterProto(new KeyConstraint(), 0), 1L)};
            sequencerMemory = new StubSequencerMemory(0, filters);
            memory = Support.memory(sequencerMemory, 1, 2);
            gate = new LogicGate(Gates::and, 0, new int[]{0, 1}, new int[]{0, 1}, 0);
            gate.setOutput(new CountingSink());
            adapters = new FilterAdapter[]{
                new FilterAdapter(gate, 1, 0, memory, filters[0]),
                new FilterAdapter(gate, 2, 1, memory, filters[1])};
        }
    }

    @Benchmark
    public void stepTransitionPr(StepTransition s) {
        s.memory.activateSignalAdapter(0, s.gate, 0, 1);
        s.memory.activateSignalAdapter(1, s.gate, 1, 2);
        s.memory.deactivateSignalAdapter(0, 0);
        s.memory.deactivateSignalAdapter(1, 1);
    }

    @Benchmark
    public void stepTransitionAdapterHoldsFilter(StepTransition s) {
        activate(s.adapters[0]);
        activate(s.adapters[1]);
        deactivate(s.adapters[0], s.sequencerMemory);
        deactivate(s.adapters[1], s.sequencerMemory);
    }

    private static void activate(FilterAdapter adapter) {
        if (adapter.active) {
            throw new IllegalStateException();
        }
        adapter.active = true;
        adapter.filter.addSignalAdapter(adapter, -1L);
    }

    private static void deactivate(FilterAdapter adapter, SequencerMemory sequencerMemory) {
        if (!adapter.active) {
            return;
        }
        adapter.active = false;
        adapter.filter.removeSignalAdapter(adapter);
        if (adapter.filter.getSignalAdapters().isEmpty()) {
            sequencerMemory.removeActiveFilter(adapter.filter);
        }
    }
}
