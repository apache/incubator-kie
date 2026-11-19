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
import org.kie.kogito.uow.UnitOfWorkExecutor;
import org.kie.kogito.uow.UnitOfWorkManager;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class TransactionalUnitOfWorkExecutorProducer {

    /**
     * The retry executor is only generated when fault tolerance is enabled.
     */
    @Bean
    public UnitOfWorkExecutor unitOfWorkExecutor(UnitOfWorkManager uowm,
            TransactionalUnitOfWorkExecutor.TransactionBoundary transaction,
            ObjectProvider<TransactionalUnitOfWorkExecutor.RetryExecutor> retry) {
        return new TransactionalUnitOfWorkExecutor(uowm, transaction, retry.getIfAvailable());
    }
}
