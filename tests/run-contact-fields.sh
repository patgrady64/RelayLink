#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
JAR="$(mktemp -d)/contact-field-tests.jar"
trap 'rm -rf "$(dirname "$JAR")"' EXIT
kotlinc app/src/main/java/com/pgdevhouse/callerlens/data/ContactFields.kt tests/ContactFieldsTest.kt -include-runtime -d "$JAR"
java -jar "$JAR"
