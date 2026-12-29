#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
JAR="$(mktemp -d)/dial-search-tests.jar"
trap 'rm -rf "$(dirname "$JAR")"' EXIT
kotlinc app/src/main/java/com/pgdevhouse/callerlens/data/DialSearch.kt tests/DialSearchTest.kt -include-runtime -d "$JAR"
java -jar "$JAR"
