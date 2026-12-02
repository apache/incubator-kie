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
 * A job that fails 3 times and succeeds on the next retry lets the process continue.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, classes = KogitoSpringBootApplication.class)
@ContextConfiguration(initializers = PostgreSqlSpringBootTestResource.class)
class JobSucceedsAfterRetriesIT extends AbstractEmbeddedJobsIT {

    @Test
    void jobSucceedsAfterThreeRetriesAndTheProcessContinues() {
        // Given: FailsThreeTimesThenSucceedsServiceTask waits on a user task with a 1 second boundary timer, nobody completes the task, and the
        // service task that follows the timer fails its first 3 calls (FailsThreeTimesThenSucceedsService.FAILURES) and succeeds on the 4th
        String processInstanceId = startProcess("FailsThreeTimesThenSucceedsServiceTask");

        // When: the timer fires and its job runs the service task, which fails and is retried
        // Then: on the 4th execution the service task succeeds and the process instance completes
        await().atMost(TIMEOUT).pollInterval(POLL_INTERVAL).untilAsserted(
                () -> assertThat(processState(processInstanceId)).isEqualTo("COMPLETED"));
        assertThat(nodeNames(processInstanceId)).contains("Fails Three Times Then Succeeds Service Task");

        // And: the job ends EXECUTED, after exactly 3 retries
        await().atMost(TIMEOUT).pollInterval(POLL_INTERVAL).untilAsserted(
                () -> assertThat(jobRetries(processInstanceId, "EXECUTED")).containsExactly(3));
        await().atMost(TIMEOUT).pollInterval(POLL_INTERVAL).untilAsserted(
                () -> assertThat(jobStatuses(processInstanceId)).containsOnly("EXECUTED"));
    }
}
