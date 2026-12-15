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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.drools.drl10.migration.RewriteAssertions.assertRewrite;
import static org.drools.drl10.migration.RewriteAssertions.assertUnchanged;

class DrlRewritersTest {

    @Test
    void halfConstraintFilled() {
        assertRewrite(new HalfConstraintRewriter(),
                """
                rule R
                when
                    Person(name == "Mark" || == "Mario")
                then
                end
                """,
                """
                rule R
                when
                    Person(name == "Mark" || name == "Mario")
                then
                end
                """);
    }

    @Test
    void halfConstraintComplex() {
        assertRewrite(new HalfConstraintRewriter(),
                """
                rule R
                when
                    Person(name == "Mark" || == "Mario" || == "John",
                           age > 30 || < 20)
                then
                end
                """,
                """
                rule R
                when
                    Person(name == "Mark" || name == "Mario" || name == "John",
                           age > 30 || age < 20)
                then
                end
                """);
    }

    @Test
    void halfConstraintNotTouchedWhenExplicit() {
        assertUnchanged(new HalfConstraintRewriter(),
                """
                rule R
                when
                    Person(name == "Mark" || name == "Mario")
                then
                end
                """);
    }

    @Test
    void prefixesCustomOperator() {
        assertRewrite(new PrefixCustomOperatorRewriter(),
                """
                rule R
                when
                    Person(addresses supersetOf $alice.addresses)
                then
                end
                """,
                """
                rule R
                when
                    Person(addresses ##supersetOf $alice.addresses)
                then
                end
                """);
    }

    @Test
    void prefixesNegativeCustomOperator() {
        assertRewrite(new PrefixCustomOperatorRewriter(),
                """
                rule R
                when
                    Person(addresses not supersetOf $alice.addresses)
                then
                end
                """,
                """
                rule R
                when
                    Person(addresses not ##supersetOf $alice.addresses)
                then
                end
                """);
    }

    @Test
    void prefixesCustomOperatorComplex() {
        assertRewrite(new PrefixCustomOperatorRewriter(),
                """
                rule R
                when
                    Person(addresses supersetOf $alice.addresses,
                           orders not subsetOf $bob.orders)
                then
                end
                """,
                """
                rule R
                when
                    Person(addresses ##supersetOf $alice.addresses,
                           orders not ##subsetOf $bob.orders)
                then
                end
                """);
    }

    @Test
    void leavesBuiltInOperatorUntouched() {
        assertUnchanged(new PrefixCustomOperatorRewriter(),
                """
                rule R
                when
                    Person(addresses contains $alice.addresses)
                then
                end
                """);
    }

    @Test
    void replacesLhsLogicalAndOr() {
        assertRewrite(new LhsLogicalOperatorRewriter(),
                """
                rule R
                when
                    (Person() && Pet())
                then
                end
                """,
                """
                rule R
                when
                    (Person() and Pet())
                then
                end
                """);
    }

    @Test
    void replacesLhsLogicalAndOrComplex() {
        assertRewrite(new LhsLogicalOperatorRewriter(),
                """
                rule R
                when
                    (Person() && Pet())
                    || (Car() && House())
                then
                end
                """,
                """
                rule R
                when
                    (Person() and Pet())
                    or (Car() and House())
                then
                end
                """);
    }

    @Test
    void doesNotRewriteConstraintLogicalOperators() {
        assertUnchanged(new LhsLogicalOperatorRewriter(),
                """
                rule R
                when
                    Person(name == "Mark" || name == "Mario")
                then
                end
                """);
    }

    @Test
    void doesNotRewriteConstraintLogicalOperatorsComplex() {
        assertUnchanged(new LhsLogicalOperatorRewriter(),
                """
                rule R
                when
                    Person( (name == "Mark" && age > 30) || (name == "Mark" && age < 20) )
                then
                end
                """);
    }

    @Test
    void dropsAnnotationsInsideLhsPatterns() {
        assertRewrite(new DrlMigration(),
                """
                rule R
                when
                    ( Double()
                      or @Annot1 String()
                      or @Annot2 Integer() )
                then
                end
                """,
                """
                rule R
                when
                    ( Double()
                      or String()
                      or Integer() )
                then
                end
                """);
    }

    @Test
    void keepsTrailingPatternAnnotations() {
        assertUnchanged(new DrlMigration(),
                """
                rule R
                when
                    String() @watch(!*, age)
                    Integer()
                then
                end
                """);
    }

    @Test
    void migrationAppliesAll() {
        assertRewrite(new DrlMigration(),
                """
                rule R
                agenda-group "legacy"
                when
                    Person(name == "Mark" || == "Mario") || Person(addresses supersetOf $alice.addresses)
                then
                end
                """,
                """
                rule R
                ruleflow-group "legacy"
                when
                    Person(name == "Mark" || name == "Mario") or Person(addresses ##supersetOf $alice.addresses)
                then
                end
                """);
    }

    @Test
    void preservesSingleQuotedLiterals() {
        assertUnchanged(new DrlMigration(),
                """
                rule R
                when
                    Person(name == 'O"Brien' || name == '')
                then
                    char sep = '\\n';
                    boolean b = s.charAt(0) == '\\\\';
                end
                """);
    }

    @Test
    void migratesRulesAfterThenAndEndOnOneLine() {
        assertRewrite(new DrlMigration(),
                """
                rule one when
                then  end

                rule two when
                    Person(name == "Mark" || == "Mario")
                then
                end
                """,
                """
                rule one when
                then  end

                rule two when
                    Person(name == "Mark" || name == "Mario")
                then
                end
                """);
    }

    @Test
    void rejectsDrlThatCannotBeParsed() {
        assertThatThrownBy(() -> new DrlMigration().rewrite("""
                rule R
                when
                    Person(name == "Mark" ||
                then
                end
                """))
                .isInstanceOfSatisfying(DrlParseException.class, e -> {
                    assertThat(e.isIntroducedByMigration()).isFalse();
                    assertThat(e.getMessage()).startsWith("line ");
                });
    }

    @Test
    void rejectsMigrationThatProducesInvalidDrl() {
        assertThatThrownBy(() -> new DrlMigration().rewrite("""
                rule R
                when
                    Person( age ((> 30 && < 40) || (> 10 && < 20)), hair == "red" || == "blue" )
                then
                end
                """))
                .isInstanceOfSatisfying(DrlParseException.class, e -> assertThat(e.isIntroducedByMigration()).isTrue());
    }

    @Test
    void preservesCrlfLineEndings() {
        String before = """
                rule R
                agenda-group "legacy"
                when
                    Person(name == "Mark" || == "Mario") || Person(addresses supersetOf $alice.addresses)
                then
                end
                """;
        String after = """
                rule R
                ruleflow-group "legacy"
                when
                    Person(name == "Mark" || name == "Mario") or Person(addresses ##supersetOf $alice.addresses)
                then
                end
                """;
        assertRewrite(new DrlMigration(), before.replace("\n", "\r\n"), after.replace("\n", "\r\n"));
    }

    @Test
    void rewriteAgendaGroupAttribute() {
        assertRewrite(new AgendaGroupRewriter(),
                """
                rule R
                agenda-group "legacy"
                when
                then
                end
                """,
                """
                rule R
                ruleflow-group "legacy"
                when
                then
                end
                """);
        assertRewrite(new DrlMigration(),
                """
                rule R
                agenda-group "legacy"
                when
                then
                end
                """,
                """
                rule R
                ruleflow-group "legacy"
                when
                then
                end
                """);
    }
}
