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

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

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
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.kie.kogito.internal.process.event.KogitoProcessEventSupport;
import org.kie.kogito.internal.process.runtime.KogitoProcessRuntime;
import org.kie.kogito.process.Processes;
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
