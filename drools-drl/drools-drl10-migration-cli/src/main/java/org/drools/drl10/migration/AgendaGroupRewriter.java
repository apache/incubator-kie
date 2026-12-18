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
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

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

    private final Set<String> packagesSettingRuleflowGroup;

    public AgendaGroupRewriter() {
        this(Set.of());
    }

    /**
     * @param packagesSettingRuleflowGroup the packages that other files set ruleflow-group for: package attributes apply to
     *        the rules of every file of the package
     */
    public AgendaGroupRewriter(Set<String> packagesSettingRuleflowGroup) {
        this.packagesSettingRuleflowGroup = packagesSettingRuleflowGroup;
    }

    /**
     * The package of {@code drl}, when it sets ruleflow-group at package level.
     *
     * @throws DrlParseException if {@code drl} has syntax errors
     */
    public static Optional<String> packageSettingRuleflowGroup(String drl) {
        AtomicReference<String> found = new AtomicReference<>();
        new AgendaGroupRewriter().rewriteWithParser(drl, (parser, cu, tokens, rewriter) -> {
            if (setsRuleflowGroupAtPackageLevel(cu)) {
                found.set(packageName(cu));
            }
        });
        return Optional.ofNullable(found.get());
    }

    @Override
    public String rewrite(String drl) {
        return rewriteWithParser(drl, this::process);
    }

    private void process(DRL6Parser parser, DRL6Parser.CompilationUnitContext cu, CommonTokenStream tokens, TokenStreamRewriter rewriter) {
        String packageName = packageName(cu);
        boolean fileSetsRuleflowGroup = setsRuleflowGroupAtPackageLevel(cu);
        boolean otherFileSetsRuleflowGroup = packagesSettingRuleflowGroup.contains(packageName);
        ParseTreeWalker.DEFAULT.walk(new DRL6ParserBaseListener() {
            @Override
            public void enterAttributes(DRL6Parser.AttributesContext ctx) {
                boolean setHere = fileSetsRuleflowGroup || setsRuleflowGroup(ctx);
                boolean ruleflowGroupSet = setHere || otherFileSetsRuleflowGroup;
                String reason = setHere ? "ruleflow-group takes precedence over it"
                        : "ruleflow-group set for package " + packageName + " in another file takes precedence over it";
                List<DRL6Parser.AttributeContext> attributes = ctx.attribute();
                if (ruleflowGroupSet && attributes.stream().allMatch(AgendaGroupRewriter::isAgendaGroup)) {
                    // Nothing is left: remove the whole statement, with its "attributes" keyword or its ";"
                    attributes.forEach(attribute -> warnDropping(attribute, reason));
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
                    warnDropping(attribute, reason);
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

    private static void warnDropping(DRL6Parser.AttributeContext agendaGroup, String reason) {
        LOG.warn("Dropping agenda-group {} at line {}, column {}: {}",
                 agendaGroup.getStop().getText(), agendaGroup.getStart().getLine(), agendaGroup.getStart().getCharPositionInLine(), reason);
    }

    private static boolean setsRuleflowGroupAtPackageLevel(DRL6Parser.CompilationUnitContext cu) {
        return cu.drlStatementdef().stream().anyMatch(statement -> statement.attributes() != null && setsRuleflowGroup(statement.attributes()));
    }

    private static String packageName(DRL6Parser.CompilationUnitContext cu) {
        return cu.packagedef() != null ? cu.packagedef().name.getText() : "";
    }

    private static boolean setsRuleflowGroup(DRL6Parser.AttributesContext attributes) {
        return attributes.attribute().stream().anyMatch(attribute -> attribute.getStart().getType() == DRL6Parser.DRL_RULEFLOW_GROUP);
    }

    private static boolean isAgendaGroup(DRL6Parser.AttributeContext attribute) {
        return attribute.getStart().getType() == DRL6Parser.DRL_AGENDA_GROUP;
    }
}
