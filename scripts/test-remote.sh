#!/usr/bin/env bash
set -euo pipefail
atlas_root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$atlas_root"
./scripts/run-remote.sh --build-only
atlas_temp="$(mktemp -d "${TMPDIR:-/tmp}/atlas-remote-test.XXXXXX")"
trap 'rm -rf "$atlas_temp"' EXIT
export ATLAS_REMOTE_TEST_LOG="$atlas_temp/commands.jsonl"
cat > "$atlas_temp/adb" <<'PY'
#!/usr/bin/env python3
import json,os,sys
with open(os.environ['ATLAS_REMOTE_TEST_LOG'],'a') as output:
    output.write(json.dumps(sys.argv[1:])+'\n')
print('device')
PY
chmod +x "$atlas_temp/adb"
atlas_binary="$atlas_root/.local/Atlas Remote.app/Contents/MacOS/AtlasRemote"
"$atlas_binary" --adb "$atlas_temp/adb" --serial emulator-5558 --self-test
python3 - <<'PY'
import json,os
from pathlib import Path
rows=[json.loads(line) for line in Path(os.environ['ATLAS_REMOTE_TEST_LOG']).read_text().splitlines()]
keys=['DPAD_UP','DPAD_DOWN','DPAD_LEFT','DPAD_RIGHT','DPAD_CENTER','DPAD_CENTER','BACK','HOME','MENU','INFO','CHANNEL_UP','CHANNEL_DOWN','MEDIA_PLAY_PAUSE']
expected=[['-s','emulator-5558','shell','input','keyevent']+(['--longpress'] if i==5 else [])+['KEYCODE_'+key] for i,key in enumerate(keys)]
expected.append(['-s','emulator-5558','shell','am','start','-n','ma.atlas.tv/.MainActivity'])
assert rows==expected,(rows,expected)
print('All 14 native buttons send the expected keys in click order, including long OK and channel paging.')
PY
if "$atlas_binary" --adb "$atlas_temp/adb" --serial 192.0.2.1:5555 --send ok > "$atlas_temp/rejected.txt"; then
  echo "Unexpectedly accepted a physical-device serial" >&2
  exit 1
fi
python3 - "$atlas_temp/rejected.txt" <<'PY'
from pathlib import Path
import sys
assert 'emulator serials only' in Path(sys.argv[1]).read_text()
print('Physical-device targets rejected.')
PY
"$atlas_binary" --adb "$atlas_temp/adb" --render-preview "$atlas_temp/remote.png"
test -s "$atlas_temp/remote.png"
