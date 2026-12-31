<!--
  Licensed to the Apache Software Foundation (ASF) under one
  or more contributor license agreements.  See the NOTICE file
  distributed with this work for additional information
  regarding copyright ownership.  The ASF licenses this file
  to you under the Apache License, Version 2.0 (the
  "License"); you may not use this file except in compliance
  with the License.  You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

  Unless required by applicable law or agreed to in writing,
  software distributed under the License is distributed on an
  "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
  KIND, either express or implied.  See the License for the
  specific language governing permissions and limitations
  under the License.
  -->

# drools-drl10-migration-cli

Command line tool that rewrites legacy DRL syntax into syntax accepted by DRL10.

## What it rewrites

- custom operators without the `##` prefix: `Person(addresses supersetOf $alice.addresses)` → `Person(addresses ##supersetOf $alice.addresses)`
- half constraints: `Person(name == "Mark" || == "Mario")` → `Person(name == "Mark" || name == "Mario")`,
  also with named and negated operators: `Person(countries not contains "UK" || not contains "US")` →
  `Person(countries not contains "UK" || countries not contains "US")`. A binding is not repeated:
  `Person($age : age > 21 || < 10)` → `Person($age : age > 21 || age < 10)`. In parentheses:
  `Person(age > 10 || (< 5 && > 1))` → `Person(age > 10 || (age < 5 && age > 1))`. With a value in parentheses:
  `Person(countries contains "UK" || contains ("US"))` → `Person(countries contains "UK" || countries contains ("US"))`;
  custom operators cannot be told apart from method calls there, so `|| supersetOf ($a)` is left as it is.
  The legacy engine reads a half constraint as one group: next to `&&`, it is put in parentheses to keep that meaning,
  `Person(age > 18 && city == "A" || == "B")` → `Person(age > 18 && (city == "A" || city == "B"))`.
- `agenda-group` → `ruleflow-group`. When the rule or its package already sets `ruleflow-group`, which the legacy
  engine lets win, the `agenda-group` is removed instead, with a warning. A package-level `ruleflow-group` applies to
  every file of the package: it is looked for in all the files under `<path>`, so migrate a package's files together,
  and the files of different projects that use the same package names separately.
- `&&` / `||` connecting patterns in the LHS, including in `accumulate` and `groupby`, → `and` / `or`:
  `(Person() && Pet())` → `(Person() and Pet())`.
  `&&` / `||` inside constraints, such as `Person(age > 18 && age < 30)`, are left as they are.
- commas between the patterns of `forall`, which DRL10 does not accept, are removed:
  `forall( $i : Item() from $o.items, Approved( item == $i ) )` → `forall( $i : Item() from $o.items Approved( item == $i ) )`.
- annotations between LHS logical operators and the following pattern are removed, with a warning:

  ```drl
  ( Double()
    or @Annot1 String()
    or @Annot2 Integer() )
  ```

  becomes

  ```drl
  ( Double()
    or String()
    or Integer() )
  ```

  Annotations trailing a pattern, such as `String() @watch(!*, age)`, are valid DRL10 and kept.

The rest of the file is left byte for byte as it is.

A file is not modified, and is reported as skipped, when:

- it cannot be parsed (`Skipped (cannot parse): <file>: <line:column message>`): the tool only rewrites DRL it can fully
  parse. Fix the syntax errors first; if the file builds with the legacy parser, the tool's grammar misses that syntax:
  please report it;
- it has legacy syntax that cannot be migrated without risking a change of meaning
  (`Skipped (needs manual migration): <file>: <line:column reason>`): migrate that part by hand, then run the tool again.
  These are half constraints whose legacy grouping cannot be kept: starting with parentheses, such as
  `age ((> 30 && < 40) || (> 10 && < 20))`; with a binding next to `&&`, such as `age > 18 && $c : city == "A" || == "B"`;
  negated ones mixed with `&&`, such as `age > 1 && countries contains "UK" || not contains "US"` or
  `countries contains "UK" || not contains "US" && active`;
- the migration would produce DRL with syntax errors (`Skipped (migration produced invalid DRL): <file>: ...`).

## Getting the tool

The tool is a single executable jar, published to Maven Central as `org.drools:drools-drl10-migration-cli`.
Use the latest version; the available versions are listed at
https://central.sonatype.com/artifact/org.drools/drools-drl10-migration-cli.

Download it directly:

```bash
VERSION=<version>
curl -LO https://repo1.maven.org/maven2/org/drools/drools-drl10-migration-cli/${VERSION}/drools-drl10-migration-cli-${VERSION}.jar
```

or with Maven, which copies it into the current directory:

```bash
mvn dependency:copy -Dartifact=org.drools:drools-drl10-migration-cli:<version> -DoutputDirectory=.
```

Check it runs:

```bash
java -jar drools-drl10-migration-cli-<version>.jar --version
```

## Usage

```bash
java -jar drools-drl10-migration-cli-<version>.jar migrate <path>
```

`<path>` is either a `.drl` file, or a directory scanned recursively for `.drl` files. Symbolic links inside the
directory are not followed.
The `.drl10-migration-backups` directories of earlier runs, and the `--backup-dir` directory of the current run, are not
scanned: keep a `--backup-dir` outside of `<path>`, or a later run without that option migrates the backups too.

```bash
java -jar drools-drl10-migration-cli-<version>.jar migrate ./rules --dry-run
java -jar drools-drl10-migration-cli-<version>.jar migrate ./rules
java -jar drools-drl10-migration-cli-<version>.jar migrate ./rules --backup-dir /tmp/drl-backups
java -jar drools-drl10-migration-cli-<version>.jar migrate ./rules --no-backup
```

Requires Java 17 or later.

### Options

- `--dry-run`: report the files that would be rewritten, without modifying them
- `--no-backup`: rewrite files in place without creating backups
- `--backup-dir <dir>`: store backups under the given directory instead of `.drl10-migration-backups`

By default, the original files are backed up in `.drl10-migration-backups`, in a directory target or next to a file
target. Each run uses a new timestamp directory, so earlier backups are never overwritten. For a directory target, the
backups keep the directory structure:

```text
<target-directory>/.drl10-migration-backups/<timestamp>/...
```

For a single file target, the backup is the file itself:

```text
.drl10-migration-backups/<timestamp>/<file-name>.drl
```

With `--backup-dir`, the backups of a directory target go under `<dir>/<timestamp>/<target-directory-name>/`.
Remove the backups, or add `.drl10-migration-backups/` to `.gitignore`, before committing the migrated files.

### Character encoding

DRL files are read as UTF-8. A UTF-8 byte order mark is kept.
Files that are not valid UTF-8 (for example Shift_JIS) are not modified: they are reported as
`Skipped (not valid UTF-8): <file>` and the command exits with status `1`. Convert them to UTF-8 and run the tool again.

### Output and exit status

The tool prints one line per rewritten file, then a summary of the scanned, changed, skipped and failed files and of the
backup location. A file or directory that cannot be read or written is reported as `Failed: <file>: <reason>` and the
other files are still migrated; a file that fails while being written is left as it was. A rewritten file is replaced by
a new file with the same permissions (unless its directory is read-only): other hard links to it keep the old content,
and its owner and group become those of the user running the tool. Warnings, such as dropped annotations, are printed on
stderr with the name of the file they are about.

| Exit status | Meaning |
| --- | --- |
| `0` | success |
| `1` | some files were skipped (not valid UTF-8, syntax errors, legacy syntax needing manual migration, or invalid migration result), or failed (could not be read or written) |
| `2` | invalid arguments, or the target does not exist or is a file without the `.drl` extension |

## Build from source

```bash
mvn -pl drools-drl/drools-drl10-migration-cli -am install
```

This produces the executable jar `drools-drl/drools-drl10-migration-cli/target/drools-drl10-migration-cli-<version>.jar`.
