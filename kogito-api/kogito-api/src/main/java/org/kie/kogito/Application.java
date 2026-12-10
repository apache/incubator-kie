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
package org.kie.kogito;

import org.kie.kogito.uow.UnitOfWorkExecutor;
import org.kie.kogito.uow.UnitOfWorkManager;

/**
 * Entry point for accessing business automation components
 * such as processes, rules, decisions, etc.
 * <p>
 * It should be considered as singleton kind of object that can be safely
 * used across entire application.
 */
public interface Application {

    /**
     * Returns configuration of the application
     * 
     * @return current configuration
     */
    Config config();

    /**
     * Returns the desired KogitoEngine impl or null if not found
     * 
     * @param clazz of the desired KogitoEngine
     * @return
     */

    <T extends KogitoEngine> T get(Class<T> clazz);

    /**
     * Returns unit of work manager that allows to control execution within the application
     * 
     * @return non null unit of work manager
     */
    UnitOfWorkManager unitOfWorkManager();

    /**
     * Returns the executor every state mutating operation of the application must go through.
     * The executor decides transaction and retry, callers do not choose a policy.
     *
     * @return non null unit of work executor
     */
    UnitOfWorkExecutor unitOfWorkExecutor();
}
