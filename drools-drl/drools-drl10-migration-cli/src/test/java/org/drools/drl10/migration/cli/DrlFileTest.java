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
package org.drools.drl10.migration.cli;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class DrlFileTest {

    private static final byte[] BOM = { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF };

    @TempDir
    Path dir;

    @Test
    void writeKeepsPermissions() throws IOException {
        Path file = write("old".getBytes(StandardCharsets.UTF_8));
        assumeTrue(Files.getFileAttributeView(file, PosixFileAttributeView.class) != null, "POSIX permissions");
        Set<PosixFilePermission> permissions = PosixFilePermissions.fromString("rwxr-x---");
        Files.setPosixFilePermissions(file, permissions);

        DrlFile.read(file).write("new");

        assertThat(file).hasContent("new");
        assertThat(Files.getPosixFilePermissions(file)).isEqualTo(permissions);
    }

    @Test
    void writesThroughSymbolicLink() throws IOException {
        Path file = write("old".getBytes(StandardCharsets.UTF_8));
        Path link = dir.resolve("link.drl");
        try {
            Files.createSymbolicLink(link, file);
        } catch (UnsupportedOperationException | IOException e) {
            assumeTrue(false, "symbolic links are not supported: " + e);
        }

        DrlFile.read(link).write("new");

        assertThat(Files.isSymbolicLink(link)).isTrue();
        assertThat(file).hasContent("new");
    }

    @Test
    void writeLeavesNoTemporaryFile() throws IOException {
        Path file = write("old".getBytes(StandardCharsets.UTF_8));

        DrlFile.read(file).write("new");

        try (Stream<Path> files = Files.list(dir)) {
            assertThat(files).containsExactly(file);
        }
    }

    @Test
    void writesInPlaceInReadOnlyDirectory() throws IOException {
        Path file = write("old".getBytes(StandardCharsets.UTF_8));
        assumeTrue(Files.getFileAttributeView(dir, PosixFileAttributeView.class) != null, "POSIX permissions");
        Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(dir);
        Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("r-x------"));
        try {
            assumeTrue(!Files.isWritable(dir), "the directory is still writable (running as root?)");

            DrlFile.read(file).write("new");

            assertThat(file).hasContent("new");
        } finally {
            Files.setPosixFilePermissions(dir, permissions);
        }
    }

    @Test
    void readsPlainUtf8() throws IOException {
        Path file = write("rule R\nwhen\nthen\nend\n".getBytes(StandardCharsets.UTF_8));

        DrlFile drl = DrlFile.read(file);

        assertThat(drl.content()).isEqualTo("rule R\nwhen\nthen\nend\n");
        assertThat(drl.hasBom()).isFalse();
    }

    @Test
    void stripsAndRestoresBom() throws IOException {
        byte[] original = concat(BOM, "rule R\r\n".getBytes(StandardCharsets.UTF_8));
        Path file = write(original);

        DrlFile drl = DrlFile.read(file);
        assertThat(drl.content()).isEqualTo("rule R\r\n");
        assertThat(drl.hasBom()).isTrue();

        drl.write(drl.content());
        assertThat(Files.readAllBytes(file)).isEqualTo(original);
    }

    @Test
    void rejectsShiftJis() throws IOException {
        Path file = write("// 日本語コメント\nrule R\nwhen\nthen\nend\n".getBytes(Charset.forName("Shift_JIS")));

        assertThatThrownBy(() -> DrlFile.read(file)).isInstanceOf(CharacterCodingException.class);
    }

    @Test
    void preservesCrlf() throws IOException {
        byte[] original = "rule R\r\nwhen\r\nthen\r\nend\r\n".getBytes(StandardCharsets.UTF_8);
        Path file = write(original);

        DrlFile drl = DrlFile.read(file);
        drl.write(drl.content());

        assertThat(Files.readAllBytes(file)).isEqualTo(original);
    }

    private Path write(byte[] bytes) throws IOException {
        Path file = dir.resolve("rules.drl");
        Files.write(file, bytes);
        return file;
    }

    private static byte[] concat(byte[] a, byte[] b) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(a);
        out.write(b);
        return out.toByteArray();
    }
}
