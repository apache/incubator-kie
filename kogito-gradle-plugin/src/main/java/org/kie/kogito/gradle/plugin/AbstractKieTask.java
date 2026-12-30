/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 *
 */
package org.kie.kogito.gradle.plugin;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.inject.Inject;

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.artifacts.result.ResolvedArtifactResult;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputDirectory;
import org.kie.kogito.codegen.manager.BuilderManager;
import org.kie.kogito.codegen.manager.util.CodeGenManagerUtil;
import org.kie.kogito.gradle.plugin.util.TaskUtil;

public abstract class AbstractKieTask extends DefaultTask {

    @Input
    private Property<String> jsonSchemaVersion;

    @OutputDirectory
    protected Property<File> generatedSourcesDir;

    @Internal
    protected Property<File> projectBaseDir;

    @Internal
    protected String gradleCompilerJavaVersion;

    @OutputDirectory
    protected Property<File> projectBuildOutputDirectory;

    @Internal
    private final SetProperty<ResolvedArtifactResult> compileClasspathArtifacts;

    @Internal
    private final SetProperty<ResolvedArtifactResult> runtimeClasspathArtifacts;

    @Internal
    private final ConfigurableFileCollection classesDirs;

    @Internal
    private final Property<String> projectGroup;

    @Internal
    private final Property<String> projectName;

    @Internal
    private final Property<String> projectVersion;

    @Internal
    private final Property<String> sourceEncoding;

    @Internal
    protected Map<String, String> properties;

    @Inject
    protected AbstractKieTask(KogitoGradleExtension kogitoGradleExtension) {
        projectBaseDir = kogitoGradleExtension.getProjectBaseDir();
        generatedSourcesDir = kogitoGradleExtension.getGeneratedSourcesDir();
        projectBuildOutputDirectory = kogitoGradleExtension.getProjectBuildOutputDirectory();
        jsonSchemaVersion = kogitoGradleExtension.getJsonSchemaVersion();
        ObjectFactory objects = getProject().getObjects();
        compileClasspathArtifacts = objects.setProperty(ResolvedArtifactResult.class);
        runtimeClasspathArtifacts = objects.setProperty(ResolvedArtifactResult.class);
        classesDirs = objects.fileCollection();
        projectGroup = objects.property(String.class);
        projectName = objects.property(String.class);
        projectVersion = objects.property(String.class);
        sourceEncoding = objects.property(String.class);
    }

    protected void buildProject() {
        getLogger().lifecycle("buildProject");
        executionLog();
        try {
            Set<URI> projectFilesUris = TaskUtil.getProjectFiles(compileClasspathArtifacts.get(), runtimeClasspathArtifacts.get(), classesDirs.getFiles());
            List<String> classpathElements = TaskUtil.getRuntimeClasspathElements(runtimeClasspathArtifacts.get(), classesDirs.getFiles());
            classpathElements.forEach(classpathElement -> getLogger().lifecycle("classpath element: " + classpathElement));
            String jsonSchemaString = jsonSchemaVersion.isPresent() ? jsonSchemaVersion.get() : null;
            BuilderManager.BuildInfo buildInfo = new BuilderManager.BuildInfo(projectFilesUris,
                    projectBaseDir.get().toPath(),
                    projectBuildOutputDirectory.get().toPath(),
                    projectGroup.get(),
                    projectName.get(),
                    projectVersion.get(),
                    sourceEncoding.getOrElse("UTF-8"),
                    gradleCompilerJavaVersion,
                    jsonSchemaString,
                    false,
                    false,
                    false,
                    classpathElements,
                    discoverFramework(),
                    properties);
            BuilderManager.build(buildInfo);
        } catch (IOException e) {
            throw new GradleException("Error building project", e);
        }
    }

    public Property<File> getProjectBaseDir() {
        return projectBaseDir;
    }

    public Property<File> getGeneratedSourcesDir() {
        return generatedSourcesDir;
    }

    public Property<File> getProjectBuildOutputDirectory() {
        return projectBuildOutputDirectory;
    }

    public Property<String> getJsonSchemaVersion() {
        return jsonSchemaVersion;
    }

    public SetProperty<ResolvedArtifactResult> getCompileClasspathArtifacts() {
        return compileClasspathArtifacts;
    }

    public SetProperty<ResolvedArtifactResult> getRuntimeClasspathArtifacts() {
        return runtimeClasspathArtifacts;
    }

    public ConfigurableFileCollection getClassesDirs() {
        return classesDirs;
    }

    public Property<String> getProjectGroup() {
        return projectGroup;
    }

    public Property<String> getProjectName() {
        return projectName;
    }

    public Property<String> getProjectVersion() {
        return projectVersion;
    }

    public Property<String> getSourceEncoding() {
        return sourceEncoding;
    }

    public String getGradleCompilerJavaVersion() {
        return gradleCompilerJavaVersion;
    }

    public void setGradleCompilerJavaVersion(String gradleCompilerJavaVersion) {
        this.gradleCompilerJavaVersion = gradleCompilerJavaVersion;
    }

    protected void executionLog() {
        getLogger().lifecycle("Project base directory: " + projectBaseDir.get());
        getLogger().lifecycle("Build output directory: " + projectBuildOutputDirectory.get());
        getLogger().lifecycle("Generated sources directory: " + generatedSourcesDir.get());
        String jsonSchemaString = jsonSchemaVersion.isPresent() ? jsonSchemaVersion.get() : null;
        getLogger().lifecycle("Json schema version: " + jsonSchemaString);
        getLogger().lifecycle("===================================");
    }

    CodeGenManagerUtil.Framework discoverFramework() {
        Set<ResolvedArtifactResult> compileArtifacts = compileClasspathArtifacts.get();
        Set<ResolvedArtifactResult> runtimeArtifacts = runtimeClasspathArtifacts.get();
        if (TaskUtil.hasDependency(compileArtifacts, runtimeArtifacts, CodeGenManagerUtil.Framework.QUARKUS)) {
            return CodeGenManagerUtil.Framework.QUARKUS;
        }

        if (TaskUtil.hasDependency(compileArtifacts, runtimeArtifacts, CodeGenManagerUtil.Framework.SPRING)) {
            return CodeGenManagerUtil.Framework.SPRING;
        }

        return CodeGenManagerUtil.Framework.NONE;
    }

}
