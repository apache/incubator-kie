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
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.kie.kogito.services.uow.DefaultUnitOfWorkExecutor;
import org.kie.kogito.services.uow.TransactionalUnitOfWorkExecutor;
import org.kie.kogito.services.uow.TransactionalUnitOfWorkExecutor.RetryExecutor;
import org.kie.kogito.services.uow.TransactionalUnitOfWorkExecutor.TransactionBoundary;
import org.kie.kogito.uow.UnitOfWorkExecutor;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;

import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.transaction.Status;
import jakarta.transaction.Synchronization;
import jakarta.transaction.TransactionSynchronizationRegistry;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Transactions are enabled and fault tolerance disabled at build time by this module: the injected executor must
 * be the transactional one, without retry, so a failing unit of work runs once in a single transaction.
 */
@QuarkusTest
class TransactionalUnitOfWorkExecutorWithoutRetryTest {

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
    void transactionalExecutorWithoutRetryIsSelected() {
        assertThat(executor)
                .isInstanceOf(TransactionalUnitOfWorkExecutor.class)
                .isNotInstanceOf(DefaultUnitOfWorkExecutor.class);
        assertThat(transactionBoundary.isResolvable()).as("generated transaction boundary").isTrue();
        assertThat(retryExecutor.isUnsatisfied()).as("no retry executor is generated").isTrue();
    }

    @Test
    void supplierRunsInATransaction() {
        assertThat(registry.getTransactionStatus()).isEqualTo(Status.STATUS_NO_TRANSACTION);

        Integer status = executor.execute(registry::getTransactionStatus);

        assertThat(status).isEqualTo(Status.STATUS_ACTIVE);
        assertThat(registry.getTransactionStatus()).isEqualTo(Status.STATUS_NO_TRANSACTION);
    }

    @Test
    void nestedExecuteJoinsTheOuterTransaction() {
        Object outerKey = QuarkusTransaction.requiringNew().call(() -> {
            Object key = registry.getTransactionKey();
            Object innerKey = executor.execute(registry::getTransactionKey);
            assertThat(innerKey).as("inner unit of work joins the outer transaction").isSameAs(key);
            return key;
        });
        assertThat(outerKey).isNotNull();
    }

    @Test
    void failingSupplierRunsOnceAndIsRolledBack() {
        AtomicInteger attempts = new AtomicInteger();
        List<Integer> completions = new ArrayList<>();

        assertThatThrownBy(() -> executor.execute(() -> {
            attempts.incrementAndGet();
            registry.registerInterposedSynchronization(new Synchronization() {
                @Override
                public void beforeCompletion() {
                    // nothing to do
                }

                @Override
                public void afterCompletion(int status) {
                    completions.add(status);
                }
            });
            throw new IllegalStateException(FAILURE);
        })).isInstanceOf(IllegalStateException.class).hasMessage(FAILURE);

        assertThat(attempts).as("without fault tolerance there is no retry").hasValue(1);
        assertThat(completions).containsExactly(Status.STATUS_ROLLEDBACK);
    }

    @Test
    void processStartsThroughTheTransactionalExecutor() {
        given().contentType(ContentType.JSON)
                .body("{}")
                .when()
                .post("/simple_tx")
                .then()
                .statusCode(201);
    }
}
