#!/usr/bin/env bash
# ===================================================================
#  发版验证链（四步）：tag → workflow → Release 资产 → APK 验签
#
#  为什么必须走这四步（每一条都对应一次真实事故）：
#   ① tag 引用存在       —— 早年 tag 推送静默失败，Release 根本没触发；
#   ② workflow success   —— 构建失败时也可能留着上一版的 Release 资产，不能只看资产；
#   ③ 关键资产齐全（恰好 2 包）—— 固定为普通版 `WindTone-v<版本>-arm64-v8a.apk` +
#      车机版 `WindTone-v<版本>-byd-iot-arm64-v8a.apk`，缺任一包或数量不对即失败；
#   ④ APK 验签 + 包内版本串 —— CI 缺 KEYSTORE_BASE64 时只打 ::warning:: 且 step 仍
#      success，「构建成功但装不上」就是这么来的；而**字节数相同≠同一个包**
#      （zipalign 对齐会让连续几版体积一模一样），所以要连包内 AndroidManifest
#      的版本串一起核（scripts/verify_apk.py）。
#
#  另附：公共分发仓库 latest.json 是否指向本次版本（应用内更新读的就是它）。
#
#  用法：
#    bash scripts/verify-release.sh v1.1.54                  # 只给 tag，其余自动推导
#    bash scripts/verify-release.sh v1.1.54 Owner/Repo 1.1.54 <sha>
#    bash scripts/verify-release.sh v1.1.54 --skip-ci        # CI 已知跑完，只核后半段
#
#  ⚠️ 访问 GitHub 需要出沙箱（沙箱会断 TLS）：调用方须 dangerouslyDisableSandbox。
# ===================================================================
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

# ⚠️ 开关和位置参数不能按下标硬取：写成 REPO_SLUG="$2" 的话，
#    `verify-release.sh v1.1.54 --skip-ci` 会把 "--skip-ci" 当成仓库名，
#    于是所有 URL 变成 repos/--skip-ci/... 全 404（2026-10-23 实测踩中）。
#    先把开关摘出来，剩下的按出现顺序回填位置参数。
ARGS=()
SKIP_CI=0
for arg in "$@"; do
  case "$arg" in
    --skip-ci) SKIP_CI=1 ;;
    --*) echo "无法识别的开关：$arg（只支持 --skip-ci）" >&2; exit 1 ;;
    *) ARGS+=("$arg") ;;
  esac
done
TAG="${ARGS[0]:-}"
REPO_SLUG="${ARGS[1]:-}"
NEW_NAME="${ARGS[2]:-}"
HEAD_SHA="${ARGS[3]:-}"

# 仓库名必须形如 Owner/Repo，否则当没给（走 remote 推导），别把脏值带进 URL
[[ "$REPO_SLUG" == */* ]] || REPO_SLUG=""

[[ -n "$TAG" ]] || { echo "用法：bash scripts/verify-release.sh <tag> [Owner/Repo] [version] [head_sha] [--skip-ci]" >&2; exit 1; }
[[ -n "$NEW_NAME" ]] || NEW_NAME="${TAG#v}"
[[ -n "$REPO_SLUG" ]] || REPO_SLUG="$(git -C "$ROOT" remote get-url origin | sed -n 's#.*github\.com[:/]\(.*\)\.git$#\1#p')"
[[ -n "$HEAD_SHA" ]] || HEAD_SHA="$(git -C "$ROOT" rev-parse "${TAG}^{commit}" 2>/dev/null || echo '')"

PUBLIC_REPO="LuckyLearning/Release"   # 安装包公共分发仓库（匿名可访问）
# 发布工作流的文件名。② 必须**只在这个工作流里**找 run：
# 同一个 head_sha 上还有别的 workflow（pages.yml 等），它们启动更快、结束更快，
# 用 `runs?head_sha=…&per_page=1` 抓第一个会抓到它们 —— v1.2.39 发版实际踩中：
# ② 报「Pages 成功」、③ 资产 0 个、④ 下载 404，看起来像构建失败，其实 APK 还在构建。
RELEASE_WORKFLOW="android-release.yml"
TOKEN="$(grep -oE '(ghp_|github_pat_)[A-Za-z0-9_]+' "$ROOT/.github-token" 2>/dev/null | head -1)"
[[ -n "$TOKEN" ]] || { echo "读不到 .github-token，无法查 REST" >&2; exit 1; }

FAILURES=0
api_code() { curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $TOKEN" \
  "https://api.github.com/repos/$REPO_SLUG/$1"; }
json_field() { echo "$1" | grep -o "\"$2\": *\"[^\"]*\"" | head -1 | sed 's/.*: "//;s/"$//'; }
pick_python() {
  local c
  for c in "${PYTHON_BIN:-}" python3 python py \
           "${WINDTONE_PYTHON:-}"; do  # 可选：export WINDTONE_PYTHON=/path/to/python
    [[ -n "$c" ]] || continue
    if command -v "$c" >/dev/null 2>&1 || [[ -x "$c" ]]; then echo "$c"; return 0; fi
  done
  return 1
}

echo "→ 四步验证链（$TAG / $NEW_NAME）"

# ① tag ---------------------------------------------------------------
if [[ "$(api_code "git/refs/tags/$TAG")" == "200" ]]; then
  echo "  ① tag $TAG 远端存在 ✅"
else
  echo "  ① tag $TAG 远端查不到 ❌"; FAILURES=$((FAILURES + 1))
fi

# ② workflow ----------------------------------------------------------
if (( SKIP_CI )); then
  echo "  ② workflow：--skip-ci，跳过"
else
  RUN_ID=""
  for i in $(seq 1 20); do
    # 优先走「工作流维度」的接口：只返回 android-release.yml 的 run，不会串到别的 workflow。
    RUN_JSON="$(curl -s -H "Authorization: Bearer $TOKEN" \
      "https://api.github.com/repos/$REPO_SLUG/actions/workflows/$RELEASE_WORKFLOW/runs?head_sha=$HEAD_SHA&per_page=1")"
    if echo "$RUN_JSON" | grep -q '"Not Found"'; then
      # 工作流文件被改名 / 删除时退回原接口，宁可少一层过滤也别整段失效
      RUN_JSON="$(curl -s -H "Authorization: Bearer $TOKEN" \
        "https://api.github.com/repos/$REPO_SLUG/actions/runs?head_sha=$HEAD_SHA&per_page=1")"
    fi
    RUN_ID="$(echo "$RUN_JSON" | grep -o '"id": *[0-9]\+' | head -1 | grep -o '[0-9]\+' || true)"
    [[ -n "$RUN_ID" ]] && break
    sleep 15
  done
  if [[ -z "$RUN_ID" ]]; then
    echo "  ② 找不到 workflow run ❌（head_sha=$HEAD_SHA）"; FAILURES=$((FAILURES + 1))
  else
    echo "  ② workflow run $RUN_ID → https://github.com/$REPO_SLUG/actions/runs/$RUN_ID"
    ST=""; CC=""
    for i in $(seq 1 40); do
      RUN_ONE="$(curl -s -H "Authorization: Bearer $TOKEN" \
        "https://api.github.com/repos/$REPO_SLUG/actions/runs/$RUN_ID")"
      ST="$(json_field "$RUN_ONE" status)"
      CC="$(json_field "$RUN_ONE" conclusion)"
      echo "     轮询 #$i：status=$ST conclusion=${CC:-null}"
      [[ "$ST" == "completed" ]] && break
      sleep 45
    done
    if [[ "$CC" == "success" ]]; then
      echo "     → success ✅"
    else
      echo "     → 未成功（conclusion=${CC:-未完成}）❌"; FAILURES=$((FAILURES + 1))
    fi
  fi
fi

# ③ Release 资产 ------------------------------------------------------
# 2026-12-24 起发版固定只提供 2 个包（均为 arm64-v8a）：普通版
# `WindTone-v<版本>-arm64-v8a.apk` + 车机版 `WindTone-v<版本>-byd-iot-arm64-v8a.apk`，
# 同一版本目录 / 同一批 Release 资产，仅文件名区分。
REL_JSON="$(curl -s -H "Authorization: Bearer $TOKEN" \
  "https://api.github.com/repos/$REPO_SLUG/releases/tags/$TAG")"
NORMAL_ASSET="WindTone-v$NEW_NAME-arm64-v8a.apk"
CAR_ASSET="WindTone-v$NEW_NAME-byd-iot-arm64-v8a.apk"
HAS_NORMAL=0
HAS_CAR=0
if echo "$REL_JSON" | grep -q "\"name\": *\"$NORMAL_ASSET\""; then HAS_NORMAL=1; fi
if echo "$REL_JSON" | grep -q "\"name\": *\"$CAR_ASSET\""; then HAS_CAR=1; fi
APK_N="$(echo "$REL_JSON" | grep -c '"name": *"[^"]*\.apk"' || true)"
if [[ "$HAS_NORMAL" == "1" && "$HAS_CAR" == "1" && "$APK_N" == "2" ]]; then
  echo "  ③ Release 资产：普通版 + 车机版 arm64-v8a 共 2 个包齐全 ✅"
else
  [[ "$HAS_NORMAL" == "1" ]] || echo "  ③ 缺普通版 $NORMAL_ASSET ❌"
  [[ "$HAS_CAR" == "1" ]] || echo "  ③ 缺车机版 $CAR_ASSET ❌"
  [[ "$APK_N" == "2" ]] || echo "  ③ APK 资产数为 $APK_N（应恰好 2 个：普通版 + 车机版）❌"
  FAILURES=$((FAILURES + 1))
fi

# ③b 公共分发仓库 latest.json -----------------------------------------
latest_version() {
  # 公共仓库匿名可读，优先走 raw：少一层 base64，也避开 fine-grained PAT 可能只对
  # WindTone 单仓库授权的情况。raw 有 CDN 缓存，拿不到再回退 contents API。
  local v
  v="$(curl -sL "https://raw.githubusercontent.com/$PUBLIC_REPO/main/WindTone/latest.json" \
        | grep -o '"version": *"[^"]*"' | head -1 | sed 's/.*: "//;s/"$//')"
  [[ -n "$v" ]] && { echo "$v"; return 0; }

  # 回退：contents API 返回 base64。⚠️ JSON 字符串里的换行是**字面上**的 \n 两个
  # 字符，tr -d '\n\r' 只删真换行、删不掉它，base64 -d 会中途报 invalid input
  # 然后静默截断（2026-10-23 实测踩中，表现为「latest.json 读不到」）。
  # 所以必须先用 sed 把字面 \n 抹掉再解码。
  curl -s -H "Authorization: Bearer $TOKEN" \
    "https://api.github.com/repos/$PUBLIC_REPO/contents/WindTone/latest.json" \
    | grep -o '"content": *"[^"]*"' | head -1 \
    | sed 's/.*: "//;s/"$//;s/\\n//g' | tr -d '\n\r' \
    | base64 -d 2>/dev/null \
    | grep -o '"version": *"[^"]*"' | head -1 | sed 's/.*: "//;s/"$//'
}
LATEST_V="$(latest_version)"
if [[ "$LATEST_V" == "$NEW_NAME" ]]; then
  echo "  ③b 公共分发仓库 latest.json = $NEW_NAME ✅"
else
  echo "  ③b latest.json = ${LATEST_V:-读不到}（应为 $NEW_NAME）⚠️ —— CI 的 publish 步骤可能还没跑完，等 45s 补查"
  sleep 45
  LATEST_V="$(latest_version)"
  if [[ "$LATEST_V" == "$NEW_NAME" ]]; then
    echo "     补查通过 ✅"
  else
    echo "     补查仍不符 ⚠️（不阻塞发版，但应用内更新会拿不到新版；见 docs/guide/版本号发版规则.md）"
  fi
fi

# ④ APK 验签 + 包内版本串 ---------------------------------------------
PY="$(pick_python)" || PY=""
if [[ -n "$PY" ]]; then
  echo "  ④ 下载普通版 arm64-v8a 包验签（python: $PY）"
  # 关键字带上版本号：仅匹配普通版 WindTone-v<版本>-arm64-v8a.apk，不会命中车机包
  if "$PY" "$ROOT/scripts/verify_apk.py" "$TAG" "$REPO_SLUG" "v$NEW_NAME-arm64-v8a"; then
    echo "     → PASS ✅"
  else
    echo "     → FAIL ❌"; FAILURES=$((FAILURES + 1))
  fi
  echo "  ④b 下载车机版 byd-iot arm64-v8a 包验签并核对伪装包名（python: $PY）"
  if "$PY" "$ROOT/scripts/verify_apk.py" "$TAG" "$REPO_SLUG" "byd-iot-arm64-v8a" com.netease.cloudmusic.iot; then
    echo "     → PASS ✅"
  else
    echo "     → FAIL ❌"; FAILURES=$((FAILURES + 1))
  fi
else
  echo "  ④ 找不到 python，跳过验签 ⚠️（手动：$PY scripts/verify_apk.py $TAG）"
fi

echo
if (( FAILURES == 0 )); then
  echo "✓ 验证链全部通过：$TAG"
  exit 0
fi
echo "✗ 验证链有 $FAILURES 项未通过：$TAG"
exit 1
