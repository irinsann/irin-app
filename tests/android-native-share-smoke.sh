#!/usr/bin/env bash
set -euo pipefail
APK="$1"
adb install -g -r "$APK"
adb shell cmd package resolve-activity --brief -a android.intent.action.SEND -t application/pdf -p im.irin.app | tee /tmp/irin-share-target.txt
grep -Eq 'im\.irin\.app/(im\.irin\.app)?\.MainActivity' /tmp/irin-share-target.txt
adb shell cmd package resolve-activity --brief -a android.intent.action.SEND_MULTIPLE -t image/jpeg -p im.irin.app | tee /tmp/irin-share-multi-target.txt
grep -Eq 'im\.irin\.app/(im\.irin\.app)?\.MainActivity' /tmp/irin-share-multi-target.txt
adb shell am start -W -n im.irin.app/.MainActivity
adb shell am start -W -n im.irin.app/.MainActivity -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "Irin-share-smoke"
for i in $(seq 1 12); do
  adb shell uiautomator dump /sdcard/irin-ui.xml >/dev/null || true
  adb pull /sdcard/irin-ui.xml /tmp/irin-ui.xml >/dev/null 2>&1 || true
  if grep -Fq '分享文本.txt' /tmp/irin-ui.xml && grep -Eq '登录后继续|Sign in to continue|ログインして続行|로그인 후 계속' /tmp/irin-ui.xml; then
    echo "PASS: Android share intent received; private local inbox queued shared text and requires authentication before upload"
    adb shell am force-stop im.irin.app
    adb shell pm clear im.irin.app >/dev/null
    adb shell rm -f /sdcard/irin-ui.xml
    exit 0
  fi
  sleep 2
done
# This emulator contains only synthetic data. Report UI and fatal crashes for debugging.
cat /tmp/irin-ui.xml 2>/dev/null || true
adb logcat -d -s AndroidRuntime:E | tail -80
exit 1
