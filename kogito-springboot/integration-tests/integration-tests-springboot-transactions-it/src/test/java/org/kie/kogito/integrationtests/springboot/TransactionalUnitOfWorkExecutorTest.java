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
package org.kie.kogito.integrationtests.springboot;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.kie.kogito.services.uow.DefaultUnitOfWorkExecutor;
import org.kie.kogito.services.uow.TransactionalUnitOfWorkExecutor;
import org.kie.kogito.services.uow.TransactionalUnitOfWorkExecutor.RetryExecutor;
import org.kie.kogito.services.uow.TransactionalUnitOfWorkExecutor.TransactionBoundary;
import org.kie.kogito.testcontainers.springboot.KafkaSpringBootTestResource;
import org.kie.kogito.testcontainers.springboot.PostgreSqlSpringBootTestResource;
import org.kie.kogito.uow.UnitOfWorkExecutor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Transactions and fault tolerance are enabled at build time by this module: the executor bean must be
 * the transactional one and every attempt of a unit of work must run in a transaction of its own.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, classes = KogitoSpringbootApplication.class)
@ContextConfiguration(initializers = { KafkaSpringBootTestResource.class, PostgreSqlSpringBootTestResource.class })
class TransactionalUnitOfWorkExecutorTest {

    private static final String FAILURE = "expected failure";

    @Autowired
    UnitOfWorkExecutor executor;

    @Autowired
    TransactionBoundary transactionBoundary;

    @Autowired
    RetryExecutor retryExecutor;

    @Autowired
    PlatformTransactionManager transactionManager;

    @Test
    void transactionalExecutorIsSelected() {
        assertThat(executor)
                .isInstanceOf(TransactionalUnitOfWorkExecutor.class)
                .isNotInstanceOf(DefaultUnitOfWorkExecutor.class);
        assertThat(transactionBoundary).isNotNull();
        assertThat(retryExecutor).isNotNull();
    }

    @Test
    void supplierRunsInATransaction() {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();

        Boolean active = executor.execute(TransactionSynchronizationManager::isActualTransactionActive);

        assertThat(active).isTrue();
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
    }

    @Test
    void resultOfTheSupplierIsReturned() {
        assertThat(executor.execute(() -> "result")).isEqualTo("result");
    }

    @Test
    void nestedExecuteJoinsTheOuterTransaction() {
        Boolean joined = new TransactionTemplate(transactionManager).execute(status -> {
            TransactionSynchronization marker = new TransactionSynchronization() {
            };
            TransactionSynchronizationManager.registerSynchronization(marker);
            return executor.execute(() -> TransactionSynchronizationManager.getSynchronizations().contains(marker));
        });

        assertThat(joined).as("inner unit of work joins the outer transaction").isTrue();
    }

    @Test
    void failedAttemptsAreRolledBackInTheirOwnTransactionAndRetried() {
        AtomicInteger attempts = new AtomicInteger();
        List<Integer> completions = new CopyOnWriteArrayList<>();

        String result = executor.execute(() -> {
            TransactionSynchronizationManager.registerSynchronization(completionRecorder(completions));
            if (attempts.incrementAndGet() < 3) {
                throw new IllegalStateException(FAILURE);
            }
            return "done";
        });

        assertThat(result).isEqualTo("done");
        assertThat(attempts).hasValue(3);
        assertThat(completions).as("one transaction per attempt")
                .containsExactly(TransactionSynchronization.STATUS_ROLLED_BACK, TransactionSynchronization.STATUS_ROLLED_BACK, TransactionSynchronization.STATUS_COMMITTED);
    }

    @Test
    void exhaustedRetriesRethrowTheOriginalException() {
        AtomicInteger attempts = new AtomicInteger();
        List<Integer> completions = new ArrayList<>();

        assertThatThrownBy(() -> executor.execute(() -> {
            attempts.incrementAndGet();
            TransactionSynchronizationManager.registerSynchronization(completionRecorder(completions));
            throw new IllegalStateException(FAILURE);
        })).isInstanceOf(IllegalStateException.class).hasMessage(FAILURE);

        assertThat(attempts.get()).as("the supplier is retried").isGreaterThan(1);
        assertThat(completions).hasSize(attempts.get()).containsOnly(TransactionSynchronization.STATUS_ROLLED_BACK);
    }

    @Test
    void failureInsideAnOuterTransactionIsNotRetried() {
        AtomicInteger attempts = new AtomicInteger();

        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> executor.execute(() -> {
            attempts.incrementAndGet();
            throw new IllegalStateException(FAILURE);
        }))).isInstanceOf(IllegalStateException.class).hasMessage(FAILURE);

        assertThat(attempts).as("the outer frame owns the transaction, so there is no retry").hasValue(1);
    }

    private static TransactionSynchronization completionRecorder(List<Integer> completions) {
        return new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                completions.add(status);
            }
        };
    }
}
