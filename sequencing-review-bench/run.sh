#!/bin/bash
# Compiles and runs the review benchmarks against the module output of this checkout.
# Prerequisite: the engine modules are compiled (mvn -pl drools-base -am compile) and JMH 1.37 is in ~/.m2.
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

rm -rf "$OUT"
mkdir -p "$OUT"
javac -nowarn -d "$OUT" -cp "$CP:$JMH" -processor org.openjdk.jmh.generators.BenchmarkProcessor "$HERE"/src/seqbench/*.java
java -cp "$OUT:$CP:$JMH" org.openjdk.jmh.Main "$@"
