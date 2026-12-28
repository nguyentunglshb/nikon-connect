#!/usr/bin/env bash
# Chạy tay: bash .agents/hooks/check.sh
# Stop hook của Antigravity gọi với --hook: luôn thoát 0 và in JSON ra stdout
ANDROID_STUDIO_JBR="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
if [ -x "${ANDROID_STUDIO_JBR}/bin/jlink" ]; then
  export JAVA_HOME="${ANDROID_STUDIO_JBR}"
fi
cd "$(dirname "$0")/../.." || exit 1

if [ "$1" = "--hook" ]; then
  input=$(cat)
  # Đã bắt làm tiếp một lần, hoặc còn việc nền: cho dừng
  if echo "$input" | grep -qE '"continuationActive": *true|"fullyIdle": *false'; then
    echo '{"decision":"stop"}'; exit 0
  fi
  if out=$(bash .agents/hooks/check.sh 2>&1); then
    echo '{"decision":"stop"}'
  else
    reason=$(echo "$out" | tail -n 30 | tr -d '\000-\010\013-\037' | tr '\t' ' ' \
      | sed 's/\\/\\\\/g; s/"/\\"/g' | awk '{printf "%s\\n", $0}')
    printf '{"decision":"continue","reason":"check.sh không đạt, hãy sửa:\\n%s"}\n' "$reason"
  fi
  exit 0
fi

fail=0
report() { echo "$1" >&2; fail=1; }

for dir in $(find . -type d \( -name ptp -o -name nikon \) -path '*/src/main/*' 2>/dev/null); do
  grep -rn '^import android\.' "$dir" >&2 && report "Lỗi: $dir không được import android.*"
done

for dir in $(find . -type d -name ui -path '*/src/main/*' 2>/dev/null); do
  grep -rnE 'Color\(0x' "$dir" --exclude=Color.kt --exclude=Theme.kt >&2 && report "Lỗi: màu phải lấy từ theme"
done

if [ -x ./gradlew ]; then
  gradle_args=(--quiet testDebugUnitTest lintDebug)
  if [ -n "${JAVA_HOME:-}" ] && [ -x "${JAVA_HOME}/bin/jlink" ]; then
    gradle_args=(
      -Dorg.gradle.java.home="${JAVA_HOME}"
      -Porg.gradle.java.installations.auto-detect=false
      -Porg.gradle.java.installations.paths="${JAVA_HOME}"
      "${gradle_args[@]}"
    )
  fi
  ./gradlew "${gradle_args[@]}" >&2 || report "Lỗi: test hoặc lint không đạt"
else
  echo "Chưa có gradlew, bỏ qua test và lint."
fi

[ "$fail" -eq 0 ] && { echo "check.sh: ĐẠT"; exit 0; }
exit 2
