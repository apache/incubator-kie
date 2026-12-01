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
package org.kie.kogito.codegen.test;

/**
 * Referenced by name from workitem/DuplicateWorkItemWithSharedTaskNameInput.bpmn.
 * Code generation only reflects on log(String, String); it is never invoked.
 */
public class LogVariableServiceTask {

    public void log(String taskName, String message) {
        System.out.println("The task name is: " + taskName);
        System.out.println("The message is: " + message);
    }
}
