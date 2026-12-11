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

import java.util.ArrayList;
import java.util.List;

import org.drools.model.Model;
import org.drools.model.Rule;
import org.drools.model.Variable;
import org.drools.model.impl.ModelImpl;
import org.drools.modelcompiler.domain.Person;
import org.drools.modelcompiler.domain.Toy;
import org.junit.jupiter.api.Test;
import org.kie.api.KieBase;
import org.kie.api.runtime.KieSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.drools.model.DSL.declarationOf;
import static org.drools.model.DSL.execute;
import static org.drools.model.DSL.not;
import static org.drools.model.PatternDSL.pattern;
import static org.drools.model.PatternDSL.rule;
import static org.drools.model.PatternDSL.sequence;

/**
 * SequencerMemoryImpl.match() force-flushes one path memory. These tests put a sequence node in a segment with
 * more than one path memory (a subnetwork after the sequence) and next to other rules over the same patterns,
 * and check that every expected firing happens.
 */
public class SequencingReviewPathFlushTest {

    private final List<String> results = new ArrayList<>();

    private Rule sequenceThenNot(String name) {
        Variable<Person>  person = declarationOf(Person.class);
        Variable<Toy>     toy    = declarationOf(Toy.class);
        Variable<String>  text   = declarationOf(String.class);
        Variable<Integer> number = declarationOf(Integer.class);
        return rule(name).build(
            pattern(person),
            sequence(
                pattern(toy).expr("isStart", t -> t.getName().equals("start")),
                pattern(toy).expr("isEnd", t -> t.getName().equals("end"))
            ),
            not(pattern(text), pattern(number)),
            execute(() -> results.add(name))
        );
    }

    private Rule sequenceOnly(String name) {
        Variable<Person> person = declarationOf(Person.class);
        Variable<Toy>    toy    = declarationOf(Toy.class);
        return rule(name).build(
            pattern(person),
            sequence(
                pattern(toy).expr("isStart", t -> t.getName().equals("start")),
                pattern(toy).expr("isEnd", t -> t.getName().equals("end"))
            ),
            execute(() -> results.add(name))
        );
    }

    private KieSession session(Rule... rules) {
        ModelImpl model = new ModelImpl();
        for (Rule r : rules) {
            model.addRule(r);
        }
        KieBase kieBase = KieBaseBuilder.createKieBaseFromModel((Model) model);
        return kieBase.newKieSession();
    }

    private static void insertAndFire(KieSession ksession, Object fact) {
        ksession.insert(fact);
        ksession.fireAllRules();
    }

    @Test
    public void bug9_sequenceFollowedBySubnetworkFiresWhenSubnetworkIsEmpty() {
        KieSession ksession = session(sequenceThenNot("r1"));
        insertAndFire(ksession, new Person("anchor"));
        insertAndFire(ksession, new Toy("start"));
        insertAndFire(ksession, new Toy("end"));
        assertThat(results).containsExactly("r1");
    }

    @Test
    public void bug9_sequenceFollowedBySubnetworkIsBlockedWhenSubnetworkMatches() {
        KieSession ksession = session(sequenceThenNot("r1"));
        insertAndFire(ksession, "text");
        insertAndFire(ksession, 1);
        insertAndFire(ksession, new Person("anchor"));
        insertAndFire(ksession, new Toy("start"));
        insertAndFire(ksession, new Toy("end"));
        assertThat(results).isEmpty();
    }

    @Test
    public void bug9_threeRulesOverTheSamePatternsAllFire() {
        KieSession ksession = session(sequenceOnly("r1"), sequenceThenNot("r2"), sequenceOnly("r3"));
        insertAndFire(ksession, new Person("anchor"));
        insertAndFire(ksession, new Toy("start"));
        insertAndFire(ksession, new Toy("end"));
        assertThat(results).containsExactlyInAnyOrder("r1", "r2", "r3");
    }

    @Test
    public void bug9_twoAnchorsEachFireEveryRule() {
        KieSession ksession = session(sequenceOnly("r1"), sequenceThenNot("r2"));
        insertAndFire(ksession, new Person("anchor1"));
        insertAndFire(ksession, new Person("anchor2"));
        insertAndFire(ksession, new Toy("start"));
        insertAndFire(ksession, new Toy("end"));
        assertThat(results).containsExactlyInAnyOrder("r1", "r1", "r2", "r2");
    }
}
