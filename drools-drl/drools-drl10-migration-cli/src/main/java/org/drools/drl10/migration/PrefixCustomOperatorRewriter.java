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
import java.util.List;
import java.util.Set;

import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.TokenStreamRewriter;
import org.antlr.v4.runtime.tree.ParseTreeWalker;
import org.drools.drl10.migration.antlr.DRL6Parser;
import org.drools.drl10.migration.antlr.DRL6ParserBaseListener;

/**
 * Token-based custom operator prefixing (`##`) scoped to LHS.
 */
public class PrefixCustomOperatorRewriter extends BaseDrlRewriter {

    private static final Set<String> BUILT_INS = new HashSet<>(List.of(
            "contains", "excludes", "matches", "memberof", "soundslike", "str",
            "after", "before", "coincides", "during", "finishedby", "finishes",
            "includes", "meets", "metby", "overlappedby", "overlaps", "startedby", "starts",
            "and", "or", "&&", "||"
    ));

    @Override
    public String rewrite(String drl) {
        return rewriteWithParser(drl, this::process);
    }

    private void process(DRL6Parser parser, DRL6Parser.CompilationUnitContext cu, CommonTokenStream tokens, TokenStreamRewriter rewriter) {
        ParseTreeWalker.DEFAULT.walk(new DRL6ParserBaseListener() {
            @Override
            public void enterOperator_key(DRL6Parser.Operator_keyContext ctx) {
                Token id = ctx.IDENTIFIER() != null ? ctx.IDENTIFIER().getSymbol() : null;
                if (id == null) {
                    return;
                }
                if (ctx.prefix != null) { // already has ## prefix
                    return;
                }
                String text = id.getText();
                if (BUILT_INS.contains(text.toLowerCase())) {
                    return;
                }
                rewriter.insertBefore(id, "##");
            }

            @Override
            public void enterNeg_operator_key(DRL6Parser.Neg_operator_keyContext ctx) {
                Token id = ctx.IDENTIFIER() != null ? ctx.IDENTIFIER().getSymbol() : null;
                if (id == null) {
                    return;
                }
                if (ctx.prefix != null) { // already has ## prefix
                    return;
                }
                String text = id.getText();
                if (BUILT_INS.contains(text.toLowerCase())) {
                    return;
                }
                rewriter.insertBefore(id, "##");
            }
        }, cu);
    }
}
