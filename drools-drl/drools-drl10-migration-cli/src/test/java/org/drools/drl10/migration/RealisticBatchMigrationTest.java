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
package org.drools.drl10.migration;

import org.junit.jupiter.api.Test;

import static org.drools.drl10.migration.RewriteAssertions.assertRewrite;
import static org.drools.drl10.migration.RewriteAssertions.assertUnchanged;

class RealisticBatchMigrationTest {

    @Test
    void migratesFiveRulesWithPatternsAndRhsUntouched() {
        assertRewrite(new DrlMigration(),
                """
                rule R1
                agenda-group "customers"
                when
                    Person(name == "Mark" || == "Mario")
                    Address(city == "Boston")
                then
                    // RHS should not change
                    System.out.println(name == "Mark" || == "Mario");
                end

                rule R2
                agenda-group "orders"
                when
                    Person(addresses supersetOf $alice.addresses)
                    Order(total > 100 && status == "NEW")
                then
                    // RHS should not change
                    if (order.supersetOf($alice.addresses) && status == "NEW") { doSomething(); }
                end

                rule R3
                when
                    (Person() && Pet())
                    Car(model == "Civic" || == "Accord")
                then
                    // RHS should not change
                    boolean ok = (a && b) || (c && d);
                end

                rule R4
                when
                    Person(name == "Bob" || name == "Alice")
                    Account(balance > 1000 || == 500)
                then
                    // RHS should not change
                    if (balance > 1000 || balance == 500) { reward(); }
                end

                rule R5
                agenda-group "vip"
                when
                    Order(items subsetOf $catalog.items || == $vip.items)
                    Customer(score > 80 || < 60)
                then
                    // RHS should not change
                    log.info("subsetOf? {}", items subsetOf $catalog.items || == $vip.items);
                end
                """,
                """
                rule R1
                ruleflow-group "customers"
                when
                    Person(name == "Mark" || name == "Mario")
                    Address(city == "Boston")
                then
                    // RHS should not change
                    System.out.println(name == "Mark" || == "Mario");
                end

                rule R2
                ruleflow-group "orders"
                when
                    Person(addresses ##supersetOf $alice.addresses)
                    Order(total > 100 && status == "NEW")
                then
                    // RHS should not change
                    if (order.supersetOf($alice.addresses) && status == "NEW") { doSomething(); }
                end

                rule R3
                when
                    (Person() and Pet())
                    Car(model == "Civic" || model == "Accord")
                then
                    // RHS should not change
                    boolean ok = (a && b) || (c && d);
                end

                rule R4
                when
                    Person(name == "Bob" || name == "Alice")
                    Account(balance > 1000 || balance == 500)
                then
                    // RHS should not change
                    if (balance > 1000 || balance == 500) { reward(); }
                end

                rule R5
                ruleflow-group "vip"
                when
                    Order(items ##subsetOf $catalog.items || items == $vip.items)
                    Customer(score > 80 || score < 60)
                then
                    // RHS should not change
                    log.info("subsetOf? {}", items subsetOf $catalog.items || == $vip.items);
                end
                """);
    }
}
