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

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.drools.core.impl.KnowledgeBaseImpl;
import org.drools.kiesession.rulebase.InternalKnowledgeBase;
import org.drools.model.Variable;
import org.drools.model.impl.ModelImpl;
import org.drools.modelcompiler.domain.Person;
import org.drools.modelcompiler.domain.Relationship;
import org.drools.modelcompiler.domain.Toy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kie.api.runtime.KieSession;
import org.kie.internal.conf.ParallelExecutionOption;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.drools.model.DSL.declarationOf;
import static org.drools.model.DSL.execute;
import static org.drools.model.PatternDSL.pattern;
import static org.drools.model.PatternDSL.rule;
import static org.drools.model.PatternDSL.sequence;

public class PatternDSLSequenceParallelExecutionTest {

    // a KieBase of fewer partitions than this drops the parallel option by itself, whatever its rules contain
    private static final int PLAIN_RULES = 8;

    private final Variable<Person>       person       = declarationOf(Person.class);
    private final Variable<Toy>          toy          = declarationOf(Toy.class);
    private final Variable<Relationship> relationship = declarationOf(Relationship.class);

    private final List<String> results = new ArrayList<>();

    private final Logger                      logger   = (Logger) LoggerFactory.getLogger(KnowledgeBaseImpl.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private       Level                       previousLevel;

    @BeforeEach
    public void setup() {
        previousLevel = logger.getLevel();
        logger.setLevel(Level.WARN);
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    public void tearDown() {
        logger.detachAppender(appender);
        logger.setLevel(previousLevel);
    }

    @Test
    public void fullyParallelIsRefusedForASequenceRuleWhichThenFiresOnce() {
        InternalKnowledgeBase kieBase = KieBaseBuilder.createKieBaseFromModel(
                plainRules().addRule(rule("ball-then-go").build(
                        pattern(person),
                        sequence(
                                pattern(toy).expr("is-ball", t -> t.getName().equals("ball")),
                                pattern(relationship).expr("is-go", r -> r.getStart().equals("go"))
                        ),
                        execute(() -> results.add("fired")))),
                ParallelExecutionOption.FULLY_PARALLEL);

        assertThat(option(kieBase)).isEqualTo(ParallelExecutionOption.SEQUENTIAL);
        assertThat(warnings()).containsExactly("Rule 'ball-then-go' contains a sequence, which is not supported with fully parallel execution" +
                                               " because two threads could use the memory of its node at the same time: disabling it");

        KieSession ksession = kieBase.newKieSession();
        try {
            ksession.insert(new Person("anchor"));
            ksession.insert(new Toy("ball"));
            assertThat(ksession.fireAllRules()).isEqualTo(0);

            ksession.insert(new Toy("ball"));
            ksession.fireAllRules();
            ksession.insert(new Relationship("go", "done"));
            ksession.insert(new Relationship("go", "again"));
            assertThat(ksession.fireAllRules()).isEqualTo(1);
            assertThat(results).containsExactly("fired");
        } finally {
            ksession.dispose();
        }
    }

    @Test
    public void fullyParallelIsKeptForTheSameRulesWithoutTheSequence() {
        InternalKnowledgeBase kieBase = KieBaseBuilder.createKieBaseFromModel(plainRules(), ParallelExecutionOption.FULLY_PARALLEL);

        assertThat(option(kieBase)).isEqualTo(ParallelExecutionOption.FULLY_PARALLEL);
        assertThat(warnings()).isEmpty();
    }

    private ModelImpl plainRules() {
        ModelImpl model = new ModelImpl();
        for (int i = 0; i < PLAIN_RULES; i++) {
            int value = i;
            Variable<Integer> number = declarationOf(Integer.class);
            model.addRule(rule("plain-" + i).build(
                    pattern(number).expr("is-" + i, n -> n == value),
                    execute(() -> results.add("plain"))));
        }
        return model;
    }

    private static ParallelExecutionOption option(InternalKnowledgeBase kieBase) {
        return kieBase.getRuleBaseConfiguration().getOption(ParallelExecutionOption.KEY);
    }

    private List<String> warnings() {
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }
}
