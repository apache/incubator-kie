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
package org.kie.kogito.usertask.impl;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;

import org.kie.kogito.auth.IdentityProvider;
import org.kie.kogito.usertask.UserTaskFilter;
import org.kie.kogito.usertask.UserTaskInstance;
import org.kie.kogito.usertask.UserTaskInstances;
import org.kie.kogito.usertask.model.ProcessInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

public class InMemoryUserTaskInstances implements UserTaskInstances {

    private static Logger LOG = LoggerFactory.getLogger(InMemoryUserTaskInstances.class);

    private final Map<String, StoredTask> userTaskInstances;
    private Function<UserTaskInstance, UserTaskInstance> reconnectUserTaskInstance;
    private Function<UserTaskInstance, UserTaskInstance> disconnectUserTaskInstance;
    private ObjectMapper mapper;

    public InMemoryUserTaskInstances() {
        LOG.info("Initializing InMemoryUsertaskInstances");
        this.userTaskInstances = new ConcurrentHashMap<>();
        this.reconnectUserTaskInstance = null;
        this.disconnectUserTaskInstance = null;
        this.mapper = new ObjectMapper();
        this.mapper.registerModule(new JavaTimeModule());
    }

    @Override
    public void setReconnectUserTaskInstance(Function<UserTaskInstance, UserTaskInstance> reconnectUserTaskInstance) {
        this.reconnectUserTaskInstance = reconnectUserTaskInstance;
    }

    @Override
    public void setDisconnectUserTaskInstance(Function<UserTaskInstance, UserTaskInstance> disconnectUserTaskInstance) {
        this.disconnectUserTaskInstance = disconnectUserTaskInstance;
    }

    @Override
    public Optional<UserTaskInstance> findById(String userTaskInstanceId) {
        try {
            StoredTask stored = userTaskInstances.get(userTaskInstanceId);
            return stored == null ? Optional.empty() : Optional.ofNullable(reconnectUserTaskInstance.apply(read(stored)));
        } catch (Exception e) {
            // The replace calls are sanitization of the user input. The userTaskInstanceId has a way to reach here from the user.
            LOG.error("during find by Id {}", userTaskInstanceId.replace('\n', '_').replace('\r', '_'), e);
            return Optional.empty();
        }
    }

    @Override
    public List<UserTaskInstance> findByIdentity(IdentityProvider identity) {
        try {
            String user = identity.getName();
            Collection<String> roles = identity.getRoles();
            List<UserTaskInstance> users = new ArrayList<>();
            for (StoredTask stored : userTaskInstances.values()) {
                UserTaskInstance userTaskInstance = read(stored);
                if (checkVisibility(userTaskInstance, user, roles)) {
                    users.add(reconnectUserTaskInstance.apply(userTaskInstance));
                }
            }
            return users;
        } catch (Exception e) {
            LOG.error("during find by Identity {}", identity.getName(), e);
            return Collections.emptyList();
        }
    }

    @Override
    public List<UserTaskInstance> findByIdentity(IdentityProvider identity, UserTaskFilter filter) {
        try {
            // Start with identity-based filtering
            List<UserTaskInstance> tasks = findByIdentity(identity);

            // If no filter provided, return all tasks for this identity
            if (filter == null) {
                return tasks;
            }

            // Apply business logic filters
            List<UserTaskInstance> filteredTasks = new ArrayList<>();
            for (UserTaskInstance task : tasks) {
                if (matchesFilter(task, filter)) {
                    filteredTasks.add(task);
                }
            }
            return filteredTasks;
        } catch (Exception e) {
            LOG.error("during find by Identity and Filter {}", identity.getName(), e);
            return Collections.emptyList();
        }
    }

    private boolean matchesFilter(UserTaskInstance task, UserTaskFilter filter) {
        // Process ID filter (exact match)
        if (filter.processId() != null) {
            ProcessInfo info = task.getProcessInfo();
            if (info == null || !filter.processId().equals(info.getProcessId())) {
                return false;
            }
        }

        // Process Instance ID filter (exact match)
        if (filter.processInstanceId() != null) {
            ProcessInfo info = task.getProcessInfo();
            if (info == null || !filter.processInstanceId().equals(info.getProcessInstanceId())) {
                return false;
            }
        }

        // Status filter (exact match against persisted state name)
        if (filter.statuses() != null && !filter.statuses().isEmpty()) {
            boolean statusMatches = filter.statuses().stream()
                    .anyMatch(status -> status.equals(task.getStatus().getName()));
            if (!statusMatches) {
                return false;
            }
        }

        // Task name filter (exact match)
        if (filter.taskName() != null) {
            String taskName = task.getTaskName();
            if (taskName == null || !taskName.equals(filter.taskName())) {
                return false;
            }
        }

        return true;
    }

    private boolean checkVisibility(UserTaskInstance userTaskInstance, String user, Collection<String> roles) {
        Set<String> adminUsers = userTaskInstance.getAdminUsers();
        if (adminUsers.contains(user)) {
            return true;
        }

        Set<String> userAdminGroups = new HashSet<>(userTaskInstance.getAdminGroups());
        userAdminGroups.retainAll(roles);
        if (!userAdminGroups.isEmpty()) {
            return true;
        }

        if (userTaskInstance.getActualOwner() != null && userTaskInstance.getActualOwner().equals(user)) {
            return true;
        }

        // there is no user
        Set<String> users = new HashSet<>(userTaskInstance.getPotentialUsers());
        users.removeAll(userTaskInstance.getExcludedUsers());
        if (users.contains(user)) {
            return true;
        }

        Set<String> userPotGroups = new HashSet<>(userTaskInstance.getPotentialGroups());
        userPotGroups.retainAll(roles);
        if (!userPotGroups.isEmpty()) {
            return true;
        }

        return false;
    }

    @Override
    public boolean exists(String userTaskInstanceId) {
        return userTaskInstances.containsKey(userTaskInstanceId);
    }

    @Override
    public synchronized UserTaskInstance create(UserTaskInstance userTaskInstance) {
        try {
            LOG.trace("create {}", userTaskInstance);
            userTaskInstances.put(userTaskInstance.getId(), store(userTaskInstance));
            return reconnectUserTaskInstance.apply(userTaskInstance);
        } catch (Exception e) {
            LOG.error("during create {}", userTaskInstance.getId(), e);
            return null;
        }
    }

    @Override
    public synchronized UserTaskInstance update(UserTaskInstance userTaskInstance) {
        try {
            LOG.trace("update {}", userTaskInstance);
            return userTaskInstances.replace(userTaskInstance.getId(), store(userTaskInstance)) == null ? null : userTaskInstance;
        } catch (Exception e) {
            LOG.error("during udpate {}", userTaskInstance.getId(), e);
            return null;
        }
    }

    @Override
    public synchronized Optional<UserTaskInstance> updateIfPresent(String id, Predicate<UserTaskInstance> change) {
        return UserTaskInstances.super.updateIfPresent(id, change);
    }

    @Override
    public synchronized UserTaskInstance remove(UserTaskInstance userTaskInstance) {
        try {
            if (!userTaskInstances.containsKey(userTaskInstance.getId())) {
                return null;
            }
            LOG.trace("remove {}", userTaskInstance);
            userTaskInstances.remove(userTaskInstance.getId());
            return disconnectUserTaskInstance.apply(userTaskInstance);
        } catch (Exception e) {
            LOG.error("during remove {}", userTaskInstance, e);
            return null;
        }
    }

    private StoredTask store(UserTaskInstance task) throws JsonProcessingException {
        Map<String, Object> numbers = new HashMap<>();
        task.getInputs().forEach((name, value) -> {
            if (value instanceof Long || value instanceof Float || value instanceof BigDecimal || value instanceof BigInteger) {
                numbers.put(name, value);
            }
        });
        return new StoredTask(mapper.writeValueAsBytes(task), numbers);
    }

    private DefaultUserTaskInstance read(StoredTask stored) throws IOException {
        DefaultUserTaskInstance task = mapper.readValue(stored.data(), DefaultUserTaskInstance.class);
        task.getInputs().putAll(stored.numbers());
        return task;
    }

    private record StoredTask(byte[] data, Map<String, Object> numbers) {
    }

}
