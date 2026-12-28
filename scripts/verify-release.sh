#!/usr/bin/env bash
# Read-only verification of the signed PhotoRender release package.
set -euo pipefail
APK=${1:?signed APK path}
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/tools/codex/android-sdk}}
BT="$SDK/build-tools/36.0.0"
"$BT/apksigner" verify --verbose --print-certs "$APK"
"$BT/zipalign" -c -P 16 4 "$APK"
badging=$("$BT/aapt" dump badging "$APK")
printf '%s\n' "$badging" | grep -E '^package:|^sdkVersion:|^targetSdkVersion:|^native-code:|^application-label:'
permissions=$("$BT/aapt" dump permissions "$APK")
printf '%s\n' "$permissions"
[[ "$permissions" != *android.permission.INTERNET* ]]
[[ "$permissions" != *android.permission.READ_PHONE_STATE* ]]
[[ "$permissions" != *android.permission.READ_EXTERNAL_STORAGE* ]]
[[ "$permissions" != *android.permission.WRITE_EXTERNAL_STORAGE* ]]
[[ "$permissions" != *android.permission.MANAGE_EXTERNAL_STORAGE* ]]
if [[ "$badging" == *application-debuggable* ]]; then echo 'Debuggable release' >&2; exit 1; fi
python3 - "$APK" <<'PY'
import hashlib,pathlib,subprocess,sys,tempfile,zipfile
model='assets/reconstruction/midas_v21_small.tflite'
sha='93d871071edff1218973ce25ee27ce95ccd20450c70a55e1b89efa3f5a772cdd'
with zipfile.ZipFile(sys.argv[1]) as z, tempfile.TemporaryDirectory() as d:
    names=z.namelist(); assert [n for n in names if n.endswith('.tflite')]==[model]
    h=hashlib.sha256(z.read(model)).hexdigest(); assert h==sha, h
    seen=set()
    for n in names:
        if not (n.startswith('lib/') and n.endswith('.so')): continue
        seen.add(n.split('/')[1]); p=pathlib.Path(d)/pathlib.Path(n).name; p.write_bytes(z.read(n))
        rows=subprocess.check_output(['readelf','-lW',str(p)],text=True).splitlines()
        loads=[int(r.split()[-1],16) for r in rows if r.lstrip().startswith('LOAD ')]
        assert loads and min(loads)>=16384,(n,loads)
        print(n,'LOAD alignment >= 16 KiB')
    assert 'arm64-v8a' in seen and seen<= {'arm64-v8a','x86_64'},seen
    print('Bundled model SHA256',h,'; ABIs',sorted(seen))
PY
sha256sum "$APK"
