#!/usr/bin/env bash
# Cài APK lên máy ảo, mở ứng dụng và chắc chắn không bị văng. Dùng: smoke_test.sh <apk> <package>
set -euo pipefail
APK=$1; PKG=$2; ACT=${3:-com.hala.multilingual.MainActivity}
mkdir -p smoke
adb install -r "$APK"
adb logcat -c
adb shell am start -W -n "$PKG/$ACT"
sleep 20
adb logcat -d > "smoke/$PKG.log"
adb exec-out screencap -p > "smoke/$PKG.png"
adb shell uiautomator dump /sdcard/ui.xml >/dev/null
adb shell cat /sdcard/ui.xml > "smoke/$PKG.xml"
if grep -A20 "FATAL EXCEPTION" "smoke/$PKG.log" | grep -q "Process: $PKG"; then
  grep -A40 "FATAL EXCEPTION" "smoke/$PKG.log"; echo "::error::$PKG bị văng"; exit 1
fi
adb shell pidof "$PKG" >/dev/null || { echo "::error::$PKG không còn chạy"; exit 1; }
echo "Chữ trên màn hình:"; grep -o ' text="[^"]\+"' "smoke/$PKG.xml" | cut -d'"' -f2 || true
# Màn hình đang hiện phải là của chính ứng dụng (không phải hộp thoại lỗi hay màn hình chính).
grep -q "package=\"$PKG\"" "smoke/$PKG.xml" || { echo "::error::Không thấy màn hình của $PKG"; exit 1; }
echo "$PKG mở được."
