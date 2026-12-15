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

import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.TokenStreamRewriter;
import org.antlr.v4.runtime.misc.Interval;
import org.antlr.v4.runtime.tree.ParseTreeWalker;
import org.drools.drl10.migration.antlr.DRL6Parser;
import org.drools.drl10.migration.antlr.DRL6ParserBaseListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Token-based half-constraint normalization that scopes changes to LHS (between when/then).
 */
public class HalfConstraintRewriter extends BaseDrlRewriter {

    private static final Logger LOG = LoggerFactory.getLogger(HalfConstraintRewriter.class);

    private static final Set<String> RELATIONAL = new HashSet<>(List.of("==", "!=", "<=", ">=", "<", ">"));

    @Override
    public String rewrite(String drl) {
        return rewriteWithParser(drl, this::process);
    }

    private void process(DRL6Parser parser, DRL6Parser.CompilationUnitContext cu, CommonTokenStream tokens, TokenStreamRewriter rewriter) {
        java.util.Set<ParserRuleContext> processed = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        ParseTreeWalker.DEFAULT.walk(new DRL6ParserBaseListener() {
            @Override
            public void enterOrRestriction(DRL6Parser.OrRestrictionContext ctx) {
                rewriteOrRestriction(ctx, tokens, rewriter, processed);
            }

            @Override
            public void enterAndRestriction(DRL6Parser.AndRestrictionContext ctx) {
                rewriteAndRestriction(ctx, tokens, rewriter, processed);
            }
        }, cu);
    }

    private void rewriteOrRestriction(DRL6Parser.OrRestrictionContext ctx, CommonTokenStream tokens, TokenStreamRewriter rewriter, java.util.Set<ParserRuleContext> processed) {
        List<DRL6Parser.AndRestrictionContext> parts = ctx.andRestriction();
        if (parts == null || parts.size() < 2) {
            return; // half-constraint exists in the multiple children case only
        }
        DRL6Parser.AndRestrictionContext anchor = parts.get(0); // the first part is a full constraint
        String leftOperand = getLeftOperandFromParent(anchor, tokens);
        if (leftOperand == null) {
            return;
        }

        for (int i = 1; i < parts.size(); i++) { // skip the first part which is not half-constraint
            DRL6Parser.AndRestrictionContext target = parts.get(i);
            if (target.singleRestriction().size() > 1) {
                LOG.warn("Warning: half constraint has multiple singleRestriction elements at line {}, column {}  Text: {}",
                         target.getStart().getLine(), target.getStart().getCharPositionInLine(), textOf(target, tokens));
                continue;
            }
            rewriteHalfConstraints(target.singleRestriction(0), leftOperand, tokens, rewriter, processed);
        }
    }

    private void rewriteAndRestriction(DRL6Parser.AndRestrictionContext ctx, CommonTokenStream tokens, TokenStreamRewriter rewriter, java.util.Set<ParserRuleContext> processed) {
        List<DRL6Parser.SingleRestrictionContext> parts = ctx.singleRestriction();
        if (parts == null || parts.size() < 2) {
            return; // half-constraint exists in the multiple children case only
        }
        DRL6Parser.SingleRestrictionContext anchor = parts.get(0); // the first part is a full constraint
        String leftOperand = getLeftOperandFromParent(anchor, tokens);
        if (leftOperand == null) {
            return;
        }
        for (int i = 1; i < parts.size(); i++) { // skip the first part which is not half-constraint
            DRL6Parser.SingleRestrictionContext target = parts.get(i);
            rewriteHalfConstraints(target, leftOperand, tokens, rewriter, processed);
        }
    }

    private void rewriteHalfConstraints(DRL6Parser.SingleRestrictionContext halfConstraint, String leftOperand, CommonTokenStream tokens, TokenStreamRewriter rewriter, java.util.Set<ParserRuleContext> processed) {
        if (processed.contains(halfConstraint)) {
            return;
        }
        Token first = firstDefault(halfConstraint, tokens);
        if (first != null && isRelational(first.getText())) {
            rewriter.insertBefore(first, leftOperand + " ");
            processed.add(halfConstraint);
        }
    }

    private static String textOf(ParserRuleContext ctx, CommonTokenStream tokens) {
        return tokens.getTokenSource().getInputStream()
                .getText(Interval.of(ctx.getStart().getStartIndex(), ctx.getStop().getStopIndex()));
    }

    private static String getLeftOperandFromParent(ParserRuleContext ctx, CommonTokenStream tokens) {
        // Walk up to the relationalExpression holding this restriction and take its left shiftExpression text
        ParserRuleContext cursor = ctx;
        while (cursor != null) {
            if (cursor instanceof DRL6Parser.RelationalExpressionContext) {
                DRL6Parser.RelationalExpressionContext rel = (DRL6Parser.RelationalExpressionContext) cursor;
                if (rel.left != null) {
                    return textOf(rel.left, tokens).trim();
                }
                break;
            }
            cursor = cursor.getParent();
        }
        return null;
    }

    private static Token firstDefault(ParserRuleContext ctx, CommonTokenStream tokens) {
        int start = ctx.getStart().getTokenIndex();
        int end = ctx.getStop().getTokenIndex();
        for (int i = start; i <= end; i++) {
            Token t = tokens.get(i);
            if (t.getChannel() == Token.DEFAULT_CHANNEL) {
                return t;
            }
        }
        return null;
    }

    private static boolean isRelational(String text) {
        return RELATIONAL.contains(text);
    }
}
