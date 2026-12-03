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
package org.kie.kogito.codegen.process;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.drools.codegen.common.GeneratedFile;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.kie.kogito.codegen.api.AddonsConfig;
import org.kie.kogito.codegen.api.context.KogitoBuildContext;
import org.kie.kogito.codegen.api.context.impl.JavaKogitoBuildContext;
import org.kie.kogito.codegen.api.context.impl.QuarkusKogitoBuildContext;
import org.kie.kogito.codegen.api.context.impl.SpringBootKogitoBuildContext;
import org.kie.kogito.codegen.api.utils.KogitoCodeGenConstants;
import org.kie.kogito.codegen.core.DashboardGeneratedFileUtils;
import org.kie.kogito.codegen.core.io.CollectedResourceProducer;

import static java.util.Collections.emptyList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.kie.kogito.codegen.api.utils.KogitoContextTestUtils.mockClassAvailabilityResolver;
import static org.kie.kogito.codegen.process.ProcessCodegen.BUSINESS_CALENDAR_PRODUCER_TEMPLATE;
import static org.kie.kogito.grafana.utils.GrafanaDashboardUtils.DISABLED_OPERATIONAL_DASHBOARDS;

class ProcessCodegenTest {

    private static final Path BASE_PATH = Paths.get("src/test/resources/").toAbsolutePath();
    private static final String MESSAGE_USERTASK_SOURCE = "usertask/UserTasksProcess.bpmn2";
    private static final Path MESSAGE_USERTASK_SOURCE_FULL_SOURCE = BASE_PATH.resolve(MESSAGE_USERTASK_SOURCE);
    private static final String REST_HYPHEN_PARAMS_SOURCE = "workitem/RestServiceHyphenParams.bpmn2";
    private static final Path REST_HYPHEN_PARAMS_FULL_PATH = BASE_PATH.resolve(REST_HYPHEN_PARAMS_SOURCE);
    private static final String OBJECT_VARIABLE_SOURCE = "objectvariable/ObjectVariableProcess.bpmn2";
    private static final Path OBJECT_VARIABLE_SOURCE_FULL_PATH = BASE_PATH.resolve(OBJECT_VARIABLE_SOURCE);
    private static final String UNTYPED_COLLECTION_VARIABLE_SOURCE = "collectionvariable/UntypedCollectionVariableProcess.bpmn2";
    private static final Path UNTYPED_COLLECTION_VARIABLE_SOURCE_FULL_PATH = BASE_PATH.resolve(UNTYPED_COLLECTION_VARIABLE_SOURCE);
    private static final String DUPLICATE_TASKS_CONFLICTING_TYPES_SOURCE = "usertask/DuplicateTaskNamesConflictingTypesProcess.bpmn";
    private static final Path DUPLICATE_TASKS_CONFLICTING_TYPES_FULL_PATH = BASE_PATH.resolve(DUPLICATE_TASKS_CONFLICTING_TYPES_SOURCE);
    private static final String DUPLICATE_WORKITEMS_SOURCE = "workitem/DuplicateWorkItemWithoutTaskNameInput.bpmn";
    private static final Path DUPLICATE_WORKITEMS_FULL_PATH = BASE_PATH.resolve(DUPLICATE_WORKITEMS_SOURCE);
    private static final String DUPLICATE_WORKITEMS_SHARED_TASK_NAME_SOURCE = "workitem/DuplicateWorkItemWithSharedTaskNameInput.bpmn";
    private static final Path DUPLICATE_WORKITEMS_SHARED_TASK_NAME_FULL_PATH = BASE_PATH.resolve(DUPLICATE_WORKITEMS_SHARED_TASK_NAME_SOURCE);
    private static final String DUPLICATE_TASKS_SANITIZED_COLLISION_SOURCE = "usertask/DuplicateTaskNamesSanitizedCollisionProcess.bpmn";
    private static final Path DUPLICATE_TASKS_SANITIZED_COLLISION_FULL_PATH = BASE_PATH.resolve(DUPLICATE_TASKS_SANITIZED_COLLISION_SOURCE);

    @ParameterizedTest
    @MethodSource("org.kie.kogito.codegen.api.utils.KogitoContextTestUtils#contextBuilders")
    public void isEmpty(KogitoBuildContext.Builder contextBuilder) {
        KogitoBuildContext context = contextBuilder.build();
        ProcessCodegen emptyCodeGenerator = ProcessCodegen.ofCollectedResources(context, Collections.emptyList());

        assertThat(emptyCodeGenerator.isEmpty()).isTrue();
        assertThat(emptyCodeGenerator.isEnabled()).isFalse();

        Collection<GeneratedFile> emptyGeneratedFiles = emptyCodeGenerator.generate();
        assertThat(emptyGeneratedFiles).isEmpty();

        ProcessCodegen codeGenerator = ProcessCodegen.ofCollectedResources(
                context,
                CollectedResourceProducer.fromFiles(BASE_PATH, MESSAGE_USERTASK_SOURCE_FULL_SOURCE.toFile()));

        assertThat(codeGenerator.isEmpty()).isFalse();
        assertThat(codeGenerator.isEnabled()).isTrue();

        Collection<GeneratedFile> generatedFiles = codeGenerator.generate();
        assertThat(generatedFiles).hasSizeGreaterThanOrEqualTo(10);
    }

    @ParameterizedTest
    @MethodSource("org.kie.kogito.codegen.api.utils.KogitoContextTestUtils#contextBuilders")
    public void whenMonitoringAndPrometheusEnabledGrafanaDashboardsAreGenerated(KogitoBuildContext.Builder contextBuilder) throws Exception {

        AddonsConfig addonsConfig = AddonsConfig.builder().withMonitoring(true).withPrometheusMonitoring(true).build();

        KogitoBuildContext context = contextBuilder
                .withAddonsConfig(addonsConfig)
                .build();
        ProcessCodegen codeGenerator = ProcessCodegen.ofCollectedResources(
                context,
                CollectedResourceProducer.fromFiles(BASE_PATH, MESSAGE_USERTASK_SOURCE_FULL_SOURCE.toFile()));

        generateTestDashboards(codeGenerator, 2);
    }

    @ParameterizedTest
    @MethodSource("org.kie.kogito.codegen.api.utils.KogitoContextTestUtils#contextBuilders")
    public void whenMonitoringAndPrometheusEnabledGrafanaDashboardsAreNotGenerated(KogitoBuildContext.Builder contextBuilder) throws Exception {

        AddonsConfig addonsConfig = AddonsConfig.builder().withMonitoring(true).withPrometheusMonitoring(true).build();

        KogitoBuildContext context = contextBuilder
                .withAddonsConfig(addonsConfig)
                .build();
        ProcessCodegen codeGenerator = ProcessCodegen.ofCollectedResources(
                context,
                CollectedResourceProducer.fromFiles(BASE_PATH, MESSAGE_USERTASK_SOURCE_FULL_SOURCE.toFile()));

        KogitoBuildContext build = contextBuilder.build();
        build.setApplicationProperty(DISABLED_OPERATIONAL_DASHBOARDS, "Global,UserTasksProcess");
        generateTestDashboards(codeGenerator, 0);
    }

    @ParameterizedTest
    @MethodSource("diContextBuilders")
    void unitOfWorkExecutorInitializerIsGeneratedWithTransactions(KogitoBuildContext.Builder contextBuilder) {
        ProcessCodegen codegen = ProcessCodegen.ofCollectedResources(transactionalContext(contextBuilder, true), Collections.emptyList());

        codegen.generateUnitOfWorkExecutor();

        assertThat(generatedFileNames(codegen)).containsExactlyInAnyOrder(
                "ExceptionHandlerTransaction.java",
                "RetryExecutorImpl.java",
                "TransactionBoundaryImpl.java",
                "TransactionalUnitOfWorkExecutorProducer.java",
                "UnitOfWorkExecutorInitializer.java");
    }

    @ParameterizedTest
    @MethodSource("diContextBuilders")
    void unitOfWorkExecutorInitializerIsGeneratedWithoutTransactions(KogitoBuildContext.Builder contextBuilder) {
        ProcessCodegen codegen = ProcessCodegen.ofCollectedResources(transactionalContext(contextBuilder, false), Collections.emptyList());

        codegen.generateUnitOfWorkExecutor();

        assertThat(generatedFileNames(codegen)).containsExactly("UnitOfWorkExecutorInitializer.java");
    }

    @ParameterizedTest
    @MethodSource("diContextBuilders")
    void unitOfWorkExecutorInitializerIsNotGeneratedWithoutDependencyInjection(KogitoBuildContext.Builder contextBuilder) {
        KogitoBuildContext context = transactionalContext(contextBuilder, false);
        context.setApplicationProperty(KogitoBuildContext.KOGITO_GENERATE_DI, "false");
        ProcessCodegen codegen = ProcessCodegen.ofCollectedResources(context, Collections.emptyList());

        codegen.generateUnitOfWorkExecutor();

        assertThat(generatedFileNames(codegen)).isEmpty();
    }

    static Stream<Arguments> diContextBuilders() {
        return Stream.of(
                Arguments.of(QuarkusKogitoBuildContext.builder()),
                Arguments.of(SpringBootKogitoBuildContext.builder()));
    }

    private static KogitoBuildContext transactionalContext(KogitoBuildContext.Builder contextBuilder, boolean transactions) {
        KogitoBuildContext context = contextBuilder
                .withClassAvailabilityResolver(mockClassAvailabilityResolver(
                        List.of(KogitoCodeGenConstants.QUARKUS_TRANSACTION_MANAGER_CLASS, KogitoCodeGenConstants.SPRING_TRANSACTION_MANAGER_CLASS), emptyList()))
                .build();
        context.setApplicationProperty("kogito.transactionEnabled", Boolean.toString(transactions));
        context.setApplicationProperty("kogito.faultToleranceEnabled", Boolean.toString(transactions));
        return context;
    }

    private static List<String> generatedFileNames(ProcessCodegen codegen) {
        return codegen.generatedFiles.stream()
                .map(file -> Paths.get(file.relativePath()).getFileName().toString())
                .toList();
    }

    @ParameterizedTest
    @MethodSource("contextBuildersForBusinessCalendar")
    public void whenCalendarPropertiesFoundGenerateBusinessCalendar(KogitoBuildContext.Builder contextBuilder, String dependencyAnnotation) {
        KogitoBuildContext context = contextBuilder.build();
        StaticDependencyInjectionProducerGenerator staticDependencyInjectionProducerGenerator = StaticDependencyInjectionProducerGenerator.of(context);
        Map<String, String> businessCalendarProducerSourcesMap = staticDependencyInjectionProducerGenerator.generate(List.of(BUSINESS_CALENDAR_PRODUCER_TEMPLATE));
        String expectedKey = "org/kie/kogito/app/BusinessCalendarProducer.java";
        assertThat(businessCalendarProducerSourcesMap).hasSize(1).containsKey(expectedKey);
        String generatedContent = businessCalendarProducerSourcesMap.get(expectedKey);
        assertThat(generatedContent).isNotNull().isNotEmpty().contains(dependencyAnnotation);
    }

    @ParameterizedTest
    @MethodSource("contextBuildersNotDI")
    public void whenBuildingNotDIContext(KogitoBuildContext.Builder contextBuilder) {
        KogitoBuildContext context = contextBuilder.build();
        StaticDependencyInjectionProducerGenerator staticDependencyInjectionProducerGenerator = StaticDependencyInjectionProducerGenerator.of(context);
        Map<String, String> businessCalendarProducer = staticDependencyInjectionProducerGenerator.generate(List.of(BUSINESS_CALENDAR_PRODUCER_TEMPLATE));
        assertThat(businessCalendarProducer).isEmpty();
    }

    private List<GeneratedFile> generateTestDashboards(ProcessCodegen codeGenerator, int expectedDashboards) {
        Collection<GeneratedFile> generatedFiles = codeGenerator.generate();
        List<GeneratedFile> dashboards = generatedFiles.stream()
                .filter(x -> x.type().equals(DashboardGeneratedFileUtils.DASHBOARD_TYPE))
                .collect(Collectors.toList());
        assertThat(dashboards).hasSize(expectedDashboards);
        return dashboards;
    }

    private static Stream<Arguments> contextBuildersForBusinessCalendar() {
        return Stream.of(
                Arguments.of(QuarkusKogitoBuildContext.builder(), "@Produces"),
                Arguments.of(SpringBootKogitoBuildContext.builder(), "@Bean"));
    }

    private static Stream<Arguments> contextBuildersNotDI() {
        return Stream.of(
                Arguments.of(JavaKogitoBuildContext.builder()));
    }

    @ParameterizedTest
    @MethodSource("org.kie.kogito.codegen.api.utils.KogitoContextTestUtils#contextBuilders")
    public void restTaskInputsWithHyphensAreSanitisedToValidJavaIdentifiers(KogitoBuildContext.Builder contextBuilder) {
        KogitoBuildContext context = contextBuilder.build();
        ProcessCodegen codeGenerator = ProcessCodegen.ofCollectedResources(
                context,
                CollectedResourceProducer.fromFiles(BASE_PATH, REST_HYPHEN_PARAMS_FULL_PATH.toFile()));

        Collection<GeneratedFile> generatedFiles = codeGenerator.generate();
        assertThat(generatedFiles).isNotEmpty();

        // Find the generated TaskInput source file
        Optional<GeneratedFile> taskInputFile = generatedFiles.stream()
                .filter(f -> f.relativePath().contains("TaskInput"))
                .findFirst();

        assertThat(taskInputFile).as("TaskInput generated file should be present").isPresent();

        String taskInputSource = new String(taskInputFile.get().contents());

        // Field / accessor names must use underscores — hyphens are not valid Java identifiers
        assertThat(taskInputSource)
                .as("Sanitised field HEADER_content_type should be present")
                .contains("HEADER_content_type");
        assertThat(taskInputSource)
                .as("Sanitised field QUERY_max_size should be present")
                .contains("QUERY_max_size");

        // Original hyphenated names must still appear as string literals for the runtime map lookup
        assertThat(taskInputSource)
                .as("Original key \"HEADER_content-type\" must be used in params.get()")
                .contains("\"HEADER_content-type\"");
        assertThat(taskInputSource)
                .as("Original key \"QUERY_max-size\" must be used in params.get()")
                .contains("\"QUERY_max-size\"");

        // The hyphenated names must NOT appear as identifiers (only inside string literals)
        String noLiterals = taskInputSource.replaceAll("\"[^\"]*\"", "\"\"");
        assertThat(noLiterals)
                .as("Hyphenated identifier HEADER_content-type must not appear in generated code")
                .doesNotContain("HEADER_content-type");
        assertThat(noLiterals)
                .as("Hyphenated identifier QUERY_max-size must not appear in generated code")
                .doesNotContain("QUERY_max-size");
    }

    @ParameterizedTest
    @MethodSource("org.kie.kogito.codegen.api.utils.KogitoContextTestUtils#contextBuilders")
    public void objectVariableProcessGeneratesWithoutError(KogitoBuildContext.Builder contextBuilder) {
        KogitoBuildContext context = contextBuilder.build();
        ProcessCodegen codeGenerator = ProcessCodegen.ofCollectedResources(
                context,
                CollectedResourceProducer.fromFiles(BASE_PATH, OBJECT_VARIABLE_SOURCE_FULL_PATH.toFile()));

        Collection<GeneratedFile> generatedFiles = codeGenerator.generate();
        assertThat(generatedFiles).isNotEmpty();
    }

    @ParameterizedTest
    @MethodSource("org.kie.kogito.codegen.api.utils.KogitoContextTestUtils#contextBuilders")
    public void untypedCollectionVariableProcessGeneratesWithoutError(KogitoBuildContext.Builder contextBuilder) {
        KogitoBuildContext context = contextBuilder.build();
        ProcessCodegen codeGenerator = ProcessCodegen.ofCollectedResources(
                context,
                CollectedResourceProducer.fromFiles(BASE_PATH, UNTYPED_COLLECTION_VARIABLE_SOURCE_FULL_PATH.toFile()));

        Collection<GeneratedFile> generatedFiles = codeGenerator.generate();
        assertThat(generatedFiles).isNotEmpty();
    }

    @ParameterizedTest
    @MethodSource("org.kie.kogito.codegen.api.utils.KogitoContextTestUtils#contextBuilders")
    public void duplicateTasksWithConflictingTypesThrowsException(KogitoBuildContext.Builder contextBuilder) {
        KogitoBuildContext context = contextBuilder.build();
        ProcessCodegen codeGenerator = ProcessCodegen.ofCollectedResources(
                context,
                CollectedResourceProducer.fromFiles(BASE_PATH, DUPLICATE_TASKS_CONFLICTING_TYPES_FULL_PATH.toFile()));

        assertThatThrownBy(codeGenerator::generate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Conflicting types for input parameter 'var'");
    }

    @ParameterizedTest
    @MethodSource("org.kie.kogito.codegen.api.utils.KogitoContextTestUtils#contextBuilders")
    public void duplicateWorkItemsGenerateSeparateModelsPerNode(KogitoBuildContext.Builder contextBuilder) {
        KogitoBuildContext context = contextBuilder.build();
        ProcessCodegen codeGenerator = ProcessCodegen.ofCollectedResources(
                context,
                CollectedResourceProducer.fromFiles(BASE_PATH, DUPLICATE_WORKITEMS_FULL_PATH.toFile()));

        Collection<GeneratedFile> generatedFiles = codeGenerator.generate();
        assertThat(generatedFiles).isNotEmpty();

        List<String> generatedPaths = generatedFiles.stream()
                .map(GeneratedFile::relativePath)
                .collect(Collectors.toList());

        // Regular work items are never grouped: each node has its own model, named after the node id
        assertThat(generatedPaths)
                .filteredOn(path -> path.contains("_TaskInput.java"))
                .hasSize(2)
                .noneMatch(path -> path.contains("Rest_Call"));
    }

    @ParameterizedTest
    @MethodSource("org.kie.kogito.codegen.api.utils.KogitoContextTestUtils#contextBuilders")
    public void workItemsWithSharedTaskNameInputGenerateSeparateModels(KogitoBuildContext.Builder contextBuilder) {
        KogitoBuildContext context = contextBuilder.build();
        ProcessCodegen codeGenerator = ProcessCodegen.ofCollectedResources(
                context,
                CollectedResourceProducer.fromFiles(BASE_PATH, DUPLICATE_WORKITEMS_SHARED_TASK_NAME_FULL_PATH.toFile()));

        Collection<GeneratedFile> generatedFiles = codeGenerator.generate();
        assertThat(generatedFiles).isNotEmpty();

        List<String> generatedPaths = generatedFiles.stream()
                .map(GeneratedFile::relativePath)
                .collect(Collectors.toList());

        // Both service tasks declare the same TaskName input, but regular work items are not grouped by it
        assertThat(generatedPaths)
                .filteredOn(path -> path.contains("_TaskInput.java"))
                .hasSize(2)
                .noneMatch(path -> path.contains("SharedTaskName"));
    }

    @ParameterizedTest
    @MethodSource("org.kie.kogito.codegen.api.utils.KogitoContextTestUtils#contextBuilders")
    public void taskNamesSanitizedToSameClassNameThrowsException(KogitoBuildContext.Builder contextBuilder) {
        KogitoBuildContext context = contextBuilder.build();
        ProcessCodegen codeGenerator = ProcessCodegen.ofCollectedResources(
                context,
                CollectedResourceProducer.fromFiles(BASE_PATH, DUPLICATE_TASKS_SANITIZED_COLLISION_FULL_PATH.toFile()));

        // "My Task", "My-Task", "My.Task" and "My_Task" are different task names that generate the same model classes
        assertThatThrownBy(codeGenerator::generate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("resolve to the same generated model class 'com.example.tasknames.MatchingTaskNames_My_Task_TaskModel'");
    }

    private static Stream<Arguments> frameworkContextBuilders() {
        return Stream.of(
                Arguments.of(QuarkusKogitoBuildContext.builder()),
                Arguments.of(SpringBootKogitoBuildContext.builder()));
    }

    @ParameterizedTest
    @MethodSource("frameworkContextBuilders")
    public void generateFailsWhenFaultToleranceEnabledAndTransactionsDisabled(KogitoBuildContext.Builder contextBuilder) {
        KogitoBuildContext context = contextBuilder
                .withClassAvailabilityResolver(mockClassAvailabilityResolver(
                        List.of(KogitoCodeGenConstants.QUARKUS_TRANSACTION_MANAGER_CLASS, KogitoCodeGenConstants.SPRING_TRANSACTION_MANAGER_CLASS), emptyList()))
                .build();
        context.setApplicationProperty("kogito.transactionEnabled", "false");
        context.setApplicationProperty("kogito.faultToleranceEnabled", "true");

        ProcessCodegen codeGenerator = ProcessCodegen.ofCollectedResources(
                context,
                CollectedResourceProducer.fromFiles(BASE_PATH, MESSAGE_USERTASK_SOURCE_FULL_SOURCE.toFile()));

        assertThatThrownBy(codeGenerator::generate)
                .isInstanceOf(ProcessCodegenException.class)
                .hasMessageContaining("kogito.faultToleranceEnabled=true")
                .hasMessageContaining("kogito.transactionEnabled=false");
    }
}
