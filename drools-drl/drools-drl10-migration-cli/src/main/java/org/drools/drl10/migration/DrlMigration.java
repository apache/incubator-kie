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
import java.util.Set;

/**
 * Applies all the DRL10 migrations, in order: half constraints, LHS logical operators, custom operators, LHS operator
 * annotations, forall commas, agenda-group. Only the last one can remove line breaks, so the line numbers the others
 * report are the ones of the input.
 */
public class DrlMigration implements DrlRewriter {

    /**
     * Rewrites nothing: only parses, failing on syntax errors.
     */
    private static final BaseDrlRewriter SYNTAX_CHECK = new BaseDrlRewriter() {
        @Override
        public String rewrite(String drl) {
            return rewriteWithParser(drl, (parser, cu, tokens, rewriter) -> {
            });
        }
    };

    private final List<DrlRewriter> rewriters;

    public DrlMigration() {
        this(Set.of());
    }

    /**
     * @param packagesSettingRuleflowGroup the packages that other files set ruleflow-group for: package attributes apply to
     *        the rules of every file of the package
     */
    public DrlMigration(Set<String> packagesSettingRuleflowGroup) {
        this(List.of(
                new HalfConstraintRewriter(),
                new LhsLogicalOperatorRewriter(),
                new PrefixCustomOperatorRewriter(),
                new LhsAnnotationRewriter(),
                new ForallCommaRewriter(),
                new AgendaGroupRewriter(packagesSettingRuleflowGroup)));
    }

    DrlMigration(List<DrlRewriter> rewriters) {
        this.rewriters = rewriters;
    }

    /**
     * @throws DrlParseException if {@code drl} has syntax errors, or if the migration would produce DRL with syntax
     *         errors; {@link DrlParseException#isIntroducedByMigration()} tells the two apart
     * @throws ManualMigrationRequiredException if {@code drl} has legacy syntax that must be migrated by hand
     */
    @Override
    public String rewrite(String drl) {
        String result = drl;
        for (int i = 0; i < rewriters.size(); i++) {
            try {
                result = rewriters.get(i).rewrite(result);
            } catch (DrlParseException e) {
                // the first rewriter parses the input as is, the later ones parse what the previous rewriters produced
                throw new DrlParseException(e.getMessage(), i > 0);
            }
        }
        if (!result.equals(drl)) {
            try {
                SYNTAX_CHECK.rewrite(result);
            } catch (DrlParseException e) {
                throw new DrlParseException(e.getMessage(), true);
            }
        }
        return result;
    }
}
