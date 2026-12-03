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
package org.kie.kogito.app.jobs.springboot;

import org.kie.kogito.app.jobs.api.JobExecutor;
import org.kie.kogito.app.jobs.integrations.ProcessInstanceJobExecutor;
import org.kie.kogito.app.jobs.integrations.ProcessJobExecutor;
import org.kie.kogito.app.jobs.integrations.UserTaskInstanceJobExecutor;
import org.kie.kogito.app.jobs.spi.JobContextFactory;
import org.kie.kogito.app.jobs.spi.JobStore;
import org.kie.kogito.app.jobs.spi.memory.MemoryJobContextFactory;
import org.kie.kogito.app.jobs.spi.memory.MemoryJobStore;
import org.kie.kogito.process.Processes;
import org.kie.kogito.uow.UnitOfWorkExecutor;
import org.kie.kogito.usertask.UserTasks;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;

@SpringBootConfiguration
@EnableAutoConfiguration
@ComponentScan
public class SpringbootJobServiceConfiguration {

    @Bean
    @ConditionalOnMissingBean(JobStore.class)
    public JobStore produceDefaulJobStore() {
        return new MemoryJobStore();
    }

    @Bean
    @ConditionalOnMissingBean(JobContextFactory.class)
    public JobContextFactory produceDefaulJobContextFactory() {
        return new MemoryJobContextFactory();
    }

    @Bean
    @ConditionalOnBean({ Processes.class, UnitOfWorkExecutor.class })
    public JobExecutor produceProcessJobExecutor(Processes processes, UnitOfWorkExecutor unitOfWorkExecutor) {
        return new ProcessJobExecutor(processes, unitOfWorkExecutor);
    }

    @Bean
    @ConditionalOnBean({ Processes.class, UnitOfWorkExecutor.class })
    public JobExecutor produceProcessInstanceJobExecutor(Processes processes, UnitOfWorkExecutor unitOfWorkExecutor) {
        return new ProcessInstanceJobExecutor(processes, unitOfWorkExecutor);
    }

    @Bean
    @ConditionalOnBean({ UserTasks.class, UnitOfWorkExecutor.class })
    public JobExecutor produceUserTaskInstanceJobExecutor(UserTasks userTasks, UnitOfWorkExecutor unitOfWorkExecutor) {
        return new UserTaskInstanceJobExecutor(userTasks, unitOfWorkExecutor);
    }

}
