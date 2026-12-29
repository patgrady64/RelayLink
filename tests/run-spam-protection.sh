#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
DIR="$(mktemp -d)"
trap 'rm -rf "$DIR"' EXIT
kotlinc app/src/main/java/com/pgdevhouse/callerlens/messaging/SpamProtectionModel.kt app/src/main/java/com/pgdevhouse/callerlens/messaging/MessageModel.kt tests/SpamProtectionTest.kt -include-runtime -d "$DIR/test.jar"
java -jar "$DIR/test.jar"
