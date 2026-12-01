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
package org.drools.impact.analysis.parser;

import org.drools.impact.analysis.model.AnalysisModel;
import org.drools.impact.analysis.model.Rule;
import org.drools.impact.analysis.model.left.Constraint;
import org.drools.impact.analysis.model.left.Pattern;
import org.drools.impact.analysis.model.right.ConsequenceAction;
import org.drools.impact.analysis.model.right.InsertAction;
import org.drools.impact.analysis.model.right.ModifyAction;
import org.drools.impact.analysis.parser.domain.Person;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

public class ParserTest {

    @Test
    public void test() {
        String str =
                "package mypkg;\n" +
                "import " + Person.class.getCanonicalName() + ";" +
                "rule R when\n" +
                "  $p : Person(name == \"Mario\")\n" +
                "then\n" +
                "  modify($p) { setAge( 18 ) };" +
                "  insert(\"Done\");\n" +
                "end";

        AnalysisModel analysisModel = new ModelBuilder().build( str );

        Rule rule = singleRule(analysisModel, "mypkg", "R");

        assertThat(rule.getLhs().getPatterns()).hasSize(1);
        Pattern pattern = rule.getLhs().getPatterns().get(0);
        assertThat(pattern.getPatternClass()).isEqualTo(Person.class);
        assertThat(pattern.getReactOnFields()).containsExactly("name");
        assertThat(pattern.getConstraints()).singleElement().satisfies(c -> {
            assertThat(c.getType()).isEqualTo(Constraint.Type.EQUAL);
            assertThat(c.getProperty()).isEqualTo("name");
            assertThat(c.getValue()).isEqualTo("Mario");
        });

        assertThat(rule.getRhs().getActions()).hasSize(2);
        ModifyAction modify = findAction(rule, ModifyAction.class);
        assertThat(modify.getActionClass()).isEqualTo(Person.class);
        assertThat(modify.getModifiedProperties()).singleElement().satisfies(p -> {
            assertThat(p.getProperty()).isEqualTo("age");
            assertThat(p.getValue()).isEqualTo(18);
        });
        InsertAction insert = findAction(rule, InsertAction.class);
        assertThat(insert.getActionClass()).isEqualTo(String.class);
    }

    @Test
    public void testInsert() {
        String str =
                "package mypkg;\n" +
                        "import " + Person.class.getCanonicalName() + ";" +
                        "rule R1 when\n" +
                        "  String(this == \"Start\")\n" +
                        "then\n" +
                        "  Person p = new Person();\n" +
                        "  p.setName(\"John\");\n" +
                        "  insert(p);\n" +
                        "end";

        AnalysisModel analysisModel = new ModelBuilder().build( str );

        Rule rule = singleRule(analysisModel, "mypkg", "R1");

        assertThat(rule.getLhs().getPatterns()).hasSize(1);
        Pattern pattern = rule.getLhs().getPatterns().get(0);
        assertThat(pattern.getPatternClass()).isEqualTo(String.class);
        assertThat(pattern.getConstraints()).singleElement().satisfies(c -> {
            assertThat(c.getProperty()).isEqualTo("this");
            assertThat(c.getValue()).isEqualTo("Start");
        });

        assertThat(rule.getRhs().getActions()).hasSize(1);
        InsertAction insert = findAction(rule, InsertAction.class);
        assertThat(insert.getActionClass()).isEqualTo(Person.class);
        assertThat(insert.getInsertedProperties()).singleElement().satisfies(p -> {
            assertThat(p.getProperty()).isEqualTo("name");
            assertThat(p.getValue()).isEqualTo("John");
        });
    }

    private static Rule singleRule(AnalysisModel analysisModel, String pkgName, String ruleName) {
        assertThat(analysisModel.getPackages()).hasSize(1);
        assertThat(analysisModel.getPackages().get(0).getName()).isEqualTo(pkgName);
        assertThat(analysisModel.getPackages().get(0).getRules()).hasSize(1);
        Rule rule = analysisModel.getPackages().get(0).getRules().get(0);
        assertThat(rule.getName()).isEqualTo(ruleName);
        return rule;
    }

    private static <T extends ConsequenceAction> T findAction(Rule rule, Class<T> type) {
        return rule.getRhs().getActions().stream()
                .filter(type::isInstance)
                .map(type::cast)
                .findFirst()
                .orElseThrow(() -> new AssertionError("No " + type.getSimpleName() + " in rule " + rule.getName()));
    }
}
