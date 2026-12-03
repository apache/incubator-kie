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
package org.kie.kogito.usertask.impl;

import org.kie.kogito.jobs.JobsService;
import org.kie.kogito.usertask.UserTaskConfig;
import org.kie.kogito.services.jobs.impl.InMemoryJobContext;
import org.kie.kogito.services.jobs.impl.InMemoryJobService;
import org.kie.kogito.services.jobs.impl.InMemoryUserTaskJobExecutorFactory;
import org.kie.kogito.uow.UnitOfWorkManager;
import org.kie.kogito.usertask.impl.DefaultUserTasks;

public class UserTasks extends DefaultUserTasks {

    public UserTasks(Application application) {
        super(application);
        JobsService jobsService = application.config().get(UserTaskConfig.class).jobsService();
        UnitOfWorkManager unitOfWorkManager = application.config().get(UserTaskConfig.class).unitOfWorkManager();
        org.kie.kogito.uow.UnitOfWorkExecutor unitOfWorkExecutor = application.config().get(UserTaskConfig.class).unitOfWorkExecutor();
        if (jobsService instanceof InMemoryJobService) {
            InMemoryJobService inMemoryJobService = (InMemoryJobService) jobsService;
            InMemoryJobContext context = new InMemoryJobContext(null, unitOfWorkManager, unitOfWorkExecutor, null, this);
            inMemoryJobService.registerJobExecutorFactory(new InMemoryUserTaskJobExecutorFactory(context));
        }
    }

}