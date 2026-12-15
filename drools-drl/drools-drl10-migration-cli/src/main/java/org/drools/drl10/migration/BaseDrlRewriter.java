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
package org.drools.drl10.migration;

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.TokenStreamRewriter;
import org.drools.drl10.migration.antlr.DRL6Lexer;
import org.drools.drl10.migration.antlr.DRL6Parser;

/**
 * Base for parser driven DRL rewrites. Uses the generated legacy (DRL6) lexer and parser to
 * locate the tokens to change, and applies the edits with {@link TokenStreamRewriter} so that the
 * rest of the source text is preserved as is.
 */
abstract class BaseDrlRewriter implements DrlRewriter {

    /**
     * @throws DrlParseException if the source has syntax errors: rewriting an error-recovered parse tree could
     *         produce wrong DRL, so nothing is rewritten
     */
    protected String rewriteWithParser(String source, ParserProcessor processor) {
        SyntaxErrors errors = new SyntaxErrors();
        DRL6Lexer lexer = new DRL6Lexer(CharStreams.fromString(source));
        lexer.removeErrorListeners();
        lexer.addErrorListener(errors);
        CommonTokenStream tokens = new CommonTokenStream(lexer);
        DRL6Parser parser = new DRL6Parser(tokens);
        parser.removeErrorListeners();
        parser.addErrorListener(errors);
        DRL6Parser.CompilationUnitContext cu = parser.compilationUnit();
        if (errors.first != null) {
            throw new DrlParseException(errors.first, false);
        }
        TokenStreamRewriter rewriter = new TokenStreamRewriter(tokens);
        processor.process(parser, cu, tokens, rewriter);
        return rewriter.getText();
    }

    private static class SyntaxErrors extends BaseErrorListener {

        private String first;

        @Override
        public void syntaxError(Recognizer<?, ?> recognizer, Object offendingSymbol, int line, int charPositionInLine, String msg, RecognitionException e) {
            if (first == null) {
                first = "line " + line + ":" + charPositionInLine + " " + msg;
            }
        }
    }

    protected interface ParserProcessor {
        void process(DRL6Parser parser, DRL6Parser.CompilationUnitContext cu, CommonTokenStream tokens, TokenStreamRewriter rewriter);
    }
}
