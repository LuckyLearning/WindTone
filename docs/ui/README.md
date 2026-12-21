# docs/ui —— 听风 WindTone · UI 效果图（唯一视觉真源）

> 对齐版本：**v1.3.84（2026-12-21）**。本目录是按**当前仓库的 Jetpack Compose 实现**逐屏重建的静态 HTML 效果图与设计规范；旧稿、旧截图式描述、旧流程页与备份文件已全部删除。

## 1. 它是什么 / 不是什么

- **是**：用纯 HTML + CSS（无构建、无外链、无框架）排出来的「屏幕级设计稿」，用来快速核对文案、布局、层级、状态与规范；每屏都标注对应的 Compose 文件与关键函数。
- **是**：`07-spec.html` 里的令牌与组件规范（颜色角色、字阶、圆角 / 间距 / 图标 / 海拔 / 动效、导航模型、车机尺寸），取值均抄自 `theme/*.kt`、`CarMetrics.kt`、`LxNavigation.kt`。
- **不是**：可执行原型 / 像素级截图。手机壳固定 360×762 仅为视觉近似，真实设备由 `theme/Density.kt` 的 `UiDensity` 四档决定；平板 / 车机按 `CarMetrics` 单独画在 `06-car.html`。
- **不是**：设计来源。**唯一真源永远是代码与 `res/values/strings.xml`**；代码变了先改代码，再同步本目录（见 §6）。

## 2. 如何预览

```bash
# 在仓库根目录
python -m http.server 8765 --directory docs
# 打开 http://localhost:8765/ui/index.html
```

- **必须用 HTTP 打开总览页**：`index.html` 的「全站屏索引」、各章卡片屏数、`#screenCount` 由 `ui.js` 跨章 `fetch` 后现算；`file://` 直开时浏览器禁止读取本地文件，只会显示静态占位数字与提示，但不影响分章页。
- 分章页可 `file://` 直开，每页 `#pageCount` 由本页 `figure.fig` 数量现算。
- 右上角按钮切换深 / 浅主题（写入 `localStorage['wt-ui-theme']`；双击按钮 = 清除手动选择，回到跟随系统；未手动选择时跟随 `prefers-color-scheme` 实时变化，与 App 行为一致）。
- `@media print` 已隐藏顶栏 / 页码 / 回到顶部，并给卡片加 `break-inside: avoid`，可直接导 PDF 评审。

## 3. 文件一览

| 文件 | 作用 | 屏数（DOM 现算） |
|---|---|---|
| `index.html` | 总览：章节卡 + 跨章屏索引 + 主题切换 | —（汇总，初始 119） |
| `01-main.html` | 主界面：离线曲库四视图、我的列表、在线发现、搜索、抽屉、歌单详情、歌手、音源管理、多选态 | 14 |
| `02-player.html` | 播放页：封面 / 歌词 / 信息、卷帘音量、无歌词、沉浸、纯色占位 | 7 |
| `03-sheets.html` | 弹层与状态：首次启动、扫描、空态、队列、播放设置、歌词设置弹层、均衡器、睡眠、歌曲操作、歌单菜单等 | 20 |
| `04-settings.html` | 设置页：主页 7 卡 + 搜索、各子页（外观 / 播放 / 歌词 / 悬浮歌词 / 曲库与存储 / 关于与更新 / 更新 / 诊断 / 在线播放 / 实验室 / 菜单排序）+ 确认对话框 | 21 |
| `05-extras.html` | 系统集成：桌面小组件、桌面快捷方式、媒体通知、悬浮歌词通知、QS 磁贴、顶部 Snackbar | 6 |
| `06-car.html` | 车机版（1000×600 车机框）：曲库、视图菜单、搜索、专辑、分组、播放页四态、设置、空态、多选、阿里云盘 | 13 |
| `07-spec.html` | 规范页（无屏幕）：形态与密度、颜色角色、令牌、字阶、玻璃 / 封面兜底、组件规范、导航与覆盖层、歌词排版、车机尺寸、已移除的过时项 | 0（规范） |
| `08-floating-lyrics.html` | 悬浮歌词：播放设置歌词分组、样式速选面板、八套预设、桌面预览、设置页折叠分组、调整态、车机侧钮 | 17 |
| `09-online.html` | 云盘·工具：阿里云盘、下载管理、整单下载弹层、重复清理、听歌日历、收听报告、曲库统计 | 21 |
| `verify.html` | 模拟器验证说明：AVD / 命令 / 章节对照链接 | — |
| `UI清单.md` | 全量屏幕清单（id / 标题 / 形态 / Compose 来源 / 章节） | — |
| `ui.css` | 全站唯一样式文件（设计令牌 + 画板外壳 + 手机壳 + 组件类 + 车机框 + 悬浮歌词 / 小组件 / 通知 / 预设卡样式） | — |
| `ui.js` | 全站唯一行为脚本：主题切换、播放模式轮换、抽屉注入与开合、屏数统计、跨章索引、旧锚点兜底、回到顶部 | — |
| `ui-sprite.js` | 图标池（46 个 `<symbol id="i-…">`，24×24 viewBox）+ 抽屉模板 `<template id="tpl-drawer">` | — |

> 屏数以各分章页 `<span id="pageCount">` 与 `figure.fig` 数量为准；`ui.js` 会按 DOM 覆盖静态数字。当前合计 **119 屏 + 1 规范页**（14+7+20+21+6+13+17+21）。

## 4. 页面骨架（照抄即可）

分章页统一结构（`01`–`06`、`08`、`09`）：

```html
<!DOCTYPE html>
<html lang="zh-CN">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>X、章名 · 听风 WindTone UI 效果图</title>
  <!-- 1) 尽早设置 data-theme（读 localStorage / prefers-color-scheme），避免闪烁 -->
  <link rel="stylesheet" href="ui.css">
</head>
<body>
<script src="ui-sprite.js"></script>   <!-- 必须紧跟 <body>，图标 <use href="#i-…"> 才解析得到 -->

<header class="board-head">
  <div class="bh-row">
    <a class="backdocs" href="index.html">← 效果图总览</a>
    <div class="bh-title">X、章名<small>UI 效果图 · 设计基准（第 X / 9 章）</small></div>
    <span class="bh-badge"><span id="pageCount">N</span> 屏</span>
    <span class="bh-badge">对齐 v1.3.84 · 2026-12-21</span>
    <button class="tgl" id="themeBtn">🌙 深色主题</button>
  </div>
  <nav class="bh-nav">… 九个章节链接 + verify.html，本章加 class="on" …</nav>
</header>

<div class="wrap">
  <div class="legend">… 本页来源 / 本章回答什么 / 已删除的过时内容 / 目录 …</div>
  <section class="sec" id="sec-xxx">
    <div class="sec-hd"><h2>章名 · 小节名</h2><span>对应 Compose 文件</span></div>
    <div class="board">
      <figure class="fig" id="scr-xxx">
        <div class="cap"><b>① 屏名</b><em>Compose 来源（文件 · 函数 / 关键参数）</em></div>
        <div class="phone">
          <div class="statusbar"><span>9:41</span><span class="sb-icons"><i></i><i></i><i></i><i class="sb-bat"></i></span></div>
          <div class="app">…</div>
        </div>
        <p class="note"><b>规则 / 状态 / 联动：</b>…</p>
      </figure>
    </div>
  </section>
  <div class="pagenav">…</div>
</div>
<script src="ui.js"></script>
</body>
</html>
```

- 车机屏用 `<figure class="fig car" id="scr-car-…">` + `.cbox`（1000×600）而非 `.phone`。
- 宽内容用 `<figure class="fig wide">`（720px），如八套预设总览、桌面预览、车机侧钮示意。
- 规范页用 `<section class="sec" id="spec-…">` + `.spec-cols / .spec-card / table`，不放 `figure.fig`（总览会显示「规范」）。

## 5. 约定与规则

1. **不改行为到分章文件**：分章 HTML 内**禁止**写 `<script>`（`<head>` 里设置主题的那一小段除外，它必须在 CSS 前同步执行以避免闪烁）。主题 / 抽屉 / 播放模式 / 计数 / 索引全部集中在 `ui.js`。
2. **图标只改 `ui-sprite.js`**：分章里只写 `<svg class="ic [ic-20 …]"><use href="#i-xxx"/></svg>`，不复制 `<symbol>`，不写内联 SVG 路径。sprite 内不要出现 `</script>` 与 HTML 注释。
3. **计数从 DOM 来**：新增屏幕只写 `<figure class="fig" id="scr-…">`，`#pageCount`、章节 `N 屏` 徽标、总览 `#screenCount` / `#idxGrid` 自动更新；`id` 必须全站唯一（锚点直达 `文件.html#scr-xxx`）。
4. **样式回 `ui.css`**：通用组件（卡片、行、滑块、开关、弹层、对话框、预设卡、车机框…）落成类；分章只允许**布局微调**用 `style="…"`（间距、宽度、少量一次性视觉）。颜色只用 CSS 变量（`var(--primary)` / `var(--on-surface-variant)` …），不写死主题色，保证深浅两套都可读。
5. **行组件语义**（与 Compose 一致）：
   - `CategoryRow`（设置主页分类，40dp 圆角图标底 + 标题 + 摘要 + 箭头）：**带箭头**。
   - `ActionRow`（进入子页 / 弹窗 / 选择器）：**带右箭头**（`i-chevron`）；有当前值时可在箭头左侧加 `.srow-trail`。
   - `SwitchRow`：右侧 `.switch`，无箭头。
   - `ChoiceRow`：行内 `.choice` 分段胶囊，无箭头。
   - `SliderRow / StepperRow`：滑块 / `− 值 ＋` 步进；偏离默认值时可出现 ↺（`i-reset`）。
   - `OptionRow`（播放设置弹层的可选项）：左侧图标 + 标题 + 副标题，**不带箭头**，选中用右侧 ✓ 表达（`i-check`）。
6. **文案以 `strings.xml` 为准**：图上的中文尽量与资源字符串逐字一致；`<p class="note">` 可解释状态机、显隐联动与代码函数名（用 `<code>` 包裹）。资源名与代码函数名保持英文原样，便于搜索。
7. **数据类图**（如八套预设、统计数字）用示例数据（夜航星 / 不才、周杰伦 · 晴天、1,286 首等），跨图保持一致；不要把示例数据写成「真源」。
8. **`07-spec.html` 的维护**：改令牌先改 Compose（`theme/*.kt`），再改本页与 `ui.css` 的 `:root` / `[data-theme]` 变量；新增过时项删除记录追加到 `#spec-legacy`。
9. **流程不再单独成页**：旧 `flow.html` 已删除；导航与覆盖层规则写在 `07-spec.html#spec-nav`，各页流程以屏幕 + `note` 表达。

## 6. 新增 / 修改一屏的步骤

1. 找到对应的 Composable 与资源字符串（`grep -n "R.string.xxx" ui/…kt`、`res/values/strings.xml`），确认当前**真实**布局、显隐条件与默认值。
2. 选一个未被占用的 `scr-…` id，在对应章节 `.board` 里加 `figure.fig`（车机 `.fig.car`，宽内容 `.fig.wide`），按 §4 写 `cap` + 手机 / 车机壳 + `note`。
3. 需要新样式时先在 `ui.css` 末尾追加类；需要新图标时先在 `ui-sprite.js` 加 `<symbol>`。
4. 更新 `UI清单.md` 与 `index.html` 对应章卡的静态屏数（仅占位，真实数以 DOM 为准）。
5. 自检（见 §7）。

## 7. 自检清单

```bash
# 1) 脚本语法
node --check docs/ui/ui.js && node --check docs/ui/ui-sprite.js

# 2) 每页 figure 数与 id 唯一性
grep -c '<figure class="fig' docs/ui/0*.html

# 3) 图标引用全部命中 sprite
#    （列出页面里用到的 #i-xxx，与 ui-sprite.js 的 symbol id 对比）

# 4) HTTP 打开总览，DevTools Console 应无报错；索引九列齐全、屏数 119
```

- 浏览器 Console 无报错；深 / 浅主题切换后文字、卡片、弹层、车机框都保持可读（没有写死的深色字落在深色底上）。
- 抽屉按钮页（带 `[data-menu]` 的 `.app`）会被 `ui.js` 自动注入抽屉，静态展开态页需自带 `.drawer + .dim` 并避免重复 id。
- 跨章链接（`bh-nav`、`pagenav`、`index.html` 卡片、`verify.html` 对照表）无死链；`07-spec.html#spec-nav` 等锚点存在。

## 8. 变更记录

- **2026-12-21 · 同步 v1.3.84（界面信息架构优化 P0–P3，一次版本）**
  - P0：`01-main.html` 本地音乐页标题下 7 视图 `.vchips`（专辑 / 文件夹 / 空态 / 多选等页头同步去掉视图下拉）；`03-sheets.html`、`05-extras.html` 页头视图下拉一并清除。
  - P1：`02-player.html` 播放页改统一主题（`PlayerThemeColors` / `PlayerSystemBars`）、底部三胶囊；`03-sheets.html` 播放设置歌词组精简为两行 + 新增第 20 屏「歌词设置弹层」`scr-lyric-setup`（共 20 屏）；`07-spec.html` 播放页统一主题参数表替换 `PhonePlayerColors` 表；`08-floating-lyrics.html` 入口行同步。
  - P2：`04-settings.html` 设置首页三组（常用 / 在线与设备 / 关于与维护）、调整顺序页分组标签与组内调整提示；`07-spec.html` 补设置三层分组说明。
  - P3：`06-car.html` 8 处 `.cnav` 转 96dp 图标栏（分隔线代替组标题）、5 处曲库头补 `.ctabs` 视图 Tab、快捷卡收敛为 2 枚、专辑屏改为分组行；`07-spec.html` 补 `CarMetrics` 图标栏令牌（`railWidth / railButton / railIcon / railLabelSp`）。
  - 屏数：14 + 7 + 20 + 21 + 6 + 13 + 17 + 21 = **119 屏** + 规范页 1。
- **2026-12-21 · 按 v1.3.83 代码全面重建**
  - 删除旧 `01`–`09`、`index.html`、`flow.html`、`verify.html`、`README.md`、`UI清单.md`、`index.html.bak-20261015` 与旧 `ui.css` / `ui-sprite.js`，重新生成 `ui.css`（令牌对齐 `theme/Tokens.kt` · `Theme.kt` · `DesignTokens.kt` · `Density.kt`）与 `ui-sprite.js`（46 symbol + `tpl-drawer`）。
  - 删除与代码不符的旧内容：底部三 Tab、188px 车机导航、车机左下播放页按钮、「发现 / 搜索」旧布局、v1.2.8 旧项、字幕式歌词精度描述、设置页「双语歌词 / 逐字开关 / 已唱色」三件套、「驾驶中简化（FR-08）」（已否决）。
  - 新增对齐：设置主页 7 卡顺序（`SettingsMenuOrder.DEFAULT`）、`OptionRow` 无箭头规则、悬浮歌词 8 套预设与 `summary()` 实际格式、`OverlayStyleSheet` 速选面板、`SettingsOverlayPage` 折叠分组（默认仅「正文」展开）与「文字描边」开关、播放设置歌词分组（字号百分比 + ±0.5s/±0.1s 偏移 + 导出 LRC）、车机 `CarSideActions` / 场景芯片 / 信息页、系统集成（固定浅色小组件、快捷方式、悬浮歌词通知、4 磁贴、顶部 Snackbar）、阿里云盘 / 下载管理 / 整单下载 / 重复清理 / 听歌日历 / 收听报告 / 曲库统计。
  - 屏数：14 + 7 + 20 + 21 + 6 + 13 + 17 + 21 = **119 屏** + 规范页 1。
