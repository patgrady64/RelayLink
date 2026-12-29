#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
JAR="$(mktemp -d)/message-tests.jar"
trap 'rm -rf "$(dirname "$JAR")"' EXIT
kotlinc app/src/main/java/com/pgdevhouse/callerlens/messaging/MessageModel.kt tests/MessageModelTest.kt -include-runtime -d "$JAR"
java -jar "$JAR"
