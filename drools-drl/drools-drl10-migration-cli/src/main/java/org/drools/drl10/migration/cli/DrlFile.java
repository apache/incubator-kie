/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.drools.drl10.migration.cli;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.util.Arrays;

/**
 * A DRL file read as strict UTF-8. A leading byte order mark is kept aside so that it is not seen by the
 * lexer, and is written back unchanged.
 */
public record DrlFile(Path path, String content, boolean hasBom) {

    private static final byte[] UTF8_BOM = { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF };

    /**
     * @throws CharacterCodingException if the file is not valid UTF-8
     */
    public static DrlFile read(Path path) throws IOException {
        byte[] bytes = Files.readAllBytes(path);
        boolean hasBom = bytes.length >= UTF8_BOM.length && Arrays.equals(bytes, 0, UTF8_BOM.length, UTF8_BOM, 0, UTF8_BOM.length);
        int offset = hasBom ? UTF8_BOM.length : 0;
        String content = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, offset, bytes.length - offset))
                .toString();
        return new DrlFile(path, content, hasBom);
    }

    public void write(String newContent) throws IOException {
        byte[] encoded = newContent.getBytes(StandardCharsets.UTF_8);
        if (hasBom) {
            byte[] withBom = new byte[UTF8_BOM.length + encoded.length];
            System.arraycopy(UTF8_BOM, 0, withBom, 0, UTF8_BOM.length);
            System.arraycopy(encoded, 0, withBom, UTF8_BOM.length, encoded.length);
            encoded = withBom;
        }
        writeAtomically(path.toRealPath(), encoded); // through a symbolic link, to the file it links to
    }

    /**
     * Writes to a temporary file next to the target and moves it over the target, so that a failed write does not leave
     * the target truncated. The target keeps its permissions; a file that is not writable stays unchanged.
     */
    private static void writeAtomically(Path target, byte[] bytes) throws IOException {
        if (!Files.isWritable(target)) {
            throw new AccessDeniedException(target.toString());
        }
        Path temp;
        try {
            temp = Files.createTempFile(target.getParent(), target.getFileName().toString(), ".tmp");
        } catch (AccessDeniedException e) { // a directory where no file can be created: write in place
            Files.write(target, bytes);
            return;
        }
        try {
            Files.write(temp, bytes);
            PosixFileAttributeView permissions = Files.getFileAttributeView(target, PosixFileAttributeView.class);
            if (permissions != null) {
                Files.setPosixFilePermissions(temp, permissions.readAttributes().permissions());
            }
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
