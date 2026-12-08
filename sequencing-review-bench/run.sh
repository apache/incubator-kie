#!/bin/bash
# Compiles and runs the review benchmarks against the module output of this checkout.
# Prerequisite: the engine modules are compiled (mvn -pl drools-model/drools-model-compiler -am compile) and JMH 1.37 is in ~/.m2.
# Usage: run.sh [jmh arguments], for example: run.sh gatePredicate -f 1
set -e
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(dirname "$HERE")"
M2="$HOME/.m2/repository"
OUT="$HERE/target"

CP="$REPO/drools-base/target/classes:$REPO/drools-util/target/classes:$REPO/kie-api/target/classes:$REPO/kie-internal/target/classes"
CP="$CP:$M2/org/slf4j/slf4j-api/2.0.17/slf4j-api-2.0.17.jar"
JMH="$M2/org/openjdk/jmh/jmh-core/1.37/jmh-core-1.37.jar:$M2/org/openjdk/jmh/jmh-generator-annprocess/1.37/jmh-generator-annprocess-1.37.jar"
JMH="$JMH:$M2/net/sf/jopt-simple/jopt-simple/5.0.4/jopt-simple-5.0.4.jar:$M2/org/apache/commons/commons-math3/3.6.1/commons-math3-3.6.1.jar"

# Session-level classpath (drools-core, drools-kiesession, the model compiler and what they need), for SessionSupport and EndToEndBenchmarks.
# The SNAPSHOT jars it names in ~/.m2 can be older than this checkout, so the module output of each of them goes first.
rm -rf "$OUT"
mkdir -p "$OUT"
(cd "$REPO" && mvn -q -pl drools-model/drools-model-compiler dependency:build-classpath -Dmdep.outputFile="$OUT/session.cp")
CP="$CP:$REPO/drools-model/drools-model-compiler/target/classes"
for artifact in $(tr ':' '\n' < "$OUT/session.cp" | sed -n 's#.*/\([^/]*\)/999-SNAPSHOT/[^/]*\.jar$#\1#p'); do
    dir=$(find "$REPO" -maxdepth 3 -type d -path "*/$artifact/target/classes" | head -1)
    [ -n "$dir" ] && CP="$CP:$dir"
done
CP="$CP:$(cat "$OUT/session.cp")"
# logback with no configuration logs every engine event at DEBUG, which the session benchmarks would measure; $OUT is on the classpath of the forks.
echo '<configuration><appender name="STDERR" class="ch.qos.logback.core.ConsoleAppender"><target>System.err</target><encoder><pattern>%-5level %logger{20} - %msg%n</pattern></encoder></appender><root level="WARN"><appender-ref ref="STDERR"/></root></configuration>' > "$OUT/logback.xml"

javac -nowarn -d "$OUT" -cp "$CP:$JMH" -processor org.openjdk.jmh.generators.BenchmarkProcessor "$HERE"/src/seqbench/*.java
java -cp "$OUT:$CP:$JMH" org.openjdk.jmh.Main "$@"
