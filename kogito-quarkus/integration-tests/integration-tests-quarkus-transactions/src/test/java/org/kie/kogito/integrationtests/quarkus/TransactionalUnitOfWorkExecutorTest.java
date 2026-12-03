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
package org.kie.kogito.integrationtests.quarkus;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.kie.kogito.services.uow.DefaultUnitOfWorkExecutor;
import org.kie.kogito.services.uow.TransactionalUnitOfWorkExecutor;
import org.kie.kogito.services.uow.TransactionalUnitOfWorkExecutor.RetryExecutor;
import org.kie.kogito.services.uow.TransactionalUnitOfWorkExecutor.TransactionBoundary;
import org.kie.kogito.uow.UnitOfWorkExecutor;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;

import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.transaction.Status;
import jakarta.transaction.Synchronization;
import jakarta.transaction.TransactionSynchronizationRegistry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Transactions and fault tolerance are enabled at build time by this module: the injected executor must be
 * the transactional one and every attempt of a unit of work must run in a transaction of its own.
 * <p>
 * The Kafka and PostgreSQL test resources declared by {@link TransactionRollbackMessageIT} apply to every test of
 * the module, so they are not declared again here.
 */
@QuarkusTest
class TransactionalUnitOfWorkExecutorTest {

    private static final String FAILURE = "expected failure";

    @Inject
    UnitOfWorkExecutor executor;

    @Inject
    Instance<TransactionBoundary> transactionBoundary;

    @Inject
    Instance<RetryExecutor> retryExecutor;

    @Inject
    TransactionSynchronizationRegistry registry;

    @Test
    void transactionalExecutorIsSelected() {
        assertThat(executor)
                .isInstanceOf(TransactionalUnitOfWorkExecutor.class)
                .isNotInstanceOf(DefaultUnitOfWorkExecutor.class);
        assertThat(transactionBoundary.isResolvable()).as("generated transaction boundary").isTrue();
        assertThat(retryExecutor.isResolvable()).as("generated retry executor").isTrue();
    }

    @Test
    void supplierRunsInATransaction() {
        assertThat(registry.getTransactionStatus()).isEqualTo(Status.STATUS_NO_TRANSACTION);

        Integer status = executor.execute(registry::getTransactionStatus);

        assertThat(status).isEqualTo(Status.STATUS_ACTIVE);
        assertThat(registry.getTransactionStatus()).isEqualTo(Status.STATUS_NO_TRANSACTION);
    }

    @Test
    void resultOfTheSupplierIsReturned() {
        assertThat(executor.execute(() -> "result")).isEqualTo("result");
    }

    @Test
    void nestedExecuteJoinsTheOuterTransaction() {
        Object outer = QuarkusTransaction.requiringNew().call(() -> {
            Object outerKey = registry.getTransactionKey();
            Object innerKey = executor.execute(registry::getTransactionKey);
            assertThat(innerKey).as("inner unit of work joins the outer transaction").isSameAs(outerKey);
            return outerKey;
        });
        assertThat(outer).isNotNull();
    }

    @Test
    void failedAttemptsAreRolledBackInTheirOwnTransactionAndRetried() {
        AtomicInteger attempts = new AtomicInteger();
        List<Object> keys = new CopyOnWriteArrayList<>();
        List<Integer> completions = new CopyOnWriteArrayList<>();

        String result = executor.execute(() -> {
            keys.add(registry.getTransactionKey());
            registry.registerInterposedSynchronization(completionRecorder(completions));
            if (attempts.incrementAndGet() < 3) {
                throw new IllegalStateException(FAILURE);
            }
            return "done";
        });

        assertThat(result).isEqualTo("done");
        assertThat(attempts).hasValue(3);
        assertThat(keys).as("one transaction per attempt").hasSize(3).doesNotHaveDuplicates();
        assertThat(completions).containsExactly(Status.STATUS_ROLLEDBACK, Status.STATUS_ROLLEDBACK, Status.STATUS_COMMITTED);
    }

    @Test
    void exhaustedRetriesRethrowTheOriginalException() {
        AtomicInteger attempts = new AtomicInteger();
        List<Integer> completions = new ArrayList<>();

        assertThatThrownBy(() -> executor.execute(() -> {
            attempts.incrementAndGet();
            registry.registerInterposedSynchronization(completionRecorder(completions));
            throw new IllegalStateException(FAILURE);
        })).isInstanceOf(IllegalStateException.class).hasMessage(FAILURE);

        assertThat(attempts.get()).as("the supplier is retried").isGreaterThan(1);
        assertThat(completions).hasSize(attempts.get()).containsOnly(Status.STATUS_ROLLEDBACK);
    }

    @Test
    void failureInsideAnOuterTransactionIsNotRetried() {
        AtomicInteger attempts = new AtomicInteger();

        assertThatThrownBy(() -> QuarkusTransaction.requiringNew().run(() -> executor.execute(() -> {
            attempts.incrementAndGet();
            throw new IllegalStateException(FAILURE);
        }))).isInstanceOf(IllegalStateException.class).hasMessage(FAILURE);

        assertThat(attempts).as("the outer frame owns the transaction, so there is no retry").hasValue(1);
    }

    private static Synchronization completionRecorder(List<Integer> completions) {
        return new Synchronization() {
            @Override
            public void beforeCompletion() {
                // nothing to do
            }

            @Override
            public void afterCompletion(int status) {
                completions.add(status);
            }
        };
    }
}
