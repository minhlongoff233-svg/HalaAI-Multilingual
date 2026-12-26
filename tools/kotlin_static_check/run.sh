#!/bin/bash
# Kiểm tra tĩnh mã Kotlin của app Android KHI KHÔNG có Android SDK / mạng.
# Dùng trình biên dịch Kotlin nhúng trong Gradle (/opt/gradle/lib) + stub tối thiểu cho Compose/Lifecycle/Navigation/DataStore.
# Lỗi "unresolved reference" của thư viện Android/Compose là nhiễu bình thường; chỉ lỗi cú pháp và lỗi tham chiếu NỘI BỘ dự án là thật.
# Dùng:  WORK=/đường/dẫn/tạm tools/kotlin_static_check/run.sh   (mặc định WORK=./work cạnh script; KHÔNG đóng gói thư mục work vào zip)
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
WORK="${WORK:-$HERE/work}"
J="${GRADLE_LIB:-/opt/gradle/lib}"
CP=$J/kotlin-compiler-embeddable-2.0.21.jar:$J/kotlin-stdlib-2.0.21.jar:$J/kotlin-script-runtime-2.0.21.jar:$J/kotlin-reflect-2.0.21.jar:$J/kotlin-daemon-embeddable-2.0.21.jar:$J/trove4j-1.0.20200330.jar:$J/annotations-24.0.1.jar:$J/kotlinx-coroutines-core-jvm-1.6.4.jar
SRC=$(find "$ROOT/android/app/src/main/java" -name '*.kt' | sort)
rm -rf "$WORK/out" && mkdir -p "$WORK/out"
java -Xmx3g -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -nowarn \
  -cp $J/kotlin-stdlib-2.0.21.jar:$J/kotlinx-coroutines-core-jvm-1.6.4.jar -d "$WORK/out" $SRC "$HERE"/stubs/*.kt > "$WORK/full.log" 2>&1
echo "compiler exit: $?  (log: $WORK/full.log)"
echo "errors: $(grep -c ': error:' "$WORK/full.log")"
grep -n -E 'syntax error|Unclosed' "$WORK/full.log" | grep -v -E 'MissingPermission|sttMissing' | head
