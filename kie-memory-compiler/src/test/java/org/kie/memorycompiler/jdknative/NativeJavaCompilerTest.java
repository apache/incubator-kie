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
package org.kie.memorycompiler.jdknative;

import static java.util.Collections.singletonMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import javax.tools.JavaCompiler;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kie.memorycompiler.KieMemoryCompiler;
import org.kie.memorycompiler.KieMemoryCompilerException;

public class NativeJavaCompilerTest {

	@Test
	public void simulateJre() {
		NativeJavaCompiler compiler = new NativeJavaCompiler(new NullJavaCompilerFinder());

		assertThatExceptionOfType(KieMemoryCompilerException.class).isThrownBy(() -> compiler.compile(null, null, null, null, null));
	}

	@Test
	public void simulateJreWithException() {
		NativeJavaCompiler compiler = new NativeJavaCompiler(new ExceptionThrowingJavaCompilerFinder());

		assertThatExceptionOfType(KieMemoryCompilerException.class).isThrownBy(() -> compiler.compile(null, null, null, null, null));
	}
	
	/**
	 * Dependencies can be exposed by the classloader as an exploded directory (e.g. a reactor module's target/classes)
	 * rather than as a jar. Classes in such a directory must still be visible to the in-memory compiler.
	 */
	@Test
	public void compileAgainstClassesInExplodedDirectory(@TempDir Path classesDir) throws Exception {
		assertCompilesAgainstExplodedDirectory(classesDir);
	}

	/**
	 * A directory whose path contains characters that are percent-encoded in a file URL (e.g. a space) must be
	 * decoded before it is tested for being a directory.
	 */
	@Test
	public void compileAgainstClassesInExplodedDirectoryWithSpaceInPath(@TempDir Path tempDir) throws Exception {
		assertCompilesAgainstExplodedDirectory(Files.createDirectories(tempDir.resolve("dir with space")));
	}

	private void assertCompilesAgainstExplodedDirectory(Path classesDir) throws Exception {
		Map<String, byte[]> dependency = KieMemoryCompiler.compileNoLoad(
				singletonMap("extdir.Dependency", "package extdir; public class Dependency { public int value() { return 42; } }"),
				getClass().getClassLoader());
		Path dependencyClass = classesDir.resolve("extdir/Dependency.class");
		Files.createDirectories(dependencyClass.getParent());
		Files.write(dependencyClass, dependency.get("extdir.Dependency"));

		try (URLClassLoader classLoader = new URLClassLoader(new URL[] {classesDir.toUri().toURL()}, getClass().getClassLoader())) {
			Map<String, byte[]> compiled = KieMemoryCompiler.compileNoLoad(
					singletonMap("extdir.client.Client", "package extdir.client; public class Client { public int value() { return new extdir.Dependency().value(); } }"),
					classLoader);

			assertThat(compiled).containsKey("extdir.client.Client");
		}
	}

	private static class NullJavaCompilerFinder implements JavaCompilerFinder {

		@Override
		public JavaCompiler getJavaCompiler() {
			return null;
		}
	}
	
	private static class ExceptionThrowingJavaCompilerFinder implements JavaCompilerFinder {

		@Override
		public JavaCompiler getJavaCompiler() {
			throw new RuntimeException("Test exception");
		}
	}


}
