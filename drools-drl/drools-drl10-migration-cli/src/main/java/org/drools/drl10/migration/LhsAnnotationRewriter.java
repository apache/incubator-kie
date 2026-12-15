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

import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.TokenStreamRewriter;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.ParseTreeWalker;
import org.drools.drl10.migration.antlr.DRL6Lexer;
import org.drools.drl10.migration.antlr.DRL6Parser;
import org.drools.drl10.migration.antlr.DRL6ParserBaseListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Removes unsupported annotations that appear between LHS logical operators and
 * the following pattern/expression, e.g. {@code or @Annot String()}.
 */
public class LhsAnnotationRewriter extends BaseDrlRewriter {

    private static final Logger LOG = LoggerFactory.getLogger(LhsAnnotationRewriter.class);

    @Override
    public String rewrite(String drl) {
        return rewriteWithParser(drl, this::process);
    }

    private void process(DRL6Parser parser, DRL6Parser.CompilationUnitContext cu, CommonTokenStream tokens, TokenStreamRewriter rewriter) {
        ParseTreeWalker.DEFAULT.walk(new DRL6ParserBaseListener() {
            @Override
            public void enterLhsOr(DRL6Parser.LhsOrContext ctx) {
                deleteDirectAnnotations(ctx, tokens, rewriter);
            }

            @Override
            public void enterLhsAnd(DRL6Parser.LhsAndContext ctx) {
                deleteDirectAnnotations(ctx, tokens, rewriter);
            }
        }, cu);
    }

    private void deleteDirectAnnotations(ParseTree ctx, CommonTokenStream tokens, TokenStreamRewriter rewriter) {
        for (int i = 0; i < ctx.getChildCount(); i++) {
            ParseTree child = ctx.getChild(i);
            if (child instanceof DRL6Parser.DrlAnnotationContext annotation) {
                int startIdx = annotation.getStart().getTokenIndex();
                int endIdx = extendThroughTrailingInlineWhitespace(tokens, annotation.getStop().getTokenIndex());
                LOG.warn("Dropping unsupported LHS operator annotation at line {}, column {}: {}",
                        annotation.getStart().getLine(),
                        annotation.getStart().getCharPositionInLine(),
                        annotation.getText());
                boolean touchesBefore = startIdx > 0 && tokens.get(startIdx - 1).getType() != DRL6Lexer.WS;
                boolean touchesAfter = endIdx + 1 < tokens.size() && tokens.get(endIdx + 1).getType() != DRL6Lexer.WS;
                // keep "or@Annot String()" from becoming "orString()"
                rewriter.replace(tokens.get(startIdx), tokens.get(endIdx), touchesBefore && touchesAfter ? " " : "");
            }
        }
    }

    private static int extendThroughTrailingInlineWhitespace(CommonTokenStream tokens, int endIdx) {
        int idx = endIdx + 1;
        while (idx < tokens.size()) {
            Token token = tokens.get(idx);
            if (token.getType() != DRL6Lexer.WS) { // comments are kept
                break;
            }
            String text = token.getText();
            if (text.contains("\n") || text.contains("\r")) {
                break;
            }
            idx++;
            endIdx = token.getTokenIndex();
        }
        return endIdx;
    }
}
