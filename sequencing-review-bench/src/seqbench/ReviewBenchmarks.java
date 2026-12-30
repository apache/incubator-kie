package seqbench;

import java.util.concurrent.TimeUnit;

import org.drools.base.reteoo.DynamicFilter;
import org.drools.base.reteoo.DynamicFilterProto;
import org.drools.base.reteoo.SignalAdapter;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.SequencerMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.LongBiPredicate;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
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
import seqbench.Support.KeyConstraint;
import seqbench.Support.KeyHandle;
import seqbench.Support.PlanSwitchOutput;
import seqbench.Support.StubSequencerMemory;

import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.filter;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.gate;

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

    /** PERF-1: the gate predicate call site with 1, 2 and 4 predicate classes, and the opcode switch of 6.20 with 4 ops. */
    @State(Scope.Thread)
    public static class GatePredicate {
        static final int GATES = 8;

        @Param({"real-1type", "real-2types", "real-4types", "real-4ops"})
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
                        gates[i] = LogicGate.builder(i).function(predicateType(i % types)).filterBinding(i, i).output(sink).build();
                        break;
                    }
                    case "real-4ops": {
                        gates[i] = LogicGate.builder(i).function(i & 3).filterBinding(i, i).output(sink).build();
                        break;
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
                LogicGate[] gates = LogicCircuit.builder()
                                                .root(gate(predicateType(0)).input(gate(Gates::and).input(filter(0)))
                                                                            .input(gate(Gates::and).input(filter(1))))
                                                .output(sink)
                                                .build().getGates();
                a = new SignalAdapter(gates[0], 1, 0, memory, null);
                b = new SignalAdapter(gates[1], 1, 1, memory, null);
            } else {
                LogicGate gate = LogicGate.builder(0).function(predicateType(0)).filterBinding(0, 0).filterBinding(1, 1).output(sink).build();
                a = new SignalAdapter(gate, 1, 0, memory, null);
                b = new SignalAdapter(gate, 2, 1, memory, null);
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
            LogicGate[] gates = LogicCircuit.builder()
                                            .root(gate(predicateType(0)).input(gate(Gates::and).input(filter(0))))
                                            .output(sink)
                                            .build().getGates();
            SignalIndex target = SignalIndex.of(gates[1], 1);
            switch (variant) {
                case "pr-single":   child = gates[0]; break;
                case "plan-switch": child = childInto(new PlanSwitchOutput(target)); break;
                default:            child = childInto(new FastPathOutput(target));
            }
        }

        private static LogicGate childInto(SignalProcessor output) {
            return LogicGate.builder(0).function(Gates::and).filterBinding(0, 0).output(output).build();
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
            filter = new DynamicFilter(new DynamicFilterProto(new KeyConstraint(), 0), new long[1], 1L);
            LogicGate gate = LogicGate.builder(0).function(Gates::and).filterBinding(0, 0).output(sink).build();

            int capacity = Integer.highestOneBit(Math.max(tuples * 2, 2) - 1) << 1;
            tableMask = capacity - 1;
            keys = new long[capacity];
            byKey = new SignalAdapter[capacity];
            events = new KeyHandle[tuples];
            for (int i = 0; i < tuples; i++) {
                SequencerMemory sequencerMemory = new StubSequencerMemory(i, null);
                SignalAdapter adapter = new SignalAdapter(gate, 1, 0, Support.memory(sequencerMemory, 1, 1), filter);
                adapter.activate(-1L);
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

    /** PERF-8: activating and deactivating a two-adapter step. */
    @State(Scope.Thread)
    public static class StepTransition {
        SequenceMemory memory;
        LogicGate gate;

        @Setup
        public void setup() {
            DynamicFilter[] filters = {
                new DynamicFilter(new DynamicFilterProto(new KeyConstraint(), 0), new long[1], 1L),
                new DynamicFilter(new DynamicFilterProto(new KeyConstraint(), 0), new long[1], 1L)};
            memory = Support.memory(new StubSequencerMemory(0, filters), 1, 2);
            gate = LogicGate.builder(0).function(Gates::and).filterBinding(0, 0).filterBinding(1, 1).output(new CountingSink()).build();
        }
    }

    @Benchmark
    public void stepTransitionPr(StepTransition s) {
        s.memory.activateSignalAdapter(0, s.gate, 0, 1);
        s.memory.activateSignalAdapter(1, s.gate, 1, 2);
        s.memory.deactivateSignalAdapter(0);
        s.memory.deactivateSignalAdapter(1);
    }
}
