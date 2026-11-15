#!/bin/bash
# Manual Android build for Myu Control (no Gradle — daemon cannot run on this VM).
# Pipeline: aapt2 (res+link) -> kotlinc (+compose plugin) -> javac (R classes) -> d8 -> zipalign -> apksigner
set -uo pipefail
export JAVA_HOME="$HOME/workspace/jdk"
export PATH="$JAVA_HOME/bin:$PATH"
# /tmp is a 512MB tmpfs on this VM — a stray 500MB file there once filled it
# and killed d8 with "No space left on device". Keep ALL JVM temp on disk.
export TMPDIR="$HOME/workspace/myu-player-build/tmp"
mkdir -p "$TMPDIR"
PROJ="$HOME/workspace/myu-player/app/src/main"
B="$HOME/workspace/myu-player-build"
SDK="$HOME/workspace/android-sdk"
BT="$SDK/build-tools/35.0.0"
AJAR="$SDK/platforms/android-35/android.jar"
LIBS="$B/libs"
W="$B/work"
KOTLINC="$HOME/workspace/kotlinc-2.2.21/bin/kotlinc"
STDLIB="$HOME/workspace/kotlinc-2.2.21/lib/kotlin-stdlib.jar"
COMPOSE_PLUGIN="$HOME/workspace/kotlinc-2.2.21/lib/compose-compiler-plugin.jar"
# Gradle would force one version per module; these stale duplicates must not be dexed twice.
EXCLUDE_RE='^(kotlin-stdlib-1|kotlin-stdlib-common|kotlin-stdlib-jdk|kotlin-compose-compiler-plugin|lifecycle-viewmodel-ktx-2\.6|lifecycle-common-java8|collection-ktx-1\.2)'

rm -rf "$W"
mkdir -p "$W"/{aars,classes,res-compiled,gen,dex}

# The embedded-tailnet AAR (gomobile-bound tsnet wrapper) is built separately

echo "== 1. extract AARs =="
for f in "$LIBS"/*.aar; do
  [ -e "$f" ] || continue
  n=$(basename "$f" .aar)
  echo "$n" | grep -qE "$EXCLUDE_RE" && { echo "skip (dup): $n"; continue; }
  mkdir -p "$W/aars/$n"
  unzip -q -o "$f" -d "$W/aars/$n"
done
ls "$W/aars" | wc -l

echo "== 2. aapt2 compile (app + library res) =="
"$BT/aapt2" compile --dir "$PROJ/res" -o "$W/res-compiled/app.zip" || exit 1
for d in "$W"/aars/*/; do
  n=$(basename "$d")
  if [ -d "$d/res" ] && [ -n "$(ls -A "$d/res" 2>/dev/null)" ]; then
    "$BT/aapt2" compile --dir "$d/res" -o "$W/res-compiled/$n.zip" 2>"$W/res-$n.err" || echo "WARN: res compile failed for $n (see res-$n.err)"
  fi
done
ls "$W/res-compiled"

echo "== 3. aapt2 link =="
PKGS=""
for d in "$W"/aars/*/; do
  mf="$d/AndroidManifest.xml"
  [ -f "$mf" ] || continue
  p=$(grep -o 'package="[^"]*"' "$mf" | head -1 | sed 's/package="//;s/"//')
  [ -n "$p" ] && PKGS="$PKGS:$p"
done
PKGS="${PKGS#:}"
echo "extra packages: $PKGS"
sed 's/<manifest xmlns:android="http:\/\/schemas.android.com\/apk\/res\/android">/<manifest xmlns:android="http:\/\/schemas.android.com\/apk\/res\/android" package="com.myu.control">/' "$PROJ/AndroidManifest.xml" > "$W/AndroidManifest.xml"
grep package "$W/AndroidManifest.xml" | head -1
"$BT/aapt2" link -o "$W/base.apk" -I "$AJAR" --manifest "$W/AndroidManifest.xml" \
  --java "$W/gen" --extra-packages "$PKGS" \
  --min-sdk-version 29 --target-sdk-version 35 --version-code 26 --version-name 0.8.0 \
  --output-text-symbols "$W/symbols.txt" \
  "$W"/res-compiled/*.zip || exit 1
echo "base.apk: $(du -h "$W/base.apk" | cut -f1); R files: $(find "$W/gen" -name 'R.java' | wc -l)"

echo "== 4. kotlinc (app sources) =="
CP="$AJAR"
for j in "$W"/aars/*/classes.jar "$LIBS"/*.jar; do
  [ -e "$j" ] || continue
  echo "$(basename "$j")" | grep -qE "$EXCLUDE_RE" && continue
  CP="$CP:$j"
done
CP="$CP:$STDLIB"
JAVA_OPTS="-Xmx700m -XX:+UseSerialGC" "$KOTLINC" \
  -cp "$CP" -d "$W/classes" \
  -Xplugin="$COMPOSE_PLUGIN" \
  $(find "$PROJ/java" \( -name '*.kt' -o -name '*.java' \)) $(find "$W/gen" -name 'R.java') 2>&1 | grep -E "error|warning: " | head -20
KEXIT=${PIPESTATUS[0]}
echo "kotlinc exit: $KEXIT"
[ "$KEXIT" = "0" ] || exit 1
NCLS=$(find "$W/classes" -name '*.class' | wc -l)
echo "app classes: $NCLS"
[ "$NCLS" -gt 10 ] || exit 1

echo "== 5. javac (R classes + bundled Java sources, e.g. org.vosk) =="
JCP="$AJAR:$W/classes"
for j in "$W"/aars/*/classes.jar; do [ -e "$j" ] && JCP="$JCP:$j"; done
javac -cp "$JCP" -d "$W/classes" $(find "$W/gen" -name 'R.java') $(find "$PROJ/java" -name '*.java') || exit 1

echo "== 6. d8 =="
(cd "$W/classes" && jar cf "$W/app-classes.jar" .)
DEXIN="$W/app-classes.jar"
for j in "$W"/aars/*/classes.jar "$LIBS"/*.jar; do
  [ -e "$j" ] || continue
  echo "$(basename "$j")" | grep -qE "$EXCLUDE_RE" && continue
  DEXIN="$DEXIN $j"
done
DEXIN="$DEXIN $STDLIB"
java -Xmx700m -XX:+UseSerialGC -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 \
  --min-api 29 --lib "$AJAR" --output "$W/dex" $DEXIN 2>&1 | grep -vE "^Warning in" | head -25
DEXCOUNT=$(ls "$W/dex"/*.dex 2>/dev/null | wc -l)
echo "dex files: $DEXCOUNT"
[ "$DEXCOUNT" -ge 1 ] || exit 1
ls -la "$W/dex"

echo "== 7. package + align + sign =="
cp "$W/base.apk" "$W/unsigned.apk"
cd "$W/dex" && zip -q "$W/unsigned.apk" classes*.dex && cd - >/dev/null
rm -rf "$W/nostage"; mkdir -p "$W/nostage/lib"
for d in "$W"/aars/*/; do
  if [ -d "$d/jni" ]; then
    (cd "$d/jni" && find . -name '*.so' | while read -r so; do mkdir -p "$W/nostage/lib/$(dirname "$so")"; cp "$so" "$W/nostage/lib/$so"; done) 2>/dev/null || true
  fi
  if [ -d "$d/assets" ] && [ -n "$(ls -A "$d/assets" 2>/dev/null)" ]; then
    (cd "$d" && zip -q -r "$W/unsigned.apk" assets) || true
  fi
done
# Native libs ship as lib/<abi>/*.so, STORED (never deflated) so the loader
# can mmap or extract them; zipalign -p page-aligns them right after.
if [ -n "$(find "$W/nostage/lib" -name '*.so' 2>/dev/null)" ]; then
  (cd "$W/nostage" && zip -q -0 -r "$W/unsigned.apk" lib) || exit 1
  unzip -l "$W/unsigned.apk" | grep '\.so'
fi
"$BT/zipalign" -f -p 4 "$W/unsigned.apk" "$W/aligned.apk" || exit 1
if [ ! -f "$B/debug.keystore" ]; then
  keytool -genkeypair -keystore "$B/debug.keystore" -alias androiddebugkey -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass android -keypass android -dname "CN=Android Debug,O=Android,C=US" 2>/dev/null
fi
"$BT/apksigner" sign \
  --ks "$B/debug.keystore" --ks-pass pass:android --key-pass pass:android \
  --out "$B/app-debug.apk" "$W/aligned.apk" || exit 1
echo "== APK built =="
ls -la "$B/app-debug.apk"
"$BT/aapt" dump badging "$B/app-debug.apk" 2>/dev/null | head -6
"$BT/apksigner" verify --print-certs "$B/app-debug.apk" 2>/dev/null | head -3
