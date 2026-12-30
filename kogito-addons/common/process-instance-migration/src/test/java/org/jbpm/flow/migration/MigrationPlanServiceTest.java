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
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jbpm.flow.migration.impl.JsonMigrationPlanFileReader;
import org.jbpm.flow.migration.model.MigrationPlan;
import org.jbpm.flow.migration.model.VariableMigrationAction;
import org.jbpm.flow.migration.model.VariableMigrationPlan;
import org.jbpm.flow.migration.model.VariableMigrationType;
import org.jbpm.process.core.context.variable.Variable;
import org.jbpm.process.core.context.variable.VariableScope;
import org.jbpm.process.core.datatype.impl.type.ObjectDataType;
import org.jbpm.process.instance.context.variable.VariableScopeInstance;
import org.jbpm.ruleflow.core.RuleFlowProcess;
import org.jbpm.ruleflow.instance.RuleFlowProcessInstance;
import org.jbpm.workflow.core.impl.WorkflowProcessImpl;
import org.jbpm.workflow.instance.impl.ExtendedNodeInstanceImpl;
import org.jbpm.workflow.instance.impl.WorkflowProcessInstanceImpl;
import org.jbpm.workflow.instance.node.HumanTaskNodeInstance;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.kie.api.runtime.process.WorkItem;
import org.kie.kogito.Application;
import org.kie.kogito.internal.process.event.KogitoProcessEventSupport;
import org.kie.kogito.internal.process.runtime.KogitoProcessRuntime;
import org.kie.kogito.process.Processes;
import org.kie.kogito.process.workitems.impl.KogitoWorkItemImpl;
import org.kie.kogito.usertask.UserTaskInstance;
import org.kie.kogito.usertask.UserTaskInstances;
import org.kie.kogito.usertask.UserTasks;
import org.kie.kogito.usertask.lifecycle.UserTaskState;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.jbpm.ruleflow.core.WorkflowElementIdentifierFactory.fromExternalFormat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@TestInstance(Lifecycle.PER_CLASS)
public class MigrationPlanServiceTest {

    Processes processes;
    org.kie.kogito.process.Process processB;

    @BeforeAll
    public void init() {
        processes = Mockito.mock(Processes.class);
        when(processes.processIds()).thenReturn(Collections.singletonList("process_B"));

        processB = Mockito.mock(org.kie.kogito.process.Process.class);
        when(processes.processById("process_B")).thenReturn(processB);
        when(processB.id()).thenReturn("process_B");
        when(processB.version()).thenReturn("2");
    }

    @Test
    public void testMigrationProcessInstanceSameProcessDefinition() {
        MigrationPlanService service = new MigrationPlanService();

        WorkflowProcessInstanceImpl processImpl = new RuleFlowProcessInstance();
        processImpl.setInternalProcess(new DummyProcess("process_A", "1"));
        processImpl.setProcessId("process_A");
        processImpl.setProcessVersion("1");
        service.migrateProcessElement(processes, processImpl);

        assertThat(processImpl)
                .hasFieldOrPropertyWithValue("processId", "process_A")
                .hasFieldOrPropertyWithValue("processVersion", "1");

    }

    @Test
    public void testMigrationProcessInstance() {
        MigrationPlanService service = new MigrationPlanService();

        WorkflowProcessInstanceImpl processImpl = new RuleFlowProcessInstance();
        processImpl.setInternalProcess(new DummyProcess("process_B", "2"));
        processImpl.setProcessId("process_A");
        processImpl.setProcessVersion("1");
        service.migrateProcessElement(processes, processImpl);

        assertThat(processImpl)
                .hasFieldOrPropertyWithValue("processId", "process_B")
                .hasFieldOrPropertyWithValue("processVersion", "2");

    }

    @Test
    public void testMigrationProcessInstanceNotMatchingVersion() {
        MigrationPlanService service = new MigrationPlanService();

        WorkflowProcessInstanceImpl processImpl = new RuleFlowProcessInstance();
        processImpl.setProcess(new DummyProcess("process_D", "1"));
        service.migrateProcessElement(processes, processImpl);

        assertThat(processImpl)
                .hasFieldOrPropertyWithValue("processId", "process_D")
                .hasFieldOrPropertyWithValue("processVersion", "1");

    }

    @Test
    public void testMigrationProcessNonExisting() {
        MigrationPlanService service = new MigrationPlanService();
        WorkflowProcessInstanceImpl processImpl = new RuleFlowProcessInstance();
        processImpl.setProcess(new DummyProcess("process_C", "1"));
        service.migrateProcessElement(processes, processImpl);

        assertThat(processImpl)
                .hasFieldOrPropertyWithValue("processId", "process_C")
                .hasFieldOrPropertyWithValue("processVersion", "1");
    }

    @Test
    public void testMigrationProcessNotRightVersion() {
        MigrationPlanService service = new MigrationPlanService();
        WorkflowProcessInstanceImpl processImpl = new RuleFlowProcessInstance();
        processImpl.setProcess(new DummyProcess("process_A", "3"));
        service.migrateProcessElement(processes, processImpl);

        assertThat(processImpl)
                .hasFieldOrPropertyWithValue("processId", "process_A")
                .hasFieldOrPropertyWithValue("processVersion", "3");
    }

    @Test
    public void testMigrationProcessInstanceVariables() {
        MigrationPlanService service = new MigrationPlanService();

        RuleFlowProcessInstance processImpl = new RuleFlowProcessInstance();
        processImpl.setInternalProcess(new DummyProcess("process_B", "2"));
        processImpl.setProcessId("process_E");
        processImpl.setProcessVersion("1");
        VariableScopeInstance variableScope = new VariableScopeInstance();
        processImpl.setContextInstance(VariableScope.VARIABLE_SCOPE, variableScope);
        variableScope.internalSetVariable("custName", "John");
        variableScope.internalSetVariable("approvedBy", "manager");
        variableScope.internalSetVariable("tempFlag", Boolean.TRUE);

        service.migrateProcessElement(processes, processImpl);

        assertThat(processImpl)
                .hasFieldOrPropertyWithValue("processId", "process_B")
                .hasFieldOrPropertyWithValue("processVersion", "2");
        assertThat(variableScope.getVariables())
                .containsEntry("customerName", "John")
                .containsEntry("custName", null)
                .containsEntry("riskLevel", "LOW")
                .containsEntry("approvedBy", "manager")
                .containsEntry("tempFlag", null);
    }

    @Test
    public void testMigrationProcessInstanceRenameMissingVariable() {
        MigrationPlanService service = new MigrationPlanService();

        RuleFlowProcessInstance processImpl = new RuleFlowProcessInstance();
        processImpl.setInternalProcess(new DummyProcess("process_B", "2"));
        processImpl.setProcessId("process_E");
        processImpl.setProcessVersion("1");
        VariableScopeInstance variableScope = new VariableScopeInstance();
        processImpl.setContextInstance(VariableScope.VARIABLE_SCOPE, variableScope);
        variableScope.internalSetVariable("customerName", "Jane");

        service.migrateProcessElement(processes, processImpl);

        assertThat(variableScope.getVariables())
                .containsEntry("customerName", "Jane")
                .doesNotContainKey("custName");
    }

    @Test
    public void testMigrationProcessInstanceRenameOverwritesTarget() {
        MigrationPlanService service = new MigrationPlanService();

        RuleFlowProcessInstance processImpl = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        VariableScopeInstance variableScope = (VariableScopeInstance) processImpl.getContextInstance(VariableScope.VARIABLE_SCOPE);
        variableScope.internalSetVariable("custName", "John");
        variableScope.internalSetVariable("customerName", "Jane");

        service.migrateProcessElement(processes, processImpl);

        assertThat(variableScope.getVariables())
                .containsEntry("customerName", "John")
                .containsEntry("custName", null);
    }

    @Test
    public void testMigrationProcessInstanceVariablesFireEvents() {
        MigrationPlanService service = new MigrationPlanService();
        KogitoProcessEventSupport events = Mockito.mock(KogitoProcessEventSupport.class);
        KogitoProcessRuntime runtime = Mockito.mock(KogitoProcessRuntime.class);
        when(runtime.getProcessEventSupport()).thenReturn(events);

        RuleFlowProcessInstance processImpl = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        VariableScopeInstance variableScope = (VariableScopeInstance) processImpl.getContextInstance(VariableScope.VARIABLE_SCOPE);
        variableScope.internalSetVariable("custName", "John");
        variableScope.internalSetVariable("approvedBy", "manager");
        variableScope.internalSetVariable("tempFlag", Boolean.TRUE);

        service.migrateProcessElement(runtime, processes, processImpl);

        verifyVariableChanged(events, processImpl, "customerName", null, "John");
        verifyVariableChanged(events, processImpl, "custName", "John", null);
        verifyVariableChanged(events, processImpl, "riskLevel", null, "LOW");
        verifyVariableChanged(events, processImpl, "tempFlag", Boolean.TRUE, null);
        verify(events, never()).fireAfterVariableChanged(eq("approvedBy"), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    public void testMigrationProcessInstanceVariableTypeMismatch() {
        MigrationPlanService service = new MigrationPlanService();

        RuleFlowProcess targetProcess = new RuleFlowProcess();
        targetProcess.setId("process_B");
        targetProcess.setVersion("2");
        Variable riskLevel = new Variable();
        riskLevel.setName("riskLevel");
        riskLevel.setType(new ObjectDataType(Integer.class));
        targetProcess.getVariableScope().addVariable(riskLevel);

        RuleFlowProcessInstance processImpl = newProcessInstanceToMigrate(targetProcess);

        assertThatThrownBy(() -> service.migrateProcessElement(processes, processImpl))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("riskLevel")
                .hasMessageContaining(Integer.class.getName());
    }

    @Test
    public void testMigrationProcessInstanceConvertVariable() {
        MigrationPlanService service = new MigrationPlanService();

        RuleFlowProcessInstance processImpl = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        VariableScopeInstance variableScope = (VariableScopeInstance) processImpl.getContextInstance(VariableScope.VARIABLE_SCOPE);
        variableScope.internalSetVariable("loanAmount", "15000");

        service.migrateProcessElement(processes, processImpl);

        assertThat(variableScope.getVariables()).containsEntry("loanAmount", new BigDecimal("15000"));
    }

    @Test
    public void testMigrationProcessInstanceConvertVariableTypeMismatch() {
        MigrationPlanService service = new MigrationPlanService();

        RuleFlowProcess targetProcess = new RuleFlowProcess();
        targetProcess.setId("process_B");
        targetProcess.setVersion("2");
        Variable loanAmount = new Variable();
        loanAmount.setName("loanAmount");
        loanAmount.setType(new ObjectDataType(Integer.class));
        targetProcess.getVariableScope().addVariable(loanAmount);

        RuleFlowProcessInstance processImpl = newProcessInstanceToMigrate(targetProcess);
        VariableScopeInstance variableScope = (VariableScopeInstance) processImpl.getContextInstance(VariableScope.VARIABLE_SCOPE);
        variableScope.internalSetVariable("loanAmount", "15000");

        assertThatThrownBy(() -> service.migrateProcessElement(processes, processImpl))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("loanAmount")
                .hasMessageContaining(Integer.class.getName());
    }

    @Test
    public void testConvertVariable() {
        assertThat(convert("42", VariableMigrationType.INTEGER)).isEqualTo(42);
        assertThat(convert(" 42 ", VariableMigrationType.LONG)).isEqualTo(42L);
        assertThat(convert(42L, VariableMigrationType.INTEGER)).isEqualTo(42);
        assertThat(convert(3.0d, VariableMigrationType.INTEGER)).isEqualTo(3);
        assertThat(convert("12.5", VariableMigrationType.DOUBLE)).isEqualTo(12.5d);
        assertThat(convert(15000, VariableMigrationType.BIGDECIMAL)).isEqualTo(new BigDecimal("15000"));
        assertThat(convert(new BigDecimal("1E+3"), VariableMigrationType.STRING)).isEqualTo("1000");
        assertThat(convert(Boolean.TRUE, VariableMigrationType.STRING)).isEqualTo("true");
        assertThat(convert(" TRUE ", VariableMigrationType.BOOLEAN)).isEqualTo(Boolean.TRUE);
        assertThat(convert("false", VariableMigrationType.BOOLEAN)).isEqualTo(Boolean.FALSE);
    }

    @Test
    public void testConvertVariableAlreadyOfType() {
        BigDecimal value = new BigDecimal("15000.00");

        assertThat(convert(value, VariableMigrationType.BIGDECIMAL)).isSameAs(value);
    }

    @Test
    public void testConvertVariableWithoutValue() {
        RuleFlowProcessInstance processImpl = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        VariableScopeInstance variableScope = (VariableScopeInstance) processImpl.getContextInstance(VariableScope.VARIABLE_SCOPE);

        VariableMigrator.migrate(null, processImpl, List.of(convertPlan(VariableMigrationType.INTEGER)), () -> {
        });

        assertThat(variableScope.getVariables()).doesNotContainKey("loanAmount");
    }

    @Test
    public void testConvertVariableToDoubleWithoutPrecisionLoss() {
        assertThat(convert("0.1", VariableMigrationType.DOUBLE)).isEqualTo(0.1d);
        assertThat(convert("100", VariableMigrationType.DOUBLE)).isEqualTo(100d);
        assertThat(convert(9007199254740992L, VariableMigrationType.DOUBLE)).isEqualTo(9007199254740992d);
        assertConvertFails("12345678901234567890", VariableMigrationType.DOUBLE);
        assertConvertFails(9007199254740993L, VariableMigrationType.DOUBLE);
        assertConvertFails("1e-400", VariableMigrationType.DOUBLE);
        assertConvertFails("0.30000000000000001", VariableMigrationType.DOUBLE);
    }

    @Test
    public void testConvertVariableToFloat() {
        assertThat(convert("0.1", VariableMigrationType.FLOAT)).isEqualTo(0.1f);
        assertThat(convert(" 12.5 ", VariableMigrationType.FLOAT)).isEqualTo(12.5f);
        assertThat(convert(new BigDecimal("0.1"), VariableMigrationType.FLOAT)).isEqualTo(0.1f);
        assertThat(convert(16777216, VariableMigrationType.FLOAT)).isEqualTo(16777216f);
        assertThat(convert(0.5d, VariableMigrationType.FLOAT)).isEqualTo(0.5f);
        assertThat(convert(-0.0d, VariableMigrationType.FLOAT)).isEqualTo(-0.0f);
        assertThat(convert(12.5f, VariableMigrationType.STRING)).isEqualTo("12.5");
        assertThat(convert(16777216f, VariableMigrationType.LONG)).isEqualTo(16777216L);
        assertConvertFails(0.1d, VariableMigrationType.FLOAT);
        assertConvertFails(16777217, VariableMigrationType.FLOAT);
        assertConvertFails("1e39", VariableMigrationType.FLOAT);
        assertConvertFails("1e-50", VariableMigrationType.FLOAT);
        assertConvertFails(Double.MAX_VALUE, VariableMigrationType.FLOAT);
        assertConvertFails(Double.NaN, VariableMigrationType.FLOAT);
        assertConvertFails("abc", VariableMigrationType.FLOAT);
        assertConvertFails(true, VariableMigrationType.FLOAT);
    }

    @Test
    public void testConvertFloatingPointByValueNotText() {
        assertThat(convert(0.1f, VariableMigrationType.DOUBLE)).isEqualTo((double) 0.1f);
        assertThat(convert(-0.0f, VariableMigrationType.DOUBLE)).isEqualTo(-0.0d);
        assertThat(convert(Long.MIN_VALUE, VariableMigrationType.DOUBLE)).isEqualTo((double) Long.MIN_VALUE);
        assertThat(convert(1L << 62, VariableMigrationType.DOUBLE)).isEqualTo((double) (1L << 62));
        assertThat(convert("-9223372036854775808", VariableMigrationType.DOUBLE)).isEqualTo((double) Long.MIN_VALUE);
        assertThat(convert(BigInteger.TWO.pow(100), VariableMigrationType.DOUBLE)).isEqualTo(Math.pow(2, 100));
        assertThat(convert(Math.pow(2, 62), VariableMigrationType.LONG)).isEqualTo(1L << 62);
        assertThat(convert(1.23456794E9f, VariableMigrationType.INTEGER)).isEqualTo(1234567936);
        assertThat(convert(0.1d, VariableMigrationType.BIGDECIMAL)).isEqualTo(new BigDecimal("0.1"));
        assertThat(convert(0.1f, VariableMigrationType.BIGDECIMAL)).isEqualTo(new BigDecimal("0.1"));
        assertConvertFails(Float.NaN, VariableMigrationType.LONG);
        assertConvertFails(0.5f, VariableMigrationType.INTEGER);
    }

    @Test
    public void testConvertVariableToStringOnlyForSimpleValues() {
        assertThat(convert(12.5d, VariableMigrationType.STRING)).isEqualTo("12.5");
        assertThat(convert('x', VariableMigrationType.STRING)).isEqualTo("x");
        assertConvertFails(new Object(), VariableMigrationType.STRING);
        assertConvertFails(List.of("a"), VariableMigrationType.STRING);
    }

    @Test
    public void testConvertVariableInvalidInput() {
        assertConvertFails("", VariableMigrationType.INTEGER);
        assertConvertFails("  ", VariableMigrationType.BOOLEAN);
        assertConvertFails("1,000", VariableMigrationType.INTEGER);
        assertConvertFails(Double.NaN, VariableMigrationType.INTEGER);
        assertConvertFails(Double.POSITIVE_INFINITY, VariableMigrationType.BIGDECIMAL);
        assertConvertFails(new BigInteger("99999999999999999999"), VariableMigrationType.LONG);
        assertConvertFails('7', VariableMigrationType.INTEGER);
    }

    @Test
    public void testRulesSeeChangesOfEarlierRules() {
        RuleFlowProcessInstance processImpl = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        VariableScopeInstance variableScope = (VariableScopeInstance) processImpl.getContextInstance(VariableScope.VARIABLE_SCOPE);
        variableScope.internalSetVariable("custNo", "123");
        variableScope.internalSetVariable("tempFlag", "old");

        VariableMigrator.migrate(null, processImpl, List.of(
                new VariableMigrationPlan(VariableMigrationAction.CONVERT, "custNo", null, null, null, VariableMigrationType.INTEGER),
                new VariableMigrationPlan(VariableMigrationAction.RENAME, null, "custNo", "customerNo", null),
                new VariableMigrationPlan(VariableMigrationAction.REMOVE, "tempFlag", null, null, null),
                new VariableMigrationPlan(VariableMigrationAction.DEFAULT, "tempFlag", null, null, "new")), () -> {
                });

        assertThat(variableScope.getVariables())
                .containsEntry("customerNo", 123)
                .containsEntry("custNo", null)
                .containsEntry("tempFlag", "new");
    }

    @Test
    public void testFailedMigrationLeavesProcessInstanceUnchanged() {
        MigrationPlanService service = new MigrationPlanService();
        KogitoProcessEventSupport events = Mockito.mock(KogitoProcessEventSupport.class);
        KogitoProcessRuntime runtime = Mockito.mock(KogitoProcessRuntime.class);
        when(runtime.getProcessEventSupport()).thenReturn(events);

        RuleFlowProcessInstance processImpl = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        VariableScopeInstance variableScope = (VariableScopeInstance) processImpl.getContextInstance(VariableScope.VARIABLE_SCOPE);
        variableScope.internalSetVariable("custName", "John");
        variableScope.internalSetVariable("loanAmount", "abc");

        assertThatThrownBy(() -> service.migrateProcessElement(runtime, processes, processImpl))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("loanAmount");

        assertThat(processImpl)
                .hasFieldOrPropertyWithValue("processId", "process_E")
                .hasFieldOrPropertyWithValue("processVersion", "1");
        assertThat(variableScope.getVariables())
                .containsEntry("custName", "John")
                .containsEntry("loanAmount", "abc")
                .doesNotContainKeys("customerName", "riskLevel");
        Mockito.verifyNoInteractions(events);

        // retry after fixing the value
        variableScope.internalSetVariable("loanAmount", "15000");
        service.migrateProcessElement(runtime, processes, processImpl);

        assertThat(processImpl).hasFieldOrPropertyWithValue("processId", "process_B");
        assertThat(variableScope.getVariables())
                .containsEntry("customerName", "John")
                .containsEntry("loanAmount", new BigDecimal("15000"));
    }

    @Test
    public void testVariableEventsFiredAfterVersionSwitch() {
        MigrationPlanService service = new MigrationPlanService();
        KogitoProcessEventSupport events = Mockito.mock(KogitoProcessEventSupport.class);
        KogitoProcessRuntime runtime = Mockito.mock(KogitoProcessRuntime.class);
        when(runtime.getProcessEventSupport()).thenReturn(events);

        RuleFlowProcessInstance processImpl = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        VariableScopeInstance variableScope = (VariableScopeInstance) processImpl.getContextInstance(VariableScope.VARIABLE_SCOPE);
        variableScope.internalSetVariable("custName", "John");
        List<String> versionsSeen = new ArrayList<>();
        Mockito.doAnswer(invocation -> versionsSeen.add(processImpl.getProcessId() + ":" + processImpl.getProcessVersion()))
                .when(events).fireBeforeVariableChanged(any(), any(), any(), any(), any(), any(), any(), any());

        service.migrateProcessElement(runtime, processes, processImpl);

        assertThat(versionsSeen).isNotEmpty().containsOnly("process_B:2");
    }

    @Test
    public void testConvertVariableNotConvertible() {
        assertConvertFails("abc", VariableMigrationType.INTEGER);
        assertConvertFails("12.5", VariableMigrationType.INTEGER);
        assertConvertFails(Long.MAX_VALUE, VariableMigrationType.INTEGER);
        assertConvertFails("1e400", VariableMigrationType.DOUBLE);
        assertConvertFails(Boolean.TRUE, VariableMigrationType.LONG);
        assertConvertFails("yes", VariableMigrationType.BOOLEAN);
        assertConvertFails(1, VariableMigrationType.BOOLEAN);
    }

    private static Object convert(Object value, VariableMigrationType type) {
        RuleFlowProcessInstance processImpl = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        VariableScopeInstance variableScope = (VariableScopeInstance) processImpl.getContextInstance(VariableScope.VARIABLE_SCOPE);
        variableScope.internalSetVariable("loanAmount", value);

        VariableMigrator.migrate(null, processImpl, List.of(convertPlan(type)), () -> {
        });

        return variableScope.getVariables().get("loanAmount");
    }

    private static void assertConvertFails(Object value, VariableMigrationType type) {
        assertThatThrownBy(() -> convert(value, type))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("loanAmount")
                .hasMessageContaining(type.getJavaType().getName());
    }

    private static VariableMigrationPlan convertPlan(VariableMigrationType type) {
        return new VariableMigrationPlan(VariableMigrationAction.CONVERT, "loanAmount", null, null, null, type);
    }

    @Test
    public void testMigratesInputsOfOpenTasksAfterNodeRemap() throws IOException {
        MigrationPlanService service = scopedMigrationService("""
                { "action": "rename", "from": "oldAmount", "to": "amount", "scope": "_REVIEW_V2" },
                { "action": "convert", "name": "amount", "toType": "integer", "scope": "_REVIEW_V2" },
                { "action": "default", "name": "amount", "value": 100, "scope": "_REVIEW_V2" },
                { "action": "remove", "name": "tempNote", "scope": "_REVIEW_V2" },
                { "action": "default", "name": "tempNote", "value": "N/A", "scope": "_REVIEW_V2" },
                { "action": "remove", "name": "obsolete", "scope": "_REVIEW_V2" },
                { "action": "default", "name": "wrongNode", "value": true, "scope": "_REVIEW_V1" },
                { "action": "default", "name": "futureNode", "value": true, "scope": "_LATER" }
                """);
        RuleFlowProcessInstance process = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        VariableScopeInstance variables = (VariableScopeInstance) process.getContextInstance(VariableScope.VARIABLE_SCOPE);
        variables.internalSetVariable("oldAmount", "process value");

        Map<String, Object> original = Map.of("oldAmount", "42", "tempNote", "original", "obsolete", "old", "ActorId", "john");
        HumanTaskNodeInstance open = taskNode(process, "_REVIEW_V1", WorkItem.ACTIVE, original);
        HumanTaskNodeInstance secondOpen = taskNode(process, "_REVIEW_V1", WorkItem.ACTIVE, Map.of());
        HumanTaskNodeInstance completed = taskNode(process, "_REVIEW_V1", WorkItem.COMPLETED, original);
        HumanTaskNodeInstance aborted = taskNode(process, "_REVIEW_V1", WorkItem.ABORTED, original);
        HumanTaskNodeInstance unrelated = taskNode(process, "_OTHER", WorkItem.ACTIVE, original);

        for (HumanTaskNodeInstance node : List.of(open, secondOpen, completed, aborted, unrelated)) {
            service.migrateNodeElement(processes, node);
        }
        service.migrateProcessElement(processes, process);

        assertThat(open.getNodeId()).isEqualTo(fromExternalFormat("_REVIEW_V2"));
        assertThat(open.getWorkItem().getParameters())
                .containsExactlyInAnyOrderEntriesOf(Map.of("amount", 42, "tempNote", "N/A", "ActorId", "john"));
        assertThat(secondOpen.getWorkItem().getParameters())
                .containsExactlyInAnyOrderEntriesOf(Map.of("amount", 100, "tempNote", "N/A"));
        for (HumanTaskNodeInstance node : List.of(completed, aborted, unrelated)) {
            assertThat(node.getWorkItem().getParameters()).containsExactlyInAnyOrderEntriesOf(original);
        }
        assertThat(variables.getVariables()).containsExactlyEntriesOf(Map.of("oldAmount", "process value"));
    }

    @Test
    public void testInvalidTaskConversionLeavesEarlierRulesUnapplied() throws IOException {
        MigrationPlanService service = scopedMigrationService("""
                { "action": "default", "name": "processNote", "value": "N/A" },
                { "action": "rename", "from": "oldAmount", "to": "amount", "scope": "_REVIEW_V2" },
                { "action": "convert", "name": "amount", "toType": "integer", "scope": "_REVIEW_V2" }
                """);
        RuleFlowProcessInstance process = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        HumanTaskNodeInstance valid = taskNode(process, "_REVIEW_V2", WorkItem.ACTIVE, Map.of("oldAmount", "42"));
        HumanTaskNodeInstance invalid = taskNode(process, "_REVIEW_V2", WorkItem.ACTIVE, Map.of("oldAmount", "invalid"));

        assertThatThrownBy(() -> service.migrateProcessElement(processes, process))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("amount");

        assertThat(process.getProcessVersion()).isEqualTo("1");
        VariableScopeInstance variables = (VariableScopeInstance) process.getContextInstance(VariableScope.VARIABLE_SCOPE);
        assertThat(variables.getVariables()).doesNotContainKey("processNote");
        assertThat(valid.getWorkItem().getParameters()).containsExactlyEntriesOf(Map.of("oldAmount", "42"));
        assertThat(invalid.getWorkItem().getParameters()).containsExactlyEntriesOf(Map.of("oldAmount", "invalid"));
    }

    @Test
    public void testPersistentTaskInputsMigrateOnlyOnceAcrossRepeatedLoads() throws IOException {
        MigrationPlanService service = scopedMigrationService("""
                { "action": "rename", "from": "oldAmount", "to": "amount", "scope": "_REVIEW_V2" },
                { "action": "default", "name": "oldAmount", "value": "fallback", "scope": "_REVIEW_V2" }
                """);
        UserTaskInstances taskInstances = Mockito.mock(UserTaskInstances.class);
        Map<String, Object> inputs = new HashMap<>(Map.of("oldAmount", "live value"));
        UserTaskInstance task = persistedTask(taskInstances, inputs, "workItem");
        KogitoProcessRuntime runtime = runtimeWith(taskInstances);

        Map<String, Object> original = Map.of("oldAmount", "serialized value");
        Map<String, Object> expected = Map.of("amount", "live value", "oldAmount", "fallback");
        for (int load = 0; load < 2; load++) {
            RuleFlowProcessInstance process = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
            HumanTaskNodeInstance node = taskNode(process, "_REVIEW_V2", WorkItem.ACTIVE, original);
            node.getWorkItem().setExternalReferenceId("task");
            node.getWorkItem().setId("workItem");

            service.migrateProcessElement(runtime, processes, process);

            assertThat(node.getWorkItem().getParameters()).containsExactlyInAnyOrderEntriesOf(expected);
            assertThat(inputs).containsExactlyInAnyOrderEntriesOf(expected);
        }
        verify(taskInstances).update(task);
    }

    @Test
    public void testTaskCompletedBeforeSaveIsSkipped() throws IOException {
        MigrationPlanService service = scopedMigrationService("""
                { "action": "remove", "name": "oldAmount", "scope": "_REVIEW_V2" }
                """);
        UserTaskInstances taskInstances = Mockito.mock(UserTaskInstances.class);
        UserTaskInstance task = persistedTask(taskInstances, new HashMap<>(Map.of("oldAmount", "x")), "workItem");
        when(taskInstances.findById("task")).thenReturn(Optional.of(task), Optional.empty());
        RuleFlowProcessInstance process = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        HumanTaskNodeInstance node = persistedTaskNode(process, Map.of("oldAmount", "x"));

        service.migrateProcessElement(runtimeWith(taskInstances), processes, process);

        verify(taskInstances, never()).update(any());
        assertThat(node.getWorkItem().getParameters()).containsExactlyEntriesOf(Map.of("oldAmount", "x"));
    }

    @Test
    public void testPersistentTaskMissingFromStoreIsSkipped() throws IOException {
        MigrationPlanService service = scopedMigrationService("""
                { "action": "remove", "name": "oldAmount", "scope": "_REVIEW_V2" }
                """);
        UserTaskInstances taskInstances = Mockito.mock(UserTaskInstances.class);
        when(taskInstances.findById("task")).thenReturn(Optional.empty());
        RuleFlowProcessInstance process = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        HumanTaskNodeInstance node = persistedTaskNode(process, Map.of("oldAmount", "x"));

        service.migrateProcessElement(runtimeWith(taskInstances), processes, process);

        verify(taskInstances, never()).update(any());
        assertThat(node.getWorkItem().getParameters()).containsExactlyEntriesOf(Map.of("oldAmount", "x"));
        assertThat(process.getProcessVersion()).isEqualTo("2");
    }

    @Test
    public void testPersistentTaskOfAnotherWorkItemIsSkipped() throws IOException {
        MigrationPlanService service = scopedMigrationService("""
                { "action": "remove", "name": "oldAmount", "scope": "_REVIEW_V2" }
                """);
        UserTaskInstances taskInstances = Mockito.mock(UserTaskInstances.class);
        Map<String, Object> inputs = new HashMap<>(Map.of("oldAmount", "x"));
        UserTaskInstance task = persistedTask(taskInstances, inputs, "anotherWorkItem");
        RuleFlowProcessInstance process = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        HumanTaskNodeInstance node = persistedTaskNode(process, Map.of("oldAmount", "x"));

        service.migrateProcessElement(runtimeWith(taskInstances), processes, process);

        verify(taskInstances, never()).update(task);
        assertThat(inputs).containsExactlyEntriesOf(Map.of("oldAmount", "x"));
        assertThat(node.getWorkItem().getParameters()).containsExactlyEntriesOf(Map.of("oldAmount", "x"));
    }

    @Test
    public void testPersistentTaskInvalidConversionSavesNothing() throws IOException {
        MigrationPlanService service = scopedMigrationService("""
                { "action": "remove", "name": "tempNote", "scope": "_REVIEW_V2" },
                { "action": "convert", "name": "amount", "toType": "integer", "scope": "_REVIEW_V2" }
                """);
        UserTaskInstances taskInstances = Mockito.mock(UserTaskInstances.class);
        Map<String, Object> inputs = new HashMap<>(Map.of("tempNote", "note", "amount", "invalid"));
        UserTaskInstance task = persistedTask(taskInstances, inputs, "workItem");
        RuleFlowProcessInstance process = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        HumanTaskNodeInstance node = persistedTaskNode(process, Map.of("tempNote", "note", "amount", "invalid"));

        assertThatThrownBy(() -> service.migrateProcessElement(runtimeWith(taskInstances), processes, process))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot be converted");

        verify(taskInstances, never()).update(task);
        assertThat(inputs).containsExactlyInAnyOrderEntriesOf(Map.of("tempNote", "note", "amount", "invalid"));
        assertThat(node.getWorkItem().getParameters()).containsExactlyInAnyOrderEntriesOf(Map.of("tempNote", "note", "amount", "invalid"));
        assertThat(process.getProcessVersion()).isEqualTo("1");
    }

    @Test
    public void testPersistentTaskRemoveWritesMarkerAndDeletesInput() throws IOException {
        MigrationPlanService service = scopedMigrationService("""
                { "action": "remove", "name": "tempNote", "scope": "_REVIEW_V2" }
                """);
        UserTaskInstances taskInstances = Mockito.mock(UserTaskInstances.class);
        Map<String, Object> inputs = new HashMap<>(Map.of("tempNote", "note", "keep", "me"));
        UserTaskInstance task = persistedTask(taskInstances, inputs, "workItem");
        RuleFlowProcessInstance process = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        HumanTaskNodeInstance node = persistedTaskNode(process, Map.of("tempNote", "note", "keep", "me"));

        service.migrateProcessElement(runtimeWith(taskInstances), processes, process);

        verify(taskInstances).update(task);
        assertThat(inputs).containsExactlyEntriesOf(Map.of("keep", "me"));
        assertThat(task.getMetadata()).containsKey("org.jbpm.flow.migration.taskInputs");
        assertThat(node.getWorkItem().getParameters()).containsExactlyEntriesOf(Map.of("keep", "me"));
    }

    @Test
    public void testPersistentTaskUnchangedInputKeepsWorkItemType() throws IOException {
        MigrationPlanService service = scopedMigrationService("""
                { "action": "default", "name": "count", "value": 1, "scope": "_REVIEW_V2" }
                """);
        UserTaskInstances taskInstances = Mockito.mock(UserTaskInstances.class);
        // the store can hand back a narrower number than the work item holds
        Map<String, Object> inputs = new HashMap<>(Map.of("count", 5));
        UserTaskInstance task = persistedTask(taskInstances, inputs, "workItem");

        // the second load unmarshals the same old state again, as the process was not saved
        for (int load = 0; load < 2; load++) {
            RuleFlowProcessInstance process = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
            HumanTaskNodeInstance node = persistedTaskNode(process, Map.of("count", 5L));

            service.migrateProcessElement(runtimeWith(taskInstances), processes, process);

            assertThat(node.getWorkItem().getParameters()).containsExactlyEntriesOf(Map.of("count", 5L));
        }
        verify(taskInstances).update(task);
    }

    @Test
    public void testPersistentTaskReloadIgnoresStoreEditsOfUntouchedInputs() throws IOException {
        String longName1 = "a".repeat(220);
        String longName2 = "b".repeat(220);
        MigrationPlanService service = scopedMigrationService("""
                { "action": "default", "name": "a,b", "value": "x", "scope": "_REVIEW_V2" },
                { "action": "default", "name": "%s", "value": 1, "scope": "_REVIEW_V2" },
                { "action": "default", "name": "%s", "value": 2, "scope": "_REVIEW_V2" },
                { "action": "default", "name": "keep", "value": "y", "scope": "_REVIEW_V2" }
                """.formatted(longName1, longName2));
        UserTaskInstances taskInstances = Mockito.mock(UserTaskInstances.class);
        Map<String, Object> inputs = new HashMap<>(Map.of("keep", "from work item"));
        persistedTask(taskInstances, inputs, "workItem");

        for (int load = 0; load < 2; load++) {
            RuleFlowProcessInstance process = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
            HumanTaskNodeInstance node = persistedTaskNode(process, Map.of("keep", "from work item"));
            if (load == 1) {
                // a user edits an input the rules did not change
                inputs.put("keep", "edited in store");
            }

            service.migrateProcessElement(runtimeWith(taskInstances), processes, process);

            assertThat(node.getWorkItem().getParameters())
                    .containsExactlyInAnyOrderEntriesOf(Map.of("a,b", "x", longName1, 1, longName2, 2, "keep", "from work item"));
        }
    }

    @Test
    public void testPersistentTaskSecondUpdateFailureKeepsFirstMarkedForRetry() throws IOException {
        MigrationPlanService service = scopedMigrationService("""
                { "action": "rename", "from": "oldAmount", "to": "amount", "scope": "_REVIEW_V2" }
                """);
        UserTaskInstances taskInstances = Mockito.mock(UserTaskInstances.class);
        Map<String, Object> firstInputs = new HashMap<>(Map.of("oldAmount", "1"));
        Map<String, Object> secondInputs = new HashMap<>(Map.of("oldAmount", "2"));
        UserTaskInstance first = persistedTask(taskInstances, "task1", "workItem1", firstInputs);
        UserTaskInstance second = persistedTask(taskInstances, "task2", "workItem2", secondInputs);
        when(taskInstances.update(second)).thenThrow(new IllegalStateException("store down"));
        RuleFlowProcessInstance process = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        persistedTaskNode(process, "task1", "workItem1", Map.of("oldAmount", "1"));
        persistedTaskNode(process, "task2", "workItem2", Map.of("oldAmount", "2"));

        assertThatThrownBy(() -> service.migrateProcessElement(runtimeWith(taskInstances), processes, process))
                .isInstanceOf(IllegalStateException.class);

        // the first task keeps its marker, so a retry will not apply the rule to it again
        assertThat(firstInputs).containsExactlyEntriesOf(Map.of("amount", "1"));
        assertThat(first.getMetadata()).containsKey("org.jbpm.flow.migration.taskInputs");
        assertThat(process.getProcessVersion()).isEqualTo("1");
    }

    @Test
    public void testScopedRulesIgnoreMissingWorkItemAndNonTaskNodes() throws IOException {
        MigrationPlanService service = scopedMigrationService("""
                { "action": "default", "name": "reviewNote", "value": "N/A", "scope": "_REVIEW_V2" }
                """);
        RuleFlowProcessInstance process = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        HumanTaskNodeInstance withoutWorkItem = new HumanTaskNodeInstance();
        withoutWorkItem.setNodeId(fromExternalFormat("_REVIEW_V2"));
        withoutWorkItem.setProcessInstance(process);
        withoutWorkItem.setNodeInstanceContainer(process);

        service.migrateProcessElement(processes, process);

        assertThat(process.getProcessVersion()).isEqualTo("2");
    }

    @Test
    public void testNodeMigrationWithoutNodeInstanceMigrationPlan() throws IOException {
        MigrationPlanService service = migrationService("", """
                { "action": "default", "name": "reviewNote", "value": "N/A", "scope": "_REVIEW_V2" }
                """);
        RuleFlowProcessInstance process = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        HumanTaskNodeInstance node = taskNode(process, "_REVIEW_V2", WorkItem.ACTIVE, Map.of());

        service.migrateNodeElement(processes, node);
        service.migrateProcessElement(processes, process);

        assertThat(node.getNodeId()).isEqualTo(fromExternalFormat("_REVIEW_V2"));
        assertThat(node.getWorkItem().getParameters()).containsExactlyEntriesOf(Map.of("reviewNote", "N/A"));
    }

    @Test
    public void testTopLevelVariableRulesAreApplied() throws IOException {
        String json = """
                {
                  "processMigrationPlan": {
                    "sourceProcessDefinition": { "processId": "process_E", "processVersion": "1" },
                    "targetProcessDefinition": { "processId": "process_B", "processVersion": "2" },
                    "nodeInstanceMigrationPlan": [ { "sourceNodeId": "_REVIEW_V1", "targetNodeId": "_REVIEW_V2" } ]
                  },
                  "variableMigrationPlan": [
                    { "action": "rename", "from": "custNo", "to": "customerNo" },
                    { "action": "default", "name": "reviewNote", "value": "N/A", "scope": "_REVIEW_V2" }
                  ]
                }
                """;
        MigrationPlan plan = new JsonMigrationPlanFileReader().read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
        MigrationPlanProvider provider = Mockito.mock(MigrationPlanProvider.class);
        when(provider.findMigrationPlans()).thenReturn(List.of(plan));
        MigrationPlanService service = new MigrationPlanService(provider);
        RuleFlowProcessInstance process = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        VariableScopeInstance variables = (VariableScopeInstance) process.getContextInstance(VariableScope.VARIABLE_SCOPE);
        variables.internalSetVariable("custNo", 123);
        HumanTaskNodeInstance node = taskNode(process, "_REVIEW_V1", WorkItem.ACTIVE, Map.of());

        service.migrateNodeElement(processes, node);
        service.migrateProcessElement(processes, process);

        assertThat(variables.getVariables()).containsEntry("customerNo", 123).containsEntry("custNo", null);
        assertThat(node.getWorkItem().getParameters()).containsExactlyEntriesOf(Map.of("reviewNote", "N/A"));
    }

    @Test
    public void testTaskCompletedStateBeforeSaveIsSkipped() throws IOException {
        MigrationPlanService service = scopedMigrationService("""
                { "action": "remove", "name": "oldAmount", "scope": "_REVIEW_V2" }
                """);
        UserTaskInstances taskInstances = Mockito.mock(UserTaskInstances.class);
        UserTaskInstance task = persistedTask(taskInstances, new HashMap<>(Map.of("oldAmount", "x")), "workItem");
        UserTaskInstance completed = persistedTask(taskInstances, "task2", "workItem", new HashMap<>(Map.of("oldAmount", "x")));
        when(completed.getStatus()).thenReturn(UserTaskState.of("Completed", UserTaskState.TerminationType.COMPLETED));
        when(taskInstances.findById("task")).thenReturn(Optional.of(task), Optional.of(completed));
        RuleFlowProcessInstance process = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        HumanTaskNodeInstance node = persistedTaskNode(process, Map.of("oldAmount", "x"));

        service.migrateProcessElement(runtimeWith(taskInstances), processes, process);

        verify(taskInstances, never()).update(any());
        assertThat(node.getWorkItem().getParameters()).containsExactlyEntriesOf(Map.of("oldAmount", "x"));
    }

    @Test
    public void testTaskReassignedBeforeSaveIsSkipped() throws IOException {
        MigrationPlanService service = scopedMigrationService("""
                { "action": "remove", "name": "oldAmount", "scope": "_REVIEW_V2" }
                """);
        UserTaskInstances taskInstances = Mockito.mock(UserTaskInstances.class);
        UserTaskInstance task = persistedTask(taskInstances, new HashMap<>(Map.of("oldAmount", "x")), "workItem");
        UserTaskInstance other = persistedTask(taskInstances, "task2", "anotherWorkItem", new HashMap<>(Map.of("oldAmount", "x")));
        when(taskInstances.findById("task")).thenReturn(Optional.of(task), Optional.of(other));
        RuleFlowProcessInstance process = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        HumanTaskNodeInstance node = persistedTaskNode(process, Map.of("oldAmount", "x"));

        service.migrateProcessElement(runtimeWith(taskInstances), processes, process);

        verify(taskInstances, never()).update(any());
        assertThat(node.getWorkItem().getParameters()).containsExactlyEntriesOf(Map.of("oldAmount", "x"));
    }

    @Test
    public void testSecondTaskClosedBeforeSaveStillMigratesFirst() throws IOException {
        MigrationPlanService service = scopedMigrationService("""
                { "action": "remove", "name": "oldAmount", "scope": "_REVIEW_V2" }
                """);
        UserTaskInstances taskInstances = Mockito.mock(UserTaskInstances.class);
        Map<String, Object> firstInputs = new HashMap<>(Map.of("oldAmount", "1", "keep", "me"));
        UserTaskInstance first = persistedTask(taskInstances, "task1", "workItem1", firstInputs);
        UserTaskInstance second = persistedTask(taskInstances, "task2", "workItem2", new HashMap<>(Map.of("oldAmount", "2")));
        when(taskInstances.findById("task2")).thenReturn(Optional.of(second), Optional.empty());
        RuleFlowProcessInstance process = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        HumanTaskNodeInstance firstNode = persistedTaskNode(process, "task1", "workItem1", Map.of("oldAmount", "1", "keep", "me"));
        HumanTaskNodeInstance secondNode = persistedTaskNode(process, "task2", "workItem2", Map.of("oldAmount", "2"));

        service.migrateProcessElement(runtimeWith(taskInstances), processes, process);

        verify(taskInstances).update(first);
        verify(taskInstances, never()).update(second);
        assertThat(firstInputs).containsExactlyEntriesOf(Map.of("keep", "me"));
        assertThat(firstNode.getWorkItem().getParameters()).containsExactlyEntriesOf(Map.of("keep", "me"));
        assertThat(secondNode.getWorkItem().getParameters()).containsExactlyEntriesOf(Map.of("oldAmount", "2"));
        assertThat(process.getProcessVersion()).isEqualTo("2");
    }

    @Test
    public void testPersistentTaskConvertedNumbersKeepTypeAndScaleAcrossReloads() throws IOException {
        MigrationPlanService service = scopedMigrationService("""
                { "action": "convert", "name": "amount", "toType": "bigdecimal", "scope": "_REVIEW_V2" },
                { "action": "convert", "name": "count", "toType": "long", "scope": "_REVIEW_V2" },
                { "action": "remove", "name": "tempNote", "scope": "_REVIEW_V2" }
                """);
        UserTaskInstances taskInstances = Mockito.mock(UserTaskInstances.class);
        Map<String, Object> inputs = new HashMap<>(Map.of("amount", "15000.00", "count", "15", "tempNote", "note"));
        persistedTask(taskInstances, inputs, "workItem");

        for (int load = 0; load < 2; load++) {
            RuleFlowProcessInstance process = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
            HumanTaskNodeInstance node = persistedTaskNode(process, Map.of("amount", "15000.00", "count", "15", "tempNote", "note"));

            service.migrateProcessElement(runtimeWith(taskInstances), processes, process);

            assertThat(node.getWorkItem().getParameters()).containsExactlyInAnyOrderEntriesOf(Map.of("amount", new BigDecimal("15000.00"), "count", 15L));
        }
    }

    @Test
    public void testChangedRulesAreAppliedAgainToMarkedTask() throws IOException {
        UserTaskInstances taskInstances = Mockito.mock(UserTaskInstances.class);
        UserTaskInstance task = persistedTask(taskInstances, new HashMap<>(Map.of("oldAmount", "42")), "workItem");
        MigrationPlanService first = scopedMigrationService("""
                { "action": "rename", "from": "oldAmount", "to": "amount", "scope": "_REVIEW_V2" }
                """);
        MigrationPlanService changed = scopedMigrationService("""
                { "action": "rename", "from": "oldAmount", "to": "amount", "scope": "_REVIEW_V2" },
                { "action": "default", "name": "reviewNote", "value": "N/A", "scope": "_REVIEW_V2" }
                """);

        RuleFlowProcessInstance firstProcess = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        persistedTaskNode(firstProcess, Map.of("oldAmount", "42"));
        first.migrateProcessElement(runtimeWith(taskInstances), processes, firstProcess);
        RuleFlowProcessInstance secondProcess = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        HumanTaskNodeInstance node = persistedTaskNode(secondProcess, Map.of("oldAmount", "42"));
        changed.migrateProcessElement(runtimeWith(taskInstances), processes, secondProcess);

        verify(taskInstances, Mockito.times(2)).update(task);
        assertThat(node.getWorkItem().getParameters()).containsExactlyInAnyOrderEntriesOf(Map.of("amount", "42", "reviewNote", "N/A"));
    }

    @Test
    public void testDroppedRuleIsStillReplayedOnFreshWorkItem() throws IOException {
        UserTaskInstances taskInstances = Mockito.mock(UserTaskInstances.class);
        persistedTask(taskInstances, new HashMap<>(Map.of("oldAmount", "42")), "workItem");
        MigrationPlanService first = scopedMigrationService("""
                { "action": "rename", "from": "oldAmount", "to": "amount", "scope": "_REVIEW_V2" }
                """);
        // the second plan no longer has the rename
        MigrationPlanService withoutRename = scopedMigrationService("""
                { "action": "default", "name": "reviewNote", "value": "N/A", "scope": "_REVIEW_V2" }
                """);

        RuleFlowProcessInstance firstProcess = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        persistedTaskNode(firstProcess, Map.of("oldAmount", "42"));
        first.migrateProcessElement(runtimeWith(taskInstances), processes, firstProcess);
        RuleFlowProcessInstance secondProcess = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
        HumanTaskNodeInstance node = persistedTaskNode(secondProcess, Map.of("oldAmount", "42"));
        withoutRename.migrateProcessElement(runtimeWith(taskInstances), processes, secondProcess);

        assertThat(node.getWorkItem().getParameters()).containsExactlyInAnyOrderEntriesOf(Map.of("amount", "42", "reviewNote", "N/A"));
    }

    @Test
    public void testChangedRuleOfOneNodeKeepsMarkerOfAnotherNode() throws IOException {
        UserTaskInstances taskInstances = Mockito.mock(UserTaskInstances.class);
        UserTaskInstance reviewTask = persistedTask(taskInstances, "task1", "workItem1", new HashMap<>(Map.of("oldAmount", "42")));
        UserTaskInstance otherTask = persistedTask(taskInstances, "task2", "workItem2", new HashMap<>());
        MigrationPlanService first = scopedMigrationService("""
                { "action": "rename", "from": "oldAmount", "to": "amount", "scope": "_REVIEW_V2" },
                { "action": "default", "name": "flag", "value": "x", "scope": "_OTHER_V2" }
                """);
        MigrationPlanService changed = scopedMigrationService("""
                { "action": "rename", "from": "oldAmount", "to": "amount", "scope": "_REVIEW_V2" },
                { "action": "default", "name": "flag", "value": "y", "scope": "_OTHER_V2" }
                """);

        for (MigrationPlanService service : List.of(first, changed)) {
            RuleFlowProcessInstance process = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
            persistedTaskNode(process, "_REVIEW_V2", "task1", "workItem1", Map.of("oldAmount", "42"));
            persistedTaskNode(process, "_OTHER_V2", "task2", "workItem2", Map.of());
            service.migrateProcessElement(runtimeWith(taskInstances), processes, process);
        }

        verify(taskInstances, Mockito.times(1)).update(reviewTask);
        verify(taskInstances, Mockito.times(2)).update(otherTask);
    }

    @Test
    public void testNumberAndTextRuleValuesHaveDifferentMarkers() throws IOException {
        UserTaskInstances taskInstances = Mockito.mock(UserTaskInstances.class);
        UserTaskInstance task = persistedTask(taskInstances, new HashMap<>(), "workItem");
        MigrationPlanService number = scopedMigrationService("""
                { "action": "default", "name": "count", "value": 1, "scope": "_REVIEW_V2" }
                """);
        MigrationPlanService text = scopedMigrationService("""
                { "action": "default", "name": "count", "value": "1", "scope": "_REVIEW_V2" }
                """);

        for (MigrationPlanService service : List.of(number, text)) {
            RuleFlowProcessInstance process = newProcessInstanceToMigrate(new DummyProcess("process_B", "2"));
            persistedTaskNode(process, Map.of());
            service.migrateProcessElement(runtimeWith(taskInstances), processes, process);
        }

        verify(taskInstances, Mockito.times(2)).update(task);
    }

    private static KogitoProcessRuntime runtimeWith(UserTaskInstances taskInstances) {
        KogitoProcessRuntime runtime = Mockito.mock(KogitoProcessRuntime.class);
        Application application = Mockito.mock(Application.class);
        UserTasks userTasks = Mockito.mock(UserTasks.class);
        when(runtime.getApplication()).thenReturn(application);
        when(application.get(UserTasks.class)).thenReturn(userTasks);
        when(userTasks.instances()).thenReturn(taskInstances);
        Mockito.doCallRealMethod().when(taskInstances).updateIfPresent(any(), any());
        return runtime;
    }

    private static UserTaskInstance persistedTask(UserTaskInstances taskInstances, Map<String, Object> inputs, String externalReferenceId) {
        return persistedTask(taskInstances, "task", externalReferenceId, inputs);
    }

    private static UserTaskInstance persistedTask(UserTaskInstances taskInstances, String id, String externalReferenceId, Map<String, Object> inputs) {
        UserTaskInstance task = Mockito.mock(UserTaskInstance.class);
        when(taskInstances.findById(id)).thenReturn(Optional.of(task));
        when(task.getId()).thenReturn(id);
        when(task.getExternalReferenceId()).thenReturn(externalReferenceId);
        when(task.getStatus()).thenReturn(UserTaskState.of("Ready"));
        when(task.getInputs()).thenReturn(inputs);
        when(task.getMetadata()).thenReturn(new HashMap<>());
        when(taskInstances.update(task)).thenReturn(task);
        return task;
    }

    private static HumanTaskNodeInstance persistedTaskNode(RuleFlowProcessInstance process, Map<String, Object> parameters) {
        return persistedTaskNode(process, "task", "workItem", parameters);
    }

    private static HumanTaskNodeInstance persistedTaskNode(RuleFlowProcessInstance process, String taskId, String workItemId, Map<String, Object> parameters) {
        return persistedTaskNode(process, "_REVIEW_V2", taskId, workItemId, parameters);
    }

    private static HumanTaskNodeInstance persistedTaskNode(RuleFlowProcessInstance process, String nodeId, String taskId, String workItemId, Map<String, Object> parameters) {
        HumanTaskNodeInstance node = taskNode(process, nodeId, WorkItem.ACTIVE, parameters);
        node.getWorkItem().setExternalReferenceId(taskId);
        node.getWorkItem().setId(workItemId);
        return node;
    }

    private static MigrationPlanService scopedMigrationService(String rules) throws IOException {
        return migrationService("""
                "nodeInstanceMigrationPlan": [
                  { "sourceNodeId": "_REVIEW_V1", "targetNodeId": "_REVIEW_V2" }
                ],
                """, rules);
    }

    private static MigrationPlanService migrationService(String nodePlans, String rules) throws IOException {
        String json = """
                {
                  "processMigrationPlan": {
                    "sourceProcessDefinition": { "processId": "process_E", "processVersion": "1" },
                    "targetProcessDefinition": { "processId": "process_B", "processVersion": "2" },
                    %s
                    "variableMigrationPlan": [ %s ]
                  }
                }
                """.formatted(nodePlans, rules);
        MigrationPlan plan = new JsonMigrationPlanFileReader().read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
        MigrationPlanProvider provider = Mockito.mock(MigrationPlanProvider.class);
        when(provider.findMigrationPlans()).thenReturn(List.of(plan));
        return new MigrationPlanService(provider);
    }

    private static HumanTaskNodeInstance taskNode(RuleFlowProcessInstance process, String nodeId, int state, Map<String, Object> parameters) {
        KogitoWorkItemImpl workItem = new KogitoWorkItemImpl();
        workItem.setState(state);
        parameters.forEach(workItem::setParameter);
        HumanTaskNodeInstance node = new HumanTaskNodeInstance();
        node.setNodeId(fromExternalFormat(nodeId));
        node.setProcessInstance(process);
        node.setNodeInstanceContainer(process);
        node.internalSetWorkItem(workItem);
        return node;
    }

    @Test
    public void testMigrationProcessInstanceWithoutVariableScope() {
        MigrationPlanService service = new MigrationPlanService();

        // definition without a variable scope
        WorkflowProcessImpl targetProcess = new WorkflowProcessImpl();
        targetProcess.setId("process_B");
        targetProcess.setVersion("2");

        RuleFlowProcessInstance processImpl = new RuleFlowProcessInstance();
        processImpl.setInternalProcess(targetProcess);
        processImpl.setProcessId("process_E");
        processImpl.setProcessVersion("1");

        service.migrateProcessElement(processes, processImpl);

        assertThat(processImpl.getContextInstance(VariableScope.VARIABLE_SCOPE)).isNull();
        assertThat(processImpl)
                .hasFieldOrPropertyWithValue("processId", "process_B")
                .hasFieldOrPropertyWithValue("processVersion", "2");
    }

    private static RuleFlowProcessInstance newProcessInstanceToMigrate(org.kie.api.definition.process.Process targetProcess) {
        RuleFlowProcessInstance processImpl = new RuleFlowProcessInstance();
        processImpl.setInternalProcess(targetProcess);
        processImpl.setProcessId("process_E");
        processImpl.setProcessVersion("1");
        processImpl.setContextInstance(VariableScope.VARIABLE_SCOPE, new VariableScopeInstance());
        return processImpl;
    }

    private static void verifyVariableChanged(KogitoProcessEventSupport events, RuleFlowProcessInstance processImpl, String name, Object oldValue, Object newValue) {
        verify(events).fireBeforeVariableChanged(eq(name), eq(name), eq(oldValue), eq(newValue), any(), same(processImpl), isNull(), any());
        verify(events).fireAfterVariableChanged(eq(name), eq(name), eq(oldValue), eq(newValue), any(), same(processImpl), isNull(), any());
    }

    @Test
    public void testMigrationNode() {
        MigrationPlanService service = new MigrationPlanService();
        WorkflowProcessInstanceImpl processImpl = new RuleFlowProcessInstance();
        processImpl.setInternalProcess(new DummyProcess("process_B", "2"));
        processImpl.setProcessId("process_A");
        processImpl.setProcessVersion("1");
        ExtendedNodeInstanceImpl nodeInstanceImpl = new ExtendedNodeInstanceImpl() {
        };
        nodeInstanceImpl.setProcessInstance(processImpl);
        nodeInstanceImpl.setNodeId(fromExternalFormat("node_1"));
        service.migrateNodeElement(processes, nodeInstanceImpl);

        assertThat(nodeInstanceImpl)
                .hasFieldOrPropertyWithValue("nodeId", fromExternalFormat("node_2"));
    }

    @Test
    public void testMigrationNodeNextItem() {
        MigrationPlanService service = new MigrationPlanService();
        WorkflowProcessInstanceImpl processImpl = new RuleFlowProcessInstance();
        processImpl.setInternalProcess(new DummyProcess("process_B", "2"));
        processImpl.setProcessId("process_A");
        processImpl.setProcessVersion("1");
        ExtendedNodeInstanceImpl nodeInstanceImpl = new ExtendedNodeInstanceImpl() {
        };
        nodeInstanceImpl.setProcessInstance(processImpl);
        nodeInstanceImpl.setNodeId(fromExternalFormat("node_2"));
        service.migrateNodeElement(processes, nodeInstanceImpl);

        assertThat(nodeInstanceImpl)
                .hasFieldOrPropertyWithValue("nodeId", fromExternalFormat("node_3"));
    }

    @Test
    public void testMigrationNodeNonExistent() {
        MigrationPlanService service = new MigrationPlanService();
        WorkflowProcessInstanceImpl processImpl = new RuleFlowProcessInstance();
        processImpl.setProcess(new DummyProcess("process_A", "1"));
        ExtendedNodeInstanceImpl nodeInstanceImpl = new ExtendedNodeInstanceImpl() {
        };
        nodeInstanceImpl.setProcessInstance(processImpl);
        nodeInstanceImpl.setNodeId(fromExternalFormat("node_3"));
        service.migrateNodeElement(processes, nodeInstanceImpl);

        assertThat(nodeInstanceImpl)
                .hasFieldOrPropertyWithValue("nodeId", fromExternalFormat("node_3"));
    }

    @Test
    public void testMigrationNodeNotMigratedWrongProcess() {
        MigrationPlanService service = new MigrationPlanService();
        WorkflowProcessInstanceImpl processImpl = new RuleFlowProcessInstance();
        processImpl.setProcess(new DummyProcess("process_C", "1"));
        ExtendedNodeInstanceImpl nodeInstanceImpl = new ExtendedNodeInstanceImpl() {
        };
        nodeInstanceImpl.setProcessInstance(processImpl);
        nodeInstanceImpl.setNodeId(fromExternalFormat("node_3"));
        service.migrateNodeElement(processes, nodeInstanceImpl);

        assertThat(nodeInstanceImpl)
                .hasFieldOrPropertyWithValue("nodeId", fromExternalFormat("node_3"));
    }
}
