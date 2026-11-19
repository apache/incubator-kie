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

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Aborting a process instance cancels its scheduled timer job, so the timer never touches the process again.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, classes = KogitoSpringBootApplication.class)
@ContextConfiguration(initializers = PostgreSqlSpringBootTestResource.class)
class CancelledTimerIT extends AbstractEmbeddedJobsIT {

    @Test
    void cancelledTimerNeverTouchesTheProcess() {
        // Given: TimerCatchLong waits on a long timer, so its job stays SCHEDULED
        String processInstanceId = startProcess("TimerCatchLong");
        await().atMost(TIMEOUT).pollInterval(POLL_INTERVAL).untilAsserted(
                () -> assertThat(jobStatuses(processInstanceId)).containsOnly("SCHEDULED"));

        // When: the process instance is aborted
        given().delete("/TimerCatchLong/" + processInstanceId).then().statusCode(200);

        // Then: its timer job is cancelled
        await().atMost(TIMEOUT).pollInterval(POLL_INTERVAL).untilAsserted(
                () -> assertThat(jobStatuses(processInstanceId)).containsOnly("CANCELED"));

        // And: the process instance stays aborted
        assertThat(processState(processInstanceId)).isEqualTo("ABORTED");
    }
}
