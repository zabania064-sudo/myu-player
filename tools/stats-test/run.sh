#!/bin/bash
# JVM test harness for pure stats aggregation (core/Stats.kt) + Id3.readGenre.
# No Android, no Gradle: kotlinc the app source + StatsTest main, run it.
set -euo pipefail
export JAVA_HOME="$HOME/workspace/jdk"
export PATH="$JAVA_HOME/bin:$PATH"
cd "$(dirname "$0")"
OUT="$(mktemp -d)"
"$HOME/workspace/kotlinc-2.2.21/bin/kotlinc" \
  ../../app/src/main/java/com/myu/player/core/Stats.kt \
  ../../app/src/main/java/com/myu/player/core/Id3.kt \
  StatsTest.kt -include-runtime -d "$OUT/stats-test.jar"
java -jar "$OUT/stats-test.jar"
