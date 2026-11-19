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
package org.kie.kogito.app.jobs.integrations;

import org.kie.kogito.app.jobs.api.JobExecutor;
import org.kie.kogito.app.jobs.impl.JobDetailsHelper;
import org.kie.kogito.jobs.descriptors.ProcessJobDescription;
import org.kie.kogito.jobs.service.model.JobDetails;
import org.kie.kogito.process.Process;
import org.kie.kogito.process.ProcessInstance;
import org.kie.kogito.process.Processes;
import org.kie.kogito.uow.UnitOfWorkExecutor;

public class ProcessJobExecutor implements JobExecutor {
    public static final String SIGNAL = "timerTriggered";

    private Processes processes;

    private final UnitOfWorkExecutor executor;

    public ProcessJobExecutor(Processes processes, UnitOfWorkExecutor executor) {
        this.processes = processes;
        this.executor = executor;
    }

    @Override
    public boolean accept(JobDetails jobDetails) {
        return JobDetailsHelper.extractJobDescription(jobDetails) instanceof ProcessJobDescription processJobDescription && processes.processIds().contains(processJobDescription.processId());
    }

    @Override
    public void execute(JobDetails jobDetails) {
        ProcessJobDescription processJobDescription = (ProcessJobDescription) JobDetailsHelper.extractJobDescription(jobDetails);

        executor.execute(() -> {
            Process processDefinition = processes.processById(processJobDescription.processId());
            if (processDefinition == null) {
                return null;
            }
            ProcessInstance pi = processDefinition.createInstance(processDefinition.createModel());
            pi.start("timer", null);
            return null;
        });
    }

}
