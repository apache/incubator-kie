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
package org.jbpm.flow.migration;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import org.jbpm.flow.migration.impl.JsonMigrationPlanFileReader;
import org.jbpm.flow.migration.model.MigrationPlan;
import org.jbpm.flow.migration.model.NodeInstanceMigrationPlan;
import org.jbpm.flow.migration.model.ProcessDefinitionMigrationPlan;
import org.jbpm.flow.migration.model.ProcessInstanceMigrationPlan;
import org.jbpm.flow.migration.model.VariableMigrationAction;
import org.jbpm.flow.migration.model.VariableMigrationPlan;
import org.jbpm.flow.migration.model.VariableMigrationType;
import org.jbpm.ruleflow.core.WorkflowElementIdentifierFactory;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class MigrationPlanProviderTest {

    @Test
    public void testReadingFiles() {
        MigrationPlanProvider provider = MigrationPlanProvider.newMigrationPlanProviderBuilder().withEnvironmentDefaults().build();
        List<MigrationPlan> plans = provider.findMigrationPlans();

        NodeInstanceMigrationPlan a = new NodeInstanceMigrationPlan(
                WorkflowElementIdentifierFactory.fromExternalFormat("node_1"),
                WorkflowElementIdentifierFactory.fromExternalFormat("node_2"));

        NodeInstanceMigrationPlan b = new NodeInstanceMigrationPlan(
                WorkflowElementIdentifierFactory.fromExternalFormat("node_2"),
                WorkflowElementIdentifierFactory.fromExternalFormat("node_3"));

        ProcessInstanceMigrationPlan pdmp = new ProcessInstanceMigrationPlan();
        pdmp.setSourceProcessDefinition(new ProcessDefinitionMigrationPlan("process_A", "1"));
        pdmp.setTargetProcessDefinition(new ProcessDefinitionMigrationPlan("process_B", "2"));
        pdmp.setNodeInstanceMigrationPlan(Arrays.asList(a, b));

        MigrationPlan plan = new MigrationPlan();
        plan.setName("my simple migration");
        plan.setProcessMigrationPlan(pdmp);

        assertThat(plans)
                .hasSize(3)
                .contains(plan);

    }

    @Test
    public void testReadingVariableMigrationPlan() {
        MigrationPlanProvider provider = MigrationPlanProvider.newMigrationPlanProviderBuilder().withEnvironmentDefaults().build();
        List<MigrationPlan> plans = provider.findMigrationPlans();

        MigrationPlan plan = plans.stream()
                .filter(p -> "my variable migration".equals(p.getName()))
                .findFirst()
                .orElseThrow();

        assertThat(plan.getProcessMigrationPlan().getVariableMigrationPlan()).containsExactly(
                new VariableMigrationPlan(VariableMigrationAction.RENAME, null, "custName", "customerName", null),
                new VariableMigrationPlan(VariableMigrationAction.DEFAULT, "riskLevel", null, null, "LOW"),
                new VariableMigrationPlan(VariableMigrationAction.DEFAULT, "approvedBy", null, null, "SYSTEM"),
                new VariableMigrationPlan(VariableMigrationAction.REMOVE, "tempFlag", null, null, null),
                new VariableMigrationPlan(VariableMigrationAction.CONVERT, "loanAmount", null, null, null, VariableMigrationType.BIGDECIMAL));
    }

    @Test
    public void testReadingVariableMigrationPlanWithScope() throws Exception {
        MigrationPlan plan = readVariableMigrationRule("""
                { "action": "default", "name": "reviewNote", "value": "N/A", "scope": "_REVIEW_V2" }
                """);
        VariableMigrationPlan rule = new VariableMigrationPlan(VariableMigrationAction.DEFAULT, "reviewNote", null, null, "N/A");
        rule.setScope("_REVIEW_V2");

        assertThat(plan.getProcessMigrationPlan().getVariableMigrationPlan()).containsExactly(rule);
    }

    @Test
    public void testReadingVariableMigrationPlanWithBlankScope() {
        assertThatThrownBy(() -> readVariableMigrationRule("""
                { "action": "remove", "name": "reviewNote", "scope": " " }
                """))
                .isInstanceOf(MigrationPlanFileFormatException.class)
                .hasMessageContaining("requires field scope");
    }

    @Test
    public void testReadingVariableMigrationPlanWithEmptyOrPaddedScope() {
        for (String scope : List.of("", " _REVIEW_V2", "_REVIEW_V2 ", "_REVIEW_V2\\n")) {
            assertThatThrownBy(() -> readVariableMigrationRule("{ \"action\": \"remove\", \"name\": \"reviewNote\", \"scope\": \"" + scope + "\" }"))
                    .isInstanceOf(MigrationPlanFileFormatException.class)
                    .hasMessageContaining("requires field scope");
        }
    }

    @Test
    public void testScopedRuleRejectsNonStringScope() {
        for (String scope : List.of("true", "42", "5.5", "[]", "{}")) {
            assertThatThrownBy(() -> readVariableMigrationRule("{ \"action\": \"remove\", \"name\": \"reviewNote\", \"scope\": " + scope + " }"))
                    .isInstanceOf(MigrationPlanFileFormatException.class)
                    .hasRootCauseMessage("Variable migration plan scope must be a string");
        }
    }

    @Test
    public void testReadingVariableMigrationPlanWithNullScopeIsProcessLevel() throws Exception {
        MigrationPlan plan = readVariableMigrationRule("""
                { "action": "remove", "name": "reviewNote", "scope": null }
                """);

        assertThat(plan.getProcessMigrationPlan().getVariableMigrationPlan())
                .containsExactly(new VariableMigrationPlan(VariableMigrationAction.REMOVE, "reviewNote", null, null, null));
    }

    @Test
    public void testReadingVariableMigrationPlanWithReservedTaskParameter() {
        for (String rule : List.of(
                "{ \"action\": \"rename\", \"from\": \"reviewNote\", \"to\": \"ActorId\", \"scope\": \"_REVIEW_V2\" }",
                "{ \"action\": \"rename\", \"from\": \"ActorId\", \"to\": \"reviewNote\", \"scope\": \"_REVIEW_V2\" }",
                "{ \"action\": \"remove\", \"name\": \"ActorId\", \"scope\": \"_REVIEW_V2\" }",
                "{ \"action\": \"default\", \"name\": \"ActorId\", \"value\": \"john\", \"scope\": \"_REVIEW_V2\" }",
                "{ \"action\": \"remove\", \"name\": \"SwimlaneActorId\", \"scope\": \"_REVIEW_V2\" }",
                "{ \"action\": \"remove\", \"name\": \"ErrorHandlingStrategy\", \"scope\": \"_REVIEW_V2\" }",
                "{ \"action\": \"convert\", \"name\": \"Priority\", \"toType\": \"integer\", \"scope\": \"_REVIEW_V2\" }")) {
            assertThatThrownBy(() -> readVariableMigrationRule(rule))
                    .isInstanceOf(MigrationPlanFileFormatException.class)
                    .hasMessageContaining("reserved task parameter");
        }
    }

    @Test
    public void testReadingVariableMigrationPlanWithReservedNameWithoutScope() throws Exception {
        MigrationPlan plan = readVariableMigrationRule("""
                { "action": "remove", "name": "ActorId" }
                """);

        assertThat(plan.getProcessMigrationPlan().getVariableMigrationPlan()).hasSize(1);
    }

    @Test
    public void testReadingVariableMigrationPlanWithNullRule() {
        assertThatThrownBy(() -> readVariableMigrationRule("null"))
                .isInstanceOf(MigrationPlanFileFormatException.class)
                .hasMessageContaining("null variable migration rule");
    }

    @Test
    public void testReadingVariableMigrationPlanWithUnknownProperty() {
        assertThatThrownBy(() -> readVariableMigrationRule("""
                { "action": "remove", "name": "reviewNote", "scoope": "_REVIEW_V2" }
                """))
                .isInstanceOf(MigrationPlanFileFormatException.class);
    }

    @Test
    public void testReadingTopLevelVariableMigrationPlan() throws Exception {
        MigrationPlan plan = readTopLevel("""
                { "action": "rename", "from": "custNo", "to": "customerNo" },
                { "action": "default", "name": "reviewNote", "value": "N/A", "scope": "_REVIEW_V2" }
                """, "");

        VariableMigrationPlan scoped = new VariableMigrationPlan(VariableMigrationAction.DEFAULT, "reviewNote", null, null, "N/A");
        scoped.setScope("_REVIEW_V2");
        assertThat(plan.variableRules()).containsExactly(
                new VariableMigrationPlan(VariableMigrationAction.RENAME, null, "custNo", "customerNo", null),
                scoped);
    }

    @Test
    public void testReadingNestedVariableMigrationPlanStillWorks() throws Exception {
        MigrationPlan plan = readTopLevel("", """
                { "action": "remove", "name": "tempNote" }
                """);

        assertThat(plan.variableRules()).containsExactly(new VariableMigrationPlan(VariableMigrationAction.REMOVE, "tempNote", null, null, null));
    }

    @Test
    public void testReadingVariableMigrationPlanInBothPlacesFails() {
        assertThatThrownBy(() -> readTopLevel("""
                { "action": "remove", "name": "tempNote" }
                """, """
                { "action": "remove", "name": "oldNote" }
                """))
                .isInstanceOf(MigrationPlanFileFormatException.class)
                .hasMessageContaining("top level");
    }

    @Test
    public void testReadingTopLevelVariableMigrationPlanIsValidated() {
        assertThatThrownBy(() -> readTopLevel("""
                { "action": "convert", "name": "loanAmount" }
                """, ""))
                .isInstanceOf(MigrationPlanFileFormatException.class)
                .hasMessageContaining("toType");
    }

    @Test
    public void testReadingPlanWithoutProcessMigrationPlanFails() {
        for (String json : List.of("{ \"variableMigrationPlan\": [ { \"action\": \"remove\", \"name\": \"tempNote\" } ] }", "{}", "null")) {
            assertThatThrownBy(() -> new JsonMigrationPlanFileReader().read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8))))
                    .as(json)
                    .isInstanceOf(MigrationPlanFileFormatException.class)
                    .hasMessageContaining("processMigrationPlan is required");
        }
    }

    private static MigrationPlan readTopLevel(String topLevelRules, String nestedRules) throws Exception {
        String json = """
                { "variableMigrationPlan": [ %s ], "processMigrationPlan": { "variableMigrationPlan": [ %s ] } }
                """.formatted(topLevelRules, nestedRules);
        return new JsonMigrationPlanFileReader().read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    private static MigrationPlan readVariableMigrationRule(String rule) throws Exception {
        String json = """
                { "processMigrationPlan": { "variableMigrationPlan": [ %s ] } }
                """.formatted(rule);
        return new JsonMigrationPlanFileReader().read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void testReadingVariableMigrationPlanConvertWithoutType() {
        String json = "{ \"processMigrationPlan\" : { \"variableMigrationPlan\" : [ { \"action\" : \"convert\", \"name\" : \"loanAmount\" } ] } }";

        assertThatThrownBy(() -> new JsonMigrationPlanFileReader().read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8))))
                .isInstanceOf(MigrationPlanFileFormatException.class)
                .hasMessageContaining("requires field toType");
    }

    @Test
    public void testReadingVariableMigrationPlanRejectsNumbersForNames() {
        String[] rules = {
                "{ \"action\" : \"convert\", \"name\" : \"loanAmount\", \"toType\" : 1 }",
                "{ \"action\" : \"convert\", \"name\" : \"loanAmount\", \"toType\" : \"1\" }",
                "{ \"action\" : 3, \"name\" : \"loanAmount\", \"toType\" : \"integer\" }",
                "{ \"action\" : \"convert\", \"name\" : \"loanAmount\", \"toType\" : \"\" }",
                "{ \"action\" : \"convert\", \"name\" : \"loanAmount\", \"toType\" : \"Integer\" }",
                "{ \"action\" : \"convert\", \"name\" : \"loanAmount\", \"toType\" : \"Float\" }"
        };
        for (String rule : rules) {
            String json = "{ \"processMigrationPlan\" : { \"variableMigrationPlan\" : [ " + rule + " ] } }";

            assertThatThrownBy(() -> new JsonMigrationPlanFileReader().read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8))))
                    .as(rule)
                    .isInstanceOf(MigrationPlanFileFormatException.class);
        }
    }

    @Test
    public void testReadingVariableMigrationPlanConvertToFloat() throws Exception {
        String json = "{ \"processMigrationPlan\" : { \"variableMigrationPlan\" : [ { \"action\" : \"convert\", \"name\" : \"rate\", \"toType\" : \"float\" } ] } }";

        MigrationPlan plan = new JsonMigrationPlanFileReader().read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));

        assertThat(plan.getProcessMigrationPlan().getVariableMigrationPlan()).containsExactly(
                new VariableMigrationPlan(VariableMigrationAction.CONVERT, "rate", null, null, null, VariableMigrationType.FLOAT));
    }

    @Test
    public void testReadingVariableMigrationPlanConvertWithUnknownType() {
        String json = "{ \"processMigrationPlan\" : { \"variableMigrationPlan\" : [ { \"action\" : \"convert\", \"name\" : \"loanAmount\", \"toType\" : \"date\" } ] } }";

        assertThatThrownBy(() -> new JsonMigrationPlanFileReader().read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8))))
                .isInstanceOf(MigrationPlanFileFormatException.class);
    }

    @Test
    public void testReadingVariableMigrationPlanWithoutRequiredField() {
        String json = "{ \"processMigrationPlan\" : { \"variableMigrationPlan\" : [ { \"action\" : \"rename\", \"from\" : \"custName\" } ] } }";

        assertThatThrownBy(() -> new JsonMigrationPlanFileReader().read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8))))
                .isInstanceOf(MigrationPlanFileFormatException.class)
                .hasMessageContaining("requires field to");
    }

    @Test
    public void testReadingVariableMigrationPlanRenamingToItself() {
        String json = "{ \"processMigrationPlan\" : { \"variableMigrationPlan\" : [ { \"action\" : \"rename\", \"from\" : \"custName\", \"to\" : \"custName\" } ] } }";

        assertThatThrownBy(() -> new JsonMigrationPlanFileReader().read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8))))
                .isInstanceOf(MigrationPlanFileFormatException.class)
                .hasMessageContaining("renames a variable to itself")
                .hasCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void testReadingVariableMigrationPlanWithUnknownAction() {
        String json = "{ \"processMigrationPlan\" : { \"variableMigrationPlan\" : [ { \"action\" : \"copy\", \"name\" : \"custName\" } ] } }";

        assertThatThrownBy(() -> new JsonMigrationPlanFileReader().read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8))))
                .isInstanceOf(MigrationPlanFileFormatException.class);
    }

}
