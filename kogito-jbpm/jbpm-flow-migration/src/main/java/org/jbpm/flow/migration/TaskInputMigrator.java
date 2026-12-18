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

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.jbpm.flow.migration.model.VariableMigrationAction;
import org.jbpm.flow.migration.model.VariableMigrationPlan;
import org.jbpm.ruleflow.instance.RuleFlowProcessInstance;
import org.jbpm.workflow.core.impl.WorkflowProcessImpl;
import org.jbpm.workflow.core.node.HumanTaskNode;
import org.jbpm.workflow.instance.NodeInstance;
import org.jbpm.workflow.instance.node.HumanTaskNodeInstance;
import org.kie.api.runtime.process.WorkItem;
import org.kie.kogito.internal.process.runtime.KogitoProcessRuntime;
import org.kie.kogito.process.workitems.InternalKogitoWorkItem;
import org.kie.kogito.usertask.UserTaskInstance;
import org.kie.kogito.usertask.UserTaskInstances;
import org.kie.kogito.usertask.UserTasks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * Applies scoped variable rules to the inputs of open user tasks.
 * <p>
 * All rules are checked before any task is saved. Each persisted task is saved once, together with a marker,
 * so a process instance loaded again before it is saved does not apply the rules twice.
 * <p>
 * Unlike process variables, task input changes fire no variable changed events.
 */
final class TaskInputMigrator {

    private static final Logger LOGGER = LoggerFactory.getLogger(TaskInputMigrator.class);

    private static final String MIGRATION_KEY = "org.jbpm.flow.migration.taskInputs";
    private static final String CHANGED_PREFIX = MIGRATION_KEY + ".changed.";
    // metadata values are limited to 512 characters, also after JSON escaping
    private static final int MAX_NAME_LENGTH = 80;
    private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);

    private TaskInputMigrator() {
    }

    static void migrate(KogitoProcessRuntime runtime, RuleFlowProcessInstance processInstance, List<VariableMigrationPlan> plans) {
        Map<String, List<VariableMigrationPlan>> scopedPlans = plans.stream().filter(plan -> plan.getScope() != null)
                .collect(Collectors.groupingBy(VariableMigrationPlan::getScope));
        if (scopedPlans.isEmpty()) {
            return;
        }
        warnUnknownScopes(processInstance, scopedPlans.keySet());
        UserTasks userTasks = runtime == null || runtime.getApplication() == null ? null : runtime.getApplication().get(UserTasks.class);
        UserTaskInstances tasks = userTasks == null ? null : userTasks.instances();
        String route = digest(processInstance.getProcessId(), processInstance.getProcessVersion(),
                processInstance.getProcess().getId(), processInstance.getProcess().getVersion());
        List<Runnable> updates = new ArrayList<>();
        for (NodeInstance node : processInstance.getNodeInstances(true)) {
            if (node instanceof HumanTaskNodeInstance taskNode) {
                String scope = taskNode.getNodeId().toExternalFormat();
                List<VariableMigrationPlan> taskPlans = scopedPlans.get(scope);
                if (taskPlans != null) {
                    // the marker covers the rules of this node only, so a changed rule is applied again
                    prepareUpdate(processInstance, taskNode.getWorkItem(), scope, taskPlans, tasks, digest(route, scope, fingerprint(taskPlans)), updates);
                }
            }
        }
        updates.forEach(Runnable::run);
    }

    private static void prepareUpdate(RuleFlowProcessInstance processInstance, InternalKogitoWorkItem item, String scope, List<VariableMigrationPlan> plans,
            UserTaskInstances tasks, String migration, List<Runnable> updates) {
        if (item == null || item.getState() != WorkItem.ACTIVE) {
            return;
        }
        if (tasks == null || item.getExternalReferenceId() == null) {
            if (item.getExternalReferenceId() != null) {
                LOGGER.warn("Process instance {}: no user task store available, only work item inputs of node '{}' are migrated", processInstance.getStringId(), scope);
            }
            Map<String, Object> changes = VariableMigrator.prepareTaskInputs(processInstance, scope, plans, item.getParameters());
            updates.add(() -> applyChanges(item.getParameters(), changes));
            return;
        }
        UserTaskInstance task = tasks.findById(item.getExternalReferenceId()).orElse(null);
        if (task == null) {
            LOGGER.warn("Process instance {}: user task {} of node '{}' not found, its inputs are not migrated", processInstance.getStringId(), item.getExternalReferenceId(), scope);
            return;
        }
        if (task.getStatus().isTerminate()) {
            return;
        }
        if (!Objects.equals(item.getStringId(), task.getExternalReferenceId())) {
            LOGGER.warn("Process instance {}: user task {} does not belong to work item {} of node '{}', its inputs are not migrated", processInstance.getStringId(),
                    task.getId(), item.getStringId(), scope);
            return;
        }
        if (migration.equals(task.getMetadata().get(MIGRATION_KEY))) {
            updates.add(() -> replayInputs(item, task, plans));
            return;
        }
        Map<String, Object> changes = VariableMigrator.prepareTaskInputs(processInstance, scope, plans, task.getInputs());
        updates.add(() -> saveInputs(processInstance, item, scope, plans, tasks, migration, task, changes));
    }

    private static void saveInputs(RuleFlowProcessInstance processInstance, InternalKogitoWorkItem item, String scope, List<VariableMigrationPlan> plans,
            UserTaskInstances tasks, String migration, UserTaskInstance task, Map<String, Object> changes) {
        tasks.updateIfPresent(task.getId(), current -> {
            if (!isOpenFor(item, current) || migration.equals(current.getMetadata().get(MIGRATION_KEY))) {
                return false;
            }
            Map<String, Object> currentChanges = current.getInputs().equals(task.getInputs()) ? changes
                    : VariableMigrator.prepareTaskInputs(processInstance, scope, plans, current.getInputs());
            applyChanges(current.getInputs(), currentChanges);
            Map<String, Object> metadata = current.getMetadata();
            // earlier flags stay, so a plan change still replays what the first plan changed
            currentChanges.keySet().forEach(name -> metadata.put(CHANGED_PREFIX + digest(name), name.length() <= MAX_NAME_LENGTH ? name : Boolean.TRUE));
            metadata.put(MIGRATION_KEY, migration);
            return true;
        }).filter(current -> isOpenFor(item, current) && migration.equals(current.getMetadata().get(MIGRATION_KEY)))
                .ifPresent(current -> replayInputs(item, current, plans));
    }

    private static boolean isOpenFor(InternalKogitoWorkItem item, UserTaskInstance task) {
        return !task.getStatus().isTerminate() && Objects.equals(item.getStringId(), task.getExternalReferenceId());
    }

    private static void replayInputs(InternalKogitoWorkItem item, UserTaskInstance task, List<VariableMigrationPlan> plans) {
        Set<String> names = new LinkedHashSet<>();
        // saved names, so a rule dropped from the plan is still replayed
        task.getMetadata().forEach((key, value) -> {
            if (key.startsWith(CHANGED_PREFIX) && value instanceof String name) {
                names.add(name);
            }
        });
        // very long names are saved as a hash only, so they are found through the rules
        plans.forEach(plan -> {
            if (plan.getAction() == VariableMigrationAction.RENAME) {
                addIfFlagged(task, plan.getFrom(), names);
                addIfFlagged(task, plan.getTo(), names);
            } else {
                addIfFlagged(task, plan.getName(), names);
            }
        });
        Map<String, Object> workItemInputs = new LinkedHashMap<>();
        names.forEach(name -> workItemInputs.put(name, task.getInputs().get(name)));
        applyChanges(item.getParameters(), workItemInputs);
    }

    private static void addIfFlagged(UserTaskInstance task, String name, Set<String> names) {
        if (task.getMetadata().containsKey(CHANGED_PREFIX + digest(name))) {
            names.add(name);
        }
    }

    /**
     * Hash of the ordered rules of one node. Values are written as JSON, so {@code 1} and {@code "1"} differ.
     */
    private static String fingerprint(List<VariableMigrationPlan> plans) {
        return digest(plans.stream().map(plan -> digest(String.valueOf(plan.getAction()), plan.getName(), plan.getFrom(), plan.getTo(),
                String.valueOf(plan.getToType()), plan.getScope(), valueAsJson(plan.getValue()))).toArray(String[]::new));
    }

    private static String valueAsJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            return value.getClass().getName() + ":" + value;
        }
    }

    private static String digest(String... values) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String value : values) {
                byte[] bytes = value == null ? new byte[0] : value.getBytes(StandardCharsets.UTF_8);
                digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(value == null ? -1 : bytes.length).array());
                digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void warnUnknownScopes(RuleFlowProcessInstance processInstance, Set<String> scopes) {
        if (processInstance.getProcess() instanceof WorkflowProcessImpl process) {
            Set<String> known = process.getNodesRecursively().stream().filter(HumanTaskNode.class::isInstance)
                    .map(node -> node.getId().toExternalFormat()).collect(Collectors.toSet());
            scopes.stream().filter(scope -> !known.contains(scope))
                    .forEach(scope -> LOGGER.warn("Process instance {}: scope '{}' is not a user task node of process {}, its rules are ignored", processInstance.getStringId(), scope,
                            process.getId()));
        }
    }

    private static void applyChanges(Map<String, Object> inputs, Map<String, Object> changes) {
        changes.forEach((name, value) -> {
            if (value == null) {
                inputs.remove(name);
            } else {
                inputs.put(name, value);
            }
        });
    }

}
