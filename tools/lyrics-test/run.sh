#!/bin/bash
set -euo pipefail
export JAVA_HOME="$HOME/workspace/jdk"
export PATH="$JAVA_HOME/bin:$PATH"
cd "$(dirname "$0")"
OUT="$(mktemp -d)"
"$HOME/workspace/kotlinc-2.2.21/bin/kotlinc" \
  ../../app/src/main/java/com/myu/player/core/LyricsParse.kt \
  LyricsTest.kt -include-runtime -d "$OUT/lyrics-test.jar"
java -jar "$OUT/lyrics-test.jar" "$HOME/workspace/music-redesign/fixtures/ApkRunner-Test-Tone.lrc"
