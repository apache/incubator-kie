/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.drools.drl10.migration;

import static org.assertj.core.api.Assertions.assertThat;

final class RewriteAssertions {

    private RewriteAssertions() {
    }

    /**
     * Asserts that the rewriter turns {@code before} into {@code after}, and that applying it again changes nothing.
     */
    static void assertRewrite(DrlRewriter rewriter, String before, String after) {
        assertThat(rewriter.rewrite(before)).isEqualTo(after);
        assertThat(rewriter.rewrite(after)).as("rewriting twice must not change the result").isEqualTo(after);
    }

    static void assertUnchanged(DrlRewriter rewriter, String source) {
        assertThat(rewriter.rewrite(source)).isEqualTo(source);
    }
}
