# Release 说明（按版本实际改动编写）

**从 v1.3.1 起，发版说明按本版实际改动编写**，不再用一份固定模板套所有版本。

```
.github/release-notes/v{版本}.md   ← 每版一份，写本版真实更新内容
        │  发版时由 scripts/render-release-notes.sh 只替换占位符
        ▼
   Release 正文
```

`.github/release-notes/template.md` 仅作**兜底**：本地 `release.sh` 发现缺 `v{版本}.md` 时会**直接报错**（不会悄悄发出兜底文案），只有显式加 `--allow-template` 才会用它；CI 侧若缺失则回退兜底，保证不漏发。

渲染脚本 `scripts/render-release-notes.sh` 由 **CI 和本地 `release.sh` 共用同一份**。

## 写 v{版本}.md 的要求

1. 内容必须是本版**真实改动**：参考 `git log <上个 tag>..HEAD --oneline` 与 `git diff --stat`，不要编造功能。
2. 动笔前先确认版本范围：

   ```bash
   git log v1.2.61..HEAD --oneline
   ```

3. **只写更新内容**（2026-12-16 用户要求）：正文仅保留「更新内容」条目（可用标题 `## 更新内容` 与无序列表），不要再写应用简介、版本标题、覆盖升级说明、适用设备 / 安装包表格、升级方式、隐私说明与页脚。
4. 安装包信息由 GitHub Release 页面与公共分发仓库的 `latest.json` 自动展示，正文不重复；不要在正文里手写文件大小 / SHA-256。
5. 更新内容要写清用户能感知的变化；正文用简体中文。

## 本地预览

```bash
bash scripts/render-release-notes.sh                 # 按当前 build.gradle.kts 的版本渲染并打印
bash scripts/render-release-notes.sh 1.0.7 9 out.md  # 指定版本 / versionCode / 输出文件
```

跑 `bash scripts/release.sh <版本>` 时也会自动打印一份预览；缺本版说明会被直接拦下。

## 占位符（脚本自动替换，不用手改）

| 占位符 | 替换成 | 示例 |
|---|---|---|
| `{version}` | `appVersionName` | `1.0.7` |
| `{version_code}` | `appVersionCode` | `9` |
| `{date}` | 构建当天（UTC） | `2026-10-14` |

## 改兜底模板的注意点

1. 兜底模板同样**只放更新内容**，不写安装包 / 系统 / 隐私 / 页脚等其它信息。
2. 正文若需引用版本号，使用占位符 `{version}` / `{version_code}` / `{date}`，不要手写具体版本号。
3. 正文用简体中文；模板改动属于产品文案，改完最好在预览里过一遍。
