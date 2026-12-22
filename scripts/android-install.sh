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
  output=$(adb -e shell am start -W -n "$pkg/.Main")
  echo "$output"
  grep -q 'Status: ok' <<< "$output"
  sleep 4
  adb -e shell dumpsys activity activities | grep -E '(mResumedActivity|ResumedActivity|topResumedActivity).*app[.]fincore[.]mobile/'
}
trap 'adb -e logcat -b crash -d -t 60 || true' ERR
adb -e install "$apk"
launch
adb -e install -r "$apk"
launch
