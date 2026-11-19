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

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import org.drools.codegen.common.GeneratedFile;
import org.drools.codegen.common.GeneratedFileType;
import org.kie.kogito.codegen.api.Generator;
import org.kie.kogito.codegen.api.context.KogitoBuildContext;
import org.kie.kogito.codegen.api.context.impl.JavaKogitoBuildContext;
import org.kie.kogito.codegen.api.template.TemplatedGenerator;
import org.kie.kogito.codegen.process.ProcessCodegenException;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;

import static org.kie.kogito.codegen.core.utils.CodegenUtil.isFaultToleranceEnabled;
import static org.kie.kogito.codegen.core.utils.CodegenUtil.isTransactionEnabled;

/**
 * Generates the beans that apply transactions and retries around the unit of work. They are not applied to the
 * generated REST methods. The <code>TransactionalUnitOfWorkExecutor</code> itself is produced by a generated
 * producer that wires the generated transaction boundary and, when fault tolerance is enabled, the retry executor.
 */
public final class TransactionalUtil {

    public static final String EXCEPTION_HANDLER_TEMPLATE = "ExceptionHandlerTransaction";
    public static final String RETRY_EXECUTOR_TEMPLATE = "RetryExecutor";
    public static final String TRANSACTION_BOUNDARY_TEMPLATE = "TransactionBoundary";
    public static final String TRANSACTIONAL_UNIT_OF_WORK_EXECUTOR_PRODUCER_TEMPLATE = "TransactionalUnitOfWorkExecutorProducer";

    private static final String TEMPLATE_BASE_PATH = "/class-templates/transaction/";

    private TransactionalUtil() {
        // This is a utility class and shouldn't be instantiated.
    }

    /**
     * Generates the transactional beans selected by the effective settings:
     * <ul>
     * <li>fault tolerance on: exception handler, transaction boundary, retry executor and the executor producer</li>
     * <li>fault tolerance off: exception handler, transaction boundary and the executor producer</li>
     * </ul>
     * The caller is responsible for ensuring the fault-tolerance/transaction combination is valid
     * before calling this method (see {@link FaultToleranceUtil#validate}).
     *
     * @throws ProcessCodegenException if transactions are disabled
     */
    public static Collection<GeneratedFile> generateTransactional(KogitoBuildContext context) {
        List<GeneratedFile> files = new ArrayList<>(generateTransaction(context));
        if (isFaultToleranceEnabled(context)) {
            files.addAll(generateFaultTolerance(context));
        }
        return files;
    }

    /**
     * Generates the exception handler, the transaction boundary and the unit of work executor producer.
     *
     * @throws ProcessCodegenException if transactions are disabled
     */
    static Collection<GeneratedFile> generateTransaction(KogitoBuildContext context) {
        if (!isTransactionEnabled(context)) {
            throw new ProcessCodegenException("Transactions are disabled, the transactional beans cannot be generated.");
        }

        TemplatedGenerator handlerGenerator = templatedGenerator(context, EXCEPTION_HANDLER_TEMPLATE, true);
        return List.of(
                new GeneratedFile(Generator.MODEL_TYPE, handlerGenerator.generatedFilePath(), handlerGenerator.compilationUnitOrThrow().toString()),
                generateBean(context, TRANSACTION_BOUNDARY_TEMPLATE),
                generateBean(context, TRANSACTIONAL_UNIT_OF_WORK_EXECUTOR_PRODUCER_TEMPLATE));
    }

    /**
     * Generates the retry executor.
     *
     * @throws ProcessCodegenException if fault tolerance is disabled, or transactions are disabled
     */
    static Collection<GeneratedFile> generateFaultTolerance(KogitoBuildContext context) {
        if (!isFaultToleranceEnabled(context)) {
            throw new ProcessCodegenException("Fault tolerance is disabled, the retry executor cannot be generated.");
        }

        if (!isTransactionEnabled(context)) {
            throw new ProcessCodegenException("Fault tolerance is enabled, but transactions are disabled. Please enable transactions before fault tolerance.");
        }

        return List.of(generateBean(context, RETRY_EXECUTOR_TEMPLATE));
    }

    /**
     * The file path comes from the type declared in the template (for example
     * <code>TransactionBoundaryImpl</code>).
     */
    private static GeneratedFile generateBean(KogitoBuildContext context, String template) {
        TemplatedGenerator generator = templatedGenerator(context, template, false);

        CompilationUnit bean = generator.compilationUnitOrThrow();
        String typeName = bean.findFirst(ClassOrInterfaceDeclaration.class)
                .map(ClassOrInterfaceDeclaration::getNameAsString)
                .orElseThrow(() -> new ProcessCodegenException("Missing type declaration generating bean for template '" + template + "'"));

        return new GeneratedFile(GeneratedFileType.SOURCE, context.getPackageName().replace('.', '/') + "/" + typeName + ".java", bean.toString());
    }

    private static TemplatedGenerator templatedGenerator(KogitoBuildContext context, String template, boolean withTargetTypeName) {
        TemplatedGenerator.Builder builder = TemplatedGenerator.builder()
                .withTemplateBasePath(TEMPLATE_BASE_PATH)
                .withFallbackContext(JavaKogitoBuildContext.CONTEXT_NAME);
        if (withTargetTypeName) {
            builder.withTargetTypeName(template);
        }
        return builder.build(context, template);
    }
}
