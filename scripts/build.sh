#!/usr/bin/env bash
set -euo pipefail
atlas_root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$atlas_root"
mkdir -p .local dist
if [[ ! -f .local/debug.keystore ]]; then
  keytool -genkeypair -keystore .local/debug.keystore -storepass android \
    -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 \
    -validity 10000 -dname "CN=Atlas TV Development,O=Atlas TV"
  chmod 600 .local/debug.keystore
fi
./gradlew testDebugUnitTest lintDebug assembleDebug
cp app/build/outputs/apk/debug/app-debug.apk dist/Atlas-TV-0.6.0.apk
shasum -a 256 dist/Atlas-TV-0.6.0.apk > dist/SHA256SUMS
echo "Built dist/Atlas-TV-0.6.0.apk"
