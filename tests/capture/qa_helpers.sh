#!/usr/bin/env bash
# Source after obtaining the exclusive slot on the dedicated PhotoRenderQA AVD.
# All device commands explicitly target the QA emulator; no destructive project actions.
ADB=/tools/codex/android-sdk/platform-tools/adb
SERIAL=emulator-5560
PKG=com.samilososami.photorender
: "${QA_OUT:=$PWD/qa/final-ui}"
qa_device() { "$ADB" -s "$SERIAL" "$@"; }
qa_guard() { qa_device emu avd name | tr -d "\r" | grep -Fxq PhotoRenderQA || { echo 'Wrong QA AVD' >&2; return 1; }; }
qa_dump() {
  qa_guard || return
  qa_device shell uiautomator dump /sdcard/pr-capture-window.xml >/dev/null
  qa_device exec-out cat /sdcard/pr-capture-window.xml > "$QA_OUT/${1:-capture-current}.xml"
  python3 - "$QA_OUT/${1:-capture-current}.xml" <<'PY'
import sys, xml.etree.ElementTree as ET
for n in ET.parse(sys.argv[1]).iter('node'):
    text=n.attrib.get('text',''); desc=n.attrib.get('content-desc','')
    if text or desc:print(n.attrib.get('bounds',''),text,('['+desc+']') if desc else '')
PY
}
qa_snap() { qa_guard && qa_device exec-out screencap -p > "$QA_OUT/$1.png"; }
qa_tap() { qa_guard && qa_device shell input tap "$1" "$2"; }
qa_capture_dir() { qa_guard && qa_device shell run-as "$PKG" ls -1 files/scans; }
qa_frames() {
  qa_guard || return
  local dest="$2" scan="$1"
  [[ "$scan" =~ ^[0-9a-f-]{36}$ ]] || { echo 'Expected a QA scan UUID'; return 1; }
  mkdir -p "$dest"
  qa_device exec-out run-as "$PKG" tar -C "files/scans/$scan" -cf - project.json frames | tar -xf - -C "$dest"
}
