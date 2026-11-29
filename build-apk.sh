#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
case "${1-}" in
    ""|--unsigned) ;;
    *) printf 'Usage: %s [--unsigned]\n' "$0" >&2; exit 2 ;;
esac
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
tools="$sdk/build-tools/${REQUESTAR_BUILD_TOOLS:-36.0.0}"
platform="$sdk/platforms/${REQUESTAR_ANDROID_PLATFORM:-android-37.0}/android.jar"
if [[ -z "${JAVA_HOME:-}" ]] && ! command -v javac >/dev/null; then
    export JAVA_HOME="$HOME/.local/opt/android-studio/jbr"
fi
if [[ -n "${JAVA_HOME:-}" ]]; then
    export PATH="$JAVA_HOME/bin:$PATH"
fi
mkdir -p build/classes build/dex
"$tools/aapt2" compile --dir app/src/main/res -o build/compiled-resources.zip
"$tools/aapt2" link -I "$platform" --manifest app/src/main/AndroidManifest.xml \
    -o build/resources.apk build/compiled-resources.zip
mapfile -t sources < <(find app/src/main/java -name '*.java')
javac --release 8 -classpath "$platform" -d build/classes "${sources[@]}"
jar cf build/classes.jar -C build/classes .
"$tools/d8" --lib "$platform" --min-api 26 --output build/dex build/classes.jar
cp build/resources.apk build/unsigned.apk
(cd build/dex && "$tools/aapt" add ../unsigned.apk classes.dex)
"$tools/zipalign" -f 4 build/unsigned.apk build/aligned.apk
if [[ "${1-}" == --unsigned ]]; then
    exit 0
fi
keystore="${REQUESTAR_KEYSTORE:-$PWD/.requestar/debug.keystore}"
if [[ ! -f "$keystore" ]]; then
    mkdir -p "$(dirname "$keystore")"
    keytool -genkeypair -keystore "$keystore" -storepass android -keypass android \
        -alias androiddebugkey -dname 'CN=Android Debug,O=Android,C=US' -keyalg RSA -validity 10000
fi
"$tools/apksigner" sign --ks "$keystore" --ks-key-alias androiddebugkey --ks-pass pass:android \
    --out build/requestarr.apk build/aligned.apk
"$tools/apksigner" verify build/requestarr.apk
