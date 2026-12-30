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
package org.drools.mvel.integrationtests;

import java.util.ArrayList;
import java.util.List;

import org.drools.kiesession.rulebase.InternalKnowledgeBase;
import org.junit.jupiter.api.Test;
import org.kie.api.KieBase;
import org.kie.api.io.ResourceType;
import org.kie.api.runtime.KieSession;
import org.kie.internal.builder.KnowledgeBuilder;
import org.kie.internal.builder.KnowledgeBuilderFactory;
import org.kie.internal.io.ResourceFactory;
import org.kie.internal.utils.KieHelper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Rules added to a live session must all see the facts already in it, whatever the order of the
 * left tuples on a fact handle.
 */
public class AddRulesSharedLiaExistingFactTest {

    private static final String HEADER = "global java.util.List list;\n";

    private static void add(KieBase kbase, String drl) {
        KnowledgeBuilder kbuilder = KnowledgeBuilderFactory.newKnowledgeBuilder();
        kbuilder.add(ResourceFactory.newByteArrayResource((HEADER + drl).getBytes()), ResourceType.DRL);
        assertThat(kbuilder.hasErrors()).as(kbuilder.getErrors().toString()).isFalse();
        ((InternalKnowledgeBase) kbase).addPackages(kbuilder.getKnowledgePackages());
    }

    private static List<String> run(String firstRule) {
        KieBase kbase = new KieHelper().addContent(HEADER + firstRule, ResourceType.DRL).build();
        KieSession ksession = kbase.newKieSession();
        List<String> fired = new ArrayList<>();
        ksession.setGlobal("list", fired);
        ksession.insert(Byte.valueOf((byte) 2));
        ksession.insert(Character.valueOf('a'));
        ksession.fireAllRules();

        add(kbase, "rule A when Byte() Double() then list.add(\"A\"); end\n");
        add(kbase, "rule B when Byte() Float() then list.add(\"B\"); end\n");
        add(kbase, "rule C when Byte() Integer() Character() then list.add(\"C\"); end\n");

        ksession.insert(Integer.valueOf(2));
        fired.clear();
        ksession.fireAllRules();
        return fired;
    }

    @Test
    public void existingFactReachesThirdRule_whenFactHasNoOtherLeftTuple() {
        assertThat(run("rule Y when Float() then list.add(\"Y\"); end\n")).containsExactly("C");
    }

    @Test
    public void existingFactReachesThirdRule_whenFactHasAnOlderLeftTuple() {
        // the Byte fact already has a left tuple in X's input node, so the shared Byte() tuple is not first on the handle
        assertThat(run("rule X when Byte(byteValue < 3) Short() then list.add(\"X\"); end\n")).containsExactly("C");
    }
}
