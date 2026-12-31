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

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.drools.model.Model;
import org.drools.model.Rule;
import org.drools.model.SequenceStep;
import org.drools.model.Variable;
import org.drools.model.impl.ModelImpl;
import org.drools.modelcompiler.domain.Person;
import org.drools.modelcompiler.domain.Relationship;
import org.drools.modelcompiler.domain.Toy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.kie.api.KieBase;
import org.kie.api.KieServices;
import org.kie.api.runtime.KieSession;
import org.kie.api.runtime.KieSessionConfiguration;
import org.kie.api.runtime.KieSessionsPool;
import org.kie.api.runtime.conf.ClockTypeOption;
import org.kie.api.time.SessionPseudoClock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.drools.model.DSL.declarationOf;
import static org.drools.model.DSL.execute;
import static org.drools.model.PatternDSL.absent;
import static org.drools.model.PatternDSL.noneOrAll;
import static org.drools.model.PatternDSL.oneOf;
import static org.drools.model.PatternDSL.pattern;
import static org.drools.model.PatternDSL.rule;
import static org.drools.model.PatternDSL.sequence;
import static org.drools.model.PatternDSL.within;

/**
 * Compiler-layer tests for the per-step {@code within(Duration, step)} decorator.
 * Uses a pseudo clock so time can be advanced deterministically.
 */
public class PatternDSLSequenceWithinTest {

    private final Variable<Person>       person = declarationOf(Person.class);
    private final Variable<Toy>          toy    = declarationOf(Toy.class);
    private final Variable<Relationship> rel    = declarationOf(Relationship.class);
    private final Variable<Toy>          blocker = declarationOf(Toy.class);
    private final Variable<Toy>          bat     = declarationOf(Toy.class);

    private final List<String> results = new ArrayList<>();
    private KieSession ksession;

    @AfterEach
    public void tearDown() {
        results.clear();
        if (ksession != null) {
            ksession.dispose();
            ksession = null;
        }
    }

    // -------------------------------------------------------------------------
    // Happy path: step matches before its deadline
    // -------------------------------------------------------------------------

    @Test
    public void stepFiresBeforeDeadlineSequenceContinues() {
        ksession = makeKSession(Duration.ofSeconds(10));
        SessionPseudoClock clock = ksession.getSessionClock();

        ksession.insert(new Person("anchor"));
        ksession.fireAllRules();                 // activates sequencer (step 0 active)

        ksession.insert(new Toy("ball"));
        ksession.fireAllRules();                 // step 0 matches — well before 10 s deadline

        clock.advanceTime(2, TimeUnit.SECONDS);  // still within deadline

        ksession.insert(new Relationship("go", "done"));
        ksession.fireAllRules();                 // step 1 matches — rule fires

        assertThat(results).containsExactly("fired");
    }

    // -------------------------------------------------------------------------
    // Timeout: step does NOT match before its deadline → sequence fails silently
    // -------------------------------------------------------------------------

    @Test
    public void stepDeadlineExpiresBeforeMatchNoFire() {
        ksession = makeKSession(Duration.ofSeconds(5));
        SessionPseudoClock clock = ksession.getSessionClock();

        ksession.insert(new Person("anchor"));
        ksession.fireAllRules();                 // activates sequencer (step 0 active)

        // Advance past the per-step deadline without inserting the Toy
        clock.advanceTime(6, TimeUnit.SECONDS);
        ksession.fireAllRules();                 // timer job fires → sequence fails

        // Step 1 event arrives after timeout — sequence already failed, must not fire
        ksession.insert(new Toy("ball"));
        ksession.insert(new Relationship("go", "done"));
        ksession.fireAllRules();

        assertThat(results).isEmpty();
    }

    // -------------------------------------------------------------------------
    // DSL validation: zero / negative durations rejected at model-build time
    // -------------------------------------------------------------------------

    @Test
    public void withinRejectsZeroDuration() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> within(Duration.ZERO, pattern(toy)))
                .withMessageContaining("positive");
    }

    @Test
    public void withinRejectsNegativeDuration() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> within(Duration.ofSeconds(-1), pattern(toy)))
                .withMessageContaining("positive");
    }

    // -------------------------------------------------------------------------
    // within() combined with absent(): the TimedConditionImpl wrapper must be
    // unwrapped on the absence-guard path too
    // -------------------------------------------------------------------------

    @Test
    public void withinStepAfterAbsentGuardFiresWhenNoBlocker() {
        // sequence(ball, absent(blocker), within(10s, bat))
        ksession = makeKSession(sequenceRule(
                pattern(toy).expr("isBall", t -> t.getName().equals("ball")),
                absent(pattern(blocker).expr("isBlocker", t -> t.getName().equals("blocker"))),
                within(Duration.ofSeconds(10), pattern(bat).expr("isBat", t -> t.getName().equals("bat")))));

        ksession.insert(new Toy("ball"));
        ksession.fireAllRules();
        ksession.insert(new Toy("bat"));
        ksession.fireAllRules();

        assertThat(results)
                .as("within() on the positive step that follows absent() must compile and the sequence must fire")
                .containsExactly("fired");
    }

    @Test
    public void withinStepAfterAbsentGuardTimesOut() {
        // sequence(ball, absent(blocker), within(5s, bat)): bat arrives after the step deadline
        ksession = makeKSession(sequenceRule(
                pattern(toy).expr("isBall", t -> t.getName().equals("ball")),
                absent(pattern(blocker).expr("isBlocker", t -> t.getName().equals("blocker"))),
                within(Duration.ofSeconds(5), pattern(bat).expr("isBat", t -> t.getName().equals("bat")))));
        SessionPseudoClock clock = ksession.getSessionClock();

        ksession.insert(new Toy("ball"));
        ksession.fireAllRules();
        clock.advanceTime(6, TimeUnit.SECONDS);
        ksession.fireAllRules();
        ksession.insert(new Toy("bat"));
        ksession.fireAllRules();

        assertThat(results)
                .as("within() on the step that follows absent() must be honoured: step deadline expired, rule must not fire")
                .isEmpty();
    }

    @Test
    public void withinAroundAbsentIsRejectedWithClearMessage() {
        // sequence(ball, within(5s, absent(blocker)), bat): within() on an absence guard.
        // It must be rejected with a message that names within(), not the unrelated
        // internal "children must all be simple patterns; got NOT".
        assertThatThrownBy(() -> makeKSession(sequenceRule(
                pattern(toy).expr("isBall", t -> t.getName().equals("ball")),
                within(Duration.ofSeconds(5),
                       absent(pattern(blocker).expr("isBlocker", t -> t.getName().equals("blocker")))),
                pattern(bat).expr("isBat", t -> t.getName().equals("bat")))))
                .hasMessageContaining("within");
    }

    @Test
    public void withinInsideOneOfIsRejectedWithClearMessage() {
        // sequence(ball, oneOf(within(5s, alarmA), alarmB), bat): within() on a child of a gate.
        // Per-step timeouts apply to whole steps only. It must be rejected with a message that
        // names within(), not fail with an internal ClassCastException.
        Variable<Toy> alarmA = declarationOf(Toy.class);
        Variable<Toy> alarmB = declarationOf(Toy.class);

        assertThatThrownBy(() -> makeKSession(sequenceRule(
                pattern(toy).expr("isBall", t -> t.getName().equals("ball")),
                oneOf(within(Duration.ofSeconds(5), pattern(alarmA).expr("isAlarmA", t -> t.getName().equals("alarmA"))),
                      pattern(alarmB).expr("isAlarmB", t -> t.getName().equals("alarmB"))),
                pattern(bat).expr("isBat", t -> t.getName().equals("bat")))))
                .as("within() nested inside oneOf() must be rejected with a message that names within()")
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("within");
    }

    @Test
    public void withinStepMatchesImmediatelyOnActivation() {
        // noneOrAll with 0 inputs matched evaluates to true immediately upon activation.
        // within(...) on this step must invoke propagationTimer.matched() on activation and advance the sequence.
        Variable<Toy> alarmA = declarationOf(Toy.class);
        Variable<Toy> alarmB = declarationOf(Toy.class);

        ksession = makeKSession(sequenceRule(
                within(Duration.ofSeconds(5),
                       noneOrAll(pattern(alarmA).expr("isA", t -> t.getName().equals("alarmA")),
                                 pattern(alarmB).expr("isB", t -> t.getName().equals("alarmB")))),
                pattern(rel).expr("isGo", r -> r.getStart().equals("go"))
        ));

        // Step 0 (noneOrAll) matched immediately upon activation (0 events inserted).
        // Inserting rel satisfies step 1 and fires the rule.
        ksession.insert(new Relationship("go", "done"));
        ksession.fireAllRules();

        assertThat(results).containsExactly("fired");
    }

    // -------------------------------------------------------------------------
    // Pooled session reuse: per-gate timeout state must not leak across reset
    // -------------------------------------------------------------------------

    @Test
    public void pooledSessionReuseAfterWithinTimeoutFiresNormally() {
        KieSessionsPool pool = withinRuleKieBase(Duration.ofSeconds(5)).newKieSessionsPool(1);
        KieSessionConfiguration conf = pseudoClockConf();
        try {
            KieSession s1 = pool.newKieSession(conf);
            SessionPseudoClock clock1 = s1.getSessionClock();
            s1.insert(new Person("anchor"));
            s1.fireAllRules();
            clock1.advanceTime(6, TimeUnit.SECONDS);   // step 0 deadline expires -> sequence failed
            s1.fireAllRules();
            s1.dispose();                               // back to the pool (reset)

            KieSession s2 = pool.newKieSession(conf);
            assertThat(s2).as("pool of 1 must hand back the same physical session").isSameAs(s1);
            ksession = s2;

            s2.insert(new Person("anchor"));
            s2.fireAllRules();
            s2.insert(new Toy("ball"));
            s2.fireAllRules();
            s2.insert(new Relationship("go", "done"));
            s2.fireAllRules();

            assertThat(results)
                    .as("a within() timeout in a pooled session must not leave the sequence terminal for the next user")
                    .containsExactly("fired");
        } finally {
            ksession = null;
            pool.shutdown();
        }
    }

    @Test
    public void pooledSessionReuseWithPendingWithinJobDoesNotFailNextRun() {
        KieSessionsPool pool = withinRuleKieBase(Duration.ofSeconds(5)).newKieSessionsPool(1);
        KieSessionConfiguration conf = pseudoClockConf();
        try {
            KieSession s1 = pool.newKieSession(conf);
            s1.insert(new Person("anchor"));
            s1.fireAllRules();                          // step 0 active, 5 s deadline job pending
            s1.dispose();                               // dispose mid-flight (reset)

            KieSession s2 = pool.newKieSession(conf);
            assertThat(s2).as("pool of 1 must hand back the same physical session").isSameAs(s1);
            ksession = s2;
            SessionPseudoClock clock2 = s2.getSessionClock();

            s2.insert(new Person("anchor"));
            s2.fireAllRules();
            clock2.advanceTime(4, TimeUnit.SECONDS);    // inside run #2's own deadline, past nothing stale
            s2.insert(new Toy("ball"));
            s2.fireAllRules();
            clock2.advanceTime(10, TimeUnit.SECONDS);   // run #1's absolute deadline is long gone
            s2.insert(new Relationship("go", "done"));
            s2.fireAllRules();

            assertThat(results)
                    .as("a within() job pending when the session was returned to the pool must not fail run #2")
                    .containsExactly("fired");
        } finally {
            ksession = null;
            pool.shutdown();
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private KieBase withinRuleKieBase(Duration stepTimeout) {
        Rule r = rule("within-rule").build(
                pattern(person),
                sequence(
                        within(stepTimeout, pattern(toy).expr("is-ball",  t -> t.getName().equals("ball"))),
                        pattern(rel).expr("is-go", rel -> rel.getStart().equals("go"))
                ),
                execute(() -> results.add("fired"))
        );
        return KieBaseBuilder.createKieBaseFromModel(new ModelImpl().addRule(r));
    }

    private static KieSessionConfiguration pseudoClockConf() {
        KieSessionConfiguration conf = KieServices.get().newKieSessionConfiguration();
        conf.setOption(ClockTypeOption.get("pseudo"));
        return conf;
    }

    private Rule sequenceRule(SequenceStep... steps) {
        return rule("within-absent-rule").build(
                sequence(steps),
                execute(() -> results.add("fired")));
    }

    private KieSession makeKSession(Rule r) {
        Model model = new ModelImpl().addRule(r);
        KieBase kieBase = KieBaseBuilder.createKieBaseFromModel(model);
        KieSessionConfiguration conf = KieServices.get().newKieSessionConfiguration();
        conf.setOption(ClockTypeOption.get("pseudo"));
        KieSession ks = kieBase.newKieSession(conf, null);
        ks.fireAllRules(); // anchorless sequence: activate step 0
        return ks;
    }

    private KieSession makeKSession(Duration stepTimeout) {
        Rule r = rule("within-rule").build(
                pattern(person),
                sequence(
                        within(stepTimeout, pattern(toy).expr("is-ball",  t -> t.getName().equals("ball"))),
                        pattern(rel).expr("is-go", rel -> rel.getStart().equals("go"))
                ),
                execute(() -> results.add("fired"))
        );
        Model model = new ModelImpl().addRule(r);
        KieBase kieBase = KieBaseBuilder.createKieBaseFromModel(model);
        KieSessionConfiguration conf = KieServices.get().newKieSessionConfiguration();
        conf.setOption(ClockTypeOption.get("pseudo"));
        return kieBase.newKieSession(conf, null);
    }
}
