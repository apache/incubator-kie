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
package org.kie.kogito.process.impl;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kie.kogito.Application;
import org.kie.kogito.MapOutput;
import org.kie.kogito.MappableToModel;
import org.kie.kogito.Model;
import org.kie.kogito.config.ConfigBean;
import org.kie.kogito.internal.process.workitem.Policy;
import org.kie.kogito.internal.process.workitem.WorkItemNotFoundException;
import org.kie.kogito.process.Process;
import org.kie.kogito.process.ProcessInstance;
import org.kie.kogito.process.ProcessInstanceReadMode;
import org.kie.kogito.process.ProcessInstances;
import org.kie.kogito.process.WorkItem;
import org.kie.kogito.services.uow.DefaultUnitOfWorkExecutor;
import org.kie.kogito.uow.UnitOfWork;
import org.kie.kogito.uow.UnitOfWorkManager;
import org.kie.kogito.uow.WorkUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies that a missing work item (e.g. already completed) is reported as "not found"
 * (empty result) instead of leaking a {@link WorkItemNotFoundException} as an internal error.
 */
class ProcessServiceImplWorkItemTest {

    private static final String PROCESS_INSTANCE_ID = "pi-1";
    private static final String WORK_ITEM_ID = "wi-1";

    private ProcessServiceImpl processService;
    private Process<TestModel> process;
    private ProcessInstances<TestModel> processInstances;
    private ProcessInstance<TestModel> processInstance;
    private Policy policy;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        Application application = mock(Application.class);
        process = mock(Process.class);
        processInstances = mock(ProcessInstances.class);
        processInstance = mock(ProcessInstance.class);
        policy = mock(Policy.class);
        UnitOfWorkManager unitOfWorkManager = mock(UnitOfWorkManager.class);
        ConfigBean configBean = mock(ConfigBean.class);

        when(application.unitOfWorkManager()).thenReturn(unitOfWorkManager);
        when(application.unitOfWorkExecutor()).thenReturn(new DefaultUnitOfWorkExecutor(unitOfWorkManager));
        when(application.config()).thenReturn(mock(org.kie.kogito.Config.class));
        when(application.config().get(ConfigBean.class)).thenReturn(configBean);
        when(configBean.processInstanceLimit()).thenReturn((short) 100);
        when(process.instances()).thenReturn(processInstances);

        UnitOfWork unitOfWork = mock(UnitOfWork.class);
        when(unitOfWorkManager.newUnitOfWork()).thenReturn(unitOfWork);
        when(unitOfWorkManager.currentUnitOfWork()).thenReturn(unitOfWork);
        doAnswer(invocation -> {
            invocation.<WorkUnit<?>> getArgument(0).perform();
            return null;
        }).when(unitOfWork).intercept(any());

        processService = new ProcessServiceImpl(application);
    }

    @Test
    void transitionWorkItemReturnsEmptyWhenWorkItemDoesNotExist() {
        when(processInstances.findById(PROCESS_INSTANCE_ID)).thenReturn(Optional.of(processInstance));
        when(processInstance.workItem(eq(WORK_ITEM_ID), any(Policy[].class)))
                .thenThrow(new WorkItemNotFoundException("not found", WORK_ITEM_ID));

        Optional<TestModel> result = processService.transitionWorkItem(process, PROCESS_INSTANCE_ID, WORK_ITEM_ID, "complete", policy, mock(MapOutput.class));

        assertThat(result).isEmpty();
        verify(processInstance, never()).transitionWorkItem(any(), any());
    }

    @Test
    void transitionWorkItemReturnsEmptyWhenWorkItemIsCompletedConcurrently() {
        when(processInstances.findById(PROCESS_INSTANCE_ID)).thenReturn(Optional.of(processInstance));
        when(processInstance.workItem(eq(WORK_ITEM_ID), any(Policy[].class))).thenReturn(mock(WorkItem.class));
        doThrow(new WorkItemNotFoundException(WORK_ITEM_ID)).when(processInstance).transitionWorkItem(eq(WORK_ITEM_ID), any());

        Optional<TestModel> result = processService.transitionWorkItem(process, PROCESS_INSTANCE_ID, WORK_ITEM_ID, "complete", policy, mock(MapOutput.class));

        assertThat(result).isEmpty();
    }

    @Test
    void transitionWorkItemPropagatesNotFoundForAnotherWorkItem() {
        when(processInstances.findById(PROCESS_INSTANCE_ID)).thenReturn(Optional.of(processInstance));
        when(processInstance.workItem(eq(WORK_ITEM_ID), any(Policy[].class))).thenReturn(mock(WorkItem.class));
        doThrow(new WorkItemNotFoundException("other-wi")).when(processInstance).transitionWorkItem(eq(WORK_ITEM_ID), any());

        MapOutput output = mock(MapOutput.class);

        assertThatThrownBy(() -> processService.transitionWorkItem(process, PROCESS_INSTANCE_ID, WORK_ITEM_ID, "complete", policy, output))
                .isInstanceOf(WorkItemNotFoundException.class);
    }

    @Test
    void getWorkItemReturnsEmptyWhenWorkItemDoesNotExist() {
        when(processInstances.findById(PROCESS_INSTANCE_ID, ProcessInstanceReadMode.READ_ONLY)).thenReturn(Optional.of(processInstance));
        when(processInstance.workItem(eq(WORK_ITEM_ID), any(Policy[].class)))
                .thenThrow(new WorkItemNotFoundException("not found", WORK_ITEM_ID));

        Optional<String> result = processService.getWorkItem(process, PROCESS_INSTANCE_ID, WORK_ITEM_ID, policy, wi -> "mapped");

        assertThat(result).isEmpty();
    }

    static class TestModel implements MappableToModel<TestModel>, Model {
        @Override
        public TestModel toModel() {
            return this;
        }
    }
}
