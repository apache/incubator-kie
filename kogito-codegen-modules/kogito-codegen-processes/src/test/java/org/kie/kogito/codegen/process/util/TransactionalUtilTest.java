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
package org.kie.kogito.codegen.process.util;

import java.util.List;
import java.util.stream.Stream;

import org.drools.codegen.common.GeneratedFile;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.kie.kogito.codegen.api.context.KogitoBuildContext;
import org.kie.kogito.codegen.api.context.impl.QuarkusKogitoBuildContext;
import org.kie.kogito.codegen.api.context.impl.SpringBootKogitoBuildContext;
import org.kie.kogito.codegen.api.utils.KogitoCodeGenConstants;
import org.kie.kogito.codegen.process.ProcessCodegenException;

import static java.util.Collections.emptyList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.kie.kogito.codegen.api.utils.KogitoContextTestUtils.mockClassAvailabilityResolver;
import static org.kie.kogito.codegen.process.util.TransactionalUtil.generateFaultTolerance;
import static org.kie.kogito.codegen.process.util.TransactionalUtil.generateTransaction;
import static org.kie.kogito.codegen.process.util.TransactionalUtil.generateTransactional;

class TransactionalUtilTest {

    private static final String PACKAGE_PATH = "org/kie/kogito/app/";

    static Stream<Arguments> contexts() {
        return Stream.of(
                Arguments.of(QuarkusKogitoBuildContext.builder()),
                Arguments.of(SpringBootKogitoBuildContext.builder()));
    }

    @ParameterizedTest
    @MethodSource("contexts")
    void retryExecutorAndTransactionBoundaryAreGeneratedWithFaultTolerance(KogitoBuildContext.Builder builder) {
        List<String> paths = generate(builder, true, true);

        assertThat(paths).containsExactlyInAnyOrder(
                PACKAGE_PATH + "ExceptionHandlerTransaction.java",
                PACKAGE_PATH + "RetryExecutorImpl.java",
                PACKAGE_PATH + "TransactionBoundaryImpl.java",
                PACKAGE_PATH + "TransactionalUnitOfWorkExecutorProducer.java");
    }

    @ParameterizedTest
    @MethodSource("contexts")
    void onlyTransactionBoundaryIsGeneratedWithoutFaultTolerance(KogitoBuildContext.Builder builder) {
        List<String> paths = generate(builder, true, false);

        assertThat(paths).containsExactlyInAnyOrder(
                PACKAGE_PATH + "ExceptionHandlerTransaction.java",
                PACKAGE_PATH + "TransactionBoundaryImpl.java",
                PACKAGE_PATH + "TransactionalUnitOfWorkExecutorProducer.java");
    }

    @ParameterizedTest
    @MethodSource("contexts")
    void generateTransactionalFailsWithoutTransactions(KogitoBuildContext.Builder builder) {
        KogitoBuildContext context = context(builder, false, false);

        assertThatThrownBy(() -> generateTransactional(context))
                .isInstanceOf(ProcessCodegenException.class)
                .hasMessageContaining("Transactions are disabled");
    }

    @ParameterizedTest
    @MethodSource("contexts")
    void generateTransactionFailsWithoutTransactions(KogitoBuildContext.Builder builder) {
        KogitoBuildContext context = context(builder, false, false);

        assertThatThrownBy(() -> generateTransaction(context))
                .isInstanceOf(ProcessCodegenException.class)
                .hasMessageContaining("Transactions are disabled");
    }

    @ParameterizedTest
    @MethodSource("contexts")
    void generateTransactionGeneratesHandlerAndBoundary(KogitoBuildContext.Builder builder) {
        KogitoBuildContext context = context(builder, true, true);

        assertThat(generateTransaction(context)).extracting(GeneratedFile::relativePath)
                .containsExactlyInAnyOrder(
                        PACKAGE_PATH + "ExceptionHandlerTransaction.java",
                        PACKAGE_PATH + "TransactionBoundaryImpl.java",
                        PACKAGE_PATH + "TransactionalUnitOfWorkExecutorProducer.java");
    }

    @ParameterizedTest
    @MethodSource("contexts")
    void generateFaultToleranceFailsWithoutFaultTolerance(KogitoBuildContext.Builder builder) {
        KogitoBuildContext context = context(builder, true, false);

        assertThatThrownBy(() -> generateFaultTolerance(context))
                .isInstanceOf(ProcessCodegenException.class)
                .hasMessageContaining("Fault tolerance is disabled");
    }

    @ParameterizedTest
    @MethodSource("contexts")
    void generateFaultToleranceFailsWithoutTransactions(KogitoBuildContext.Builder builder) {
        KogitoBuildContext context = context(builder, false, true);

        assertThatThrownBy(() -> generateFaultTolerance(context))
                .isInstanceOf(ProcessCodegenException.class)
                .hasMessageContaining("Fault tolerance is enabled, but transactions are disabled");
    }

    @ParameterizedTest
    @MethodSource("contexts")
    void generateFaultToleranceGeneratesRetryExecutor(KogitoBuildContext.Builder builder) {
        KogitoBuildContext context = context(builder, true, true);

        assertThat(generateFaultTolerance(context)).extracting(GeneratedFile::relativePath)
                .containsExactly(PACKAGE_PATH + "RetryExecutorImpl.java");
    }

    private static List<String> generate(KogitoBuildContext.Builder builder, boolean transactions, boolean faultTolerance) {
        KogitoBuildContext context = context(builder, transactions, faultTolerance);

        return generateTransactional(context).stream()
                .map(GeneratedFile::relativePath)
                .toList();
    }

    private static KogitoBuildContext context(KogitoBuildContext.Builder builder, boolean transactions, boolean faultTolerance) {
        KogitoBuildContext context = builder
                .withClassAvailabilityResolver(mockClassAvailabilityResolver(
                        List.of(KogitoCodeGenConstants.QUARKUS_TRANSACTION_MANAGER_CLASS, KogitoCodeGenConstants.SPRING_TRANSACTION_MANAGER_CLASS), emptyList()))
                .build();
        context.setApplicationProperty("kogito.transactionEnabled", Boolean.toString(transactions));
        context.setApplicationProperty("kogito.faultToleranceEnabled", Boolean.toString(faultTolerance));
        return context;
    }
}
