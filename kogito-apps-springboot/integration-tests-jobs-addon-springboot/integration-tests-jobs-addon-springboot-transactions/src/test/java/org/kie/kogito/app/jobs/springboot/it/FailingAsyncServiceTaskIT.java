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
 * A process failing in an asynchronous service task.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, classes = KogitoSpringBootApplication.class)
@ContextConfiguration(initializers = PostgreSqlSpringBootTestResource.class)
class FailingAsyncServiceTaskIT extends AbstractEmbeddedJobsIT {

    @Test
    void failingAsyncProcessEndsInErrorAfterTheRetries() {
        // Given: FailingAsyncServiceTask has a service task that always throws
        // When: the process is started
        String processInstanceId = startProcess("FailingAsyncServiceTask");

        // Then: once the retries are exhausted the process instance ends in ERROR
        await().atMost(TIMEOUT).pollInterval(POLL_INTERVAL).untilAsserted(
                () -> assertThat(processState(processInstanceId)).isEqualTo("ERROR"));

        // And: its failed job ends in ERROR and no job is left waiting to run (the async task itself
        // also has a job, which was EXECUTED, hence "contains" and not "containsOnly")
        await().atMost(TIMEOUT).pollInterval(POLL_INTERVAL).untilAsserted(
                () -> assertThat(jobStatuses(processInstanceId)).contains("ERROR").doesNotContain("SCHEDULED", "RETRY"));

        // And: the failed job was retried exactly kogito.jobs-service.maxNumberOfRetries (3) times: 4 executions in total
        assertThat(jobRetries(processInstanceId, "ERROR")).containsExactly(3);
    }
}
