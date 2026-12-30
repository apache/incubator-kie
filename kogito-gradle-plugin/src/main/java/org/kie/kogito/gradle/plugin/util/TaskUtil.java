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
package org.kie.kogito.gradle.plugin.util;

import java.io.File;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.gradle.api.artifacts.component.ComponentIdentifier;
import org.gradle.api.artifacts.component.ModuleComponentIdentifier;
import org.gradle.api.artifacts.component.ProjectComponentIdentifier;
import org.gradle.api.artifacts.result.ResolvedArtifactResult;
import org.gradle.api.artifacts.type.ArtifactTypeDefinition;
import org.kie.kogito.codegen.manager.util.CodeGenManagerUtil;

public final class TaskUtil {

    public static Set<URI> getProjectFiles(final Set<ResolvedArtifactResult> compileClasspathArtifacts,
            final Set<ResolvedArtifactResult> runtimeClasspathArtifacts,
            final Set<File> classesDirs) {
        final Set<URI> toReturn = Stream.concat(compileClasspathArtifacts.stream(), runtimeClasspathArtifacts.stream())
                .filter(artifact -> ArtifactTypeDefinition.JAR_TYPE.equals(artifact.getVariant().getAttributes().getAttribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE)))
                .map(ResolvedArtifactResult::getFile)
                .filter(File::isFile)
                .map(File::toURI)
                .collect(Collectors.toCollection(HashSet::new));
        classesDirs.forEach(classesDirectory -> toReturn.add(classesDirectory.toURI()));
        return toReturn;
    }

    public static List<String> getRuntimeClasspathElements(final Set<ResolvedArtifactResult> runtimeClasspathArtifacts,
            final Set<File> classesDirs) {
        final List<String> toReturn = runtimeClasspathArtifacts.stream()
                .map(ResolvedArtifactResult::getFile)
                .map(File::getPath)
                .collect(Collectors.toCollection(ArrayList::new));
        classesDirs.forEach(classesDirectory -> toReturn.add(classesDirectory.getAbsolutePath()));
        return toReturn;
    }

    public static boolean hasDependency(final Set<ResolvedArtifactResult> compileClasspathArtifacts,
            final Set<ResolvedArtifactResult> runtimeClasspathArtifacts,
            final CodeGenManagerUtil.Framework framework) {
        return Stream.concat(compileClasspathArtifacts.stream(), runtimeClasspathArtifacts.stream())
                .map(artifact -> componentName(artifact.getId().getComponentIdentifier()))
                .anyMatch(name -> name.contains(framework.toName()));
    }

    private static String componentName(final ComponentIdentifier componentIdentifier) {
        if (componentIdentifier instanceof ModuleComponentIdentifier moduleComponentIdentifier) {
            return moduleComponentIdentifier.getModule();
        }
        if (componentIdentifier instanceof ProjectComponentIdentifier projectComponentIdentifier) {
            return projectComponentIdentifier.getProjectName();
        }
        return "";
    }

    private TaskUtil() {
        // Creating instances of util classes is forbidden.
    }
}
