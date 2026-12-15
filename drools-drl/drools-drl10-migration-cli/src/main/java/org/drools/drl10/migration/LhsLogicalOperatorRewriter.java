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

import java.util.List;

import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.TokenStreamRewriter;
import org.antlr.v4.runtime.misc.Interval;
import org.antlr.v4.runtime.tree.ParseTreeWalker;
import org.antlr.v4.runtime.tree.TerminalNode;
import org.drools.drl10.migration.antlr.DRL6Parser;
import org.drools.drl10.migration.antlr.DRL6ParserBaseListener;

/**
 * Token-based replacement of &&/|| with and/or in LHS pattern composition, skipping RHS and constraint expressions.
 */
public class LhsLogicalOperatorRewriter extends BaseDrlRewriter {

    @Override
    public String rewrite(String drl) {
        return rewriteWithParser(drl, this::process);
    }

    private void process(DRL6Parser parser, DRL6Parser.CompilationUnitContext cu, CommonTokenStream tokens, TokenStreamRewriter rewriter) {
        ParseTreeWalker.DEFAULT.walk(new DRL6ParserBaseListener() {
            @Override
            public void enterLhsOr(DRL6Parser.LhsOrContext ctx) {
                replaceAll(ctx.OR(), "||", "or", rewriter);
            }

            @Override
            public void enterLhsAnd(DRL6Parser.LhsAndContext ctx) {
                replaceAll(ctx.AND(), "&&", "and", rewriter);
            }

            @Override
            public void enterLhsAndDef(DRL6Parser.LhsAndDefContext ctx) { // the patterns of accumulate and groupby
                replaceAll(ctx.AND(), "&&", "and", rewriter);
            }
        }, cu);
    }

    private static void replaceAll(List<TerminalNode> operators, String legacy, String keyword, TokenStreamRewriter rewriter) {
        for (TerminalNode operator : operators) {
            Token token = operator.getSymbol();
            if (legacy.equals(token.getText())) {
                rewriter.replace(token, separated(token, keyword));
            }
        }
    }

    /**
     * Pads the keyword with a space on each side that touches another token, so that {@code A()||B()} does not become {@code A()orB()}.
     */
    private static String separated(Token token, String keyword) {
        CharStream input = token.getInputStream();
        int before = token.getStartIndex() - 1;
        int after = token.getStopIndex() + 1;
        boolean spaceBefore = before >= 0 && !Character.isWhitespace(input.getText(Interval.of(before, before)).charAt(0));
        boolean spaceAfter = after < input.size() && !Character.isWhitespace(input.getText(Interval.of(after, after)).charAt(0));
        return (spaceBefore ? " " : "") + keyword + (spaceAfter ? " " : "");
    }
}
