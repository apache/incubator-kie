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
package org.drools.ruleunits.impl;

import org.drools.ruleunits.api.RuleUnitProvider;
import org.drools.ruleunits.api.RuleUnitInstance;
import org.drools.ruleunits.impl.domain.Address;
import org.drools.ruleunits.impl.domain.Person;
import org.junit.jupiter.api.Test;
import org.kie.api.runtime.rule.QueryResults;

import static org.assertj.core.api.Assertions.assertThat;

public class OOPathTest {

    @Test
    public void testOOPathAfterNot() {
        OOPathTestUnit unit = new OOPathTestUnit();
        unit.getStrings().add("Hello World");

        RuleUnitInstance<OOPathTestUnit> unitInstance = RuleUnitProvider.get().createRuleUnitInstance(unit);
        assertThat(unitInstance.fire()).isEqualTo(1);
        assertThat(unit.getResults().contains("it worked!")).isTrue();
    }

    @Test
    public void testBoundVariableInOOPath() {
        final OOPathTestUnit unit = new OOPathTestUnit();
        unit.getPersons().add(createPerson("Mario", 45, "Milano"));
        unit.getPersons().add(createPerson("Luca", 32, "Roma"));
        unit.getPersons().add(createPerson("Sofia", 10, "Milano"));

        try (RuleUnitInstance<OOPathTestUnit> unitInstance = RuleUnitProvider.get().createRuleUnitInstance(unit)) {
            assertThat(unitInstance.fire()).isEqualTo(1);
            assertThat(unit.getResults()).containsExactly("Mario");
        }
    }

    @Test
    public void testBoundVariableInOOPathQuery() {
        final OOPathTestUnit unit = new OOPathTestUnit();
        unit.getPersons().add(createPerson("Mario", 45, "Milano"));
        unit.getPersons().add(createPerson("Luca", 32, "Roma"));

        try (RuleUnitInstance<OOPathTestUnit> unitInstance = RuleUnitProvider.get().createRuleUnitInstance(unit)) {
            final QueryResults results = unitInstance.executeQuery("FindPersonsInMilano");
            assertThat(results).extracting(row -> ((Person) row.get("$person")).getName()).containsExactly("Mario");
        }
    }

    @Test
    public void testBoundVariableInOOPathInsideExistsAndNot() {
        final OOPathScopeTestUnit unit = new OOPathScopeTestUnit();
        unit.getPersons().add(createPerson("Mario", 45, "Milano"));
        unit.getPersons().add(createPerson("Sofia", 10, "Napoli"));

        try (RuleUnitInstance<OOPathScopeTestUnit> unitInstance = RuleUnitProvider.get().createRuleUnitInstance(unit)) {
            assertThat(unitInstance.fire()).isEqualTo(2);
            assertThat(unit.getResults()).containsExactlyInAnyOrder("exists", "not");
        }
    }

    @Test
    public void testBoundVariableInOOPathInsideExistsAndNotNoMatch() {
        final OOPathScopeTestUnit unit = new OOPathScopeTestUnit();
        unit.getPersons().add(createPerson("Luca", 32, "Napoli"));
        unit.getPersons().add(createPerson("Sofia", 10, "Milano"));

        try (RuleUnitInstance<OOPathScopeTestUnit> unitInstance = RuleUnitProvider.get().createRuleUnitInstance(unit)) {
            assertThat(unitInstance.fire()).isZero();
            assertThat(unit.getResults()).isEmpty();
        }
    }

    private static Person createPerson(final String name, final int age, final String city) {
        final Person person = new Person(name, age);
        person.getAddresses().add(new Address(city));
        return person;
    }
}
