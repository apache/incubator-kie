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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.jbpm.flow.migration.model.VariableMigrationPlan;
import org.jbpm.flow.migration.model.VariableMigrationType;
import org.jbpm.process.core.ContextContainer;
import org.jbpm.process.core.context.variable.Variable;
import org.jbpm.process.core.context.variable.VariableScope;
import org.jbpm.process.instance.context.variable.VariableScopeInstance;
import org.jbpm.ruleflow.instance.RuleFlowProcessInstance;
import org.kie.kogito.internal.process.runtime.KogitoProcessRuntime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Applies the variable migration rules of a migration plan to one process instance.
 * <p>
 * All rules must pass before anything is saved.
 * <p>
 * Each process variable change fires before and after events (when a runtime is given) so that listeners
 * such as data-index and data-audit see the migrated values.
 * <p>
 * The variable scope has no way to remove an entry, so {@code rename} and {@code remove} set the old variable to
 * {@code null}: the name stays in the variable map with a {@code null} value.
 */
final class VariableMigrator {

    private static final Logger LOGGER = LoggerFactory.getLogger(VariableMigrator.class);

    private final RuleFlowProcessInstance processInstance;
    private final Map<String, Object> values;
    private final VariableScope targetDefinition;
    private final String description;
    private final Map<String, Object> staged = new LinkedHashMap<>();

    private VariableMigrator(RuleFlowProcessInstance processInstance, Map<String, Object> values, VariableScope targetDefinition, String description) {
        this.processInstance = processInstance;
        this.values = values;
        this.targetDefinition = targetDefinition;
        this.description = description;
    }

    /**
     * Checks the rules and saves task inputs before switching the version, then saves process variables.
     *
     * @param runtime used for change events, can be {@code null}
     * @param switchVersion sets the new process version
     * @throws IllegalArgumentException if a rule fails
     */
    static void migrate(KogitoProcessRuntime runtime, RuleFlowProcessInstance processInstance, List<VariableMigrationPlan> plans, Runnable switchVersion) {
        List<VariableMigrationPlan> processPlans = plans.stream().filter(plan -> plan.getScope() == null).toList();
        VariableScopeInstance variables = processPlans.isEmpty() ? null : (VariableScopeInstance) processInstance.getContextInstance(VariableScope.VARIABLE_SCOPE);
        VariableMigrator migrator = prepareProcessVariables(processInstance, processPlans, variables);
        TaskInputMigrator.migrate(runtime, processInstance, plans);
        switchVersion.run();
        migrator.commitProcessVariables(runtime, variables);
    }

    private static VariableMigrator prepareProcessVariables(RuleFlowProcessInstance processInstance, List<VariableMigrationPlan> plans, VariableScopeInstance variables) {
        VariableScope targetDefinition = processInstance.getProcess() instanceof ContextContainer context
                ? (VariableScope) context.getDefaultContext(VariableScope.VARIABLE_SCOPE)
                : null;
        VariableMigrator migrator = new VariableMigrator(processInstance, variables == null ? Collections.emptyMap() : variables.getVariables(), targetDefinition,
                "process instance " + processInstance.getStringId());
        if (variables != null) {
            plans.forEach(migrator::apply);
        } else if (!plans.isEmpty()) {
            LOGGER.warn("Process instance {} has no variable scope, {} variable migration rule(s) not applied", processInstance.getStringId(), plans.size());
        }
        return migrator;
    }

    static Map<String, Object> prepareTaskInputs(RuleFlowProcessInstance processInstance, String scope, List<VariableMigrationPlan> plans, Map<String, Object> inputs) {
        VariableMigrator migrator = new VariableMigrator(processInstance, inputs, null, "task inputs on node '" + scope + "' in process instance " + processInstance.getStringId());
        plans.forEach(migrator::apply);
        return migrator.staged;
    }

    private void apply(VariableMigrationPlan plan) {
        LOGGER.debug("Applying {} to {}", plan, description);
        switch (plan.getAction()) {
            case RENAME:
                rename(plan.getFrom(), plan.getTo());
                break;
            case DEFAULT:
                applyDefault(plan.getName(), plan.getValue());
                break;
            case REMOVE:
                change(plan.getName(), null);
                break;
            case CONVERT:
                convert(plan.getName(), plan.getToType());
                break;
        }
    }

    /**
     * Moves the value of {@code from} to {@code to}. An existing value in {@code to} is overwritten.
     */
    private void rename(String from, String to) {
        Object value = valueOf(from);
        if (value == null || from.equals(to)) {
            return;
        }
        if (valueOf(to) != null) {
            LOGGER.warn("Renaming variable '{}' in {} overwrites the existing value of variable '{}'", from, description, to);
        }
        verifyTargetType(to, value);
        change(to, value);
        change(from, null);
    }

    private void applyDefault(String name, Object value) {
        if (valueOf(name) == null) {
            verifyTargetType(name, value);
            change(name, value);
        }
    }

    /**
     * Changes the type of {@code name}. Fails if the value would change.
     */
    private void convert(String name, VariableMigrationType type) {
        Object value = valueOf(name);
        if (value == null || type.getJavaType().isInstance(value)) {
            return;
        }
        Object converted = convertValue(value, type);
        if (converted == null) {
            throw new IllegalArgumentException(String.format(
                    "Cannot migrate %s: variable '%s' with value '%s' of type %s cannot be converted to %s",
                    description, name, value, value.getClass().getName(), type.getJavaType().getName()));
        }
        verifyTargetType(name, converted);
        change(name, converted);
    }

    /**
     * @return the new value, or {@code null} if it can't be converted
     */
    private static Object convertValue(Object value, VariableMigrationType type) {
        if (type == VariableMigrationType.STRING) {
            if (value instanceof BigDecimal) {
                return ((BigDecimal) value).toPlainString();
            }
            // only simple values
            return value instanceof Number || value instanceof Boolean || value instanceof Character ? value.toString() : null;
        }
        if (type == VariableMigrationType.BOOLEAN) {
            String text = value instanceof String ? ((String) value).trim() : null;
            if ("true".equalsIgnoreCase(text)) {
                return Boolean.TRUE;
            }
            return "false".equalsIgnoreCase(text) ? Boolean.FALSE : null;
        }
        if (!(value instanceof String || value instanceof Number)) {
            return null;
        }
        if (type == VariableMigrationType.DOUBLE && value instanceof Float) {
            double result = ((Float) value).doubleValue();
            return Double.isFinite(result) ? result : null;
        }
        if (type == VariableMigrationType.FLOAT && value instanceof Double) {
            // cast keeps -0.0
            float result = ((Double) value).floatValue();
            return Float.isFinite(result) && result == (Double) value ? result : null;
        }
        try {
            // use real value, not text
            BigDecimal number = value instanceof Double || value instanceof Float
                    ? new BigDecimal(((Number) value).doubleValue())
                    : new BigDecimal(value.toString().trim());
            switch (type) {
                case INTEGER:
                    return number.intValueExact();
                case LONG:
                    return number.longValueExact();
                case FLOAT:
                    return toFloat(number, value instanceof String || value instanceof BigDecimal);
                case DOUBLE:
                    return toDouble(number, value instanceof String || value instanceof BigDecimal);
                default:
                    return toBigDecimal(value, number);
            }
        } catch (NumberFormatException | ArithmeticException e) {
            // not a valid number
            return null;
        }
    }

    /**
     * Returns {@code null} if the value changes.
     */
    private static Float toFloat(BigDecimal number, boolean decimalText) {
        float result = number.floatValue();
        if (Float.isInfinite(result)) {
            return null;
        }
        boolean same = new BigDecimal(result).compareTo(number) == 0
                || decimalText && new BigDecimal(Float.toString(result)).compareTo(number) == 0;
        return same ? result : null;
    }

    /**
     * Returns {@code null} if a double can't hold the same value. Text like "0.1" is allowed.
     */
    private static Double toDouble(BigDecimal number, boolean decimalText) {
        double result = number.doubleValue();
        if (Double.isInfinite(result)) {
            return null;
        }
        boolean same = new BigDecimal(result).compareTo(number) == 0
                || decimalText && BigDecimal.valueOf(result).compareTo(number) == 0;
        return same ? result : null;
    }

    /**
     * Keeps 0.1 as 0.1 for floats and doubles.
     */
    private static BigDecimal toBigDecimal(Object value, BigDecimal number) {
        if (value instanceof Double) {
            return BigDecimal.valueOf((Double) value);
        }
        return value instanceof Float ? new BigDecimal(value.toString()) : number;
    }

    private void change(String name, Object newValue) {
        staged.put(name, newValue);
    }

    /**
     * Saves the changes and fires events.
     */
    private void commitProcessVariables(KogitoProcessRuntime runtime, VariableScopeInstance variables) {
        staged.forEach((name, newValue) -> {
            Object oldValue = variables.getVariables().get(name);
            if (Objects.equals(oldValue, newValue)) {
                return;
            }
            List<String> tags = targetDefinition != null ? targetDefinition.tags(name) : Collections.emptyList();
            if (runtime != null) {
                runtime.getProcessEventSupport().fireBeforeVariableChanged(name, name, oldValue, newValue, tags, processInstance, null, runtime.getKieRuntime());
            }
            variables.internalSetVariable(name, newValue);
            if (runtime != null) {
                runtime.getProcessEventSupport().fireAfterVariableChanged(name, name, oldValue, newValue, tags, processInstance, null, runtime.getKieRuntime());
            }
        });
    }

    private Object valueOf(String name) {
        return staged.containsKey(name) ? staged.get(name) : values.get(name);
    }

    /**
     * Fails the migration when the value does not match the type declared for the variable in the target process.
     * Variables not declared in the target process are not checked.
     */
    private void verifyTargetType(String name, Object value) {
        Variable variable = targetDefinition != null ? targetDefinition.findVariable(name) : null;
        if (value != null && variable != null && variable.getType() != null && !variable.getType().verifyDataType(value)) {
            throw new IllegalArgumentException(String.format(
                    "Cannot migrate process instance %s: variable '%s' in target process %s expects type %s but the value is of type %s",
                    processInstance.getStringId(), name, processInstance.getProcess().getId(), variable.getType().getStringType(), value.getClass().getName()));
        }
    }
}
