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
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.kie.kogito.services.uow.DefaultUnitOfWorkExecutor;
import org.kie.kogito.services.uow.TransactionalUnitOfWorkExecutor;
import org.kie.kogito.services.uow.TransactionalUnitOfWorkExecutor.RetryExecutor;
import org.kie.kogito.services.uow.TransactionalUnitOfWorkExecutor.TransactionBoundary;
import org.kie.kogito.uow.UnitOfWorkExecutor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import io.restassured.http.ContentType;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Transactions are enabled and fault tolerance disabled at build time by this module: the executor bean must
 * be the transactional one, without retry, so a failing unit of work runs once in a single transaction.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, classes = KogitoSpringbootApplication.class)
class TransactionalUnitOfWorkExecutorWithoutRetryTest {

    private static final String FAILURE = "expected failure";

    @LocalServerPort
    int port;

    @Autowired
    UnitOfWorkExecutor executor;

    @Autowired
    ObjectProvider<TransactionBoundary> transactionBoundary;

    @Autowired
    ObjectProvider<RetryExecutor> retryExecutor;

    @Autowired
    PlatformTransactionManager transactionManager;

    @Test
    void transactionalExecutorWithoutRetryIsSelected() {
        assertThat(executor)
                .isInstanceOf(TransactionalUnitOfWorkExecutor.class)
                .isNotInstanceOf(DefaultUnitOfWorkExecutor.class);
        assertThat(transactionBoundary.getIfAvailable()).as("generated transaction boundary").isNotNull();
        assertThat(retryExecutor.getIfAvailable()).as("no retry executor is generated").isNull();
    }

    @Test
    void supplierRunsInATransaction() {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();

        Boolean active = executor.execute(TransactionSynchronizationManager::isActualTransactionActive);

        assertThat(active).isTrue();
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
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
    void failingSupplierRunsOnceAndIsRolledBack() {
        AtomicInteger attempts = new AtomicInteger();
        List<Integer> completions = new ArrayList<>();

        assertThatThrownBy(() -> executor.execute(() -> {
            attempts.incrementAndGet();
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    completions.add(status);
                }
            });
            throw new IllegalStateException(FAILURE);
        })).isInstanceOf(IllegalStateException.class).hasMessage(FAILURE);

        assertThat(attempts).as("without fault tolerance there is no retry").hasValue(1);
        assertThat(completions).containsExactly(TransactionSynchronization.STATUS_ROLLED_BACK);
    }

    @Test
    void processStartsThroughTheTransactionalExecutor() {
        given().port(port)
                .contentType(ContentType.JSON)
                .body("{}")
                .when()
                .post("/simple_tx")
                .then()
                .statusCode(201);
    }
}
