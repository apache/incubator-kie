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

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.kie.kogito.codegen.api.context.KogitoBuildContext;
import org.kie.kogito.codegen.api.context.impl.QuarkusKogitoBuildContext;
import org.kie.kogito.codegen.api.context.impl.SpringBootKogitoBuildContext;
import org.kie.kogito.codegen.api.utils.KogitoCodeGenConstants;
import org.kie.kogito.codegen.process.ProcessCodegenException;

import static java.util.Collections.emptyList;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.kie.kogito.codegen.api.utils.KogitoContextTestUtils.mockClassAvailabilityResolver;
import static org.kie.kogito.codegen.process.util.FaultToleranceUtil.validate;

class FaultToleranceUtilTest {

    static Stream<Arguments> contexts() {
        return Stream.of(
                Arguments.of(QuarkusKogitoBuildContext.builder()),
                Arguments.of(SpringBootKogitoBuildContext.builder()));
    }

    @ParameterizedTest
    @MethodSource("contexts")
    void validatePassesWithTransactionsEnabled(KogitoBuildContext.Builder builder) {
        KogitoBuildContext context = context(builder, true, true);
        assertThatCode(() -> validate(context)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @MethodSource("contexts")
    void validatePassesWithFaultToleranceDisabled(KogitoBuildContext.Builder builder) {
        KogitoBuildContext context = context(builder, false, false);
        assertThatCode(() -> validate(context)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @MethodSource("contexts")
    void validateFailsWhenFaultToleranceEnabledAndTransactionsDisabled(KogitoBuildContext.Builder builder) {
        KogitoBuildContext context = context(builder, false, true);

        assertThatThrownBy(() -> validate(context))
                .isInstanceOf(ProcessCodegenException.class)
                .hasMessageContaining("kogito.faultToleranceEnabled=true")
                .hasMessageContaining("kogito.transactionEnabled=false");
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
