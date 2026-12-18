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

import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.TokenStreamRewriter;
import org.antlr.v4.runtime.tree.ParseTreeWalker;
import org.drools.drl10.migration.antlr.DRL6Lexer;
import org.drools.drl10.migration.antlr.DRL6Parser;
import org.drools.drl10.migration.antlr.DRL6ParserBaseListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Token-based agenda-group to ruleflow-group rewrite between rule header and when. The legacy engine ignores agenda-group
 * when the rule, or its package, sets ruleflow-group: that agenda-group is dropped rather than renamed, which would move
 * the rule to another group.
 */
public class AgendaGroupRewriter extends BaseDrlRewriter {

    private static final Logger LOG = LoggerFactory.getLogger(AgendaGroupRewriter.class);

    @Override
    public String rewrite(String drl) {
        return rewriteWithParser(drl, this::process);
    }

    private void process(DRL6Parser parser, DRL6Parser.CompilationUnitContext cu, CommonTokenStream tokens, TokenStreamRewriter rewriter) {
        boolean packageSetsRuleflowGroup = cu.drlStatementdef().stream()
                .anyMatch(statement -> statement.attributes() != null && setsRuleflowGroup(statement.attributes()));
        ParseTreeWalker.DEFAULT.walk(new DRL6ParserBaseListener() {
            @Override
            public void enterAttributes(DRL6Parser.AttributesContext ctx) {
                boolean ruleflowGroupSet = packageSetsRuleflowGroup || setsRuleflowGroup(ctx);
                List<DRL6Parser.AttributeContext> attributes = ctx.attribute();
                if (ruleflowGroupSet && attributes.stream().allMatch(AgendaGroupRewriter::isAgendaGroup)) {
                    // Nothing is left: remove the whole statement, with its "attributes" keyword or its ";"
                    attributes.forEach(AgendaGroupRewriter::warnDropping);
                    ParserRuleContext statement = ctx.getParent() instanceof DRL6Parser.DrlStatementdefContext drlStatement ? drlStatement : ctx;
                    rewriter.delete(statement.getStart(), statement.getStop());
                    deleteSeparators(tokens, rewriter, statement.getStart().getTokenIndex() - 1, -1);
                    return;
                }
                for (int i = 0; i < attributes.size(); i++) {
                    DRL6Parser.AttributeContext attribute = attributes.get(i);
                    if (!isAgendaGroup(attribute)) {
                        continue;
                    }
                    if (!ruleflowGroupSet) {
                        rewriter.replace(attribute.getStart(), "ruleflow-group");
                        continue;
                    }
                    warnDropping(attribute);
                    rewriter.delete(attribute.getStart(), attribute.getStop());
                    if (i + 1 < attributes.size()) {
                        deleteSeparators(tokens, rewriter, attribute.getStop().getTokenIndex() + 1, 1);
                    } else {
                        deleteSeparators(tokens, rewriter, attribute.getStart().getTokenIndex() - 1, -1);
                    }
                }
            }
        }, cu);
    }

    /**
     * Deletes the whitespace and commas next to a dropped attribute, going in the given direction until another token or a comment.
     * Going backwards, a line break is kept: it may end a line comment.
     */
    private static void deleteSeparators(CommonTokenStream tokens, TokenStreamRewriter rewriter, int from, int direction) {
        for (int i = from; i >= 0 && i < tokens.size(); i += direction) {
            Token token = tokens.get(i);
            if (token.getType() != DRL6Lexer.WS && token.getType() != DRL6Lexer.COMMA) {
                return;
            }
            int lineBreak = token.getText().lastIndexOf('\n');
            if (direction < 0 && lineBreak >= 0) {
                rewriter.replace(token, token.getText().substring(0, lineBreak + 1));
                return;
            }
            rewriter.delete(token);
        }
    }

    private static void warnDropping(DRL6Parser.AttributeContext agendaGroup) {
        LOG.warn("Dropping agenda-group {} at line {}, column {}: ruleflow-group takes precedence over it",
                 agendaGroup.getStop().getText(), agendaGroup.getStart().getLine(), agendaGroup.getStart().getCharPositionInLine());
    }

    private static boolean setsRuleflowGroup(DRL6Parser.AttributesContext attributes) {
        return attributes.attribute().stream().anyMatch(attribute -> attribute.getStart().getType() == DRL6Parser.DRL_RULEFLOW_GROUP);
    }

    private static boolean isAgendaGroup(DRL6Parser.AttributeContext attribute) {
        return attribute.getStart().getType() == DRL6Parser.DRL_AGENDA_GROUP;
    }
}
