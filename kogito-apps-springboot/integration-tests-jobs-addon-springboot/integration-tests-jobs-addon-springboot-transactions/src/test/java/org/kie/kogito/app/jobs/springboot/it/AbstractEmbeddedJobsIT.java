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

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.web.server.LocalServerPort;

import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;

import static io.restassured.RestAssured.given;
import static org.hamcrest.CoreMatchers.notNullValue;

/**
 * Plain helpers to start processes and to query the Data Index GraphQL endpoint. They contain no assertions: each test
 * states what it waits for and what it expects. The concrete classes start the application against a PostgreSQL
 * container, one scenario each. The same scenarios run in the module with the generated transaction boundary and in
 * the one without it.
 */
abstract class AbstractEmbeddedJobsIT {

    /** Upper bound for every wait on a job or process state change. */
    static final Duration TIMEOUT = Duration.ofSeconds(5);
    static final Duration POLL_INTERVAL = Duration.ofMillis(200);

    @LocalServerPort
    int port;

    @BeforeEach
    void setPort() {
        RestAssured.port = port;
        RestAssured.enableLoggingOfRequestAndResponseIfValidationFails();
    }

    /** Starts a new instance of the process through its REST endpoint and returns the process instance id. */
    String startProcess(String processId) {
        return given().contentType(ContentType.JSON).accept(ContentType.JSON)
                .body(Map.of())
                .post("/" + processId)
                .then().statusCode(201).body("id", notNullValue())
                .extract().path("id");
    }

    /** The ids of the instances of the process known by the Data Index; empty while there are none. */
    List<String> processInstanceIds(String processId) {
        List<String> ids = graphQL("{ ProcessInstances(where: { processId: { equal: \"" + processId + "\" } }) { id } }")
                .getList("data.ProcessInstances.id");
        return ids == null ? List.of() : ids;
    }

    /** The state (ACTIVE, COMPLETED, ABORTED, ERROR...) of the process instance in the Data Index; null while it is not there. */
    String processState(String processInstanceId) {
        List<String> states = graphQL("{ ProcessInstances(where: { id: { equal: \"" + processInstanceId + "\" } }) { state } }")
                .getList("data.ProcessInstances.state");
        return states == null || states.isEmpty() ? null : states.get(0);
    }

    /** The status (SCHEDULED, EXECUTED, RETRY, ERROR, CANCELED...) of every job of the process instance in the Data Index. */
    List<String> jobStatuses(String processInstanceId) {
        List<String> statuses = graphQL("{ Jobs(where: { processInstanceId: { equal: \"" + processInstanceId + "\" } }) { status } }")
                .getList("data.Jobs.status");
        return statuses == null ? List.of() : statuses;
    }

    /** The retries counter of every job of the process instance that is in the given status (SCHEDULED, EXECUTED, RETRY, ERROR, CANCELED...). */
    List<Integer> jobRetries(String processInstanceId, String status) {
        List<Map<String, Object>> jobs = graphQL("{ Jobs(where: { processInstanceId: { equal: \"" + processInstanceId + "\" } }) { status retries } }")
                .getList("data.Jobs");
        return jobs.stream()
                .filter(job -> status.equals(job.get("status")))
                .map(job -> (Integer) job.get("retries"))
                .toList();
    }

    /** The names of the nodes the process instance has gone through, as recorded by the Data Index. */
    List<String> nodeNames(String processInstanceId) {
        List<List<String>> names = graphQL("{ ProcessInstances(where: { id: { equal: \"" + processInstanceId + "\" } }) { nodes { name } } }")
                .getList("data.ProcessInstances.nodes.name");
        return names == null || names.isEmpty() ? List.of() : names.get(0);
    }

    /** The state of every user task of the process instance in the Data Index. */
    List<String> userTaskStates(String processInstanceId) {
        List<String> states = graphQL("{ UserTaskInstances(where: { processInstanceId: { equal: \"" + processInstanceId + "\" } }) { state } }")
                .getList("data.UserTaskInstances.state");
        return states == null ? List.of() : states;
    }

    /** The potential users of the user task of the process instance in the Data Index. */
    List<String> userTaskPotentialUsers(String processInstanceId) {
        List<List<String>> users = graphQL("{ UserTaskInstances(where: { processInstanceId: { equal: \"" + processInstanceId + "\" } }) { potentialUsers } }")
                .getList("data.UserTaskInstances.potentialUsers");
        return users == null || users.isEmpty() || users.get(0) == null ? List.of() : users.get(0);
    }

    private JsonPath graphQL(String query) {
        return given().contentType(ContentType.JSON).accept(ContentType.JSON)
                .body(Map.of("query", query))
                .post("/graphql")
                .then().statusCode(200)
                .extract().jsonPath();
    }
}
