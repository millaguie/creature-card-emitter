#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}}"
BUILD_TOOLS_VERSION="${BUILD_TOOLS_VERSION:-35.0.0}"
PLATFORM="${PLATFORM:-android-35}"
BT="$SDK/build-tools/$BUILD_TOOLS_VERSION"
AJAR="$SDK/platforms/$PLATFORM/android.jar"

if [ ! -f "$AJAR" ]; then
  echo "No se encuentra android.jar: $AJAR" >&2
  echo "Instala Android SDK: sdkmanager 'platforms;$PLATFORM' 'build-tools;$BUILD_TOOLS_VERSION'" >&2
  exit 1
fi
if [ ! -x "$BT/aapt2" ] || [ ! -x "$BT/d8" ] || [ ! -x "$BT/apksigner" ]; then
  echo "No se encuentran las build-tools en $BT" >&2
  exit 1
fi
if ! command -v javac >/dev/null 2>&1; then
  echo "Falta javac (JDK 17+)" >&2
  exit 1
fi

rm -rf build/classes build/gen build/res.zip build/dex build/sources.txt
rm -f build/app-unsigned.apk build/app-with-dex.apk build/app-aligned.apk build/creature-emitter.apk
mkdir -p build/classes build/gen build/dex

echo "[1/6] Compilando recursos..."
"$BT/aapt2" compile --dir app/res -o build/res.zip
"$BT/aapt2" link \
  -o build/app-unsigned.apk \
  -I "$AJAR" \
  --manifest app/AndroidManifest.xml \
  --java build/gen \
  --min-sdk-version 23 \
  --target-sdk-version 35 \
  build/res.zip

echo "[2/6] Compilando Java..."
find app/src build/gen -name '*.java' > build/sources.txt
javac -source 8 -target 8 -Xlint:-options \
  -bootclasspath "$AJAR" -classpath "$AJAR" \
  -d build/classes @build/sources.txt

echo "[3/6] Convirtiendo a DEX..."
# shellcheck disable=SC2046
"$BT/d8" --lib "$AJAR" --min-api 23 --output build/dex \
  $(find build/classes -name '*.class')

echo "[4/6] Empaquetando APK..."
cp build/app-unsigned.apk build/app-with-dex.apk
(cd build/dex && zip -q -u ../app-with-dex.apk classes.dex)
"$BT/zipalign" -f 4 build/app-with-dex.apk build/app-aligned.apk

KEYSTORE="${RELEASE_KEYSTORE:-build/debug.keystore}"
STORE_PASS="${RELEASE_KEYSTORE_PASS:-android}"
KEY_ALIAS="${RELEASE_KEY_ALIAS:-androiddebugkey}"
KEY_PASS="${RELEASE_KEY_PASS:-$STORE_PASS}"
if [ ! -f "$KEYSTORE" ]; then
  if [ -n "${RELEASE_KEYSTORE:-}" ]; then
    echo "No se encuentra el keystore de release: $KEYSTORE" >&2
    exit 1
  fi
  echo "[5/6] Creando keystore de debug..."
  keytool -genkeypair -keystore build/debug.keystore -alias androiddebugkey \
    -storepass android -keypass android -keyalg RSA -keysize 2048 \
    -validity 10000 -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
else
  echo "[5/6] Firmando con $KEYSTORE..."
fi

"$BT/apksigner" sign \
  --ks "$KEYSTORE" --ks-pass "pass:$STORE_PASS" \
  --ks-key-alias "$KEY_ALIAS" --key-pass "pass:$KEY_PASS" \
  --out build/creature-emitter.apk build/app-aligned.apk
"$BT/apksigner" verify --verbose build/creature-emitter.apk >/dev/null

echo "[6/6] Listo: $(pwd)/build/creature-emitter.apk"
