#!/usr/bin/env bash
# ===================================================================
#  真机仪器测试回归脚本（2026-12-20，C4）
#
#  背景：本项目仪器测试都在真机（小米平板 / 车机等）上手工跑：
#    1) connectedDebugAndroidTest 在 MIUI 上会被「安装确认」弹窗拦住；
#    2) 设备息屏自动上锁时，ActivityScenario 会一直等 RESUMED，整批挂死；
#    3) 逐个类 adb install + am instrument 的命令容易记错。
#  本脚本把 [组装 → 检查设备/锁屏 → 安装 debug + androidTest → 逐类运行 → 汇总] 固化成一条命令。
#
#  用法：
#    bash scripts/device-test.sh                   # 全量 6 个仪器测试类（先组装）
#    bash scripts/device-test.sh --no-build        # 跳过组装，直接用现有 APK
#    bash scripts/device-test.sh MainActivityLaunchTest LibraryLocalCountDeviceTest
#    bash scripts/device-test.sh --list            # 只列可跑类
#    bash scripts/device-test.sh --serial 19570178 --timeout 180 MainActivityLaunchTest
#
#  注意：
#   · 设备需已开 USB 调试并授权本机；脚本不负责解锁——检测到锁屏/息屏会提示先点亮解锁
#     （MainActivityLaunchTest 自身会在锁屏时 60s 后 Assume 跳过，不算失败）。
#   · LxRepoScriptDeviceTest 会临时替换设备脚本并在 finally 里还原；运行前请勿手动改脚本。
#   · 产物：每类日志在 app/build/device-test/<类名>.log，汇总见终端。
# ===================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP_PKG="${WINDTONE_APP_PKG:-com.luckylearning.windtone.debug}"
TEST_PKG="${WINDTONE_TEST_PKG:-$APP_PKG.test}"
RUNNER="${WINDTONE_RUNNER:-androidx.test.runner.AndroidJUnitRunner}"
DEFAULT_TIMEOUT=240
BUILD=1
LIST=0
SERIAL=""
TIMEOUT="$DEFAULT_TIMEOUT"
CLASSES=()

SUITE=(
  MainActivityLaunchTest
  LibraryLocalCountDeviceTest
  LxScriptLoadDeviceTest
  LxRepoScriptDeviceTest
  OnlineSonglistsDeviceTest
  KugouCoverDeviceTest
)

while [[ $# -gt 0 ]]; do
  case "$1" in
    --no-build) BUILD=0; shift ;;
    --build) BUILD=1; shift ;;
    --list) LIST=1; shift ;;
    --serial) SERIAL="${2:?--serial 需要设备号}"; shift 2 ;;
    --timeout) TIMEOUT="${2:?--timeout 需要秒数}"; shift 2 ;;
    -h|--help) sed -n '2,30p' "${BASH_SOURCE[0]}"; exit 0 ;;
    -*) echo "无法识别的参数：$1" >&2; exit 1 ;;
    *) CLASSES+=("$1"); shift ;;
  esac
done

if (( LIST )); then
  printf '%s\n' "${SUITE[@]}"
  exit 0
fi

# ------------------------------------------------------------------ adb
find_adb() {
  local cand
  for cand in "${ADB:-}" \
              "${ANDROID_HOME:-}/platform-tools/adb" "${ANDROID_HOME:-}/platform-tools/adb.exe" \
              "${ANDROID_SDK_ROOT:-}/platform-tools/adb" "${ANDROID_SDK_ROOT:-}/platform-tools/adb.exe" \
              "$(command -v adb 2>/dev/null || true)" \
              "$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe" \
              "$HOME/AppData/Local/Android/Sdk/platform-tools/adb.exe" \
              "$HOME/Android/Sdk/platform-tools/adb"; do
    if [[ -n "$cand" && -x "$cand" ]]; then printf '%s' "$cand"; return 0; fi
  done
  return 1
}

ADB="$(find_adb)" || { echo "✗ 找不到 adb：请设置 ANDROID_HOME / ADB 或把 platform-tools 加入 PATH" >&2; exit 2; }
ADB_ARGS=()
[[ -n "$SERIAL" ]] && ADB_ARGS=(-s "$SERIAL")
run_adb() { "$ADB" "${ADB_ARGS[@]}" "$@"; }

# ------------------------------------------------------------------ 设备状态
state="$(run_adb get-state 2>/dev/null | tr -d '\r')"
if [[ "$state" != "device" ]]; then
  echo "✗ 设备未就绪（adb state=${state:-none}）。请检查 USB / 授权，或先执行 adb devices。" >&2
  exit 2
fi
model="$(run_adb shell getprop ro.product.model 2>/dev/null | tr -d '\r')"
sdk="$(run_adb shell getprop ro.build.version.sdk 2>/dev/null | tr -d '\r')"
echo "→ 设备：${model:-未知}（SDK ${sdk:-?}）${SERIAL:+ · serial=$SERIAL}"

# 锁屏 / 息屏检测：MIUI 息屏自动上锁时 ActivityScenario 等不到 RESUMED
locked="$(run_adb shell dumpsys power 2>/dev/null | grep -c 'mDreamingLockscreen=true' || true)"
awake="$(run_adb shell dumpsys power 2>/dev/null | grep -c 'mWakefulness=Awake' || true)"
if [[ "$locked" != "0" || "$awake" == "0" ]]; then
  echo "⚠️  检测到设备锁屏或未亮屏：建议先点亮并解锁再跑；"
  echo "    否则依赖 Activity 的用例可能等到超时（MainActivityLaunchTest 会在 60s 后视为跳过）。"
fi

# ------------------------------------------------------------------ 组装
if (( BUILD )); then
  echo "→ 组装 debug + androidTest ..."
  (cd "$ROOT" && ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest --console=plain) \
    || { echo "✗ Gradle 组装失败" >&2; exit 1; }
fi

APP_APK="$ROOT/app/build/outputs/apk/debug/WindTone-v$(grep -oP 'appVersionName\s*=\s*"\K[^"]+' "$ROOT/app/build.gradle.kts" | head -1)-debug.apk"
TEST_APK="$ROOT/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"
[[ -f "$APP_APK" ]] || { echo "✗ 找不到 debug APK：$APP_APK（先去掉 --no-build 跑一次）" >&2; exit 1; }
[[ -f "$TEST_APK" ]] || { echo "✗ 找不到 androidTest APK：$TEST_APK" >&2; exit 1; }

# ------------------------------------------------------------------ 安装
echo "→ 安装 debug 包 + 测试包（绕过 MIUI 对 connectedAndroidTest 的弹窗拦截）..."
run_adb install -r "$APP_APK" >/dev/null || { echo "✗ 安装 $APP_APK 失败" >&2; exit 1; }
run_adb install -r "$TEST_APK" >/dev/null || { echo "✗ 安装 $TEST_APK 失败" >&2; exit 1; }

# ------------------------------------------------------------------ 逐类运行
if [[ ${#CLASSES[@]} -eq 0 ]]; then
  CLASSES=("${SUITE[@]}")
fi

LOG_DIR="$ROOT/app/build/device-test"
mkdir -p "$LOG_DIR"
PASSED=(); FAILED=(); SKIPPED=()
TOTAL_START=$(date +%s)

for cls in "${CLASSES[@]}"; do
  fqcn="$cls"
  if [[ "$cls" != *.* ]]; then
    fqcn="com.luckylearning.windtone.$cls"
  fi
  short="${fqcn##*.}"
  log="$LOG_DIR/$short.log"
  echo
  echo "──────────────────────────────────────────────────────────────"
  echo "→ 运行 $short（超时 ${TIMEOUT}s，日志 $log）"
  start=$(date +%s)
  if command -v timeout >/dev/null 2>&1; then
    timeout "${TIMEOUT}" "$ADB" "${ADB_ARGS[@]}" shell am instrument -w -r \
      -e class "$fqcn" "$TEST_PKG/$RUNNER" > "$log" 2>&1
    rc=$?
  else
    "$ADB" "${ADB_ARGS[@]}" shell am instrument -w -r \
      -e class "$fqcn" "$TEST_PKG/$RUNNER" > "$log" 2>&1
    rc=$?
  fi
  elapsed=$(( $(date +%s) - start ))
  tail_out="$(grep -E 'OK \([0-9]+ test|FAILURES!!!|Tests run:|INSTRUMENTATION_(FAILED|RESULT: shortMsg)|Process crashed' "$log" | tr -d '\r' | tail -3)"
  if grep -q 'OK ([0-9]* test' "$log"; then
    if grep -q 'OK (0 tests)' "$log"; then
      echo "  ⚠️ $short：未执行任何用例（类名/包名是否写对？） ${elapsed}s"
      SKIPPED+=("$short")
    else
      echo "  ✓ $short OK ${elapsed}s"
      PASSED+=("$short")
    fi
  elif [[ $rc -eq 124 ]]; then
    echo "  ✗ $short 超时 ${TIMEOUT}s（设备锁屏 / 等待界面响应？看日志）"
    FAILED+=("$short(timeout)")
  else
    echo "  ✗ $short 失败（rc=$rc，${elapsed}s）${tail_out:+：$tail_out}"
    FAILED+=("$short")
  fi
done

# ------------------------------------------------------------------ 收起 & 汇总
run_adb shell am force-stop "$TEST_PKG" >/dev/null 2>&1 || true
run_adb shell am force-stop "$APP_PKG" >/dev/null 2>&1 || true

total_elapsed=$(( $(date +%s) - TOTAL_START ))
echo
echo "══════════════════════════════════════════════════════════════"
echo "设备回归汇总（${model:-unknown}，${total_elapsed}s）"
echo "  通过 ${#PASSED[@]}：${PASSED[*]:-无}"
echo "  跳过 ${#SKIPPED[@]}：${SKIPPED[*]:-无}"
echo "  失败 ${#FAILED[@]}：${FAILED[*]:-无}"
if [[ ${#SKIPPED[@]} -eq 0 && ${#FAILED[@]} -eq 0 ]]; then
  echo "✓ 全部通过"
  exit 0
elif [[ ${#FAILED[@]} -eq 0 ]]; then
  echo "⚠️ 无失败但有跳过，请检查设备是否解锁 / 用例过滤是否正确"
  exit 0
else
  echo "✗ 存在失败，请查看 $LOG_DIR/*.log"
  exit 1
fi
