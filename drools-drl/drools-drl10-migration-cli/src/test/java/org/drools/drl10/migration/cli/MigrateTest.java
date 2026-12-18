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

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URISyntaxException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.drools.drl10.migration.DrlMigration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class MigrateTest {

    private static final String CUSTOMERS = "customers/legacy-customer-rules.drl";
    private static final String ORDERS = "orders/nested/legacy-order-rules.drl";
    private static final String ANNOTATIONS = "annotations/trailing-annotation-ok.drl";
    private static final String ALREADY_MIGRATED = "already-migrated/no-change-needed.drl";

    @TempDir
    Path tmp;

    Path rules;

    @BeforeEach
    void copySamples() throws IOException, URISyntaxException {
        Path samples = Path.of(getClass().getClassLoader().getResource("samples").toURI());
        rules = tmp.resolve("rules");
        try (Stream<Path> files = Files.walk(samples)) {
            for (Path source : files.filter(Files::isRegularFile).toList()) {
                Path copy = rules.resolve(samples.relativize(source).toString());
                Files.createDirectories(copy.getParent());
                Files.copy(source, copy);
            }
        }
    }

    @Test
    void migratesDirectoryAndCreatesBackup() throws IOException {
        String customersBefore = read(CUSTOMERS);
        String ordersBefore = read(ORDERS);
        String annotationsBefore = read(ANNOTATIONS);
        String alreadyMigratedBefore = read(ALREADY_MIGRATED);

        Result result = run("migrate", rules.toString());

        assertThat(result.exitCode).isZero();
        assertThat(read(CUSTOMERS)).isEqualTo(migrate(customersBefore)).isNotEqualTo(customersBefore);
        assertThat(read(ORDERS)).isEqualTo(migrate(ordersBefore)).isNotEqualTo(ordersBefore);
        assertThat(read(ANNOTATIONS)).isEqualTo(annotationsBefore);
        assertThat(read(ALREADY_MIGRATED)).isEqualTo(alreadyMigratedBefore);
        assertThat(findBackups(tmp.resolve(".drl10-migration-backups"), "rules/" + CUSTOMERS)).singleElement()
                .satisfies(backup -> assertThat(Files.readString(backup)).isEqualTo(customersBefore));
        assertThat(result.out.lines().filter(line -> line.startsWith("Rewrote: "))).hasSize(2);
        assertThat(result.out).contains("Changed: 2 file(s)");
    }

    @Test
    void dryRunChangesNothing() throws IOException {
        String customersBefore = read(CUSTOMERS);

        Result result = run("migrate", rules.toString(), "--dry-run");

        assertThat(result.exitCode).isZero();
        assertThat(read(CUSTOMERS)).isEqualTo(customersBefore);
        assertThat(tmp.resolve(".drl10-migration-backups")).doesNotExist();
        assertThat(result.out.lines().filter(line -> line.startsWith("Would rewrite: "))).hasSize(2);
        assertThat(result.out).contains("Mode: dry-run");
    }

    @Test
    void noBackup() throws IOException {
        String customersBefore = read(CUSTOMERS);

        Result result = run("migrate", rules.toString(), "--no-backup");

        assertThat(result.exitCode).isZero();
        assertThat(read(CUSTOMERS)).isEqualTo(migrate(customersBefore));
        assertThat(tmp.resolve(".drl10-migration-backups")).doesNotExist();
        assertThat(result.out).contains("Backup: disabled");
    }

    @Test
    void customBackupDir() throws IOException {
        String customersBefore = read(CUSTOMERS);
        Path backupDir = tmp.resolve("bk");

        Result result = run("migrate", rules.toString(), "--backup-dir", backupDir.toString());

        assertThat(result.exitCode).isZero();
        assertThat(findBackups(backupDir, "rules/" + CUSTOMERS)).singleElement()
                .satisfies(backup -> assertThat(Files.readString(backup)).isEqualTo(customersBefore));
        assertThat(tmp.resolve(".drl10-migration-backups")).doesNotExist();
    }

    @Test
    void customBackupDirCanBeReused() throws IOException {
        String customersBefore = read(CUSTOMERS);
        Path backupDir = tmp.resolve("bk");
        run("migrate", rules.toString(), "--backup-dir", backupDir.toString());
        String otherLegacy = customersBefore.replace("rule \"", "rule \"other ");
        Files.writeString(rules.resolve(CUSTOMERS), otherLegacy);

        Result result = run("migrate", rules.toString(), "--backup-dir", backupDir.toString());

        assertThat(result.exitCode).isZero();
        assertThat(read(CUSTOMERS)).isEqualTo(migrate(otherLegacy));
        assertThat(findBackups(backupDir, "rules/" + CUSTOMERS)).map(Files::readString)
                .as("the second run must keep the backups of the first one")
                .containsExactlyInAnyOrder(customersBefore, otherLegacy);
    }

    @Test
    void continuesAfterAFileThatCannotBeWritten() throws IOException {
        String legacy = read(CUSTOMERS);
        Path a = Files.writeString(rules.resolve("a.drl"), legacy);
        Path b = Files.writeString(rules.resolve("b.drl"), legacy);
        Path c = Files.writeString(rules.resolve("c.drl"), legacy);
        assertThat(b.toFile().setWritable(false)).isTrue();
        try {
            Result result = run("migrate", rules.toString(), "--no-backup");

            assertThat(result.exitCode).isEqualTo(1);
            assertThat(a).hasContent(migrate(legacy));
            assertThat(b).hasContent(legacy);
            assertThat(c).hasContent(migrate(legacy));
            assertThat(result.err).contains("Failed: " + b);
            assertThat(result.out).contains("Failed: 1 file(s)");
        } finally {
            b.toFile().setWritable(true);
        }
    }

    @Test
    void backupDirNextToTheFile() throws IOException {
        Path file = rules.resolve(CUSTOMERS);
        String customersBefore = Files.readString(file);

        Result result = run("migrate", file.toString(), "--backup-dir", file.getParent().toString());

        assertThat(result.exitCode).isZero();
        assertThat(file).hasContent(migrate(customersBefore));
        assertThat(findBackups(file.getParent(), file.getFileName().toString())).singleElement()
                .satisfies(backup -> assertThat(Files.readString(backup)).isEqualTo(customersBefore));
    }

    @Test
    void continuesAfterADirectoryThatCannotBeRead() throws IOException {
        Path locked = Files.createDirectories(rules.resolve("locked"));
        Files.writeString(locked.resolve("hidden.drl"), read(CUSTOMERS));
        String customersBefore = read(CUSTOMERS);
        assumeTrue(locked.toFile().setReadable(false));
        try {
            assumeFalse(Files.isReadable(locked), "running as a user who can read any directory");

            Result result = run("migrate", rules.toString(), "--no-backup");

            assertThat(result.exitCode).isEqualTo(1);
            assertThat(read(CUSTOMERS)).isEqualTo(migrate(customersBefore));
            assertThat(result.err).contains("Failed: " + locked);
            assertThat(result.out).contains("Failed: 1 file(s)");
        } finally {
            locked.toFile().setReadable(true);
        }
    }

    @Test
    void migratesDirectoryThroughSymbolicLink() throws IOException {
        Path link = tmp.resolve("rules-link");
        try {
            Files.createSymbolicLink(link, rules);
        } catch (UnsupportedOperationException | IOException e) {
            assumeTrue(false, "symbolic links are not supported: " + e);
        }
        String customersBefore = read(CUSTOMERS);

        Result result = run("migrate", link.toString());

        assertThat(result.exitCode).isZero();
        assertThat(read(CUSTOMERS)).isEqualTo(migrate(customersBefore));
        assertThat(result.out).contains("Rewrote: " + link.resolve(CUSTOMERS));
        assertThat(findBackups(tmp.resolve(".drl10-migration-backups"), "rules-link/" + CUSTOMERS)).singleElement()
                .satisfies(backup -> assertThat(Files.readString(backup)).isEqualTo(customersBefore));
    }

    @Test
    void doesNotMigrateDefaultBackups() throws IOException {
        String customersBefore = read(CUSTOMERS);
        run("migrate", rules.toString());
        Path backup = findBackups(tmp.resolve(".drl10-migration-backups"), "rules/" + CUSTOMERS).get(0);

        run("migrate", tmp.toString(), "--no-backup");

        assertThat(backup).hasContent(customersBefore);
    }

    @Test
    void doesNotMigrateBackupDirInsideTarget() throws IOException {
        String customersBefore = read(CUSTOMERS);
        Path backupDir = rules.resolve("bk");
        run("migrate", rules.toString(), "--backup-dir", backupDir.toString());
        Files.writeString(rules.resolve(CUSTOMERS), customersBefore);

        Result result = run("migrate", rules.toString(), "--backup-dir", backupDir.toString());

        assertThat(findBackups(backupDir, "rules/" + CUSTOMERS)).hasSize(2)
                .allSatisfy(backup -> assertThat(Files.readString(backup)).isEqualTo(customersBefore));
        assertThat(findBackups(backupDir, "rules/bk")).isEmpty();
        assertThat(result.out).contains("Scanned: 4 file(s)", "Changed: 1 file(s)");
    }

    @Test
    void warningsNameTheFile() {
        Logger logger = (Logger) LoggerFactory.getLogger("org.drools.drl10.migration");
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            run("migrate", rules.toString(), "--no-backup");
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list).isNotEmpty()
                .allSatisfy(event -> assertThat(event.getMDCPropertyMap()).containsEntry("file", rules.resolve(ORDERS).toString()));
    }

    @Test
    void singleFileTarget() throws IOException {
        String customersBefore = read(CUSTOMERS);
        String ordersBefore = read(ORDERS);

        Result result = run("migrate", rules.resolve(CUSTOMERS).toString());

        assertThat(result.exitCode).isZero();
        assertThat(read(CUSTOMERS)).isEqualTo(migrate(customersBefore));
        assertThat(read(ORDERS)).isEqualTo(ordersBefore);
        assertThat(findBackups(rules.resolve("customers/.drl10-migration-backups"), "legacy-customer-rules.drl")).singleElement()
                .satisfies(backup -> assertThat(Files.readString(backup)).isEqualTo(customersBefore));
    }

    @Test
    void extensionFilter() throws IOException {
        String legacy = read(CUSTOMERS);
        Path upperCase = Files.writeString(rules.resolve("RULES.DRL"), legacy);
        Path backupFile = Files.writeString(rules.resolve("x.drl.bak"), legacy);
        Path textFile = Files.writeString(rules.resolve("x.txt"), legacy);

        run("migrate", rules.toString(), "--no-backup");

        assertThat(upperCase).hasContent(migrate(legacy));
        assertThat(backupFile).hasContent(legacy);
        assertThat(textFile).hasContent(legacy);
    }

    @Test
    void noChangesNeeded() throws IOException {
        Path target = rules.resolve("already-migrated");

        Result result = run("migrate", target.toString());

        assertThat(result.exitCode).isZero();
        assertThat(result.out).contains("No changes needed");
        assertThat(rules.resolve(".drl10-migration-backups")).doesNotExist();
    }

    @Test
    void skipsNonUtf8File() throws IOException {
        byte[] shiftJis = ("// 日本語コメント\n" + read(CUSTOMERS)).getBytes(Charset.forName("Shift_JIS"));
        Path nonUtf8 = rules.resolve("sjis.drl");
        Files.write(nonUtf8, shiftJis);
        String customersBefore = read(CUSTOMERS);

        Result result = run("migrate", rules.toString());

        assertThat(result.exitCode).isEqualTo(1);
        assertThat(Files.readAllBytes(nonUtf8)).isEqualTo(shiftJis);
        assertThat(findBackups(tmp.resolve(".drl10-migration-backups"), "rules/sjis.drl")).isEmpty();
        assertThat(result.err).contains("Skipped (not valid UTF-8): " + nonUtf8);
        assertThat(read(CUSTOMERS)).isEqualTo(migrate(customersBefore));
        assertThat(result.out).contains("Skipped: 1 file(s)");
    }

    @Test
    void skipsFileThatCannotBeParsed() throws IOException {
        String broken = "rule R\nwhen\n    Person(name == \"Mark\" ||\nthen\nend\n";
        Path file = Files.writeString(rules.resolve("broken.drl"), broken);

        Result result = run("migrate", rules.toString());

        assertThat(result.exitCode).isEqualTo(1);
        assertThat(file).hasContent(broken);
        assertThat(result.err).contains("Skipped (cannot parse): " + file + ": line ");
        assertThat(result.out).contains("Changed: 2 file(s)", "Skipped: 1 file(s)");
    }

    @Test
    void skipsFileThatNeedsManualMigration() throws IOException {
        String drl = "rule R\nwhen\n    Person( age ((> 30 && < 40) || (> 10 && < 20)) )\nthen\nend\n";
        Path file = Files.writeString(rules.resolve("nested.drl"), drl);

        Result result = run("migrate", rules.toString());

        assertThat(result.exitCode).isEqualTo(1);
        assertThat(file).hasContent(drl);
        assertThat(result.err).contains("Skipped (needs manual migration): " + file + ": line 3:");
    }

    @Test
    void keepsBom() throws IOException {
        byte[] bom = { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF };
        Path file = rules.resolve(CUSTOMERS);
        byte[] content = Files.readAllBytes(file);
        byte[] withBom = new byte[bom.length + content.length];
        System.arraycopy(bom, 0, withBom, 0, bom.length);
        System.arraycopy(content, 0, withBom, bom.length, content.length);
        Files.write(file, withBom);

        run("migrate", rules.toString(), "--no-backup");

        byte[] after = Files.readAllBytes(file);
        assertThat(after).startsWith(bom);
        assertThat(new String(after, bom.length, after.length - bom.length, StandardCharsets.UTF_8))
                .isEqualTo(migrate(new String(content, StandardCharsets.UTF_8)));
    }

    @Test
    void backupDirWithNoBackupIsUsageError() {
        assertThat(run("migrate", rules.toString(), "--no-backup", "--backup-dir", "x").exitCode).isEqualTo(2);
    }

    @Test
    void unknownOptionIsUsageError() {
        assertThat(run("migrate", rules.toString(), "--foo").exitCode).isEqualTo(2);
    }

    @Test
    void missingTargetIsError() {
        Result result = run("migrate", tmp.resolve("does-not-exist").toString());

        assertThat(result.exitCode).isEqualTo(2);
        assertThat(result.err).contains("Target does not exist: ");
    }

    @Test
    void fileTargetWithoutDrlExtensionIsError() throws IOException {
        Path file = Files.writeString(rules.resolve("legacy.rule"), read(CUSTOMERS));

        Result result = run("migrate", file.toString());

        assertThat(result.exitCode).isEqualTo(2);
        assertThat(result.err).contains("Not a .drl file: " + file);
    }

    private record Result(int exitCode, String out, String err) {
    }

    @Test
    void dropsAgendaGroupWhenAnotherFileSetsRuleflowGroupForThePackage() throws IOException {
        Path dir = tmp.resolve("packages");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("a.drl"), "package p;\nruleflow-group \"P\";\nrule A\nwhen\nthen\nend\n");
        Files.writeString(dir.resolve("b.drl"), "package p;\nrule B agenda-group \"G\"\nwhen\nthen\nend\n");
        Files.writeString(dir.resolve("c.drl"), "package q;\nrule C agenda-group \"G\"\nwhen\nthen\nend\n");

        Logger logger = (Logger) LoggerFactory.getLogger("org.drools.drl10.migration");
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        Result result;
        try {
            result = run("migrate", dir.toString(), "--no-backup");
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(result.exitCode).isZero();
        assertThat(Files.readString(dir.resolve("b.drl"))).isEqualTo("package p;\nrule B\nwhen\nthen\nend\n");
        assertThat(appender.list).singleElement().satisfies(event -> {
            assertThat(event.getMDCPropertyMap()).containsEntry("file", dir.resolve("b.drl").toString());
            assertThat(event.getFormattedMessage()).contains("ruleflow-group set for package p in another file");
        });
        assertThat(Files.readString(dir.resolve("c.drl"))).isEqualTo("package q;\nrule C ruleflow-group \"G\"\nwhen\nthen\nend\n");
    }

    @Test
    void backupRootOfAFileSystemRootIsTheTimestampDirectory() throws IOException {
        Path fileSystemRoot = tmp.getRoot();

        Path backupRoot = Migrate.createBackupRoot(tmp.resolve("backups"), fileSystemRoot);

        assertThat(backupRoot.getParent()).isEqualTo(tmp.resolve("backups"));
        assertThat(backupRoot).isDirectory();
    }

    private static Result run(String... args) {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        CommandLine cmd = new CommandLine(new App());
        cmd.setOut(new PrintWriter(out, true));
        cmd.setErr(new PrintWriter(err, true));
        int exitCode = cmd.execute(args);
        return new Result(exitCode, out.toString(), err.toString());
    }

    private String read(String sample) throws IOException {
        return Files.readString(rules.resolve(sample));
    }

    private static String migrate(String drl) {
        return new DrlMigration().rewrite(drl);
    }

    /**
     * Backups live under {@code <root>/<timestamp>/<relativePath>}.
     */
    private static List<Path> findBackups(Path root, String relativePath) throws IOException {
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> timestamps = Files.list(root)) {
            return timestamps.map(timestamp -> timestamp.resolve(relativePath)).filter(Files::exists).toList();
        }
    }
}
