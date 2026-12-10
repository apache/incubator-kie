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

package org.kie.kogito.codegen.usertask;

import java.util.Collection;
import java.util.Collections;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.kie.kogito.codegen.api.context.KogitoBuildContext;
import org.kie.kogito.codegen.api.utils.KogitoCodeGenConstants;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.MethodDeclaration;

import static java.util.Collections.emptyList;
import static java.util.Collections.singleton;
import static org.assertj.core.api.Assertions.assertThat;
import static org.kie.kogito.codegen.api.utils.KogitoContextTestUtils.mockClassAvailabilityResolver;
import static org.kie.kogito.codegen.process.ProcessResourceGeneratorTest.*;

public class UserTaskCodegenTest {

    @ParameterizedTest
    @MethodSource("org.kie.kogito.codegen.api.utils.KogitoContextTestUtils#restContextBuilders")
    void testUserTaskRestMethodsAreNeverTransactionalNorRetried(KogitoBuildContext.Builder contextBuilder) {
        contextBuilder
                .withClassAvailabilityResolver(mockClassAvailabilityResolver(singleton(KogitoCodeGenConstants.QUARKUS_TRANSACTION_MANAGER_CLASS), emptyList()));
        KogitoBuildContext context = contextBuilder.build();
        UserTaskCodegen userTaskCodegen = new UserTaskCodegen(context, Collections.emptyList());
        CompilationUnit compilationUnit = userTaskCodegen.createRestEndpointCompilationUnit();

        Collection<MethodDeclaration> restEndpoints = getRestMethods(compilationUnit, context);
        assertThat(restEndpoints).isNotEmpty();
        assertNoTransactionOrRetryAnnotation(restEndpoints, context);

        userTaskCodegen.generateRestEndpoint();

        assertNoTransactionOrRetryAnnotation(getRestMethods(userTaskCodegen.createRestEndpointCompilationUnit(), context), context);
    }
}
