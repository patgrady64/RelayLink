#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
kotlinc app/src/main/java/com/pgdevhouse/callerlens/data/OsmDirectoryImport.kt tests/fixtures/DeepLookupNormalizationStub.kt tests/OsmDirectoryImportTest.kt -include-runtime -d "$TMP/tests.jar"
java -jar "$TMP/tests.jar"
