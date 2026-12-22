#!/usr/bin/env bash
# Disposable CI emulator only. Never point at a customer device.
set -euo pipefail
apk=downloads/FinCore.apk
pkg=app.fincore.mobile
[[ $(adb -e shell getprop ro.kernel.qemu | tr -d '\r') == 1 ]]
if adb -e shell pm path "$pkg" | grep -q '^package:'; then
  echo 'Fresh emulator required' >&2
  exit 1
fi
launch() {
  local output
  adb -e shell am force-stop "$pkg"
  output=$(adb -e shell am start -W -n "$pkg/.Main")
  echo "$output"
  grep -q 'Status: ok' <<< "$output"
  sleep 4
  local activities
  activities=$(adb -e shell dumpsys activity activities)
  grep -E '(mResumedActivity|ResumedActivity|topResumedActivity).*app[.]fincore[.]mobile/' <<< "$activities" || {
    grep -E 'ResumedActivity|app[.]fincore' <<< "$activities" || true
    return 1
  }
}
trap 'adb -e logcat -b crash -d -t 60 || true' ERR
adb -e install "$apk"
launch
adb -e shell am force-stop "$pkg"
adb -e install -r "$apk"
launch
