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
package org.drools.drl10.migration.antlr;

import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.drools.drl.parser.DrlParser;
import org.drools.drl.parser.DroolsParserException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.kie.internal.builder.conf.LanguageLevelOption;

import static org.assertj.core.api.Assertions.assertThat;

class LegacyDrlParserTest {

    @Test
    void parsesLegacySyntaxWithoutErrors() {
        String drl = """
                rule R
                agenda-group "g"
                when
                    Person(name == "Mark" || == "Mario")
                    (Person() && Pet())
                then
                end
                """;
        DRL6Parser parser = new DRL6Parser(new CommonTokenStream(new DRL6Lexer(CharStreams.fromString(drl))));
        parser.compilationUnit();
        assertThat(parser.getNumberOfSyntaxErrors()).isZero();
    }

    @Test
    void parsesThenAndEndOnOneLine() {
        String drl = """
                rule one when
                then  end

                rule two when
                    Person()
                then
                end
                """;
        DRL6Parser parser = new DRL6Parser(new CommonTokenStream(new DRL6Lexer(CharStreams.fromString(drl))));
        DRL6Parser.CompilationUnitContext cu = parser.compilationUnit();
        assertThat(parser.getNumberOfSyntaxErrors()).isZero();
        assertThat(cu.drlStatementdef()).as("both rules are recognized").hasSize(2);
    }

    @Test
    void endInsideRhsCodeIsNotTheEndOfTheRule() {
        String drl = """
                rule one when
                then
                    int end = 0;
                    end = 1;
                end
                """;
        DRL6Parser parser = new DRL6Parser(new CommonTokenStream(new DRL6Lexer(CharStreams.fromString(drl))));
        parser.compilationUnit();
        assertThat(parser.getNumberOfSyntaxErrors()).isZero();
    }

    /**
     * Syntax that the legacy parser reads and the DRL10 parser was fixed to read after this grammar was copied from it.
     */
    @ParameterizedTest
    @ValueSource(strings = {
            // incubator-kie-drools#6539
            "rule R when Person(age == 013) then end",
            // incubator-kie-drools#6696
            "function java.util.List f() { java.util.List<String> l = new java.util.ArrayList<>(); return l; }",
            // incubator-kie#6891
            "function void f(java.util.List xs, java.util.List out) { xs.forEach(e -> out.add(e)); }",
            "function void f(java.util.List xs, java.util.List out) { xs.forEach(e -> { out.add(e); }); }",
            "function void f(java.util.List xs, java.util.List out) { xs.forEach((Object e) -> out.add(e)); }",
            "function void f(java.util.List xs) { xs.forEach(System.out::println); }",
    })
    void parsesSyntaxFixedInDrl10Parser(String drl) throws DroolsParserException {
        DrlParser legacy = new DrlParser(LanguageLevelOption.DRL6);
        legacy.parse(null, drl);
        assertThat(legacy.getErrors()).as("legacy parser").isEmpty();

        DRL6Parser parser = new DRL6Parser(new CommonTokenStream(new DRL6Lexer(CharStreams.fromString(drl))));
        parser.compilationUnit();
        assertThat(parser.getNumberOfSyntaxErrors()).isZero();
    }
}
