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

import org.kie.kogito.services.uow.TransactionalUnitOfWorkExecutor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;

@Component
public class RetryExecutorImpl implements TransactionalUnitOfWorkExecutor.RetryExecutor {

    /** Name of the resilience4j instance, configured with resilience4j.retry.instances.kogitoUnitOfWork.* */
    public static final String RETRY_INSTANCE_NAME = "kogitoUnitOfWork";

    private final Retry retry;

    @Autowired
    public RetryExecutorImpl(RetryRegistry retryRegistry) {
        this.retry = retryRegistry.retry(RETRY_INSTANCE_NAME);
    }

    @Override
    public <T> T retry(TransactionalUnitOfWorkExecutor.RetryAttempt<T> attempt) {
        return retry.executeSupplier(attempt::run);
    }
}
