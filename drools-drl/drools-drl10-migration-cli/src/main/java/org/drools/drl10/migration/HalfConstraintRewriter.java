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

import java.util.IdentityHashMap;
import java.util.List;

import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.TokenStreamRewriter;
import org.antlr.v4.runtime.misc.Interval;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.ParseTreeWalker;
import org.drools.drl10.migration.antlr.DRL6Parser;
import org.drools.drl10.migration.antlr.DRL6ParserBaseListener;

/**
 * Token-based half-constraint normalization that scopes changes to LHS (between when/then).
 */
public class HalfConstraintRewriter extends BaseDrlRewriter {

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

            @Override
            public void enterRelationalExpression(DRL6Parser.RelationalExpressionContext ctx) {
                if (startsWithParentheses(ctx)) {
                    // "age ((age > 30 && age < 40) || ...)" would be a valid call of a method age()
                    throw manualMigration(ctx, "half constraints starting with parentheses", tokens);
                }
                if (isNegatedHalfConstraint(ctx)) {
                    String operand = operandOf(ctx, tokens);
                    if (operand == null) {
                        throw manualMigration(ctx, "negated half constraint whose operand cannot be repeated without changing the precedence", tokens);
                    }
                    rewriter.insertBefore(ctx.getStart(), operand + " ");
                }
            }
        }, cu);
    }

    private void rewriteOrRestriction(DRL6Parser.OrRestrictionContext ctx, CommonTokenStream tokens, TokenStreamRewriter rewriter, java.util.Set<ParserRuleContext> processed) {
        List<DRL6Parser.AndRestrictionContext> parts = ctx.andRestriction();
        // In parentheses, as in "age > 10 || (< 5 && > 1)", every restriction is a half constraint
        boolean inParentheses = ctx.getParent() instanceof DRL6Parser.SingleRestrictionContext;
        if (parts == null || (parts.size() < 2 && !inParentheses)) {
            return; // half-constraint exists in the multiple children case only
        }
        DRL6Parser.AndRestrictionContext anchor = parts.get(0); // the first part is a full constraint
        String leftOperand = getLeftOperandFromParent(anchor, tokens);
        if (leftOperand == null) {
            return;
        }

        for (int i = inParentheses ? 0 : 1; i < parts.size(); i++) { // skip the first part which is not half-constraint
            for (DRL6Parser.SingleRestrictionContext target : parts.get(i).singleRestriction()) {
                rewriteHalfConstraints(target, leftOperand, tokens, rewriter, processed);
            }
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
        if (halfConstraint.op != null) { // not a parenthesized group of restrictions
            rewriter.insertBefore(halfConstraint.getStart(), leftOperand + " ");
            processed.add(halfConstraint);
        }
    }

    private static String textOf(Token start, Token stop, CommonTokenStream tokens) {
        return tokens.getTokenSource().getInputStream().getText(Interval.of(start.getStartIndex(), stop.getStopIndex()));
    }

    private static boolean startsWithParentheses(DRL6Parser.RelationalExpressionContext rel) {
        return !rel.orRestriction().isEmpty() && rel.orRestriction(0).andRestriction(0).singleRestriction(0).op == null;
    }

    private static ManualMigrationRequiredException manualMigration(ParserRuleContext ctx, String reason, CommonTokenStream tokens) {
        return new ManualMigrationRequiredException("line " + ctx.getStart().getLine() + ":" + ctx.getStart().getCharPositionInLine()
                + " " + reason + ": " + textOf(ctx.getStart(), ctx.getStop(), tokens));
    }

    /**
     * The grammar reads {@code countries not contains "UK" || not contains "US"} as two constraints, the second one on a field
     * named {@code not}. No real field is named so: it is a negated half constraint.
     */
    private static boolean isNegatedHalfConstraint(DRL6Parser.RelationalExpressionContext rel) {
        return rel.left != null && rel.left.getStart() == rel.left.getStop() && "not".equals(rel.left.getText()) && !rel.orRestriction().isEmpty();
    }

    /**
     * The left operand, without its binding, that the restrictions of the relational expression apply to; for a negated half
     * constraint, the one of the previous constraint. Null when that is not a plain constraint.
     */
    private static String operandOf(DRL6Parser.RelationalExpressionContext rel, CommonTokenStream tokens) {
        if (rel.left == null) {
            return null;
        }
        if (!isNegatedHalfConstraint(rel)) {
            return textOf(withoutBinding(rel.left), rel.left.getStop(), tokens).trim();
        }
        DRL6Parser.RelationalExpressionContext previous = previousConstraint(rel);
        return previous != null ? operandOf(previous, tokens) : null;
    }

    /**
     * The constraint before the {@code ||} or {@code &&} that the expression starts the right side of, if that is a plain one:
     * when it holds a {@code &&} itself, as in {@code a > 1 && b == 2 || not contains x}, repeating its operand would not keep
     * the legacy precedence.
     */
    private static DRL6Parser.RelationalExpressionContext previousConstraint(ParserRuleContext expression) {
        ParserRuleContext cursor = expression;
        while (cursor.getParent() != null) {
            ParserRuleContext parent = cursor.getParent();
            int index = parent.children.indexOf(cursor);
            if (index == 0) {
                cursor = parent;
                continue;
            }
            if (!(parent instanceof DRL6Parser.ConditionalOrExpressionContext || parent instanceof DRL6Parser.ConditionalAndExpressionContext)) {
                return null;
            }
            for (int i = index - 1; i >= 0; i--) {
                if (parent.getChild(i) instanceof ParserRuleContext previous && !(previous instanceof DRL6Parser.FullAnnotationContext)) {
                    return leftmostConstraint(previous);
                }
            }
            return null;
        }
        return null;
    }

    private static DRL6Parser.RelationalExpressionContext leftmostConstraint(ParserRuleContext expression) {
        ParserRuleContext cursor = expression;
        while (!(cursor instanceof DRL6Parser.RelationalExpressionContext)) {
            boolean single = cursor.getChildCount() == 1 || cursor instanceof DRL6Parser.EqualityExpressionContext;
            if (!single || !(cursor.getChild(0) instanceof ParserRuleContext child)) {
                return null;
            }
            cursor = child;
        }
        return (DRL6Parser.RelationalExpressionContext) cursor;
    }

    /**
     * The first token of the operand after its binding, if any: {@code age} in {@code $age : age}, so that the repeated operand does not declare it again.
     */
    private static Token withoutBinding(ParserRuleContext operand) {
        ParseTree cursor = operand;
        while (cursor instanceof ParserRuleContext ctx && !(ctx instanceof DRL6Parser.UnaryExpressionNotPlusMinusContext) && ctx.getChildCount() > 0) {
            cursor = ctx.getChild(0);
        }
        if (cursor instanceof DRL6Parser.UnaryExpressionNotPlusMinusContext unary && unary.var != null) {
            return (unary.left1 != null ? unary.left1 : unary.left2).getStart();
        }
        return operand.getStart();
    }

    private static String getLeftOperandFromParent(ParserRuleContext ctx, CommonTokenStream tokens) {
        // Walk up to the relationalExpression holding this restriction and take its left shiftExpression text
        ParserRuleContext cursor = ctx;
        while (cursor != null) {
            if (cursor instanceof DRL6Parser.RelationalExpressionContext) {
                DRL6Parser.RelationalExpressionContext rel = (DRL6Parser.RelationalExpressionContext) cursor;
                return operandOf(rel, tokens);
            }
            cursor = cursor.getParent();
        }
        return null;
    }
}
