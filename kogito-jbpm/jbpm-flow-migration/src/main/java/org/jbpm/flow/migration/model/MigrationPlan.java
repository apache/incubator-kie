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

import java.util.Collections;
import java.util.List;
import java.util.Objects;

public class MigrationPlan {

    private String name;

    private ProcessInstanceMigrationPlan processMigrationPlan;

    private List<VariableMigrationPlan> variableMigrationPlan;

    public List<VariableMigrationPlan> getVariableMigrationPlan() {
        return variableMigrationPlan != null ? variableMigrationPlan : Collections.emptyList();
    }

    public void setVariableMigrationPlan(List<VariableMigrationPlan> variableMigrationPlan) {
        this.variableMigrationPlan = variableMigrationPlan;
    }

    /**
     * The variable rules to apply. The top level block is the documented place;
     * a block inside {@code processMigrationPlan} is still accepted.
     */
    public List<VariableMigrationPlan> variableRules() {
        if (!getVariableMigrationPlan().isEmpty() || processMigrationPlan == null) {
            return getVariableMigrationPlan();
        }
        return processMigrationPlan.getVariableMigrationPlan();
    }

    /**
     * @return true if variable rules are given both at the top level and inside {@code processMigrationPlan}
     */
    public boolean hasAmbiguousVariableRules() {
        return !getVariableMigrationPlan().isEmpty() && processMigrationPlan != null && !processMigrationPlan.getVariableMigrationPlan().isEmpty();
    }

    public ProcessInstanceMigrationPlan getProcessMigrationPlan() {
        return processMigrationPlan;
    }

    public void setProcessMigrationPlan(ProcessInstanceMigrationPlan processMigrationPlan) {
        this.processMigrationPlan = processMigrationPlan;
    }

    public ProcessDefinitionMigrationPlan getSource() {
        return this.processMigrationPlan.getSourceProcessDefinition();
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    @Override
    public String toString() {
        return "MigrationPlan [name=" + name + "]";
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, processMigrationPlan, variableMigrationPlan);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj)
            return true;
        if (obj == null)
            return false;
        if (getClass() != obj.getClass())
            return false;
        MigrationPlan other = (MigrationPlan) obj;
        return Objects.equals(name, other.name) && Objects.equals(processMigrationPlan, other.processMigrationPlan)
                && Objects.equals(variableMigrationPlan, other.variableMigrationPlan);
    }

}
