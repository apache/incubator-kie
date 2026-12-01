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

import org.kie.kogito.uow.UnitOfWorkManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Facade kept for external callers.
 * <p>
 * It delegates to the {@link org.kie.kogito.uow.UnitOfWorkExecutor} registered through {@link #set}, which the
 * generated {@code UnitOfWorkExecutorInitializer} does at startup with the executor configured for the application
 * (transaction and retry policy included). When none was registered, for instance when transactions are disabled,
 * it runs a plain unit of work through {@link DefaultUnitOfWorkExecutor} with the given {@link UnitOfWorkManager}.
 * <p>
 * The registered executor is bound to the application's own {@link UnitOfWorkManager}, so the manager passed to
 * {@link #executeInUnitOfWork} is only used by the fallback.
 *
 * @deprecated for removal. Use {@link org.kie.kogito.uow.UnitOfWorkExecutor} obtained from the application:
 *             {@code application.unitOfWorkExecutor().execute(supplier)}.
 */
@Deprecated(forRemoval = true)
public final class UnitOfWorkExecutor {

    private static final Logger LOGGER = LoggerFactory.getLogger(UnitOfWorkExecutor.class);

    private static volatile org.kie.kogito.uow.UnitOfWorkExecutor executor;

    private UnitOfWorkExecutor() {
    }

    public static void set(org.kie.kogito.uow.UnitOfWorkExecutor executor) {
        UnitOfWorkExecutor.executor = executor;
    }

    public static <T> T executeInUnitOfWork(UnitOfWorkManager uowManager, Supplier<T> supplier) {
        LOGGER.warn("UnitOfWorkExecutor.executeInUnitOfWork is deprecated for removal. "
                + "Use application.unitOfWorkExecutor().execute(...) instead.");
        org.kie.kogito.uow.UnitOfWorkExecutor configured = executor;
        return (configured != null ? configured : new DefaultUnitOfWorkExecutor(uowManager)).execute(supplier);
    }
}
