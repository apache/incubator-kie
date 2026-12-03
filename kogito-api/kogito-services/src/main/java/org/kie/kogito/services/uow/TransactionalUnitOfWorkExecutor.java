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

import java.util.function.Supplier;

import org.kie.kogito.uow.UnitOfWork;
import org.kie.kogito.uow.UnitOfWorkExecutor;
import org.kie.kogito.uow.UnitOfWorkManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs every attempt of a unit of work in its own transaction. The transaction is opened outside the unit
 * of work, so {@code uow.end()} runs inside it and the commit follows. When a transaction is already active
 * the executor joins it and never retries, because an outer frame owns the transaction and the lock.
 * <p>
 * The framework specific parts are provided by generated beans: a {@link TransactionBoundary} and, when fault
 * tolerance is enabled, a {@link RetryExecutor}.
 */
public class TransactionalUnitOfWorkExecutor implements UnitOfWorkExecutor {

    private static final Logger LOGGER = LoggerFactory.getLogger(TransactionalUnitOfWorkExecutor.class);

    /**
     * Framework specific transaction wrapper, implemented by generated beans.
     */
    public interface TransactionBoundary {

        /**
         * @return true if a transaction is active on the current thread
         */
        boolean isActive();

        /**
         * Runs the action in a new transaction, committed when the action returns and rolled back when it fails.
         * Runtime exceptions thrown by the action are rethrown as they are.
         */
        <T> T requiringNew(Supplier<T> action);
    }

    /**
     * One attempt of the unit of work, handed to the {@link RetryExecutor}. The retry invokes {@link #run()} once per
     * attempt. The attempts are numbered and logged here, since the fault tolerance libraries do not expose the
     * attempt number. It relies on the retry being synchronous on the caller thread, so the number needs no
     * synchronization.
     */
    public static final class RetryAttempt<T> {

        private final Supplier<T> action;
        private int number = 0;

        private RetryAttempt(Supplier<T> action) {
            this.action = action;
        }

        /**
         * @param action runs one attempt, in its own new transaction
         * @return a new attempt, to be created for every execution and not shared
         */
        public static <T> RetryAttempt<T> of(Supplier<T> action) {
            return new RetryAttempt<>(action);
        }

        /**
         * Runs the action, once per call.
         */
        public T run() {
            number++;
            if (number > 1) {
                LOGGER.debug("Retrying the unit of work, attempt {}", number);
            }
            try {
                return action.get();
            } catch (RuntimeException e) {
                LOGGER.debug("Attempt {} of the unit of work failed, its transaction is rolled back: {}", number, e.toString());
                throw e;
            }
        }
    }

    /**
     * Framework neutral view of the fault tolerance retry, implemented by generated beans.
     * The retry MUST be synchronous on the caller thread and MUST rethrow the original exception when exhausted.
     */
    public interface RetryExecutor {

        <T> T retry(RetryAttempt<T> attempt);
    }

    private final UnitOfWorkManager uowManager;
    private final TransactionBoundary transaction;
    private final RetryExecutor retryExecutor;

    /**
     * @param retryExecutor optional: when null (fault tolerance disabled) a single new transaction is used, without retry
     */
    public TransactionalUnitOfWorkExecutor(UnitOfWorkManager uowManager, TransactionBoundary transaction, RetryExecutor retryExecutor) {
        this.uowManager = uowManager;
        this.transaction = transaction;
        this.retryExecutor = retryExecutor;
    }

    @Override
    public <T> T execute(Supplier<T> supplier) {
        if (transaction.isActive()) {
            LOGGER.debug("A transaction is already active, joining it without retry");
            return runInUnitOfWork(supplier);
        }
        LOGGER.debug("No active transaction, running in a new one {} retry", retryExecutor == null ? "without" : "with");
        RetryAttempt<T> attempt = RetryAttempt.of(() -> transaction.requiringNew(() -> runInUnitOfWork(supplier)));
        return retryExecutor == null ? attempt.run() : retryExecutor.retry(attempt);
    }

    private <T> T runInUnitOfWork(Supplier<T> supplier) {
        UnitOfWork uow = uowManager.newUnitOfWork();
        try {
            uow.start();
            T result = supplier.get();
            uow.end();
            LOGGER.trace("Unit of work ended, the transaction is about to commit");
            return result;
        } catch (RuntimeException e) {
            uow.abort();
            throw e;
        }
    }
}
