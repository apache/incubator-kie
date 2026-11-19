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
package org.kie.kogito.app.jobs.springboot.it;

import org.junit.jupiter.api.Test;
import org.kie.kogito.KogitoSpringBootApplication;
import org.kie.kogito.testcontainers.springboot.PostgreSqlSpringBootTestResource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * A timer catch event continues a running process instance when its timer fires.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, classes = KogitoSpringBootApplication.class)
@ContextConfiguration(initializers = PostgreSqlSpringBootTestResource.class)
class TimerCatchIT extends AbstractEmbeddedJobsIT {

    @Test
    void timerCatchEventContinuesTheProcessInstance() {
        // Given: TimerCatch waits on a short timer catch event once it is started
        String processInstanceId = startProcess("TimerCatch");

        // When: the timer fires, the add-on resumes the process instance
        // Then: the process instance completes
        await().atMost(TIMEOUT).pollInterval(POLL_INTERVAL).untilAsserted(
                () -> assertThat(processState(processInstanceId)).isEqualTo("COMPLETED"));

        // And: the only job it had, the timer, was executed
        await().atMost(TIMEOUT).pollInterval(POLL_INTERVAL).untilAsserted(
                () -> assertThat(jobStatuses(processInstanceId)).containsOnly("EXECUTED"));
    }
}
