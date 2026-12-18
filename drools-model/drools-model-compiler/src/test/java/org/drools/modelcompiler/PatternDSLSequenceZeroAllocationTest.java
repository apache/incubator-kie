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
package org.drools.modelcompiler;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;

import org.drools.base.base.ClassObjectType;
import org.drools.base.rule.EntryPointId;
import org.drools.base.rule.constraint.AlphaNodeFieldConstraint;
import org.drools.base.rule.constraint.CombinedConstraint;
import org.drools.core.common.InternalFactHandle;
import org.drools.core.common.PhreakPropagationContext;
import org.drools.core.common.ReteEvaluator;
import org.drools.core.reteoo.LeftInputAdapterNode;
import org.drools.core.reteoo.ObjectSink;
import org.drools.core.reteoo.ObjectTypeNode;
import org.drools.core.reteoo.SequenceNode;
import org.drools.core.reteoo.SequenceNode.AlphaAdapter;
import org.drools.core.reteoo.Sink;
import org.drools.kiesession.rulebase.InternalKnowledgeBase;
import org.drools.model.Rule;
import org.drools.model.SequenceStep;
import org.drools.model.Variable;
import org.drools.model.impl.ModelImpl;
import org.drools.modelcompiler.constraints.LambdaConstraint;
import org.drools.modelcompiler.domain.Person;
import org.drools.modelcompiler.domain.Toy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.kie.api.KieBase;
import org.kie.api.runtime.KieSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.drools.model.DSL.declarationOf;
import static org.drools.model.PatternDSL.on;
import static org.drools.model.PatternDSL.pattern;
import static org.drools.model.PatternDSL.rule;
import static org.drools.model.PatternDSL.sequence;

public class PatternDSLSequenceZeroAllocationTest {

    private static final int WARM_UP_SIGNALS  = 500_000;
    private static final int MEASURED_SIGNALS = 100_000;
    private static final int WAITING_TUPLES   = 2;

    private static final com.sun.management.ThreadMXBean THREADS =
            (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();

    // Every call is its own delivery: a repeated number would be taken for the second walk of one event.
    private static final class CountingPropagationContext extends PhreakPropagationContext {
        private long propagationNumber;

        @Override
        public long getPropagationNumber() {
            return ++propagationNumber;
        }
    }

    private final List<String> fired = new ArrayList<>();
    private int                correlations;
    private KieBase            kbase;
    private KieSession         ksession;

    @AfterEach
    public void tearDown() {
        if (ksession != null) {
            ksession.dispose();
        }
    }

    @Test
    public void eventTestedAgainstEachWaitingTupleByOneBetaExprAllocatesNothing() {
        Variable<Person> personV = declarationOf(Person.class);
        Variable<Toy>    toyV    = declarationOf(Toy.class);

        // 1-step sequence per Person; the step's one constraint reads the Person, so the filter holds the LambdaConstraint itself
        startWithTwoWaitingPersons(personV,
                pattern(toyV).expr("name-matches-anchor", personV, (toy, person) -> nameMatches(toy, person)));

        assertThat(constraintOfTheToyFilter()).isInstanceOf(LambdaConstraint.class);
        assertNoAllocationPerSignalAndThatTheStepStillCompletes();
    }

    @Test
    public void eventTestedAgainstEachWaitingTupleByAnAlphaExprAndABetaExprAllocatesNothing() {
        Variable<Person> personV = declarationOf(Person.class);
        Variable<Toy>    toyV    = declarationOf(Toy.class);

        // 1-step sequence per Person; two constraints on the step, so the node wraps both LambdaConstraints in a CombinedConstraint
        startWithTwoWaitingPersons(personV,
                pattern(toyV).expr("has-name", toy -> toy.getName() != null)
                             .expr("name-matches-anchor", personV, (toy, person) -> nameMatches(toy, person)));

        assertThat(constraintOfTheToyFilter()).isInstanceOf(CombinedConstraint.class);
        assertNoAllocationPerSignalAndThatTheStepStillCompletes();
    }

    private boolean nameMatches(Toy toy, Person person) {
        correlations++;
        return toy.getName().equals(person.getName());
    }

    private void startWithTwoWaitingPersons(Variable<Person> personV, SequenceStep step) {
        Rule rule = rule("correlated-step").build(
                pattern(personV),
                sequence(step),
                on(personV).execute(person -> fired.add(person.getName())));
        kbase = KieBaseBuilder.createKieBaseFromModel(new ModelImpl().addRule(rule));
        ksession = kbase.newKieSession();
        ksession.insert(new Person("alice"));
        ksession.insert(new Person("bob"));
        ksession.fireAllRules();
    }

    private void assertNoAllocationPerSignalAndThatTheStepStillCompletes() {
        // "carol" is nobody's toy: each signal is tested against both waiting tuples and completes neither
        InternalFactHandle unmatchedToy = (InternalFactHandle) ksession.insert(new Toy("carol"));
        ksession.fireAllRules();
        assertThat(correlations).as("tested against each waiting tuple when the insert is propagated").isEqualTo(WAITING_TUPLES);

        AlphaAdapter toyAdapter = alphaAdapterOf(Toy.class);
        CountingPropagationContext pctx = new CountingPropagationContext();
        ReteEvaluator reteEvaluator = (ReteEvaluator) ksession;

        for (int i = 0; i < WARM_UP_SIGNALS; i++) {
            toyAdapter.assertObject(unmatchedToy, pctx, reteEvaluator);
        }
        System.gc();

        long before = THREADS.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < MEASURED_SIGNALS; i++) {
            toyAdapter.assertObject(unmatchedToy, pctx, reteEvaluator);
        }
        long after = THREADS.getCurrentThreadAllocatedBytes();

        assertThat(after - before).as("bytes allocated by %d beta signals against %d waiting tuples", MEASURED_SIGNALS, WAITING_TUPLES).isZero();

        // The adapter reads the number only when it has an active filter to walk, so every call was a delivery,
        // and each delivery evaluated the lambda once per waiting tuple.
        assertThat(pctx.propagationNumber).isEqualTo(WARM_UP_SIGNALS + MEASURED_SIGNALS);
        assertThat(correlations).isEqualTo(WAITING_TUPLES * (1 + WARM_UP_SIGNALS + MEASURED_SIGNALS));

        ksession.fireAllRules();
        assertThat(fired).as("no step completed by the unmatched toy").isEmpty();

        ksession.insert(new Toy("bob"));
        ksession.fireAllRules();
        assertThat(fired).as("each tuple is still tested with its own Person").containsExactly("bob");
    }

    private AlphaNodeFieldConstraint constraintOfTheToyFilter() {
        for (ObjectSink personSink : objectTypeNodeOf(Person.class).getObjectSinkPropagator().getSinks()) {
            if (personSink instanceof LeftInputAdapterNode) {
                for (Sink tupleSink : ((LeftInputAdapterNode) personSink).getSinkPropagator().getSinks()) {
                    if (tupleSink instanceof SequenceNode) {
                        return ((SequenceNode) tupleSink).getDynamicFilters()[0].getConstraint();
                    }
                }
            }
        }
        throw new IllegalStateException("no sequence node below the Person pattern");
    }

    private ObjectTypeNode objectTypeNodeOf(Class<?> factClass) {
        return ((InternalKnowledgeBase) kbase).getRete().getEntryPointNode(EntryPointId.DEFAULT)
                                              .getObjectTypeNodes().get(new ClassObjectType(factClass));
    }

    private AlphaAdapter alphaAdapterOf(Class<?> eventClass) {
        ObjectTypeNode otn = objectTypeNodeOf(eventClass);
        for (ObjectSink sink : otn.getObjectSinkPropagator().getSinks()) {
            if (sink instanceof AlphaAdapter) {
                return (AlphaAdapter) sink;
            }
        }
        throw new IllegalStateException("no sequence alpha adapter below the object type node of " + eventClass);
    }
}
