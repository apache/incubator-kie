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
package org.kie.kogito.services.uow;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kie.kogito.uow.UnitOfWork;
import org.kie.kogito.uow.UnitOfWorkManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransactionalUnitOfWorkExecutorTest {

    private static final int MAX_ATTEMPTS = 3;

    private UnitOfWorkManager manager;
    private List<UnitOfWork> unitsOfWork;
    private FakeTransactionBoundary tx;
    private TransactionalUnitOfWorkExecutor executor;

    @BeforeEach
    void setUp() {
        manager = mock(UnitOfWorkManager.class);
        unitsOfWork = new ArrayList<>();
        when(manager.newUnitOfWork()).thenAnswer(i -> {
            UnitOfWork uow = mock(UnitOfWork.class);
            unitsOfWork.add(uow);
            return uow;
        });
        tx = new FakeTransactionBoundary();
        executor = new TransactionalUnitOfWorkExecutor(manager, tx, new TransactionalUnitOfWorkExecutor.RetryExecutor() {
            @Override
            public <T> T retry(TransactionalUnitOfWorkExecutor.RetryAttempt<T> attempt) {
                RuntimeException last = null;
                for (int i = 0; i < MAX_ATTEMPTS; i++) {
                    try {
                        return attempt.run();
                    } catch (RuntimeException e) {
                        last = e;
                    }
                }
                throw last;
            }
        });
    }

    @Test
    void successRunsOnceInOneNewTransaction() {
        assertThat(executor.execute(() -> "ok")).isEqualTo("ok");

        assertThat(tx.started).isEqualTo(1);
        assertThat(tx.committed).isEqualTo(1);
        assertThat(tx.rolledBack).isZero();
        verify(unitsOfWork.get(0)).start();
        verify(unitsOfWork.get(0)).end();
    }

    @Test
    void everyAttemptRunsInItsOwnTransactionAndUnitOfWork() {
        int[] calls = { 0 };

        String result = executor.execute(() -> {
            if (++calls[0] < MAX_ATTEMPTS) {
                throw new IllegalStateException("attempt " + calls[0]);
            }
            return "ok";
        });

        assertThat(result).isEqualTo("ok");
        assertThat(calls[0]).isEqualTo(MAX_ATTEMPTS);
        assertThat(tx.started).isEqualTo(MAX_ATTEMPTS);
        assertThat(tx.rolledBack).isEqualTo(MAX_ATTEMPTS - 1);
        assertThat(tx.committed).isEqualTo(1);
        assertThat(unitsOfWork).hasSize(MAX_ATTEMPTS);
        verify(unitsOfWork.get(0)).abort();
        verify(unitsOfWork.get(1)).abort();
        verify(unitsOfWork.get(2), never()).abort();
        verify(unitsOfWork.get(2)).end();
    }

    @Test
    void originalExceptionIsRethrownWhenRetriesAreExhausted() {
        IllegalStateException failure = new IllegalStateException("boom");

        assertThatThrownBy(() -> executor.execute(() -> {
            throw failure;
        })).isSameAs(failure);

        assertThat(tx.started).isEqualTo(MAX_ATTEMPTS);
        assertThat(tx.rolledBack).isEqualTo(MAX_ATTEMPTS);
        assertThat(tx.committed).isZero();
        unitsOfWork.forEach(uow -> verify(uow).abort());
    }

    @Test
    void commitFailureIsRetriedInANewTransaction() {
        tx.failCommits = 1;

        assertThat(executor.execute(() -> "ok")).isEqualTo("ok");

        assertThat(tx.started).isEqualTo(2);
        assertThat(tx.committed).isEqualTo(1);
        assertThat(unitsOfWork).hasSize(2);
    }

    @Test
    void joinsAnActiveTransactionWithoutRetry() {
        tx.active = true;
        int[] calls = { 0 };

        assertThatThrownBy(() -> executor.execute(() -> {
            calls[0]++;
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(calls[0]).isEqualTo(1);
        assertThat(tx.started).isZero();
        assertThat(unitsOfWork).hasSize(1);
        verify(unitsOfWork.get(0)).abort();
    }

    @Test
    void joinedExecutionUsesTheOuterTransaction() {
        tx.active = true;

        assertThat(executor.execute(() -> "ok")).isEqualTo("ok");

        assertThat(tx.started).isZero();
        verify(unitsOfWork.get(0), times(1)).end();
    }

    @Test
    void withoutRetryExecutorASingleTransactionIsUsed() {
        executor = new TransactionalUnitOfWorkExecutor(manager, tx, null);
        IllegalStateException failure = new IllegalStateException("boom");

        assertThatThrownBy(() -> executor.execute(() -> {
            throw failure;
        })).isSameAs(failure);

        assertThat(tx.started).isEqualTo(1);
        assertThat(tx.rolledBack).isEqualTo(1);
    }

    private static class FakeTransactionBoundary implements TransactionalUnitOfWorkExecutor.TransactionBoundary {

        boolean active;
        int failCommits;
        int started;
        int committed;
        int rolledBack;

        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public <T> T requiringNew(Supplier<T> action) {
            started++;
            active = true;
            try {
                T result = action.get();
                if (failCommits > 0) {
                    failCommits--;
                    rolledBack++;
                    throw new IllegalStateException("commit failed");
                }
                committed++;
                return result;
            } catch (RuntimeException e) {
                if (!"commit failed".equals(e.getMessage())) {
                    rolledBack++;
                }
                throw e;
            } finally {
                active = false;
            }
        }
    }
}
