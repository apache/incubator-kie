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
package org.kie.kogito.app.jobs.quarkus.it;

import org.junit.jupiter.api.Test;
import org.kie.kogito.services.uow.TransactionalUnitOfWorkExecutor;
import org.kie.kogito.testcontainers.quarkus.PostgreSqlQuarkusTestResource;
import org.kie.kogito.uow.UnitOfWorkExecutor;

import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;

import jakarta.inject.Inject;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The add-on must not replace the unit of work executor provided by the platform. This one is a {@code @QuarkusTest}
 * and not an integration test, to be able to inject the executor of the running application.
 */
@QuarkusTest
@QuarkusTestResource(PostgreSqlQuarkusTestResource.Conditional.class)
class PlatformExecutorIT {

    @Inject
    UnitOfWorkExecutor executor;

    @Test
    void platformExecutorIsNotReplacedByTheAddon() {
        // Given: this module generates the transaction boundary
        // Then: the executor in the application is still the platform one, not one provided by the add-on
        assertThat(executor).isInstanceOf(TransactionalUnitOfWorkExecutor.class);
    }
}
