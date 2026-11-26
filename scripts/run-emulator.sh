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
atlas_emulator="$atlas_sdk/emulator/emulator"
if [[ ! -x "$atlas_adb" || ! -x "$atlas_emulator" ]]; then
  echo "Set ANDROID_HOME to the SDK containing the emulator and platform-tools." >&2
  exit 1
fi
export ANDROID_HOME="$atlas_sdk"
atlas_apk=dist/Atlas-TV-0.6.0.apk
if [[ ! -f "$atlas_apk" ]]; then
  echo "Run ./scripts/build.sh to create $atlas_apk first." >&2
  exit 1
fi

prepare_atlas_avd() {
  if "$atlas_emulator" -list-avds | grep -Fx AtlasTV >/dev/null; then
    return
  fi

  local atlas_avdmanager="$atlas_sdk/cmdline-tools/latest/bin/avdmanager"
  local atlas_abi atlas_java
  case "$(uname -m)" in
    arm64|aarch64) atlas_abi=arm64-v8a ;;
    x86_64) atlas_abi=x86_64 ;;
    *) echo "Unsupported emulator host architecture: $(uname -m)." >&2; return 1 ;;
  esac
  local atlas_image="system-images;android-34;google-tv;$atlas_abi"
  if [[ ! -x "$atlas_avdmanager" || ! -f "$atlas_sdk/system-images/android-34/google-tv/$atlas_abi/system.img" ]]; then
    echo "Install Android SDK Command-line Tools (latest) and $atlas_image in $atlas_sdk to create AtlasTV." >&2
    return 1
  fi

  atlas_java="${JAVA_HOME:+$JAVA_HOME/bin/}java"
  if ! "$atlas_java" -version >/dev/null 2>&1; then
    echo "Set JAVA_HOME to a JDK to create the AtlasTV emulator." >&2
    return 1
  fi

  export ANDROID_AVD_HOME="${ANDROID_AVD_HOME:-${ANDROID_EMULATOR_HOME:-${ANDROID_USER_HOME:-$HOME/.android}}/avd}"
  if [[ -e "$ANDROID_AVD_HOME/AtlasTV.ini" || -e "$ANDROID_AVD_HOME/AtlasTV.avd" ]]; then
    echo "AtlasTV files exist in $ANDROID_AVD_HOME, but the emulator cannot read the profile." >&2
    return 1
  fi
  mkdir -p "$ANDROID_AVD_HOME"
  echo "Creating AtlasTV in $ANDROID_AVD_HOME"
  if ! printf 'no\n' | "$atlas_avdmanager" create avd -n AtlasTV -k "$atlas_image" -d tv_1080p > .local/emulator-setup.log 2>&1; then
    echo "Could not create AtlasTV. See $atlas_root/.local/emulator-setup.log" >&2
    return 1
  fi
}

mkdir -p .local
atlas_serial=emulator-5556
"$atlas_adb" start-server
if ! "$atlas_adb" -s "$atlas_serial" get-state >/dev/null 2>&1; then
  prepare_atlas_avd
  nohup "$atlas_emulator" -avd AtlasTV -port 5556 -no-boot-anim     -gpu swiftshader_indirect -no-snapshot -memory 2048     > .local/emulator.log 2>&1 < /dev/null &
  atlas_emulator_pid=$!
fi
atlas_ready=false
for ((atlas_attempt=0; atlas_attempt<120; atlas_attempt++)); do
  if [[ "$("$atlas_adb" -s "$atlas_serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; then
    atlas_ready=true
    break
  fi
  if [[ -n "${atlas_emulator_pid:-}" ]] && ! kill -0 "$atlas_emulator_pid" 2>/dev/null; then
    echo "Emulator exited. See $atlas_root/.local/emulator.log" >&2
    exit 1
  fi
  sleep 1
done
if [[ "$atlas_ready" != true ]]; then
  echo "Emulator did not boot in time. See .local/emulator.log" >&2
  exit 1
fi
atlas_avd_name="$("$atlas_adb" -s "$atlas_serial" emu avd name | tr -d '\r' | head -1)"
if [[ "$atlas_avd_name" != AtlasTV ]]; then
  echo "Port 5556 belongs to another emulator. Close it before using this launcher." >&2
  exit 1
fi
"$atlas_adb" -s "$atlas_serial" install -r "$atlas_apk"
if [[ "${1:-}" == --demo ]]; then
  "$atlas_adb" -s "$atlas_serial" shell am force-stop ma.atlas.tv
  "$atlas_adb" -s "$atlas_serial" shell am start -n ma.atlas.tv/.MainActivity --ez demo true
else
  "$atlas_adb" -s "$atlas_serial" shell am start -n ma.atlas.tv/.MainActivity
fi
if ! "$atlas_adb" -s "$atlas_serial" forward tcp:8097 tcp:8097; then
  echo "The manager port is busy on this computer. TV playback and remote control are available." >&2
fi
if ! ./scripts/run-remote.sh; then
  echo "The emulator is ready. Retry ./scripts/run-remote.sh to open its remote." >&2
fi
echo "Atlas TV is open. Click the buttons in Atlas Remote to navigate."

if [[ -n "${atlas_emulator_pid:-}" ]]; then
  echo "Close the emulator window when you have finished."
  wait "$atlas_emulator_pid"
fi
