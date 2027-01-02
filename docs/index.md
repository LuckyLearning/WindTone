---
layout: default
title: 首页
nav_exclude: false
nav_order: 1
permalink: /
---

# 听风 WindTone

Android 原生本地音乐播放器。**数据全部留在本机**，只在你主动（或开启自动检查时）才访问 GitHub 上的公共分发仓库查询新版本。

支持 MP3 / FLAC / WAV / M4A / OGG / Opus 等常见格式；同时支持「独立歌词文件」与「音频内嵌歌词」两种来源，兼容 KRC / YRC（酷狗 / 网易云）格式，并支持原文 + 翻译的双语歌词。

[![源码](https://img.shields.io/badge/源码-GitHub-181717?logo=github)](https://github.com/LuckyLearning/WindTone)
[![下载](https://img.shields.io/badge/下载-公共仓库-5B4BE0)](https://github.com/LuckyLearning/Release/tree/main/WindTone)
[![License](https://img.shields.io/github/license/LuckyLearning/WindTone)](https://github.com/LuckyLearning/WindTone/blob/main/LICENSE)
[![Docs](https://img.shields.io/badge/文档站-Pages-4f63e0)](https://luckylearning.github.io/WindTone/)

---

## 从这里开始

<div class="cards">
<a class="card" href="guide/功能说明.html"><b>功能说明</b><span>音乐库、歌词、播放、桌面组件与设置页的完整说明</span></a>
<a class="card" href="ui/"><b>界面效果图</b><span>唯一视觉真源 · 119 屏（手机 106 / 车机 13）+ 规范页；见 ui/README.md</span></a>
<a class="card" href="guide/权限与更新.html"><b>权限与更新</b><span>申请哪些权限、什么时候申请；应用内更新怎么工作</span></a>
<a class="card" href="guide/版本历史.html"><b>版本历史</b><span>从 1.0.0 到现在，每个版本改了什么</span></a>
<a class="card" href="https://github.com/LuckyLearning/WindTone"><b>源码仓库</b><span>已公开 · MITNC-1.0 · Issues / PR 欢迎</span></a>
<a class="card" href="https://github.com/LuckyLearning/WindTone/blob/main/LICENSE"><b>LICENSE</b><span>MIT + NO CLAUDE License（MITNC-1.0）</span></a>
</div>

---

## 下载安装

最新安装包在公共分发仓库 **[LuckyLearning/Release](https://github.com/LuckyLearning/Release/tree/main/WindTone)**（**源码已公开**于 [LuckyLearning/WindTone](https://github.com/LuckyLearning/WindTone)；安装包仍单独放在分发仓，按「软件 / 版本」分目录，只保留最近 5 个版本，供应用内更新匿名读取）。每个版本按 CPU 架构分包（2026-11-28 起恢复全平台，共 4 个包；Release 签名包，R8 混淆 + 资源压缩，约 5 MB）：

| 文件 | 说明 |
|---|---|
| `WindTone-vX.Y.Z-armeabi-v7a.apk` | 32 位 ARM 手机 / 车机 |
| `WindTone-vX.Y.Z-arm64-v8a.apk` | **绝大多数手机装这个**（近十年的 64 位 ARM 设备） |
| `WindTone-vX.Y.Z-x86.apk` | 32 位 x86 模拟器 / 设备 |
| `WindTone-vX.Y.Z-x86_64.apk` | 64 位 x86 模拟器 / 设备 |

> 本轮不再提供 universal 包，请按设备架构选择。

安装步骤：

1. 下载 APK 到手机；
2. 允许「安装未知来源应用」；
3. 点击安装。

> **关于「覆盖升级会不会保留数据」——请先读这段**
>
> 同一套数据表结构（当前 `schema v9`）的版本之间覆盖升级，**数据完整保留**。
> 但一旦版本升级改变了表结构，应用会**重建数据库**：曲库重新扫描即可恢复，
> **歌单、收藏、播放统计、歌词偏移会清空**。
>
> 本应用**不做跨版本数据迁移**，这是既定取舍（不为兼容老库长期背迁移代码与它的回归风险）。
> 所以升级前请留意 Release 说明里是否提到「数据表结构变化」；升级后需要重新选一次扫描范围。
> 中间版本（`1.0.6 → 1.1.0`）就是这样一次整库重建。

---

## 技术一览

| 项 | 选择 |
|---|---|
| 语言 / UI | Kotlin 2.0.21 + Jetpack Compose（Material 3，BOM 2024.10.01） |
| 播放内核 | Media3 1.4.1（`MediaSessionService` / ExoPlayer） |
| 本地存储 | Room 2.6.1（KSP），schema v9，11 张表 |
| 构建 | AGP 8.7.2 / Gradle 8.9（Version Catalog 统一管控） |
| 最低版本 | Android 7.0（API 24），targetSdk 35 |
| 架构 | 分域 ViewModel + 手写服务定位器（`AppContainer`），无 Hilt / Koin |
| 网络 | 两类用途：① 访问公共分发仓库检查 / 下载更新；② 在线音乐时向所选音源 / 平台请求搜索、直链、歌词与封面（不中转、不采集）。网络层用 OkHttp |
| 许可证 | [MITNC-1.0](https://github.com/LuckyLearning/WindTone/blob/main/LICENSE) |

工程结构、构建命令与签名说明见仓库根的 [README](https://github.com/LuckyLearning/WindTone#readme)。

---

## 文档索引

### 面向使用者

- [功能说明](guide/功能说明.html) —— 音乐库 / 格式支持 / 歌词 / 播放 / 桌面组件 / 设置页
- [界面效果图](ui/) —— 设计基准（Design Source of Truth）
- [权限与更新](guide/权限与更新.html) —— 权限清单、`.lrc` 获取条件、应用内更新机制、已知限制
- [版本历史](guide/版本历史.html)
- [源码 / 贡献](https://github.com/LuckyLearning/WindTone) · [LICENSE MITNC-1.0](https://github.com/LuckyLearning/WindTone/blob/main/LICENSE)

### 面向开发者 / 维护者

- [AI 开发指南](guide/AI开发指南.html) —— 项目约定、架构、踩坑记录（维护工作量最大的一份）
- [数据库设计 MusicDb](reference/数据库设计-MusicDb.html)
- [发版规则（版本号 + 发版流程）](guide/版本号发版规则.html)
- [可复现构建](guide/可复现构建.html)
- [文档盘点（现行 / 归档）](guide/DOC_INVENTORY.html) —— 哪些文档还现行、哪些已过期归档
- [文档归档](archive/) —— 已替代 / 已废弃文档（i18n 批次、spike、旧 UI v2、阶段规划 / 体检、v2.0 自主开发报告等）
- [真机验证清单](guide/真机验证清单.html) —— 维护者发版前勾选；含车机 / 手机专项，非面向最终用户
- [设计 · 悬浮歌词预设化](design/设计-悬浮歌词预设化.html) · [车载模式](design/设计-车载模式.html) · [悬浮窗按应用隐藏](design/设计-悬浮窗按应用隐藏.html)
- [数据层重构规划](archive/数据层重构规划.md) · [联网播放架构评审](archive/架构评审-联网播放可行性.md)
- [重构 · 架构收口 v1.3.35](archive/重构-架构收口-v1.3.35.md) —— 状态流拆分 / DataStore 移除 / 元数据入 Room / 在线错误语义 / Capability 裁剪 / OkHttp 收敛
- [性能基线 · 基准测试](reference/性能基线-基准测试.html) —— `:benchmark` 模块怎么跑、怎么读
- [方案 · 极致打磨-审查结论与重构路线](design/方案-极致打磨-审查结论与重构路线.html) —— 性能×100 / 代码−90% 为何不可达、剩余优化 ROI 表、目标模块架构
- [文档盘点](guide/DOC_INVENTORY.html) · [删除/归档记录](guide/DELETIONS.html)

### 功能规划

- 排期以对话 Canvas「WindTone 可用规划（现行）」为准。
- 历史分期规划已移入 [archive/](archive/)（见 [DELETIONS](guide/DELETIONS.html)），不再作排期源。

<!-- 最后部署核验: 2026-10-31 Pages Source=GitHub Actions -->
