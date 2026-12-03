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

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Types a {@link VariableMigrationAction#CONVERT} rule can convert a variable to.
 */
public enum VariableMigrationType {

    @JsonProperty("string")
    STRING(String.class),

    @JsonProperty("integer")
    INTEGER(Integer.class),

    @JsonProperty("long")
    LONG(Long.class),

    @JsonProperty("float")
    FLOAT(Float.class),

    @JsonProperty("double")
    DOUBLE(Double.class),

    @JsonProperty("bigdecimal")
    BIGDECIMAL(BigDecimal.class),

    @JsonProperty("boolean")
    BOOLEAN(Boolean.class);

    private final Class<?> javaType;

    VariableMigrationType(Class<?> javaType) {
        this.javaType = javaType;
    }

    public Class<?> getJavaType() {
        return javaType;
    }
}
