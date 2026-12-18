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

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.drools.drl.ast.descr.BaseDescr;
import org.drools.drl.ast.descr.BindingDescr;
import org.drools.drl.ast.descr.ConstraintConnectiveDescr;
import org.drools.drl.ast.descr.RelationalExprDescr;
import org.drools.drl.parser.DrlExprParser;
import org.drools.drl.parser.DrlExprParserFactory;
import org.drools.drl.parser.antlr4.DRL10ParserWrapper;
import org.drools.drl.parser.impl.Operator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.kie.internal.builder.conf.LanguageLevelOption;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the migration against the real DRL10 parser, so that a change in DRL10 syntax that the
 * migration does not follow is caught here.
 */
class Drl10CompatibilityTest {

    @BeforeAll
    static void registerCustomOperators() {
        // At runtime the engine registers its evaluators; the bare parser only knows the built-in operators
        Operator.addOperatorToRegistry("supersetOf", false);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "samples/customers/legacy-customer-rules.drl",
            "samples/orders/nested/legacy-order-rules.drl",
            "samples/annotations/trailing-annotation-ok.drl",
            "samples/already-migrated/no-change-needed.drl" })
    void migratedSampleIsAcceptedByDrl10Parser(String resource) throws IOException {
        String migrated = new DrlMigration().rewrite(read(resource));

        DRL10ParserWrapper parser = parse(migrated);

        assertThat(parser.hasErrors()).as("%s%n%s", parser.getErrorMessages(), migrated).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "samples/customers/legacy-customer-rules.drl",
            "samples/orders/nested/legacy-order-rules.drl" })
    void legacySampleIsRejectedByDrl10Parser(String resource) throws IOException {
        DRL10ParserWrapper parser = parse(read(resource));

        assertThat(parser.hasErrors()).as("the sample must contain syntax that needs migration").isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Person()||Pet()",
            "accumulate(FactA() && FactB(); $n : count(1))",
            "Person($age : age > 21 || < 10)",
            "Person(age > 30 || < 20 && > 10)",
            "Person(countries not contains \"UK\" || not contains \"US\")",
            "Person(routingValue str[startsWith] \"R1\" || str[startsWith] \"R2\")",
            "Person(addresses supersetOf $a || supersetOf $b)",
            "$o : Order() forall( $i : Item( price < 10 ) from $o.items, Approved( item == $i ) )" })
    void migratedLhsIsAcceptedByDrl10Parser(String lhs) {
        // Not all of these legacy forms are rejected by DRL10: some, like the accumulate one, parse silently as something else
        String migrated = new DrlMigration().rewrite("rule R\nwhen\n    " + lhs + "\nthen\nend\n");

        DRL10ParserWrapper parser = parse(migrated);
        assertThat(parser.hasErrors()).as("%s%n%s", parser.getErrorMessages(), migrated).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "name == \"Mark\" || == \"Mario\"",
            "age > 18 && city == \"A\" || == \"B\"",
            "city == \"A\" || == \"B\" && age > 18",
            "x == 1 || age > 30 && < 40",
            "age > 30 || < 20 && > 10",
            "age > 10 || (< 5 && > 1)",
            "$age : age > 21 || < 10",
            "countries not contains \"UK\" || not contains \"US\"",
            "countries contains \"UK\" || not contains \"US\" || contains \"FR\"",
            "firstName not soundslike \"John\" && not soundslike \"Paul\"",
            "countries contains \"UK\" || contains (\"US\")",
            "a == 1 || contains (\"x\")",
            "a == 1 && contains (\"x\")",
            "this not before[1, 10] $b || after[1, 10] $c && this after[1, 5] $d" })
    void migratedConstraintKeepsItsLegacyMeaning(String constraint) {
        String migrated = new DrlMigration().rewrite("rule R\nwhen\n    Person(" + constraint + ")\nthen\nend\n");
        String migratedConstraint = migrated.substring(migrated.indexOf("Person(") + "Person(".length(), migrated.lastIndexOf(")\nthen"));

        assertThat(structureOf(migratedConstraint, LanguageLevelOption.DRL10))
                .as("%s migrated to %s", constraint, migratedConstraint)
                .isEqualTo(structureOf(constraint, LanguageLevelOption.DRL6));
    }

    /**
     * The constraint as the given parser understands it: its connectives and relations, ignoring the spelling.
     */
    private static String structureOf(String constraint, LanguageLevelOption languageLevel) {
        DrlExprParser parser = DrlExprParserFactory.getDrlExprParser(languageLevel);
        BaseDescr descr = parser.parse(constraint);
        assertThat(parser.hasErrors()).as("%s: %s", constraint, parser.getErrors()).isFalse();
        return structureOf(descr);
    }

    private static String structureOf(BaseDescr descr) {
        if (descr instanceof ConstraintConnectiveDescr connective) {
            if (connective.getDescrs().size() == 1) {
                return structureOf(connective.getDescrs().get(0));
            }
            return connective.getConnective().toString() + connective.getDescrs().stream().map(Drl10CompatibilityTest::structureOf).toList();
        }
        if (descr instanceof RelationalExprDescr relation) {
            return "(" + structureOf(relation.getLeft()) + (relation.isNegated() ? " not " : " ") + relation.getOperator() + " "
                    + structureOf(relation.getRight()) + ")";
        }
        if (descr instanceof BindingDescr binding) {
            return binding.getExpression().replace(" ", "");
        }
        return String.valueOf(descr).replace(" ", "");
    }

    private static DRL10ParserWrapper parse(String drl) {
        DRL10ParserWrapper parser = new DRL10ParserWrapper(null);
        parser.parse(drl);
        return parser;
    }

    private static String read(String resource) throws IOException {
        try (InputStream is = Drl10CompatibilityTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(is).as(resource).isNotNull();
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
