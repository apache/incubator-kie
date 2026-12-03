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
