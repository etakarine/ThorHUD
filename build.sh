#!/usr/bin/env bash
set -euo pipefail

APP_DIR="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_HOME:-/home/etakarine/Android/Sdk}"
BT="$SDK/build-tools/35.0.0"
PLATFORM="$SDK/platforms/android-34/android.jar"
JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk}"
export JAVA_HOME PATH="$JAVA_HOME/bin:$PATH"

OUT="$APP_DIR/build"
rm -rf "$OUT"
mkdir -p "$OUT/compiled_res" "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo "[1/6] Compiling resources with aapt2..."
"$BT/aapt2" compile --dir "$APP_DIR/res" -o "$OUT/compiled_res/"

echo "[2/6] Linking resources and generating R.java..."
"$BT/aapt2" link \
  -o "$OUT/unsigned.apk" \
  -I "$PLATFORM" \
  --manifest "$APP_DIR/AndroidManifest.xml" \
  --java "$OUT/gen" \
  --auto-add-overlay \
  "$OUT"/compiled_res/*.flat

echo "[3/6] Compiling Java sources..."
javac -source 8 -target 8 -Xlint:-deprecation \
  -cp "$PLATFORM" \
  -d "$OUT/classes" \
  $(find "$APP_DIR/src" "$OUT/gen" -name "*.java")

echo "[4/6] Converting bytecode to DEX with d8..."
"$BT/d8" \
  --lib "$PLATFORM" \
  --min-api 28 \
  --output "$OUT/dex" \
  $(find "$OUT/classes" -name "*.class")

echo "[5/6] Packaging & zipaligning APK..."
(cd "$OUT/dex" && zip -q -u "$OUT/unsigned.apk" classes.dex)
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

KEYSTORE="$APP_DIR/thorhud.keystore"
if [ ! -f "$KEYSTORE" ]; then
  echo "Generating signing keystore..."
  keytool -genkeypair -v \
    -keystore "$KEYSTORE" \
    -alias thorhud \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass thorhud123 -keypass thorhud123 \
    -dname "CN=ThorHUD, O=Local, C=US" >/dev/null 2>&1
fi

echo "[6/6] Signing & verifying APK..."
APK_OUT="$APP_DIR/ThorHUD-v1.1.0.apk"
"$BT/apksigner" sign \
  --ks "$KEYSTORE" \
  --ks-key-alias thorhud \
  --ks-pass pass:thorhud123 \
  --key-pass pass:thorhud123 \
  --out "$APK_OUT" \
  "$OUT/aligned.apk"

"$BT/apksigner" verify --print-certs "$APK_OUT"
ls -lh "$APK_OUT"
echo "SUCCESS: $APK_OUT"
