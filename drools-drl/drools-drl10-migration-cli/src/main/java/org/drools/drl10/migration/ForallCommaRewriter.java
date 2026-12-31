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
import org.antlr.v4.runtime.tree.ParseTreeWalker;
import org.antlr.v4.runtime.tree.TerminalNode;
import org.drools.drl10.migration.antlr.DRL6Lexer;
import org.drools.drl10.migration.antlr.DRL6Parser;
import org.drools.drl10.migration.antlr.DRL6ParserBaseListener;

/**
 * Removes the commas between the patterns of {@code forall}, which the legacy parser accepts and the DRL10 one does not:
 * {@code forall( A(), B() )} → {@code forall( A() B() )}.
 */
public class ForallCommaRewriter extends BaseDrlRewriter {

    @Override
    public String rewrite(String drl) {
        return rewriteWithParser(drl, this::process);
    }

    private void process(DRL6Parser parser, DRL6Parser.CompilationUnitContext cu, CommonTokenStream tokens, TokenStreamRewriter rewriter) {
        ParseTreeWalker.DEFAULT.walk(new DRL6ParserBaseListener() {
            @Override
            public void enterLhsForall(DRL6Parser.LhsForallContext ctx) {
                for (TerminalNode comma : ctx.COMMA()) {
                    Token token = comma.getSymbol();
                    Token before = tokens.get(token.getTokenIndex() - 1);
                    Token after = tokens.get(token.getTokenIndex() + 1);
                    // keep "A(),B()" from becoming "A()B()"
                    boolean touches = before.getType() != DRL6Lexer.WS && after.getType() != DRL6Lexer.WS && after.getType() != DRL6Lexer.RPAREN;
                    rewriter.replace(token, touches ? " " : "");
                }
            }
        }, cu);
    }
}
