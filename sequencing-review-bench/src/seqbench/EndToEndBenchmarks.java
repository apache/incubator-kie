package seqbench;

import java.util.concurrent.TimeUnit;

import org.drools.base.base.ClassObjectType;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.LoopController;
import org.drools.base.reteoo.sequencing.signalprocessors.ConditionalSignalCounter;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor;
import org.drools.base.reteoo.sequencing.steps.Step;
import org.drools.base.reteoo.sequencing.steps.Step.StepFactory;
import org.drools.base.rule.Pattern;
import org.drools.core.common.InternalFactHandle;
import org.drools.model.Model;
import org.drools.model.Rule;
import org.drools.model.Variable;
import org.drools.model.impl.ModelImpl;
import org.drools.modelcompiler.KieBaseBuilder;
import org.kie.api.KieBase;
import org.kie.api.runtime.KieSession;
import org.kie.api.runtime.rule.FactHandle;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;
import seqbench.SessionSupport.AlphaConstraint;
import seqbench.SessionSupport.BEvent;
import seqbench.SessionSupport.CEvent;
import seqbench.SessionSupport.DEvent;
import seqbench.SessionSupport.Driver;
import seqbench.SessionSupport.Event;

import static org.drools.model.DSL.declarationOf;
import static org.drools.model.DSL.execute;
import static org.drools.model.PatternDSL.pattern;
import static org.drools.model.PatternDSL.rule;
import static org.drools.model.PatternDSL.sequence;

/**
 * End-to-end benchmarks of Plan 5.5, driven through session.insert and built with the DSL. One operation inserts the
 * events that complete the sequence, fires the rule, and restarts the sequence by updating the driving fact; the events
 * are deleted so that the session does not grow. Throughput, so higher is better (G10). Each state checks in its
 * TearDown that every operation completed the sequence exactly once, so a figure is never for a sequence that did not run.
 */
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(2)
public class EndToEndBenchmarks {

    /** The rule's consequence increments this; the state compares it with the number of operations. */
    static final class Completions {
        long count;
    }

    abstract static class SessionState {
        KieSession  session;
        Completions completions = new Completions();
        long        operations;

        void build(Rule rule) {
            Model model = new ModelImpl().addRule(rule);
            KieBase kieBase = KieBaseBuilder.createKieBaseFromModel(model);
            session = kieBase.newKieSession();
        }

        @TearDown(Level.Trial)
        public void tearDown() {
            long completed = completions.count;
            session.dispose();
            if (completed != operations) {
                throw new IllegalStateException("operations " + operations + ", completions " + completed);
            }
        }
    }

    @State(Scope.Thread)
    public static class SignalThroughput extends SessionState {
        FactHandle driver;
        Driver     driverFact = new Driver(0);

        @Setup(Level.Trial)
        public void setup() {
            Variable<Driver> driverV = declarationOf(Driver.class);
            Variable<BEvent> bV      = declarationOf(BEvent.class);
            Variable<CEvent> cV      = declarationOf(CEvent.class);
            Variable<DEvent> dV      = declarationOf(DEvent.class);
            Completions counted = completions;
            build(rule("signal-throughput").build(
                    pattern(driverV),
                    sequence(
                            pattern(bV).expr("b", e -> "b".equals(e.getText())),
                            pattern(cV).expr("c", e -> "c".equals(e.getText())),
                            pattern(dV).expr("d", e -> "d".equals(e.getText()))),
                    execute(() -> counted.count++)));
            driver = session.insert(driverFact);
            session.fireAllRules();
        }
    }

    @Benchmark
    public long signalThroughput(SignalThroughput s) {
        FactHandle b = s.session.insert(new BEvent(0, "b"));
        FactHandle c = s.session.insert(new CEvent(0, "c"));
        FactHandle d = s.session.insert(new DEvent(0, "d"));
        s.session.fireAllRules();
        s.session.delete(b);
        s.session.delete(c);
        s.session.delete(d);
        s.session.update(s.driver, s.driverFact);
        s.session.fireAllRules();
        s.operations++;
        return s.completions.count;
    }

    @State(Scope.Thread)
    public static class StepTransition extends SessionState {
        FactHandle driver;
        Driver     driverFact = new Driver(0);

        @Setup(Level.Trial)
        public void setup() {
            Variable<Driver> driverV = declarationOf(Driver.class);
            Variable<BEvent> b1V     = declarationOf(BEvent.class);
            Variable<CEvent> c1V     = declarationOf(CEvent.class);
            Variable<DEvent> dV      = declarationOf(DEvent.class);
            Variable<BEvent> b2V     = declarationOf(BEvent.class);
            Variable<CEvent> c2V     = declarationOf(CEvent.class);
            Completions counted = completions;
            build(rule("step-transition").build(
                    pattern(driverV),
                    sequence(
                            pattern(b1V).expr("b1", e -> "b".equals(e.getText())),
                            pattern(c1V).expr("c1", e -> "c".equals(e.getText())),
                            pattern(dV).expr("d", e -> "d".equals(e.getText())),
                            pattern(b2V).expr("b2", e -> "b".equals(e.getText())),
                            pattern(c2V).expr("c2", e -> "c".equals(e.getText()))),
                    execute(() -> counted.count++)));
            driver = session.insert(driverFact);
            session.fireAllRules();
        }
    }

    @Benchmark
    public long stepTransition(StepTransition s) {
        FactHandle b1 = s.session.insert(new BEvent(0, "b"));
        FactHandle c1 = s.session.insert(new CEvent(0, "c"));
        FactHandle d  = s.session.insert(new DEvent(0, "d"));
        FactHandle b2 = s.session.insert(new BEvent(0, "b"));
        FactHandle c2 = s.session.insert(new CEvent(0, "c"));
        s.session.fireAllRules();
        s.session.delete(b1);
        s.session.delete(c1);
        s.session.delete(d);
        s.session.delete(b2);
        s.session.delete(c2);
        s.session.update(s.driver, s.driverFact);
        s.session.fireAllRules();
        s.operations++;
        return s.completions.count;
    }

    /**
     * One beta-constrained step (the event's key equals the driver's key) with N drivers, so N left tuples each wait on
     * the step. An event for one key is evaluated against every waiting tuple, as in the PR (betaFilterLinear, end to end).
     */
    @State(Scope.Thread)
    public static class StepCorrelation extends SessionState {
        @Param({"1", "100", "10000"})
        public int tuples;

        FactHandle[] drivers;
        Driver[]     driverFacts;
        int          next;

        @Setup(Level.Trial)
        public void setup() {
            Variable<Driver> driverV = declarationOf(Driver.class);
            Variable<BEvent> bV      = declarationOf(BEvent.class);
            Completions counted = completions;
            build(rule("step-correlation").build(
                    pattern(driverV),
                    sequence(
                            pattern(bV).expr("beta", driverV, (e, d) -> e.getKey() == d.getKey())),
                    execute(() -> counted.count++)));
            drivers = new FactHandle[tuples];
            driverFacts = new Driver[tuples];
            for (int i = 0; i < tuples; i++) {
                driverFacts[i] = new Driver(i);
                drivers[i] = session.insert(driverFacts[i]);
            }
            session.fireAllRules();
        }

        int nextKey() {
            next = (next + 7919) % tuples;
            return next;
        }
    }

    @Benchmark
    public long stepCorrelation(StepCorrelation s) {
        int key = s.nextKey();
        FactHandle event = s.session.insert(new BEvent(key, "b"));
        s.session.fireAllRules();
        s.session.delete(event);
        s.session.update(s.drivers[key], s.driverFacts[key]);
        s.session.fireAllRules();
        s.operations++;
        return s.completions.count;
    }

    @State(Scope.Thread)
    public static class CounterOverhead {
        @Param({"none", "any"})
        public String variant;

        KieSession session;
        FactHandle driver;
        Driver     driverFact;
        long       completions;
        long       operations;

        @Setup(Level.Trial)
        public void setup() {
            LogicGate bGate = stepGate(0);
            LogicGate cGate = stepGate(1);
            LogicGate dGate = stepGate(2);
            Sequence sequence = new Sequence(0, Step.of(new LogicCircuit(bGate)), Step.of(new LogicCircuit(cGate)),
                                             Step.of(new LogicCircuit(dGate)));
            session = SessionSupport.session(sequence, filter(BEvent.class, "b"), filter(CEvent.class, "c"),
                                             filter(DEvent.class, "d"));
            driver = session.getFactHandles().iterator().next();
            driverFact = (Driver) ((InternalFactHandle) driver).getObject();
        }

        // Gate, filter and adapter index are the step's; a counter's bit is 1, its position among its step's counters.
        LogicGate stepGate(int step) {
            LogicGate gate = new LogicGate(LogicGate.AND, step, new int[]{step}, new int[]{step}, 0);
            if ("any".equals(variant)) {
                ConditionalSignalCounter counter = new ConditionalSignalCounter(step, 1L, ConditionalSignalCounter.ANY);
                counter.setOutput(gate);
                gate.setInputCounters(new ConditionalSignalCounter[]{counter});
            }
            gate.setOutput(TerminatingSignalProcessor.get());
            return gate;
        }

        static Pattern filter(Class<? extends Event> type, String text) {
            Pattern pattern = new Pattern(0, new ClassObjectType(type), text);
            pattern.addConstraint(new AlphaConstraint((SessionSupport.Predicate1<Event>) e -> text.equals(e.getText())));
            return pattern;
        }

        @TearDown(Level.Trial)
        public void tearDown() {
            session.dispose();
            if (completions != operations) {
                throw new IllegalStateException("operations " + operations + ", completions " + completions);
            }
        }
    }

    @Benchmark
    public long counterOverhead(CounterOverhead s) {
        FactHandle b = s.session.insert(new BEvent(0, "b"));
        FactHandle c = s.session.insert(new CEvent(0, "c"));
        FactHandle d = s.session.insert(new DEvent(0, "d"));
        s.completions += s.session.fireAllRules();
        s.session.delete(b);
        s.session.delete(c);
        s.session.delete(d);
        s.session.update(s.driver, s.driverFact);
        s.session.fireAllRules();
        s.operations++;
        return s.completions;
    }

    /**
     * One operation is 100 B events, each ending one step, and one rule firing. "loop" is a one-step sequence under
     * LoopController(m -> m.getCount() < 99), which makes 100 passes; "flat" is the same step written out 100 times.
     */
    @State(Scope.Thread)
    public static class LoopOverhead {
        static final int PASSES = 100;

        @Param({"loop", "flat"})
        public String variant;

        KieSession   session;
        FactHandle   driver;
        Driver       driverFact;
        FactHandle[] events = new FactHandle[PASSES];
        long         completions;
        long         operations;

        @Setup(Level.Trial)
        public void setup() {
            Sequence sequence;
            if ("loop".equals(variant)) {
                sequence = new Sequence(0, Step.of(new LogicCircuit(stepGate(0))));
                sequence.setController(new LoopController(m -> m.getCount() < PASSES - 1));
            } else {
                // One adapter index per step: an adapter stays bound to the gate it was created for. Every step reads filter 0.
                StepFactory[] steps = new StepFactory[PASSES];
                for (int i = 0; i < PASSES; i++) {
                    steps[i] = Step.of(new LogicCircuit(stepGate(i)));
                }
                sequence = new Sequence(0, steps);
            }
            session = SessionSupport.session(sequence, CounterOverhead.filter(BEvent.class, "b"));
            driver = session.getFactHandles().iterator().next();
            driverFact = (Driver) ((InternalFactHandle) driver).getObject();
            // completions == operations cannot see a loop that ends early; the second run checks the count is reset.
            completesOnlyOnTheLastEvent();
            completesOnlyOnTheLastEvent();
        }

        void completesOnlyOnTheLastEvent() {
            for (int i = 0; i < PASSES; i++) {
                events[i] = session.insert(new BEvent(0, "b"));
                int fired = session.fireAllRules();
                if (fired != (i == PASSES - 1 ? 1 : 0)) {
                    throw new IllegalStateException(variant + ": " + fired + " firings after event " + (i + 1));
                }
            }
            for (int i = 0; i < PASSES; i++) {
                session.delete(events[i]);
            }
            session.update(driver, driverFact);
            session.fireAllRules();
        }

        static LogicGate stepGate(int index) {
            LogicGate gate = new LogicGate(LogicGate.AND, index, new int[]{0}, new int[]{index}, 0);
            gate.setOutput(TerminatingSignalProcessor.get());
            return gate;
        }

        @TearDown(Level.Trial)
        public void tearDown() {
            session.dispose();
            if (completions != operations) {
                throw new IllegalStateException("operations " + operations + ", completions " + completions);
            }
        }
    }

    @Benchmark
    public long loopOverhead(LoopOverhead s) {
        FactHandle[] events = s.events;
        for (int i = 0; i < LoopOverhead.PASSES; i++) {
            events[i] = s.session.insert(new BEvent(0, "b"));
        }
        s.completions += s.session.fireAllRules();
        for (int i = 0; i < LoopOverhead.PASSES; i++) {
            s.session.delete(events[i]);
        }
        s.session.update(s.driver, s.driverFact);
        s.session.fireAllRules();
        s.operations++;
        return s.completions;
    }

    /**
     * One operation is the three events of signalThroughput, B, C and D, each ending one step, and one rule firing. The
     * three steps are hand-wired at the given nesting level: "0" in the root, "1" as one child sequence that is the root's
     * only step, "2" as a child inside such a child. "0" is the reference of the other two.
     */
    @State(Scope.Thread)
    public static class SubSequenceOverhead {
        @Param({"0", "1", "2"})
        public int levels;

        KieSession session;
        FactHandle driver;
        Driver     driverFact;
        long       completions;
        long       operations;

        @Setup(Level.Trial)
        public void setup() {
            Sequence sequence = new Sequence(levels, Step.of(new LogicCircuit(stepGate(0))), Step.of(new LogicCircuit(stepGate(1))),
                                             Step.of(new LogicCircuit(stepGate(2))));
            for (int level = levels - 1; level >= 0; level--) {
                sequence = new Sequence(level, Step.of(sequence));
            }
            session = SessionSupport.session(sequence, CounterOverhead.filter(BEvent.class, "b"), CounterOverhead.filter(CEvent.class, "c"),
                                             CounterOverhead.filter(DEvent.class, "d"));
            driver = session.getFactHandles().iterator().next();
            driverFact = (Driver) ((InternalFactHandle) driver).getObject();
            // completions == operations cannot see a sequence that completes before its last event.
            completesOnlyOnTheLastEvent();
            completesOnlyOnTheLastEvent();
        }

        void completesOnlyOnTheLastEvent() {
            FactHandle b = session.insert(new BEvent(0, "b"));
            FactHandle c = session.insert(new CEvent(0, "c"));
            int firedBeforeD = session.fireAllRules();
            FactHandle d = session.insert(new DEvent(0, "d"));
            int firedOnD = session.fireAllRules();
            if (firedBeforeD != 0 || firedOnD != 1) {
                throw new IllegalStateException("levels " + levels + ": " + firedBeforeD + " firings before D, " + firedOnD + " on D");
            }
            session.delete(b);
            session.delete(c);
            session.delete(d);
            session.update(driver, driverFact);
            session.fireAllRules();
        }

        // Gate, filter and adapter index are the step's, in the innermost sequence.
        static LogicGate stepGate(int step) {
            LogicGate gate = new LogicGate(LogicGate.AND, step, new int[]{step}, new int[]{step}, 0);
            gate.setOutput(TerminatingSignalProcessor.get());
            return gate;
        }

        @TearDown(Level.Trial)
        public void tearDown() {
            session.dispose();
            if (completions != operations) {
                throw new IllegalStateException("operations " + operations + ", completions " + completions);
            }
        }
    }

    @Benchmark
    public long subSequenceOverhead(SubSequenceOverhead s) {
        FactHandle b = s.session.insert(new BEvent(0, "b"));
        FactHandle c = s.session.insert(new CEvent(0, "c"));
        FactHandle d = s.session.insert(new DEvent(0, "d"));
        s.completions += s.session.fireAllRules();
        s.session.delete(b);
        s.session.delete(c);
        s.session.delete(d);
        s.session.update(s.driver, s.driverFact);
        s.session.fireAllRules();
        s.operations++;
        return s.completions;
    }
}
