#!/usr/bin/env bash
set -euo pipefail
atlas_root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$atlas_root"
case "${ANDROID_SERIAL:-}" in
  emulator-*) ;;
  *) echo "Set ANDROID_SERIAL to a Google TV emulator. This test resets Atlas TV data." >&2; exit 1 ;;
esac
python3 - <<'PY'
import socket
with socket.socket() as listener:
    listener.bind(('127.0.0.1',8765))
PY
python3 scripts/fixture_server.py &
atlas_fixture_pid=$!
trap 'kill "$atlas_fixture_pid" 2>/dev/null || true' EXIT
./scripts/build.sh
./gradlew assembleDebugAndroidTest
adb -s "$ANDROID_SERIAL" install -r app/build/outputs/apk/debug/app-debug.apk
adb -s "$ANDROID_SERIAL" install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s "$ANDROID_SERIAL" shell pm clear ma.atlas.tv
mkdir -p artifacts
adb -s "$ANDROID_SERIAL" shell am instrument -w -r \
  ma.atlas.tv.test/androidx.test.runner.AndroidJUnitRunner | tee artifacts/instrumentation.txt
python3 - <<'PY'
from pathlib import Path
import re
assert re.search(r'OK \(\d+ tests\)', Path('artifacts/instrumentation.txt').read_text()), 'Emulator checks failed'
PY
for atlas_image in atlas-live atlas-favourites atlas-source atlas-fullscreen atlas-audio atlas-multiple-groups atlas-playlists atlas-manager atlas-stream-details atlas-group-preview atlas-toolbar atlas-playlist-options atlas-settings atlas-long-playlist; do
  adb -s "$ANDROID_SERIAL" pull "/sdcard/Android/data/ma.atlas.tv/files/$atlas_image.png" "artifacts/$atlas_image.png"
done
