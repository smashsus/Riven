#!/usr/bin/env bash
# Build a debug-signed Riven APK without Gradle.
#
# Requirements: JDK 17+, Android SDK build-tools (aapt2, d8, zipalign, apksigner),
# and an android.jar (API 34+). Set ANDROID_JAR if it is not in a standard SDK path.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

VERSION="$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' app/src/main/AndroidManifest.xml | head -1)"
VERSION_CODE="$(sed -n 's/.*android:versionCode="\([^"]*\)".*/\1/p' app/src/main/AndroidManifest.xml | head -1)"
OUT="dist"
BUILD="build"

if [[ -z "${ANDROID_JAR:-}" ]]; then
  for candidate in \
    "${ANDROID_HOME:-}/platforms/android-34/android.jar" \
    "${ANDROID_SDK_ROOT:-}/platforms/android-34/android.jar" \
    "/usr/lib/android-sdk/platforms/android-34/android.jar" \
    "$HOME/Android/Sdk/platforms/android-34/android.jar"; do
    if [[ -f "$candidate" ]]; then ANDROID_JAR="$candidate"; break; fi
  done
fi
if [[ -z "${ANDROID_JAR:-}" || ! -f "$ANDROID_JAR" ]]; then
  echo "error: android.jar not found. Set ANDROID_JAR=/path/to/android-34/android.jar" >&2
  exit 1
fi

for tool in aapt2 d8 zipalign apksigner keytool javac zip; do
  if ! command -v "$tool" >/dev/null 2>&1; then
    echo "error: missing required tool: $tool" >&2
    exit 1
  fi
done

rm -rf "$BUILD" "$OUT"
mkdir -p "$BUILD/res" "$BUILD/gen" "$BUILD/classes" "$BUILD/dex" "$OUT"

echo "==> aapt2 compile + link"
aapt2 compile --dir app/src/main/res -o "$BUILD/res.zip"
aapt2 link \
  -o "$BUILD/unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest app/src/main/AndroidManifest.xml \
  --java "$BUILD/gen" \
  --min-sdk-version 29 \
  --target-sdk-version 34 \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION" \
  -A app/src/main/assets \
  --auto-add-overlay \
  "$BUILD/res.zip"

echo "==> javac"
find app/src/main/java "$BUILD/gen" -name '*.java' > "$BUILD/sources.txt"
javac -source 17 -target 17 -encoding UTF-8 -Xlint:-options \
  -classpath "$ANDROID_JAR" \
  -d "$BUILD/classes" \
  @"$BUILD/sources.txt"

echo "==> d8"
d8 --release --min-api 29 --lib "$ANDROID_JAR" \
  --output "$BUILD/dex" \
  $(find "$BUILD/classes" -name '*.class')

echo "==> package + align + sign"
cp "$BUILD/unsigned.apk" "$BUILD/unaligned.apk"
(cd "$BUILD/dex" && zip -q "../unaligned.apk" classes.dex)
zipalign -f 4 "$BUILD/unaligned.apk" "$BUILD/aligned.apk"

KEYSTORE="${RIVEN_KEYSTORE:-$BUILD/debug.keystore}"
STORE_PASS="${RIVEN_STORE_PASS:-android}"
KEY_ALIAS="${RIVEN_KEY_ALIAS:-riven}"
if [[ ! -f "$KEYSTORE" ]]; then
  keytool -genkeypair -keystore "$KEYSTORE" -storepass "$STORE_PASS" -keypass "$STORE_PASS" \
    -alias "$KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Riven, OU=Dev, O=Riven, L=Local, S=Local, C=US" >/dev/null 2>&1
fi

FINAL="$OUT/riven-${VERSION}-debug.apk"
apksigner sign --ks "$KEYSTORE" --ks-pass "pass:$STORE_PASS" --key-pass "pass:$STORE_PASS" \
  --ks-key-alias "$KEY_ALIAS" --out "$FINAL" "$BUILD/aligned.apk"
apksigner verify --verbose "$FINAL" >/dev/null
echo "==> built $FINAL ($(du -h "$FINAL" | cut -f1))"
