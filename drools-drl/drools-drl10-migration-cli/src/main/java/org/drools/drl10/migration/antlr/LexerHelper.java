/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.drools.drl10.migration.antlr;

import java.util.Set;

import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.IntStream;

/**
 * Decides where the RHS of a rule ends, for the lexer's RHS mode. Same logic as the DRL10 parser's
 * {@code org.drools.drl.parser.antlr4.LexerHelper}, with the keywords inlined so that this module does not depend on
 * drools-drl-parser: {@code end} ends the RHS when it is followed, after semicolons, white space and comments, by the
 * end of the file or by a statement or rule attribute keyword.
 */
public class LexerHelper {

    private static final String END = "end";
    private static final Set<Character> SEMI_AND_WS = Set.of(';', ' ', '\t', '\n', '\r');
    private static final Set<Character> DELIMITERS = Set.of(';', ' ', '\t', '\n', '\r', '"', '\'');
    private static final Set<String> STATEMENT_KEYWORDS = Set.of("package", "unit", "import", "global", "declare", "function", "rule", "query");
    private static final Set<String> ATTRIBUTE_KEYWORDS = Set.of("salience", "enabled", "no-loop", "auto-focus", "lock-on-active",
            "agenda-group", "activation-group", "ruleflow-group", "date-effective", "date-expires", "dialect", "calendars", "timer", "duration");

    private final CharStream input;
    private int lookAheadCounter = 1;

    public LexerHelper(CharStream input) {
        this.input = input;
    }

    public boolean isRhsDrlEnd() {
        if (!captureNextToken().equals(END)) {
            return false;
        }
        skipSemiAndWSAndComment();
        return validateEOForNextStatement();
    }

    private String captureNextToken() {
        StringBuilder sb = new StringBuilder();
        while (true) {
            int la = input.LA(lookAheadCounter);
            if (la == IntStream.EOF || DELIMITERS.contains((char) la)) {
                break;
            }
            sb.append((char) la);
            lookAheadCounter++;
        }
        return sb.toString();
    }

    private void skipSemiAndWSAndComment() {
        do {
            skipSemiAndWS();
        } while (skipComment());
    }

    private void skipSemiAndWS() {
        while (SEMI_AND_WS.contains((char) input.LA(lookAheadCounter))) {
            lookAheadCounter++;
        }
    }

    /**
     * @return true if a comment was found and skipped
     */
    private boolean skipComment() {
        int la1 = input.LA(lookAheadCounter);
        int la2 = input.LA(lookAheadCounter + 1);
        if (la1 == '/' && la2 == '/') {
            while (input.LA(lookAheadCounter) != '\n' && input.LA(lookAheadCounter) != IntStream.EOF) {
                lookAheadCounter++;
            }
            return true;
        }
        if (la1 == '/' && la2 == '*') {
            while (input.LA(lookAheadCounter) != IntStream.EOF) {
                if (input.LA(lookAheadCounter) == '*' && input.LA(lookAheadCounter + 1) == '/') {
                    lookAheadCounter += 2;
                    break;
                }
                lookAheadCounter++;
            }
            return true;
        }
        return false;
    }

    private boolean validateEOForNextStatement() {
        if (input.LA(lookAheadCounter) == IntStream.EOF) {
            return true;
        }
        String nextToken = captureNextToken();
        return STATEMENT_KEYWORDS.contains(nextToken) || ATTRIBUTE_KEYWORDS.contains(nextToken);
    }
}
