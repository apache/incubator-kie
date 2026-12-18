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
package org.jbpm.usertask.jpa.repository;

import java.util.List;
import java.util.Optional;

import org.jbpm.usertask.jpa.model.UserTaskInstanceEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.TypedQuery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class UserTaskInstanceRepositoryLockTest {

    private EntityManager entityManager;
    private TypedQuery<UserTaskInstanceEntity> query;
    private UserTaskInstanceRepository repository;

    @SuppressWarnings("unchecked")
    @BeforeEach
    public void setup() {
        entityManager = mock(EntityManager.class);
        query = mock(TypedQuery.class);
        UserTaskJPAContext context = mock(UserTaskJPAContext.class);
        when(context.getEntityManager()).thenReturn(entityManager);
        when(entityManager.createQuery(any(String.class), any(Class.class))).thenReturn(query);
        repository = new UserTaskInstanceRepository(context);
    }

    @Test
    public void testFindByIdForUpdateLocksAndRefreshesTask() {
        UserTaskInstanceEntity entity = new UserTaskInstanceEntity();
        when(query.getResultList()).thenReturn(List.of(entity));

        Optional<UserTaskInstanceEntity> result = repository.findByIdForUpdate("task");

        assertThat(result).containsSame(entity);
        verify(query).setLockMode(LockModeType.PESSIMISTIC_WRITE);
        verify(entityManager).refresh(entity, LockModeType.PESSIMISTIC_WRITE);
    }

    @Test
    public void testFindByIdForUpdateOfMissingTask() {
        when(query.getResultList()).thenReturn(List.of());

        assertThat(repository.findByIdForUpdate("task")).isEmpty();

        verify(entityManager, never()).refresh(any(), any(LockModeType.class));
    }

    @Test
    public void testFindByIdDoesNotLock() {
        when(query.getResultList()).thenReturn(List.of());

        repository.findById("task");

        verify(query, never()).setLockMode(any());
    }
}
