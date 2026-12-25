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
import java.util.Set;

import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.TokenStreamRewriter;
import org.antlr.v4.runtime.misc.Interval;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.ParseTreeWalker;
import org.drools.drl10.migration.antlr.DRL6Lexer;
import org.drools.drl10.migration.antlr.DRL6Parser;
import org.drools.drl10.migration.antlr.DRL6ParserBaseListener;

/**
 * Token-based half-constraint normalization that scopes changes to LHS (between when/then).
 */
public class HalfConstraintRewriter extends BaseDrlRewriter {

    private static final Set<Integer> BUILT_IN_OPERATORS = Set.of(
            DRL6Lexer.DRL_CONTAINS, DRL6Lexer.DRL_EXCLUDES, DRL6Lexer.DRL_MATCHES, DRL6Lexer.DRL_MEMBEROF, DRL6Lexer.DRL_SOUNDSLIKE,
            DRL6Lexer.DRL_AFTER, DRL6Lexer.DRL_BEFORE, DRL6Lexer.DRL_COINCIDES, DRL6Lexer.DRL_DURING, DRL6Lexer.DRL_FINISHED_BY,
            DRL6Lexer.DRL_FINISHES, DRL6Lexer.DRL_INCLUDES, DRL6Lexer.DRL_MEETS, DRL6Lexer.DRL_MET_BY, DRL6Lexer.DRL_OVERLAPPED_BY,
            DRL6Lexer.DRL_OVERLAPS, DRL6Lexer.DRL_STARTED_BY, DRL6Lexer.DRL_STARTS, DRL6Lexer.DRL_STR);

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
                if (isDanglingHalfConstraint(ctx, tokens)) {
                    String operand = operandOf(ctx, tokens);
                    if (operand == null || keepsGroupingOnlyInLegacy(ctx)) {
                        throw manualMigration(ctx, "half constraint whose operand cannot be repeated without changing the precedence", tokens);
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
        if (!inParentheses && ctx.getParent() instanceof DRL6Parser.RelationalExpressionContext rel
                && !isDanglingHalfConstraint(rel, tokens) && isOperandOfAnd(rel)) {
            // The legacy parser reads "age > 18 && city == "A" || == "B"" as "age > 18 && (city == "A" || city == "B")"
            Token stop = groupStop(rel, tokens);
            if (stop == null) {
                return; // the group is the whole && expression
            }
            if (withoutBinding(rel.left) != rel.left.getStart()) {
                throw manualMigration(rel, "half constraint with a binding next to &&: parentheses would bind the whole expression", tokens);
            }
            rewriter.insertBefore(rel.getStart(), "(");
            rewriter.insertAfter(stop, ")");
        }
    }

    /**
     * The last token of the group the legacy parser reads the restrictions of the relational expression in: the half
     * constraints that follow it after {@code &&} belong to it, as in {@code age > 18 || < 10 && contains ("x")}. Null when
     * the group is the whole {@code &&} expression.
     */
    private static Token groupStop(DRL6Parser.RelationalExpressionContext rel, CommonTokenStream tokens) {
        ParserRuleContext operand = rel;
        while (!(operand.getParent() instanceof DRL6Parser.ConditionalAndExpressionContext)) {
            operand = operand.getParent();
        }
        List<DRL6Parser.InclusiveOrExpressionContext> operands = ((DRL6Parser.ConditionalAndExpressionContext) operand.getParent()).inclusiveOrExpression();
        int first = operands.indexOf(operand);
        int last = first;
        while (last + 1 < operands.size() && isHalfConstraint(operands.get(last + 1), tokens)) {
            last++;
        }
        return first == 0 && last == operands.size() - 1 ? null : operands.get(last).getStop();
    }

    private static boolean isHalfConstraint(ParserRuleContext operand, CommonTokenStream tokens) {
        DRL6Parser.RelationalExpressionContext rel = leftmostConstraint(operand);
        return rel != null && isDanglingHalfConstraint(rel, tokens);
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

    /**
     * The text of the tokens, for a copy that must not add lines nor repeat comments: a run of hidden tokens that has a line
     * break or a comment becomes a single space.
     */
    private static String singleLineTextOf(Token start, Token stop, CommonTokenStream tokens) {
        StringBuilder text = new StringBuilder();
        StringBuilder hidden = new StringBuilder();
        boolean collapse = false;
        for (Token token : tokens.get(start.getTokenIndex(), stop.getTokenIndex())) {
            if (token.getChannel() != Token.DEFAULT_CHANNEL) {
                hidden.append(token.getText());
                collapse |= token.getType() != DRL6Lexer.WS || token.getText().contains("\n") || token.getText().contains("\r");
                continue;
            }
            text.append(collapse ? " " : hidden);
            hidden.setLength(0);
            collapse = false;
            text.append(token.getText());
        }
        return text.toString();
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
     * The grammar reads {@code countries contains "UK" || contains ("US")} as a call of a method {@code contains()}; the legacy
     * parser, as a half constraint with a value in parentheses. It does so only for a single value: {@code contains($list, "x")}
     * is a call for both.
     */
    private static boolean isOperatorCallHalfConstraint(DRL6Parser.RelationalExpressionContext rel, CommonTokenStream tokens) {
        if (rel.left == null || !rel.orRestriction().isEmpty() || !BUILT_IN_OPERATORS.contains(rel.left.getStart().getType()) || rightSideOf(rel) == null) {
            return false;
        }
        int depth = 0;
        boolean empty = true;
        for (int i = rel.left.getStart().getTokenIndex() + 1; i < tokens.size(); i++) {
            Token token = tokens.get(i);
            if (token.getChannel() != Token.DEFAULT_CHANNEL) {
                continue;
            }
            int type = token.getType();
            if (depth == 0 && type != DRL6Lexer.LPAREN) {
                return false; // no parentheses right after the operator
            }
            if (type == DRL6Lexer.LPAREN || type == DRL6Lexer.LBRACK || type == DRL6Lexer.LBRACE) {
                depth++;
            } else if (type == DRL6Lexer.RPAREN || type == DRL6Lexer.RBRACK || type == DRL6Lexer.RBRACE) {
                if (--depth == 0) {
                    return !empty;
                }
            } else if (depth == 1 && type == DRL6Lexer.COMMA) {
                return false;
            }
            if (depth > 1 || type != DRL6Lexer.LPAREN) {
                empty = false;
            }
        }
        return false;
    }

    /**
     * A half constraint that the grammar reads as a constraint of its own, which takes its operand from the previous constraint.
     * Only pattern constraints have half constraints: {@code eval(...)} and attribute values are plain expressions.
     */
    private static boolean isDanglingHalfConstraint(DRL6Parser.RelationalExpressionContext rel, CommonTokenStream tokens) {
        return isInPatternConstraint(rel) && (isNegatedHalfConstraint(rel) || isOperatorCallHalfConstraint(rel, tokens))
                && endsWithRestriction(previousOperand(rel), tokens);
    }

    /**
     * Whether the expression ends with a restriction, as {@code age > 1} does: the legacy parser reads a half constraint only
     * after one, so in {@code isEmpty() || contains("x")} or {@code (age > 1) || contains("x")} the call is a plain call.
     */
    private static boolean endsWithRestriction(ParserRuleContext expression, CommonTokenStream tokens) {
        ParserRuleContext cursor = expression;
        while (cursor != null) {
            if (cursor instanceof DRL6Parser.EqualityExpressionContext && cursor.getChildCount() > 1) {
                return true;
            }
            if (cursor instanceof DRL6Parser.RelationalExpressionContext rel) {
                return !rel.orRestriction().isEmpty() || isDanglingHalfConstraint(rel, tokens);
            }
            ParseTree last = cursor.getChildCount() > 0 ? cursor.getChild(cursor.getChildCount() - 1) : null;
            cursor = last instanceof ParserRuleContext child && child.getStop() == cursor.getStop() ? child : null;
        }
        return false;
    }

    private static boolean isInPatternConstraint(ParserRuleContext ctx) {
        for (ParserRuleContext cursor = ctx; cursor != null; cursor = cursor.getParent()) {
            if (cursor instanceof DRL6Parser.ConstraintContext) {
                return true;
            }
        }
        return false;
    }

    /**
     * The legacy parser keeps a half constraint in one group with the constraint it completes; DRL10 lets {@code &&} take
     * precedence. They differ for {@code countries contains "UK" || not contains "US" && active}, and for
     * {@code countries contains "UK" && not contains "US" || contains "FR"}.
     */
    private static boolean keepsGroupingOnlyInLegacy(DRL6Parser.RelationalExpressionContext rel) {
        ParserRuleContext side = rightSideOf(rel);
        boolean followedByAnd = false;
        for (ParserRuleContext cursor = rel; cursor.getParent() != side; cursor = cursor.getParent()) {
            if (cursor.getParent() instanceof DRL6Parser.ConditionalAndExpressionContext and && and.getChildCount() > 1) {
                followedByAnd = true;
            }
        }
        if (side instanceof DRL6Parser.ConditionalOrExpressionContext) {
            return followedByAnd;
        }
        return !rel.orRestriction().isEmpty() && rel.orRestriction(0).andRestriction().size() > 1;
    }

    /**
     * The {@code ||} or {@code &&} expression that the given expression starts the right side of, if any. The legacy parser
     * also reads a restriction alone in parentheses after {@code ||}, as in {@code countries contains "UK" || (contains ("US"))}.
     */
    private static ParserRuleContext rightSideOf(ParserRuleContext expression) {
        ParserRuleContext cursor = expression;
        boolean alone = true;
        boolean inParentheses = false;
        while (cursor.getParent() != null) {
            ParserRuleContext parent = cursor.getParent();
            if (parent instanceof DRL6Parser.ParExpressionContext && alone && !inParentheses) {
                inParentheses = true;
                cursor = parent;
                continue;
            }
            if (parent.children.indexOf(cursor) > 0) {
                return parent instanceof DRL6Parser.ConditionalOrExpressionContext
                        || (parent instanceof DRL6Parser.ConditionalAndExpressionContext && !inParentheses) ? parent : null;
            }
            alone &= parent.getChildCount() == 1;
            cursor = parent;
        }
        return null;
    }

    /**
     * Whether the expression is an operand of {@code &&}, up to the enclosing parentheses or constraint.
     */
    private static boolean isOperandOfAnd(ParserRuleContext expression) {
        for (ParserRuleContext cursor = expression; cursor.getParent() != null; cursor = cursor.getParent()) {
            ParserRuleContext parent = cursor.getParent();
            if (parent instanceof DRL6Parser.ConditionalAndExpressionContext && parent.getChildCount() > 1) {
                return true;
            }
            if (parent instanceof DRL6Parser.ParExpressionContext || parent instanceof DRL6Parser.ArgumentsContext || parent instanceof DRL6Parser.ConstraintContext) {
                return false;
            }
        }
        return false;
    }

    /**
     * The left operand, without its binding, that the restrictions of the relational expression apply to; for a negated half
     * constraint, the one of the previous constraint. Null when that is not a plain constraint.
     */
    private static String operandOf(DRL6Parser.RelationalExpressionContext rel, CommonTokenStream tokens) {
        if (rel.left == null) {
            return null;
        }
        if (!isDanglingHalfConstraint(rel, tokens)) {
            return singleLineTextOf(withoutBinding(rel.left), rel.left.getStop(), tokens);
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
        ParserRuleContext previous = previousOperand(expression);
        return previous != null ? leftmostConstraint(previous) : null;
    }

    /**
     * The operand before the {@code ||} or {@code &&} that the expression starts the right side of, if any.
     */
    private static ParserRuleContext previousOperand(ParserRuleContext expression) {
        ParserRuleContext side = rightSideOf(expression);
        if (side == null) {
            return null;
        }
        ParserRuleContext cursor = expression;
        while (cursor.getParent() != side) {
            cursor = cursor.getParent();
        }
        for (int i = side.children.indexOf(cursor) - 1; i >= 0; i--) {
            if (side.getChild(i) instanceof ParserRuleContext previous && !(previous instanceof DRL6Parser.FullAnnotationContext)) {
                return previous;
            }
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
