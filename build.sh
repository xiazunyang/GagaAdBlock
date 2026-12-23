#!/bin/bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/36.0.0"
ANDROID_JAR="$SDK/platforms/android-36/android.jar"
LIBS="$ROOT/libs"
LIBXPOSED_JAR="$LIBS/libxposed-api-102.0.0.jar"
LIBSERVICE_JAR="$LIBS/libxposed-service-102.0.0.jar"
API_AAR="$LIBS/api-102.0.0.aar"
SERVICE_AAR="$LIBS/service-102.0.0.aar"
OUT="$ROOT/build"
NAME="GagaAdBlock"

if [ ! -f "$ANDROID_JAR" ]; then
  echo "android.jar not found: $ANDROID_JAR" >&2
  exit 1
fi

mkdir -p "$LIBS"

download_verified() {
  local url="$1"
  local output="$2"
  local expected="$3"
  if [ ! -f "$output" ] || ! shasum -a 256 "$output" | grep -q "^$expected "; then
    echo "Downloading $url"
    curl --http1.1 -L --fail --retry 3 -o "$output" "$url"
  fi
  if ! shasum -a 256 "$output" | grep -q "^$expected "; then
    echo "Unexpected checksum for $output" >&2
    exit 1
  fi
}

download_verified \
  "https://repo1.maven.org/maven2/io/github/libxposed/api/102.0.0/api-102.0.0.aar" \
  "$API_AAR" \
  "423484a6e1807e7a423c4b88fcd8176d104318259d91791877fed88fe91479d0"
download_verified \
  "https://repo1.maven.org/maven2/io/github/libxposed/service/102.0.0/service-102.0.0.aar" \
  "$SERVICE_AAR" \
  "a665e4af4638924047f5d5cb610553e15bc2c0ea2ce64a27afb6dee257ff014c"

if [ ! -f "$LIBXPOSED_JAR" ]; then
  unzip -p "$API_AAR" classes.jar > "$LIBXPOSED_JAR"
fi
if [ ! -f "$LIBSERVICE_JAR" ]; then
  unzip -p "$SERVICE_AAR" classes.jar > "$LIBSERVICE_JAR"
fi

for required in "$LIBXPOSED_JAR" "$LIBSERVICE_JAR"; do
  if [ ! -s "$required" ]; then
    echo "required library not found or empty: $required" >&2
    exit 1
  fi
done

rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/gen" "$OUT/dex"

"$BT/aapt2" link \
  -o "$OUT/unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$ROOT/AndroidManifest.xml" \
  --java "$OUT/gen" \
  --min-sdk-version 24 \
  --target-sdk-version 33 \
  --version-code 1 \
  --version-name 1.0

find "$ROOT/src" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac --release 8 \
  -encoding UTF-8 \
  -cp "$ANDROID_JAR:$LIBXPOSED_JAR" \
  -d "$OUT/classes" \
  @"$OUT/sources.txt"

# The libxposed service provider is part of the module APK.
unzip -o -q "$LIBSERVICE_JAR" -d "$OUT/classes"
jar cf "$OUT/classes.jar" -C "$OUT/classes" .
"$BT/d8" --release --lib "$ANDROID_JAR" --min-api 24 --output "$OUT/dex" "$OUT/classes.jar"

(cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
(cd "$ROOT/rootfiles" && zip -q -r "$OUT/unsigned.apk" META-INF)
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

KS="$ROOT/debug.keystore"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -alias gagoadblock -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass android -keypass android \
    -dname "CN=Gaga AdBlock,O=REA,C=CN" >/dev/null 2>&1
fi

"$BT/apksigner" sign --ks "$KS" --ks-key-alias gagoadblock \
  --ks-pass pass:android --key-pass pass:android \
  --out "$OUT/$NAME.apk" "$OUT/aligned.apk"

"$BT/apksigner" verify --verbose "$OUT/$NAME.apk"
echo "Built: $OUT/$NAME.apk"
