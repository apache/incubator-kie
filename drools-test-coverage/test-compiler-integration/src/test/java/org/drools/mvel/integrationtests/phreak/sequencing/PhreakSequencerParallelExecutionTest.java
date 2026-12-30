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
package org.drools.mvel.integrationtests.phreak.sequencing;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.drools.base.base.ClassObjectType;
import org.drools.base.base.ValueResolver;
import org.drools.base.definitions.rule.impl.RuleImpl;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.SequencerMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.rule.GroupElement;
import org.drools.base.rule.GroupElementFactory;
import org.drools.base.rule.Pattern;
import org.drools.base.rule.consequence.Consequence;
import org.drools.base.rule.consequence.ConsequenceContext;
import org.drools.core.common.InternalFactHandle;
import org.drools.core.impl.KnowledgeBaseImpl;
import org.drools.kiesession.session.StatefulKnowledgeSessionImpl;
import org.drools.mvel.integrationtests.phreak.A;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.kie.internal.conf.ParallelExecutionOption;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.filter;
import static org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit.gate;

public class PhreakSequencerParallelExecutionTest extends AbstractPhreakSequencerSubsequenceTest {

    // a KieBase of fewer partitions than this drops either parallel option by itself, whatever its rules contain
    private static final int PLAIN_RULES = 8;

    private static final String REFUSED = "Rule 'rule1' contains a sequence, which is not supported with fully parallel execution" +
                                          " because two threads could use the memory of its node at the same time: disabling it";

    private final List<String> fired = Collections.synchronizedList(new ArrayList<>());

    private final Logger                      logger   = (Logger) LoggerFactory.getLogger(KnowledgeBaseImpl.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private       Level                       previousLevel;

    @BeforeEach
    public void setup() {
        previousLevel = logger.getLevel();
        logger.setLevel(Level.WARN);
        appender.start();
        logger.addAppender(appender);

        initKBaseWithEmptyRule();
        rule.setConsequence(recordFiringOf("rule1"));
    }

    @AfterEach
    public void tearDown() {
        logger.detachAppender(appender);
        logger.setLevel(previousLevel);
        if (session != null) {
            session.dispose();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    public void fullyParallelIsRefusedWhetherTheSequenceRuleIsAddedBeforeOrAfterTheOtherRules(boolean sequenceRuleFirst) {
        configure(ParallelExecutionOption.FULLY_PARALLEL);
        rule.addSequence(bThenC());

        if (sequenceRuleFirst) {
            addPlainRules();
        } else {
            pkg.removeRule(rule);
            addPlainRules();
            pkg.addRule(rule);
        }
        kbase.addPackage(pkg);

        assertThat(option()).isEqualTo(ParallelExecutionOption.SEQUENTIAL);
        assertThat(kbase.isPartitioned()).isFalse();
        assertThat(warnings()).containsExactly(REFUSED);
    }

    @Test
    public void fullyParallelIsRefusedForASequenceInsideABranchOfAnOr() {
        // A and ( (B then C) or (B then C) )
        configure(ParallelExecutionOption.FULLY_PARALLEL);
        GroupElement or = GroupElementFactory.newOrInstance();
        for (int branch = 0; branch < 2; branch++) {
            GroupElement and = GroupElementFactory.newAndInstance();
            and.addChild(bThenC());
            or.addChild(and);
        }
        rule.getLhs().addChild(or);
        addPlainRules();
        kbase.addPackage(pkg);

        assertThat(option()).isEqualTo(ParallelExecutionOption.SEQUENTIAL);
        assertThat(warnings()).containsExactly(REFUSED);
    }

    @Test
    public void fullyParallelIsKeptWithoutASequence() {
        configure(ParallelExecutionOption.FULLY_PARALLEL);
        addPlainRules();
        kbase.addPackage(pkg);

        assertThat(option()).isEqualTo(ParallelExecutionOption.FULLY_PARALLEL);
        assertThat(kbase.isPartitioned()).isTrue();
        assertThat(warnings()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"SEQUENTIAL,          SEQUENTIAL",
                "PARALLEL_EVALUATION, PARALLEL_EVALUATION",
                "FULLY_PARALLEL,      SEQUENTIAL"})
    public void sequenceRuleFiresOnceUnderEveryOption(ParallelExecutionOption configured, ParallelExecutionOption effective) {
        configure(configured);
        rule.addSequence(bThenC());
        addPlainRules();
        kbase.addPackage(pkg);
        assertThat(option()).isEqualTo(effective);

        startSession();
        assertThat(getCurrentStep(sequencerMemory)).as("waiting for B").isEqualTo(0);

        session.insert(new BEvent(0, "b"));
        assertThat(session.fireAllRules()).isEqualTo(0);
        assertThat(getCurrentStep(sequencerMemory)).as("waiting for C").isEqualTo(1);

        // the E event gives every plain rule a match, so the sequence rule is evaluated beside rules of other partitions
        session.insert(new EEvent(0, "e"));
        session.insert(new CEvent(0, "c"));
        assertThat(session.fireAllRules()).isEqualTo(1 + PLAIN_RULES);
        assertThat(fired).filteredOn("rule1"::equals).hasSize(1);

        session.insert(new CEvent(1, "c"));
        assertThat(session.fireAllRules()).as("the sequence has completed").isEqualTo(0);
    }

    private void startSession() {
        session = (StatefulKnowledgeSessionImpl) kbase.newKieSession();
        fhA0 = (InternalFactHandle) session.insert(new A(0));
        session.fireAllRules();
        // createSession() reads the handle's first tuple, which a handle of a partitioned KieBase refuses
        fhA0.forEachLeftTuple(tuple -> sequencerMemory = (SequencerMemory) tuple.getContextObject());
    }

    private void configure(ParallelExecutionOption option) {
        kbase.getRuleBaseConfiguration().setParallelExecution(option);
    }

    private ParallelExecutionOption option() {
        return kbase.getRuleBaseConfiguration().getOption(ParallelExecutionOption.KEY);
    }

    private List<String> warnings() {
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    private Sequence bThenC() {
        return Sequence.builder(0)
                       .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(0))))
                       .step(LogicCircuit.builder().root(gate(LogicGate.AND).input(filter(1))))
                       .filters(bpattern, cpattern)
                       .build();
    }

    private void addPlainRules() {
        for (int i = 0; i < PLAIN_RULES; i++) {
            Pattern anyE = new Pattern(0, new ClassObjectType(EEvent.class));
            anyE.addConstraint(new AlphaConstraint((Predicate1<EEvent>) e -> e.getText().equals("e")));
            RuleImpl plain = new RuleImpl("plain" + i).setPackage("org.pkg1");
            plain.addPattern(anyE);
            plain.setConsequence(recordFiringOf("plain" + i));
            pkg.addRule(plain);
        }
    }

    private Consequence recordFiringOf(String name) {
        return new Consequence() {
            @Override
            public String getName() {
                return name;
            }

            @Override
            public void evaluate(ConsequenceContext knowledgeHelper, ValueResolver valueResolver) {
                fired.add(name);
            }
        };
    }
}
