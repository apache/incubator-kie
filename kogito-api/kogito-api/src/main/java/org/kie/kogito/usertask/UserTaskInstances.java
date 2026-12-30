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
package org.kie.kogito.usertask;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;

import org.kie.kogito.auth.IdentityProvider;

public interface UserTaskInstances {

    void setReconnectUserTaskInstance(Function<UserTaskInstance, UserTaskInstance> reconnectUserTaskInstance);

    void setDisconnectUserTaskInstance(Function<UserTaskInstance, UserTaskInstance> disconnectUserTaskInstance);

    List<UserTaskInstance> findByIdentity(IdentityProvider identityProvider);

    List<UserTaskInstance> findByIdentity(IdentityProvider identityProvider, UserTaskFilter filter);

    Optional<UserTaskInstance> findById(String userTaskInstanceId);

    boolean exists(String userTaskInstanceId);

    UserTaskInstance create(UserTaskInstance userTaskInstance);

    UserTaskInstance update(UserTaskInstance userTaskInstance);

    /** Loads an existing task for update. The callback returns true to save its changes. */
    default Optional<UserTaskInstance> updateIfPresent(String id, Predicate<UserTaskInstance> change) {
        return findById(id).map(task -> {
            if (change.test(task) && update(task) == null) {
                throw new IllegalStateException("Could not update user task " + id);
            }
            return task;
        });
    }

    UserTaskInstance remove(UserTaskInstance userTaskInstanceId);

}
