#!/usr/bin/env bash
set -euo pipefail
atlas_root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$atlas_root"
atlas_sdk="${ANDROID_HOME:-}"
if [[ -z "$atlas_sdk" && -f local.properties ]]; then
  atlas_sdk="$(sed -n 's/^sdk.dir=//p' local.properties)"
fi
atlas_sdk="${atlas_sdk:-$HOME/Library/Android/sdk}"
atlas_adb="$atlas_sdk/platform-tools/adb"
if [[ ! -x "$atlas_adb" ]]; then
  echo "Set ANDROID_HOME to the SDK containing platform-tools/adb." >&2
  exit 1
fi
atlas_bundle="$atlas_root/.local/Atlas Remote.app"
atlas_binary="$atlas_bundle/Contents/MacOS/AtlasRemote"
mkdir -p "$atlas_bundle/Contents/MacOS" .local/swift-module-cache
if [[ ! -x "$atlas_binary" || scripts/AtlasRemote.swift -nt "$atlas_binary" || scripts/run-remote.sh -nt "$atlas_binary" ]]; then
  echo "Building Atlas Remote…"
  xcrun swiftc -swift-version 6 -target "$(uname -m)-apple-macosx13.0" -parse-as-library -O -framework AppKit -framework CoreGraphics \
    -module-cache-path .local/swift-module-cache scripts/AtlasRemote.swift -o "$atlas_binary"
  /usr/libexec/PlistBuddy -c 'Clear dict' "$atlas_bundle/Contents/Info.plist" >/dev/null 2>&1 || true
  python3 - "$atlas_bundle/Contents/Info.plist" <<'PYINFO'
import plistlib,sys
with open(sys.argv[1],'wb') as output:
    plistlib.dump({'CFBundleExecutable':'AtlasRemote','CFBundleIdentifier':'ma.atlas.tv.remote',
                  'CFBundleName':'Atlas Remote','CFBundlePackageType':'APPL','CFBundleVersion':'1',
                  'CFBundleShortVersionString':'0.1.0','NSHighResolutionCapable':True,
                  'LSMinimumSystemVersion':'13.0'},output)
PYINFO
  codesign --force --sign - "$atlas_bundle" >/dev/null 2>&1
fi
if [[ "${1:-}" == --build-only ]]; then
  echo "$atlas_binary"
  exit 0
fi
# LaunchServices owns the GUI lifetime; closing this helper does not close the remote.
open -a "$atlas_bundle" --args --adb "$atlas_adb" --serial emulator-5556
