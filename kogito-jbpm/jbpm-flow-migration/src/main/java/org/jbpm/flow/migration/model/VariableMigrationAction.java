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
package org.jbpm.flow.migration.model;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Actions a variable migration rule can perform on a process instance being migrated.
 */
public enum VariableMigrationAction {

    /**
     * Copies the value of {@code from} into {@code to} and clears {@code from}.
     * Does nothing when {@code from} has no value.
     */
    @JsonProperty("rename")
    RENAME,

    /**
     * Sets {@code name} to {@code value} only when the variable has no value.
     */
    @JsonProperty("default")
    DEFAULT,

    /**
     * Clears {@code name} (sets it to {@code null}).
     */
    @JsonProperty("remove")
    REMOVE,

    /**
     * Converts the value of {@code name} to {@code toType}.
     * Does nothing when {@code name} has no value or already has that type.
     */
    @JsonProperty("convert")
    CONVERT
}
