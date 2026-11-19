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

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.kie.kogito.KogitoSpringBootApplication;
import org.kie.kogito.testcontainers.springboot.PostgreSqlSpringBootTestResource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * A boundary timer attached to a user task: it fires when the task is not completed in time, and it is cancelled when the task is completed.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, classes = KogitoSpringBootApplication.class)
@ContextConfiguration(initializers = PostgreSqlSpringBootTestResource.class)
class BoundaryTimerUserTaskIT extends AbstractEmbeddedJobsIT {

    @Test
    void boundaryTimerFiresWhenTheUserTaskIsNotCompleted() {
        // Given: BoundaryTimerUserTask waits on a user task that has a 1 second boundary timer, and nobody completes the task
        String processInstanceId = startProcess("BoundaryTimerUserTask");

        // When: the timer fires, the add-on cancels the user task and follows the boundary event
        // Then: the process instance completes
        await().atMost(TIMEOUT).pollInterval(POLL_INTERVAL).untilAsserted(
                () -> assertThat(processState(processInstanceId)).isEqualTo("COMPLETED"));

        // And: it went through the "timed out" end event, not through the "completed" one
        assertThat(nodeNames(processInstanceId)).contains("User task timed out").doesNotContain("User task completed");

        // And: the timer job was executed, not cancelled
        assertThat(jobStatuses(processInstanceId)).containsOnly("EXECUTED");
    }

    @Test
    void boundaryTimerIsCancelledWhenTheUserTaskIsCompleted() {
        // Given: BoundaryTimerLongUserTask waits on a user task that has a 60 seconds boundary timer, so its job is SCHEDULED
        String processInstanceId = startProcess("BoundaryTimerLongUserTask");
        await().atMost(TIMEOUT).pollInterval(POLL_INTERVAL).untilAsserted(
                () -> assertThat(jobStatuses(processInstanceId)).containsOnly("SCHEDULED"));

        // When: the user task is completed before the timer fires, through the user tasks REST API
        String userTaskId = given().accept("application/json")
                .queryParam("user", "jdoe").queryParam("group", "users")
                .queryParam("processInstanceId", processInstanceId)
                .get("/usertasks/instance")
                .then().statusCode(200)
                .extract().path("[0].id");
        given().contentType("application/json").accept("application/json")
                .queryParam("user", "jdoe").queryParam("group", "users")
                .body(Map.of("transitionId", "complete", "data", Map.of()))
                .post("/usertasks/instance/" + userTaskId + "/transition")
                .then().statusCode(200);

        // Then: the process instance completes
        await().atMost(TIMEOUT).pollInterval(POLL_INTERVAL).untilAsserted(
                () -> assertThat(processState(processInstanceId)).isEqualTo("COMPLETED"));

        // And: it went through the "completed" end event, not through the "timed out" one
        assertThat(nodeNames(processInstanceId)).contains("User task completed").doesNotContain("User task timed out");

        // And: the user task is completed
        assertThat(userTaskStates(processInstanceId)).containsExactly("Completed");

        // And: the boundary timer job was cancelled, it never ran
        await().atMost(TIMEOUT).pollInterval(POLL_INTERVAL).untilAsserted(
                () -> assertThat(jobStatuses(processInstanceId)).containsOnly("CANCELED"));
    }
}
