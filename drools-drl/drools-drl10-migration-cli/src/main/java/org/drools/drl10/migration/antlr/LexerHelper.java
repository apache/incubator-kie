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

import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.misc.Interval;

/**
 * Minimal stub to satisfy generated DRL6 lexer dependency.
 * For our token-rewrite use cases we only need a placeholder implementation.
 */
public class LexerHelper {
    private final CharStream input;

    public LexerHelper(CharStream input) {
        this.input = input;
    }

    public boolean isRhsDrlEnd() {
        int idx = input.index();
        if (idx < 0 || idx >= input.size()) {
            return false;
        }

        // Require only whitespace between start of line and "end"
        int scan = idx - 1;
        while (scan >= 0) {
            char ch = input.getText(new Interval(scan, scan)).charAt(0);
            if (ch == '\n' || ch == '\r') {
                break;
            }
            if (!Character.isWhitespace(ch)) {
                return false;
            }
            scan--;
        }

        int end = Math.min(input.size() - 1, idx + 6);
        String ahead = input.getText(new Interval(idx, end)).toLowerCase();
        if (!ahead.startsWith("end")) {
            return false;
        }
        if (ahead.length() == 3) {
            return true;
        }
        char next = ahead.charAt(3);
        return Character.isWhitespace(next) || next == ';';
    }
}
