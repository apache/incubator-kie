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

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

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

    @ParameterizedTest
    @ValueSource(strings = {
            "rule F @Description(\"x\")\nwhen\n    Person(name == \"a\" || )\nthen\nend\n",
            "rule F\nwhen\n    Person() @watch(age)\n    Pet(name == )\nthen\nend\n",
            "rule F timer (int: 10s)\nwhen\n    Person(name == )\nthen\nend\n",
    })
    void rejectsDrlThatCannotBeParsedAfterParenthesizedText(String drl) {
        // the text in parentheses must not extend over the following DRL up to a later ")"
        assertThatThrownBy(() -> new DrlMigration().rewrite(drl))
                .isInstanceOfSatisfying(DrlParseException.class, e -> assertThat(e.isIntroducedByMigration()).isFalse());
    }

    @Test
    void migratesRuleAfterAnnotation() {
        assertThat(new DrlMigration().rewrite("""
                rule R @Description("owners of young pets")
                when
                    Person( name == "a" || == "b" ) @watch(!*, name)
                    Pet( age == 13 || == 14 )
                then
                end
                """)).isEqualTo("""
                rule R @Description("owners of young pets")
                when
                    Person( name == "a" || name == "b" ) @watch(!*, name)
                    Pet( age == 13 || age == 14 )
                then
                end
                """);
    }

    @Test
    void forallCommasRemoved() {
        assertRewrite(new ForallCommaRewriter(),
                lhs("$o : Order()\n    forall( $i : Item( price < 10 ) from $o.items, Approved( item == $i ) )"),
                lhs("$o : Order()\n    forall( $i : Item( price < 10 ) from $o.items Approved( item == $i ) )"));
        assertRewrite(new ForallCommaRewriter(), lhs("forall( A(),B(), )"), lhs("forall( A() B() )"));
        assertUnchanged(new ForallCommaRewriter(), lhs("forall( A( x == 1, y == 2 ) B() )"));
    }

    @Test
    void migratesForallAfterAnnotation() {
        assertThat(new DrlMigration().rewrite("""
                rule F @Description("orders with only approved odd-priced items")
                when
                    $o : Order()
                    forall( $i : Item( price < 10 || > 100 ) from $o.items, Approved( item == $i ) )
                then
                end
                """)).isEqualTo("""
                rule F @Description("orders with only approved odd-priced items")
                when
                    $o : Order()
                    forall( $i : Item( price < 10 || price > 100 ) from $o.items Approved( item == $i ) )
                then
                end
                """);
    }

    @Test
    void patternAfterFromIsNotACustomOperator() {
        // The legacy parser reads only registered operators: an unknown name after a from expression starts the next pattern
        assertUnchanged(new PrefixCustomOperatorRewriter(), lhs("$o : Order()\n    $i : Item() from $o.items\n    Approved( item == $i )"));
        assertUnchanged(new PrefixCustomOperatorRewriter(), lhs("$o : Order()\n    $i : Item() from $o.getItems()\n    not Approved( item == $i )"));
        assertRewrite(new PrefixCustomOperatorRewriter(),
                lhs("$o : Order()\n    $i : Item() from $o.find( $a supersetOf $b )\n    Approved( item == $i )"),
                lhs("$o : Order()\n    $i : Item() from $o.find( $a ##supersetOf $b )\n    Approved( item == $i )"));
        assertRewrite(new HalfConstraintRewriter(),
                lhs("$i : Item() from $o.items\n    Approved( item == $i || == $j )"),
                lhs("$i : Item() from $o.items\n    Approved( item == $i || item == $j )"));
    }

    @Test
    void migratedForallIsMigratedAgainUnchanged() {
        String migrated = new DrlMigration().rewrite(lhs("$o : Order()\n    forall( $i : Item( price < 10 ) from $o.items, Approved( item == $i ) )"));

        assertThat(new DrlMigration().rewrite(migrated)).isEqualTo(migrated);
    }

    @Test
    void rejectsMigrationThatProducesInvalidDrl() {
        DrlMigration migration = new DrlMigration(List.of(drl -> drl.replace("Person()", "Person(")));

        assertThatThrownBy(() -> migration.rewrite(lhs("Person()")))
                .isInstanceOfSatisfying(DrlParseException.class, e -> assertThat(e.isIntroducedByMigration()).isTrue());
    }

    @Test
    void requiresManualMigrationOfHalfConstraintsStartingWithParentheses() {
        // Completing them would give "age ((age > 30 && ...))", a valid call of a method age() with another meaning
        assertThatThrownBy(() -> new DrlMigration().rewrite(lhs("Person( age ((> 30 && < 40) || (> 10 && < 20)), hair == \"red\" || == \"blue\" )")))
                .isInstanceOf(ManualMigrationRequiredException.class)
                .hasMessageStartingWith("line 3:");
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

    @Test
    void separatesJoinsWrittenWithoutSpaces() {
        assertRewrite(new LhsLogicalOperatorRewriter(), lhs("Person()||Pet()"), lhs("Person() or Pet()"));
        assertRewrite(new LhsLogicalOperatorRewriter(), lhs("(Person()&&Pet())"), lhs("(Person() and Pet())"));
        assertRewrite(new LhsLogicalOperatorRewriter(), lhs("Person() ||Pet()"), lhs("Person() or Pet()"));
    }

    @Test
    void replacesJoinsInsideAccumulateAndGroupBy() {
        assertRewrite(new LhsLogicalOperatorRewriter(),
                lhs("accumulate(FactA() && FactB(); $n : count(1))"),
                lhs("accumulate(FactA() and FactB(); $n : count(1))"));
        assertRewrite(new LhsLogicalOperatorRewriter(),
                lhs("Number() from accumulate(FactA() && FactB(), count(1))"),
                lhs("Number() from accumulate(FactA() and FactB(), count(1))"));
        assertRewrite(new LhsLogicalOperatorRewriter(),
                lhs("groupby(Person($age : age) && Pet(); $key : $age; $n : count(1))"),
                lhs("groupby(Person($age : age) and Pet(); $key : $age; $n : count(1))"));
    }

    @Test
    void halfConstraintDoesNotRepeatTheBinding() {
        assertRewrite(new HalfConstraintRewriter(), lhs("Person($age : age > 21 || < 10)"), lhs("Person($age : age > 21 || age < 10)"));
        assertRewrite(new HalfConstraintRewriter(), lhs("Person($age := age > 21 || < 10)"), lhs("Person($age := age > 21 || age < 10)"));
    }

    @Test
    void halfConstraintOperandIsCopiedOnOneLineWithoutComments() {
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(foo(a,\n        b) == 1 || == 2)"),
                lhs("Person(foo(a,\n        b) == 1 || foo(a, b) == 2)"));
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(foo(a, // first\n        b) == 1 || == 2)"),
                lhs("Person(foo(a, // first\n        b) == 1 || foo(a, b) == 2)"));
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(foo(a, /* x */ b) == 1 || == 2)"),
                lhs("Person(foo(a, /* x */ b) == 1 || foo(a, b) == 2)"));
    }

    @Test
    void halfConstraintMixingAndWithOr() {
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(age > 30 || < 20 && > 10)"),
                lhs("Person(age > 30 || age < 20 && age > 10)"));
    }

    @Test
    void halfConstraintWithNamedOperators() {
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(country matches \"[a-z]*\" || matches \"[A-Z]*\")"),
                lhs("Person(country matches \"[a-z]*\" || country matches \"[A-Z]*\")"));
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(countries not contains \"UK\" || not contains \"US\")"),
                lhs("Person(countries not contains \"UK\" || countries not contains \"US\")"));
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(person memberOf $europeans || memberOf $africans)"),
                lhs("Person(person memberOf $europeans || person memberOf $africans)"));
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(firstName not soundslike \"John\" && not soundslike \"Paul\")"),
                lhs("Person(firstName not soundslike \"John\" && firstName not soundslike \"Paul\")"));
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(routingValue str[startsWith] \"R1\" || str[startsWith] \"R2\")"),
                lhs("Person(routingValue str[startsWith] \"R1\" || routingValue str[startsWith] \"R2\")"));
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(addresses supersetOf $a || supersetOf $b)"),
                lhs("Person(addresses supersetOf $a || addresses supersetOf $b)"));
    }

    @Test
    void halfConstraintNextToAndKeepsItsGrouping() {
        // The legacy parser reads "age > 18 && city == "A" || == "B"" as "age > 18 && (city == "A" || city == "B")"
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(age > 18 && city == \"A\" || == \"B\")"),
                lhs("Person(age > 18 && (city == \"A\" || city == \"B\"))"));
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(city == \"A\" || == \"B\" && age > 18)"),
                lhs("Person((city == \"A\" || city == \"B\") && age > 18)"));
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(age > 18 && (city == \"A\" || == \"B\"))"),
                lhs("Person(age > 18 && (city == \"A\" || city == \"B\"))"));
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(x == 1 || age > 30 && < 40)"),
                lhs("Person(x == 1 || age > 30 && age < 40)"));
    }

    @Test
    void halfConstraintAfterAndStaysInTheGroupOfTheConstraint() {
        // The legacy parser reads "name == "Bob" || matches "A.*" && contains ("x")" as
        // "name == "Bob" || (name matches "A.*" && name contains ("x"))"
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(name == \"Bob\" || matches \"A.*\" && contains (\"x\"))"),
                lhs("Person(name == \"Bob\" || name matches \"A.*\" && name contains (\"x\"))"));
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(city == \"A\" || == \"B\" && not contains \"x\")"),
                lhs("Person(city == \"A\" || city == \"B\" && city not contains \"x\")"));
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(name == \"Bob\" || matches \"A.*\" && contains (\"x\") && active == true)"),
                lhs("Person((name == \"Bob\" || name matches \"A.*\" && name contains (\"x\")) && active == true)"));
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(active == true && name == \"Bob\" || matches \"A.*\" && contains (\"x\"))"),
                lhs("Person(active == true && (name == \"Bob\" || name matches \"A.*\" && name contains (\"x\")))"));
    }

    @Test
    void requiresManualMigrationOfHalfConstraintsThatCannotKeepTheirGrouping() {
        // "(...)" around "$c : city == ..." would bind $c to the whole expression
        assertThatThrownBy(() -> new HalfConstraintRewriter().rewrite(lhs("Person(age > 18 && $c : city == \"A\" || == \"B\")")))
                .isInstanceOf(ManualMigrationRequiredException.class);
        // The legacy parser reads it as "(countries contains "UK" || countries not contains "US") && active == true"
        assertThatThrownBy(() -> new HalfConstraintRewriter().rewrite(lhs("Person(countries contains \"UK\" || not contains \"US\" && active == true)")))
                .isInstanceOf(ManualMigrationRequiredException.class);
        // The legacy parser reads it as "countries ((contains "UK" && not contains "US") || contains "FR")"
        assertThatThrownBy(() -> new HalfConstraintRewriter().rewrite(lhs("Person(countries contains \"UK\" && not contains \"US\" || contains \"FR\")")))
                .isInstanceOf(ManualMigrationRequiredException.class);
    }

    @Test
    void callsOfFunctionsNamedLikeOperatorsAreLeftAlone() {
        // eval(...) and attribute values are plain expressions: the legacy engine compiles "contains($list)" there as a call
        assertUnchanged(new DrlMigration(), """
                rule R
                when
                    $a : Integer()
                    eval($a > 1 && contains($list))
                then
                end
                """);
        assertUnchanged(new DrlMigration(), """
                rule R salience (1 > 0 && contains(1))
                when
                then
                end
                """);
        // Not a half constraint, as the value is not a single expression (the legacy parser rejects it)
        assertUnchanged(new DrlMigration(), lhs("Person(age > 1 && contains($list, \"x\"))"));
    }

    @Test
    void halfConstraintWithValueInParentheses() {
        // The grammar reads "|| contains ("US")" as a call of a method contains(); the legacy parser, as a half constraint
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(countries contains \"UK\" || contains (\"US\"))"),
                lhs("Person(countries contains \"UK\" || countries contains (\"US\"))"));
        assertUnchanged(new HalfConstraintRewriter(), lhs("Person(contains (\"US\"))"));
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(countries contains \"UK\" || contains (\"US\") || contains (\"FR\"))"),
                lhs("Person(countries contains \"UK\" || countries contains (\"US\") || countries contains (\"FR\"))"));
        // Meaningless, as isEmpty() is a boolean, but it is how the legacy parser reads it: the restriction before ||
        // makes contains("x") a half constraint
        assertRewrite(new HalfConstraintRewriter(),
                lhs("String(isEmpty() == false || contains(\"x\"))"),
                lhs("String(isEmpty() == false || isEmpty() contains(\"x\"))"));
    }

    @Test
    void halfConstraintWithValueInParenthesesInParentheses() {
        // The legacy parser reads a restriction in parentheses after "||", not after "&&"
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(countries contains \"UK\" || (contains (\"US\")))"),
                lhs("Person(countries contains \"UK\" || (countries contains (\"US\")))"));
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(countries contains \"UK\" || (not contains (\"US\")))"),
                lhs("Person(countries contains \"UK\" || (countries not contains (\"US\")))"));
        assertUnchanged(new HalfConstraintRewriter(), lhs("Person(countries contains \"UK\" && (contains (\"US\")))"));
        assertUnchanged(new HalfConstraintRewriter(), lhs("Person(countries contains \"UK\" || (contains (\"US\") && active))"));
        assertUnchanged(new HalfConstraintRewriter(), lhs("Person(countries contains \"UK\" || !(contains (\"US\")))"));
    }

    @Test
    void callsAfterConstraintsWithoutOperatorAreLeftAlone() {
        // The legacy parser reads a half constraint only after a constraint with an operator: these are plain calls
        assertUnchanged(new DrlMigration(), lhs("String(isEmpty() || contains(\"x\"))"));
        assertUnchanged(new DrlMigration(), lhs("Period(active && overlaps($other))"));
        assertUnchanged(new DrlMigration(), lhs("String((length() > 1) || contains(\"x\"))"));
        // and this a constraint on a field named "not"
        assertUnchanged(new HalfConstraintRewriter(), lhs("String(isEmpty() || not contains \"x\")"));
    }

    @Test
    void halfConstraintsInParentheses() {
        assertRewrite(new HalfConstraintRewriter(), lhs("Person( age > 10 || (< 5) )"), lhs("Person( age > 10 || (age < 5) )"));
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person( age > 10 || (< 5 && > 1) || (== 7) )"),
                lhs("Person( age > 10 || (age < 5 && age > 1) || (age == 7) )"));
    }

    @Test
    void negatedHalfConstraints() {
        // The grammar reads "|| not contains x" as a constraint on a field named "not": the operand comes from the previous constraint
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(countries not contains \"UK\" || not contains \"US\" || not contains \"FR\")"),
                lhs("Person(countries not contains \"UK\" || countries not contains \"US\" || countries not contains \"FR\")"));
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person($c : countries contains \"UK\" || not contains \"US\" || contains \"FR\")"),
                lhs("Person($c : countries contains \"UK\" || countries not contains \"US\" || countries contains \"FR\")"));
        assertRewrite(new HalfConstraintRewriter(),
                lhs("Person(name == \"x\" || not matches \"y.*\")"),
                lhs("Person(name == \"x\" || name not matches \"y.*\")"));
    }

    @Test
    void requiresManualMigrationOfNegatedHalfConstraintWithAmbiguousOperand() {
        // The legacy parser applies "|| not contains" to countries only: repeating the operand would change the precedence
        assertThatThrownBy(() -> new HalfConstraintRewriter().rewrite(lhs("Person(age > 1 && countries contains \"UK\" || not contains \"US\")")))
                .isInstanceOf(ManualMigrationRequiredException.class)
                .hasMessageStartingWith("line 3:");
    }

    @Test
    void annotationRemovalKeepsTokensApart() {
        assertRewrite(new LhsAnnotationRewriter(), lhs("( Double() or@Annot String() )"), lhs("( Double() or String() )"));
    }

    @Test
    void annotationRemovalKeepsComments() {
        assertRewrite(new LhsAnnotationRewriter(),
                lhs("Double() or @Annot /* why */ String()"),
                lhs("Double() or /* why */ String()"));
        assertRewrite(new LhsAnnotationRewriter(),
                """
                rule R
                when
                    Double() or @Annot // why
                    String()
                then
                end
                """,
                """
                rule R
                when
                    Double() or // why
                    String()
                then
                end
                """);
    }

    @Test
    void prefixesCustomOperatorThatDiffersFromBuiltInOnlyByCase() {
        assertRewrite(new PrefixCustomOperatorRewriter(), lhs("Person(name Contains \"x\")"), lhs("Person(name ##Contains \"x\")"));
        assertRewrite(new PrefixCustomOperatorRewriter(), lhs("Person(name not Contains \"x\")"), lhs("Person(name not ##Contains \"x\")"));
    }

    @Test
    void dropsAgendaGroupOverriddenByRuleflowGroup() {
        // The legacy engine ignores agenda-group when ruleflow-group is set: renaming it would move the rule to another group
        assertRewrite(new AgendaGroupRewriter(),
                "rule R ruleflow-group \"b\" agenda-group \"a\"\nwhen\nthen\nend\n",
                "rule R ruleflow-group \"b\"\nwhen\nthen\nend\n");
        assertRewrite(new AgendaGroupRewriter(),
                "rule R ruleflow-group \"b\", agenda-group \"a\"\nwhen\nthen\nend\n",
                "rule R ruleflow-group \"b\"\nwhen\nthen\nend\n");
        assertRewrite(new AgendaGroupRewriter(),
                """
                rule R
                    agenda-group "a" // legacy
                    ruleflow-group "b"
                when
                then
                end
                """,
                """
                rule R
                    // legacy
                    ruleflow-group "b"
                when
                then
                end
                """);
    }

    @Test
    void dropsAgendaGroupOverriddenByPackageRuleflowGroup() {
        assertRewrite(new AgendaGroupRewriter(),
                """
                package p
                ruleflow-group "p"
                rule R agenda-group "a"
                when
                then
                end
                """,
                """
                package p
                ruleflow-group "p"
                rule R
                when
                then
                end
                """);
        assertRewrite(new AgendaGroupRewriter(),
                """
                package p
                agenda-group "a"
                ruleflow-group "p"
                """,
                """
                package p
                ruleflow-group "p"
                """);
    }

    @Test
    void dropsAgendaGroupWhenAnotherFileSetsRuleflowGroupForThePackage() {
        assertRewrite(new AgendaGroupRewriter(Set.of("p")),
                "package p;\nrule B agenda-group \"G\"\nwhen\nthen\nend\n",
                "package p;\nrule B\nwhen\nthen\nend\n");
        assertRewrite(new AgendaGroupRewriter(Set.of("q")),
                "package p;\nrule B agenda-group \"G\"\nwhen\nthen\nend\n",
                "package p;\nrule B ruleflow-group \"G\"\nwhen\nthen\nend\n");
    }

    @Test
    void findsPackageSettingRuleflowGroup() {
        assertThat(AgendaGroupRewriter.packageSettingRuleflowGroup("package a.b;\nruleflow-group \"P\";\n")).contains("a.b");
        assertThat(AgendaGroupRewriter.packageSettingRuleflowGroup("package a.b;\nrule R ruleflow-group \"P\" when then end\n")).isEmpty();
    }

    @Test
    void droppingTheOnlyAttributeRemovesItsStatement() {
        assertRewrite(new AgendaGroupRewriter(),
                "package p;\nruleflow-group \"p\";\nagenda-group \"a\";\nrule R\nwhen\nthen\nend\n",
                "package p;\nruleflow-group \"p\";\n\nrule R\nwhen\nthen\nend\n");
        assertRewrite(new AgendaGroupRewriter(),
                "package p\nruleflow-group \"p\"\nrule R attributes agenda-group \"a\"\nwhen\nthen\nend\n",
                "package p\nruleflow-group \"p\"\nrule R\nwhen\nthen\nend\n");
        assertRewrite(new AgendaGroupRewriter(),
                "rule R attributes: agenda-group \"a\", ruleflow-group \"b\"\nwhen\nthen\nend\n",
                "rule R attributes: ruleflow-group \"b\"\nwhen\nthen\nend\n");
    }

    @Test
    void droppingAgendaGroupKeepsLineCommentsEnded() {
        assertRewrite(new AgendaGroupRewriter(),
                "rule R ruleflow-group \"r\" // note\n    agenda-group \"g\" when\nthen\nend\n",
                "rule R ruleflow-group \"r\" // note\n when\nthen\nend\n");
    }

    @Test
    void reportsLinesOfTheOriginalFile() {
        assertThatThrownBy(() -> new DrlMigration().rewrite("""
                rule R
                    agenda-group "a"
                    ruleflow-group "b"
                when
                    Person( age ((> 30) || (< 5)) )
                then
                end
                """))
                .isInstanceOf(ManualMigrationRequiredException.class)
                .hasMessageStartingWith("line 5:");
    }

    /**
     * A rule whose LHS is the given single line.
     */
    private static String lhs(String lhs) {
        return "rule R\nwhen\n    " + lhs + "\nthen\nend\n";
    }
}
