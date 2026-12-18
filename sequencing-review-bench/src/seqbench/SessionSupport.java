package seqbench;

import org.drools.base.base.ClassObjectType;
import org.drools.base.base.ValueResolver;
import org.drools.base.definitions.InternalKnowledgePackage;
import org.drools.base.definitions.rule.impl.RuleImpl;
import org.drools.base.reteoo.BaseTuple;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.rule.Declaration;
import org.drools.base.rule.MutableTypeConstraint;
import org.drools.base.rule.Pattern;
import org.drools.base.rule.consequence.Consequence;
import org.drools.base.rule.consequence.ConsequenceContext;
import org.drools.core.SessionConfiguration;
import org.drools.core.impl.KnowledgeBaseImpl;
import org.drools.core.impl.RuleBaseFactory;
import org.drools.core.reteoo.CoreComponentFactory;
import org.drools.core.rule.JavaDialectRuntimeData;
import org.drools.kiesession.rulebase.SessionsAwareKnowledgeBase;
import org.kie.api.conf.EventProcessingOption;
import org.kie.api.runtime.KieSession;
import org.kie.api.runtime.conf.ThreadSafeOption;
import org.kie.api.runtime.rule.FactHandle;
import org.kie.internal.conf.CompositeBaseConfiguration;

/**
 * Runs a hand-wired {@link Sequence} in a real session, for the benchmarks that have no DSL form.
 * It does what AbstractPhreakSequencerSubsequenceTest.initKBaseWithEmptyRule and createSession do for the tests,
 * with its own fact classes because the test classes are not on the benchmark classpath. A benchmark that runs a
 * sequence uses this, never Support.StubSequencerMemory (Plan 0.1).
 */
final class SessionSupport {

    private SessionSupport() {
    }

    /** The driving fact: the rule's one pattern, whose left tuple owns the sequencer. */
    public static final class Driver {
        private final int key;

        public Driver(int key) {
            this.key = key;
        }

        public int getKey() {
            return key;
        }
    }

    /** Base of the three event classes: a key for beta constraints and a text for alpha constraints. */
    public abstract static class Event {
        private final int    key;
        private final String text;

        protected Event(int key, String text) {
            this.key = key;
            this.text = text;
        }

        public int getKey() {
            return key;
        }

        public String getText() {
            return text;
        }
    }

    public static final class BEvent extends Event {
        public BEvent(int key, String text) {
            super(key, text);
        }
    }

    public static final class CEvent extends Event {
        public CEvent(int key, String text) {
            super(key, text);
        }
    }

    public static final class DEvent extends Event {
        public DEvent(int key, String text) {
            super(key, text);
        }
    }

    interface Predicate1<T> {
        boolean test(T t);
    }

    static final class AlphaConstraint extends MutableTypeConstraint {
        @SuppressWarnings("rawtypes")
        private final Predicate1 predicate;

        @SuppressWarnings("rawtypes")
        AlphaConstraint(Predicate1 predicate) {
            this.predicate = predicate;
        }

        @Override
        public Declaration[] getRequiredDeclarations() {
            return new Declaration[0];
        }

        @Override
        public void replaceDeclaration(Declaration oldDecl, Declaration newDecl) {
        }

        @Override
        public MutableTypeConstraint clone() {
            return new AlphaConstraint(predicate);
        }

        @Override
        public boolean isTemporal() {
            return false;
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean isAllowed(FactHandle handle, ValueResolver valueResolver) {
            return predicate.test(handle.getObject());
        }

        @Override
        public boolean isAllowedCachedLeft(Object context, FactHandle handle) {
            throw new UnsupportedOperationException("AlphaConstraint does not support cached context evaluation");
        }

        @Override
        public boolean isAllowedCachedRight(BaseTuple tuple, Object context) {
            throw new UnsupportedOperationException("AlphaConstraint does not support cached context evaluation");
        }

        @Override
        public Object createContext() {
            throw new UnsupportedOperationException("AlphaConstraint does not support cached context evaluation");
        }
    }

    /**
     * Sets the filters on the sequence, builds the KieBase, creates a session that is not thread-safe, inserts one
     * {@link Driver} and fires, so that the sequencer has started when the session is returned. The caller finds the
     * driver's handle with {@code session.getFactHandles()}.
     */
    static KieSession session(Sequence sequence, Pattern... filters) {
        CompositeBaseConfiguration conf = (CompositeBaseConfiguration) RuleBaseFactory.newKnowledgeBaseConfiguration();
        conf.setOption(EventProcessingOption.STREAM);
        SessionsAwareKnowledgeBase kbase = new SessionsAwareKnowledgeBase(new KnowledgeBaseImpl("ID", conf));

        RuleImpl rule = new RuleImpl("rule1").setPackage("org.pkg1");
        rule.setConsequence(new Consequence() {
            @Override
            public String getName() {
                return "r1";
            }

            @Override
            public void evaluate(ConsequenceContext knowledgeHelper, ValueResolver valueResolver) {
            }
        });
        InternalKnowledgePackage pkg = CoreComponentFactory.get().createKnowledgePackage("org.pkg1");
        pkg.getDialectRuntimeRegistry().setDialectData("java", new JavaDialectRuntimeData());
        pkg.addRule(rule);
        rule.addPattern(new Pattern(0, new ClassObjectType(Driver.class)));

        sequence.setFilters(filters);
        rule.addSequence(sequence);
        kbase.addPackage(pkg);

        SessionConfiguration sessionConf = kbase.getSessionConfiguration();
        sessionConf.setOption(ThreadSafeOption.NO);
        KieSession session = kbase.newKieSession(sessionConf, null);
        session.insert(new Driver(0));
        session.fireAllRules();
        return session;
    }
}
