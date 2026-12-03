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

import org.kie.kogito.codegen.api.context.KogitoBuildContext;
import org.kie.kogito.codegen.process.ProcessCodegenException;

import static org.kie.kogito.codegen.api.context.ContextAttributesConstants.KOGITO_FAULT_TOLERANCE_ENABLED;
import static org.kie.kogito.codegen.core.utils.CodegenUtil.isTransactionEnabled;

/**
 * Validates fault-tolerance configuration constraints at codegen time.
 */
public final class FaultToleranceUtil {

    private FaultToleranceUtil() {
        // utility class
    }

    /**
     * Throws {@link ProcessCodegenException} if fault tolerance has been explicitly enabled but
     * transactions are disabled — a combination that is not supported at runtime.
     * <p>
     * The check is only triggered when {@code kogito.faultToleranceEnabled} is explicitly set to
     * {@code true} in the application properties; the default value is intentionally ignored so that
     * existing projects without explicit configuration are not broken.
     */
    public static void validate(KogitoBuildContext context) {
        boolean explicitFaultTolerance = context.getApplicationProperty(KOGITO_FAULT_TOLERANCE_ENABLED)
                .map(Boolean::parseBoolean)
                .orElse(false); // only validate when explicitly set
        if (explicitFaultTolerance && !isTransactionEnabled(context)) {
            throw new ProcessCodegenException(
                    "Fault tolerance is enabled (kogito.faultToleranceEnabled=true) but transactions are disabled " +
                            "(kogito.transactionEnabled=false). Enable transactions or disable fault tolerance.");
        }
    }
}
