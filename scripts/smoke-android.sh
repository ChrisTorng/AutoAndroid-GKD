#!/usr/bin/env bash
set -euo pipefail
APK="$1"
PKG=tw.idv.christorng.autoandroid
COMPONENT="$PKG/li.gkd.app.MainActivity"
if [[ -s "${2:-}" ]]; then
  echo "Install the previous signed build before testing the in-place APK update"
  adb install "$2"
fi
adb install -r "$APK"
adb shell input keyevent 82
adb logcat -c
dump_ui() {
  adb shell uiautomator dump /sdcard/autoandroid-smoke.xml >/dev/null
  adb pull /sdcard/autoandroid-smoke.xml /tmp/autoandroid-smoke.xml >/dev/null
}
tap_agree() {
  python3 - <<'PY'
import re, xml.etree.ElementTree as ET, subprocess
for n in ET.parse('/tmp/autoandroid-smoke.xml').iter('node'):
    if n.get('text', '').strip().lower() == 'agree':
        x1,y1,x2,y2 = map(int,re.findall(r'\d+',n.attrib['bounds']))
        subprocess.check_call(['adb','shell','input','tap',str((x1+x2)//2),str((y1+y2)//2)])
        break
PY
}
check_home() {
  dump_ui
  if grep -qi 'Crash reports\|SecurityException\|Permission denied (missing INTERNET permission' /tmp/autoandroid-smoke.xml; then
    cat /tmp/autoandroid-smoke.xml
    return 1
  fi
  grep -q 'AutoAndroid' /tmp/autoandroid-smoke.xml
  adb shell pidof "$PKG"
}
trap 'adb logcat -d -v threadtime > dist/smoke-logcat.txt || true' EXIT
adb shell am start -W -n "$COMPONENT"
sleep 8
for i in 1 2 3 4; do
  dump_ui
  tap_agree
  sleep 3
done
check_home
adb shell am force-stop "$PKG"
adb shell am start -W -n "$COMPONENT"
sleep 10
check_home
adb shell am force-stop "$PKG"
adb shell am start -W -n "$COMPONENT"
sleep 10
check_home
adb logcat -d -v threadtime > dist/smoke-logcat.txt
if grep -E 'UncaughtExceptionHandler|Permission denied \(missing INTERNET permission\?\)' dist/smoke-logcat.txt; then
  exit 1
fi

# Verify the real Private Snapshots Quick Settings entry with no MainActivity back stack.
adb shell am force-stop "$PKG"
adb shell input keyevent KEYCODE_HOME
SNAPSHOT_TILE="$PKG/li.gkd.app.privatesnapshot.PrivateSnapshotReviewTile"
adb shell cmd statusbar add-tile "$SNAPSHOT_TILE"
adb shell cmd statusbar expand-settings
sleep 2
adb shell cmd statusbar click-tile "$SNAPSHOT_TILE"
sleep 3
dump_ui
grep -q 'Private Snapshots' /tmp/autoandroid-smoke.xml
python3 - <<'PY'
import re, xml.etree.ElementTree as ET, subprocess
matches = [n for n in ET.parse('/tmp/autoandroid-smoke.xml').iter('node')
           if n.get('text') == 'Home' and n.get('clickable') == 'true']
assert len(matches) == 1, "Missing or ambiguous Private Snapshots Home button"
x1, y1, x2, y2 = map(int, re.findall(r'\d+', matches[0].attrib['bounds']))
subprocess.check_call(['adb','shell','input','tap',str((x1+x2)//2),str((y1+y2)//2)])
PY
sleep 3
check_home
adb shell dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity' | grep -F "$COMPONENT"
