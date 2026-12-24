#!/usr/bin/env bash
# ===================================================================
#  把本次构建的 APK 发布到**公共分发仓库**（默认 LuckyLearning/Release），
#  并保证每个软件只保留最近 KEEP（默认 5）个版本。
#
#  为什么需要它：源码仓库已转为私有，匿名用户拿不到私有 Release 的资产，
#  而应用内更新必须能在没有任何鉴权的情况下读到版本信息与安装包。
#
#  目录结构（公共仓库根）：
#    WindTone/
#      latest.json            ← 应用内更新读这个
#      v1.1.30/               ← 每个版本一个目录
#        WindTone-v1.1.30-arm64-v8a.apk …
#        notes.md
#        checksums.txt
#      v1.1.29/ …
#
#  由 .github/workflows/android-release.yml（APP_DIR=WindTone）在打 tag 时调用；
#  本地也能手动跑：优先用环境变量 RELEASE_REPO_TOKEN（CI Secrets），未设置时
#  自动读取仓库根目录 .github-token（与 push.sh / pull.sh / release.sh 同一 Token）。
#  AnyLyric 已独立到 https://github.com/LuckyLearning/anylyric，用它自己仓库里的脚本发布。
#
#  ⚠️ 公共仓库采用**普通增量提交**（绝不 force push / 孤立提交）：每次只改
#  $APP_DIR（本次版本目录 + 超出 KEEP 的旧版本目录）与根 README.md，其他软件目录
#  （AnyLyric / GlucoNote / LxMusic 等）保持原提交与更新时间不变。历史会随每次发版
#  累积 APK 对象（HEAD 仍只保留最近 KEEP 个版本目录）。
#  注意：如果其它软件仍用孤立提交 force push，它们发版时仍会刷新全仓时间。
#
#  用法：
#    VERSION=1.1.30 CODE=40 NOTES_PATH=/tmp/body.md DIST_DIR=dist MIN_SDK=24 \
#    bash scripts/publish-release-repo.sh          # 本地：Token 取 .github-token
#    # CI：由 workflow 注入 RELEASE_REPO_TOKEN，优先于 .github-token
# ===================================================================
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

VERSION="${VERSION:?缺少 VERSION（如 1.1.30）}"
CODE="${CODE:?缺少 CODE（如 40）}"
NOTES_PATH="${NOTES_PATH:?缺少 NOTES_PATH（Release 说明文件）}"
DIST_DIR="${DIST_DIR:-$ROOT/dist}"
PUBLIC_SLUG="${PUBLIC_SLUG:-LuckyLearning/Release}"
APP_DIR="${APP_DIR:-WindTone}"
MIN_SDK="${MIN_SDK:-24}"
KEEP="${KEEP:-5}"
TOKEN="${RELEASE_REPO_TOKEN:-}"
if [[ -z "$TOKEN" && -f "$ROOT/.github-token" ]]; then
  TOKEN="$(grep -oE '(ghp_|github_pat_)[A-Za-z0-9_]+' "$ROOT/.github-token" | head -1)"
fi

if [[ -z "$TOKEN" ]]; then
  echo "缺少 RELEASE_REPO_TOKEN 且 $ROOT/.github-token 中无合法 Token —— 跳过公共仓库发布" >&2
  exit 1
fi
if ! ls "$DIST_DIR"/*.apk >/dev/null 2>&1; then
  echo "找不到安装包：$DIST_DIR/*.apk" >&2
  exit 1
fi

WORK="$(mktemp -d)"
AP="$(mktemp)"
# Git Bash 的 mktemp 可能返回混合斜杠盘符路径（C:\...\Temp/tmp.xxx），
# 沙箱 safe-delete 会拒删 → 统一用 cygpath 归一成 /c/...（同 push.sh）。
if command -v cygpath >/dev/null 2>&1; then
  WORK="$(cygpath -u "$WORK")"
  AP="$(cygpath -u "$AP")"
fi
cleanup() { rm -rf "$WORK" 2>/dev/null || true; rm -f "$AP" 2>/dev/null || true; }
trap cleanup EXIT

# token 走 askpass，不写进 remote URL / 命令行 / 配置（与 scripts/push.sh 同一套做法）
cat > "$AP" <<EOF
#!/usr/bin/env bash
case "\$1" in
  *Username*) echo "x-access-token" ;;
  *)          echo "$TOKEN" ;;
esac
EOF
chmod +x "$AP"
export GIT_ASKPASS="$AP" GIT_TERMINAL_PROMPT=0

echo "→ 拉取公共仓库 $PUBLIC_SLUG ..."
git -c credential.helper= clone --depth 1 --branch main "https://github.com/$PUBLIC_SLUG.git" "$WORK/repo" >/dev/null

REPO="$WORK/repo"
VDIR="$REPO/$APP_DIR/v$VERSION"
# 先清掉同名版本目录再写入：重发同版本时不能残留旧包（如旧的 5 包方案产物）
rm -rf "$VDIR"
mkdir -p "$VDIR"

echo "→ 拷入本次产物与说明 ..."
cp "$DIST_DIR"/*.apk "$VDIR/"
cp "$NOTES_PATH" "$VDIR/notes.md"
( cd "$VDIR" && sha256sum *.apk > checksums.txt && cat checksums.txt )

# 保留最近 KEEP 个版本：按语义版本排序，多余的删掉
mapfile -t VERSIONS < <(ls -d "$REPO/$APP_DIR"/v* 2>/dev/null | xargs -r -n1 basename | sort -V -r)
if (( ${#VERSIONS[@]} > KEEP )); then
  for old in "${VERSIONS[@]:$KEEP}"; do
    echo "→ 清理旧版本 $old"
    rm -rf "$REPO/$APP_DIR/$old"
  done
fi

echo "→ 生成 latest.json / 刷新 README ..."
python3 "$ROOT/scripts/gen-release-manifest.py" \
  --root "$REPO" \
  --app-dir "$APP_DIR" \
  --version "$VERSION" \
  --code "$CODE" \
  --tag "v$VERSION" \
  --min-sdk "$MIN_SDK" \
  --published "$(date -u +%Y-%m-%dT%H:%M:%SZ)" \
  --notes "$NOTES_PATH"

# 普通增量提交：以上改动只落在 $APP_DIR 与 README.md，其它软件目录在本次提交里没有任何变化，
# GitHub 显示的目录更新时间会保持原样（孤立提交 / force push 会把所有目录一起刷新，禁止使用）。
cd "$REPO"
git config user.name "$APP_DIR Release Bot"
git config user.email "release-bot@users.noreply.github.com"
git add -A -- "$APP_DIR" README.md
if git diff --cached --quiet; then
  echo "→ 公共仓库无变更，跳过提交"
else
  git commit -q -m "release: $APP_DIR v$VERSION (code $CODE)"
  echo "→ 推送公共仓库 ..."
  # 不吞推送的报错：push 的真实原因（401/403/非快进）曾被 /dev/null 吞掉，只剩一句
  # 「大概是分支保护」，排查方向被带偏。现在原样打印 git 的报错。
  PUSH_LOG="$(mktemp)"
  if ! git -c credential.helper= push origin HEAD:main >"$PUSH_LOG" 2>&1; then
    echo "✗ 推送公共仓库失败，git 原始输出：" >&2
    sed 's/^/    /' "$PUSH_LOG" >&2
    echo "  常见原因：" >&2
    echo "   1) RELEASE_REPO_TOKEN 失效（Bad credentials / 401 / 403）—— 换新 token 后更新仓库 secret；" >&2
    echo "   2) 远端 main 在克隆后被其它提交更新（non-fast-forward）—— 重新触发工作流，或先同步远端再重试。" >&2
    rm -f "$PUSH_LOG" 2>/dev/null || true
    exit 1
  fi
  rm -f "$PUSH_LOG" 2>/dev/null || true
fi

# 推后实查：公共仓库的 latest.json 必须已经指向本次版本。
#
# 这里**必须走 Contents API**，不能读 raw.githubusercontent.com：
# raw 前面挂了 CDN，缓存时间以分钟计，且带 `?nocache=` 也绕不过（CDN 按路径取缓存，
# query 不参与 key）。v1.3.38 实测：推送其实成功，但 raw 连续 15s 读到旧值，
# 脚本因此退出码 1，CI 把整次发版标成 failure —— 一次纯粹的误报。
# Contents API 走实时后端，加 `Accept: application/vnd.github.raw` 直接拿原文。
API_URL="https://api.github.com/repos/$PUBLIC_SLUG/contents/$APP_DIR/latest.json?ref=main"
UPDATED=0
for attempt in 1 2 3 4 5; do
  GOT="$(curl -fsSL -H "Authorization: Bearer $TOKEN" \
          -H "Accept: application/vnd.github.raw" \
          -H "X-GitHub-Api-Version: 2022-11-28" \
          "$API_URL" 2>/dev/null \
        | grep -o "\"version\": *\"[0-9.]*\"" | head -1 | grep -o '[0-9][0-9.]*' || true)"
  if [[ "$GOT" == "$VERSION" ]]; then
    echo "✓ 公共仓库已更新：$APP_DIR v$VERSION（Contents API 实查）"
    UPDATED=1
    break
  fi
  echo "  远端 latest.json 仍是 ${GOT:-未知}，$((attempt * 3))s 后重查 ..."
  sleep $((attempt * 3))
done

if [[ "$UPDATED" != "1" ]]; then
  echo "✗ 公共仓库 latest.json 未指向 v$VERSION —— 请检查 $PUBLIC_SLUG" >&2
  exit 1
fi

# 清 jsDelivr 缓存：latest.json 路径固定、内容每版都变，`@main` 分支引用默认缓存最长 12h；
# 刚发版时应用内更新（AUTO 优先镜像）可能先读到旧清单，被误报「已是最新」（v1.3.87 实测：
# gcore 仍返回 1.3.86，fastly 已是 1.3.87）。新版本的 APK 都在全新路径下，不会命中旧缓存。
# 清理失败只告警，不回滚发版 —— 客户端竞速宽限窗口会等其它线路给出真实版本。
echo "→ 清理 jsDelivr 缓存（$APP_DIR/latest.json）..."
if curl -fsS -m 20 "https://purge.jsdelivr.net/gh/$PUBLIC_SLUG@main/$APP_DIR/latest.json" 2>/dev/null \
    | grep -q '"status": *"finished"'; then
  echo "✓ 已提交 jsDelivr 缓存清理"
else
  echo "⚠ jsDelivr 缓存清理未确认（不影响发版）"
fi
