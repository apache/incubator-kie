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
import java.io.PrintWriter;
import java.nio.charset.MalformedInputException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.BiConsumer;

import org.drools.drl10.migration.AgendaGroupRewriter;
import org.drools.drl10.migration.DrlMigration;
import org.drools.drl10.migration.DrlParseException;
import org.drools.drl10.migration.ManualMigrationRequiredException;
import org.slf4j.MDC;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

@Command(name = "migrate",
        mixinStandardHelpOptions = true,
        description = "Rewrites the legacy DRL syntax of the .drl files under PATH (or of the PATH file) in place.")
public class Migrate implements Callable<Integer> {

    static final String DEFAULT_BACKUP_DIR_NAME = ".drl10-migration-backups";

    /**
     * MDC key holding the file being migrated, so that warnings logged by the rewriters name it.
     */
    static final String MDC_FILE_KEY = "file";

    @Parameters(index = "0", paramLabel = "PATH", description = "A .drl file, or a directory scanned recursively for .drl files.")
    private Path target;

    @Option(names = "--dry-run", description = "Report the files that would be rewritten, without modifying them.")
    private boolean dryRun;

    @Option(names = "--no-backup", description = "Rewrite files in place without creating backups.")
    private boolean noBackup;

    @Option(names = "--backup-dir", paramLabel = "DIR", description = "Store backups under DIR instead of the default " + DEFAULT_BACKUP_DIR_NAME + " directory next to PATH.")
    private Path backupDir;

    @Spec
    private CommandSpec spec;


    @Override
    public Integer call() throws IOException {
        if (noBackup && backupDir != null) {
            throw new CommandLine.ParameterException(spec.commandLine(), "--backup-dir cannot be used together with --no-backup");
        }
        PrintWriter out = spec.commandLine().getOut();
        PrintWriter err = spec.commandLine().getErr();

        Path normalizedTarget = target.toAbsolutePath().normalize();
        if (!Files.exists(normalizedTarget)) {
            err.println("Target does not exist: " + normalizedTarget);
            return 2;
        }
        if (Files.isRegularFile(normalizedTarget) && !isDrlFile(normalizedTarget)) {
            err.println("Not a .drl file: " + normalizedTarget);
            return 2;
        }
        if (!dryRun && !noBackup && backupDir == null && normalizedTarget.getParent() == null) {
            err.println("No directory to put the backups next to " + normalizedTarget + ": use --backup-dir or --no-backup");
            return 2;
        }

        Path normalizedBackupDir = backupDir != null ? backupDir.toAbsolutePath().normalize() : null;
        List<Path> failed = new ArrayList<>();
        List<Path> drlFiles = findDrlFiles(normalizedTarget, normalizedBackupDir, (path, e) -> {
            reportFailure(err, path, e);
            failed.add(path);
        });
        if (drlFiles.isEmpty() && failed.isEmpty()) {
            out.println("No .drl files found under " + normalizedTarget);
            return 0;
        }

        DrlMigration migration = new DrlMigration(packagesSettingRuleflowGroup(drlFiles));

        // Each file is backed up and written right after it is read, so that an edit made meanwhile is not overwritten
        Path root = Files.isDirectory(normalizedTarget) ? normalizedTarget : normalizedTarget.getParent();
        Path backupRoot = null;
        List<Path> skipped = new ArrayList<>();
        int changed = 0;
        for (Path file : drlFiles) {
            MDC.put(MDC_FILE_KEY, file.toString());
            try {
                DrlFile drl = DrlFile.read(file);
                String migrated = migration.rewrite(drl.content());
                if (migrated.equals(drl.content())) {
                    continue;
                }
                if (dryRun) {
                    out.println("Would rewrite: " + file);
                    changed++;
                    continue;
                }
                if (!noBackup) {
                    if (backupRoot == null) {
                        backupRoot = createBackupRoot(normalizedBackupDir != null ? normalizedBackupDir : normalizedTarget.getParent().resolve(DEFAULT_BACKUP_DIR_NAME),
                                                      normalizedTarget);
                    }
                    Path backupFile = backupRoot.resolve(root.relativize(file)).normalize();
                    Files.createDirectories(backupFile.getParent());
                    Files.copy(file, backupFile, StandardCopyOption.COPY_ATTRIBUTES);
                }
                drl.write(migrated);
                out.println("Rewrote: " + file);
                changed++;
            } catch (MalformedInputException e) {
                err.println("Skipped (not valid UTF-8): " + file);
                skipped.add(file);
            } catch (DrlParseException e) {
                String reason = e.isIntroducedByMigration() ? "migration produced invalid DRL" : "cannot parse";
                err.println("Skipped (" + reason + "): " + file + ": " + e.getMessage());
                skipped.add(file);
            } catch (ManualMigrationRequiredException e) {
                err.println("Skipped (needs manual migration): " + file + ": " + e.getMessage());
                skipped.add(file);
            } catch (IOException | RuntimeException e) {
                reportFailure(err, file, e);
                failed.add(file);
            } finally {
                MDC.remove(MDC_FILE_KEY);
            }
        }

        if (changed == 0 && skipped.isEmpty() && failed.isEmpty()) {
            out.println("Scanned " + drlFiles.size() + " DRL file(s). No changes needed.");
            return 0;
        }

        out.println();
        out.println("Summary");
        out.println("Scanned: " + drlFiles.size() + " file(s)");
        out.println("Changed: " + changed + " file(s)");
        if (!skipped.isEmpty()) {
            out.println("Skipped: " + skipped.size() + " file(s)");
        }
        if (!failed.isEmpty()) {
            out.println("Failed: " + failed.size() + " file(s)");
        }
        if (dryRun) {
            out.println("Mode: dry-run");
        } else if (backupRoot != null) {
            out.println("Backup: " + backupRoot);
        } else if (noBackup) {
            out.println("Backup: disabled");
        }
        return skipped.isEmpty() && failed.isEmpty() ? 0 : 1;
    }

    private static void reportFailure(PrintWriter err, Path file, Exception e) {
        err.println("Failed: " + file + ": " + e);
    }

    /**
     * Finds the .drl files under the target, leaving out the backups of earlier runs. When the target is a symbolic link,
     * the files are found under the directory it links to, and named through the link.
     */
    /**
     * Package attributes apply to the rules of every file of the package, so an agenda-group is dropped when another file
     * sets ruleflow-group for its package. A file that cannot be read or parsed is reported when it is migrated.
     */
    private static Set<String> packagesSettingRuleflowGroup(List<Path> drlFiles) {
        Set<String> packages = new HashSet<>();
        for (Path file : drlFiles) {
            try {
                AgendaGroupRewriter.packageSettingRuleflowGroup(DrlFile.read(file).content()).ifPresent(packages::add);
            } catch (IOException | RuntimeException e) {
                // reported when the file is migrated
            }
        }
        return packages;
    }

    private static List<Path> findDrlFiles(Path target, Path backupDir, BiConsumer<Path, IOException> onFailure) throws IOException {
        if (Files.isRegularFile(target)) {
            return isDrlFile(target) ? List.of(target) : List.of();
        }
        Path start = Files.isSymbolicLink(target) ? target.toRealPath() : target;
        List<Path> drlFiles = new ArrayList<>();
        Files.walkFileTree(start, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                boolean isBackup = dir.getFileName() != null && dir.getFileName().toString().equals(DEFAULT_BACKUP_DIR_NAME);
                return isBackup || throughTarget(dir).equals(backupDir) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (attrs.isRegularFile() && isDrlFile(file)) {
                    drlFiles.add(throughTarget(file));
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) {
                onFailure.accept(throughTarget(file), e);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException e) {
                if (e != null) { // listing the directory failed part way
                    onFailure.accept(throughTarget(dir), e);
                }
                return FileVisitResult.CONTINUE;
            }

            private Path throughTarget(Path path) {
                return target.resolve(start.relativize(path));
            }
        });
        drlFiles.sort(Comparator.naturalOrder());
        return drlFiles;
    }

    private static boolean isDrlFile(Path path) {
        return path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".drl");
    }

    /**
     * Creates {@code <base>/<timestamp>/}, new to this run so that no earlier backup is overwritten, and returns it followed
     * by the directory name when the target is a directory.
     */
    static Path createBackupRoot(Path base, Path target) throws IOException {
        String timestamp = new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date());
        Files.createDirectories(base);
        for (int i = 0; ; i++) {
            Path timestampDir = base.resolve(i == 0 ? timestamp : timestamp + "-" + i);
            try {
                Files.createDirectory(timestampDir);
            } catch (FileAlreadyExistsException e) { // another run in the same second
                continue;
            }
            Path name = target.getFileName(); // null for a file system root
            return Files.isDirectory(target) && name != null ? timestampDir.resolve(name) : timestampDir;
        }
    }
}
