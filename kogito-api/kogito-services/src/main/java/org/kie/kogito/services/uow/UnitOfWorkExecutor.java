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

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import org.kie.kogito.uow.UnitOfWorkManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Facade kept for external callers.
 * <p>
 * <b>Behavior change:</b> this facade no longer delegates to the executor configured for the application.
 * It receives only a {@link UnitOfWorkManager}, which has no access to that executor, so it always runs a
 * plain unit of work through {@link DefaultUnitOfWorkExecutor}:
 * <ul>
 * <li>no transaction is opened, even when the application runs on Quarkus or Spring Boot with transactions
 * enabled; work is only transactional if the caller already holds a transaction;</li>
 * <li>no retry on optimistic locking failures;</li>
 * <li>a {@code ProcessInstanceExecutionException} ends the unit of work (so the error state is persisted)
 * and is rethrown, whereas the former transaction aware executor aborted it.</li>
 * </ul>
 * Callers that relied on the previous implicit transaction and retry must migrate.
 *
 * @deprecated for removal. Use {@link org.kie.kogito.uow.UnitOfWorkExecutor} obtained from the application:
 *             {@code application.unitOfWorkExecutor().execute(supplier)}. That executor applies the
 *             transaction and retry policy configured for the application.
 */
@Deprecated(forRemoval = true)
public final class UnitOfWorkExecutor {

    private static final Logger LOGGER = LoggerFactory.getLogger(UnitOfWorkExecutor.class);

    private static final AtomicBoolean WARNED = new AtomicBoolean();

    private UnitOfWorkExecutor() {
    }

    public static <T> T executeInUnitOfWork(UnitOfWorkManager uowManager, Supplier<T> supplier) {
        if (WARNED.compareAndSet(false, true)) {
            LOGGER.warn("UnitOfWorkExecutor.executeInUnitOfWork is deprecated for removal and runs the work WITHOUT transaction or retry. "
                    + "Use application.unitOfWorkExecutor().execute(...) instead.");
        }
        return new DefaultUnitOfWorkExecutor(uowManager).execute(supplier);
    }
}
