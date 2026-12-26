#!/usr/bin/env bash
# Kiểm tra tự động các yêu cầu kỹ thuật của CH Play trên bản release.
set -euo pipefail
cd "$(dirname "$0")/../android/app"
APK=$(find build/outputs/apk/release -name '*.apk' | head -1)
AAPT2=$(find "$ANDROID_HOME/build-tools" -name aapt2 | sort -V | tail -1)
INFO=$("$AAPT2" dump badging "$APK")
fail() { echo "::error::$1"; exit 1; }
target=$(sed -n "s/^targetSdkVersion:'\([0-9]*\)'.*/\1/p" <<<"$INFO")
[ "${target:-0}" -ge 36 ] || fail "targetSdk phải từ 36, hiện là ${target:-?}"
grep -q "package: name='com.hala.multilingual'" <<<"$INFO" || fail "Sai applicationId"
grep -q "INSTALL_PACKAGES\|UPDATE_PACKAGES" <<<"$INFO" && fail "Bản CH Play còn quyền tự cài ứng dụng"
grep -q "application-debuggable" <<<"$INFO" && fail "Bản CH Play đang bật debuggable"
find build/outputs/bundle/release -name '*.aab' | grep -q . || fail "Không thấy file AAB"
echo "Đạt: targetSdk=$target, không tự cập nhật, không debuggable, có AAB."
