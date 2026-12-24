# 听风 WindTone

Android 原生本地音乐播放器（Kotlin + Jetpack Compose + Media3），数据全部留在本机。

支持 MP3 / FLAC / WAV / M4A / OGG / Opus 等常见格式；歌词支持独立 `.lrc` / `.krc` / `.yrc` 与音频内嵌标签，含原文 + 翻译双语、逐字歌词与桌面悬浮歌词。

[![Release APK](https://github.com/LuckyLearning/WindTone/actions/workflows/android-release.yml/badge.svg)](https://github.com/LuckyLearning/WindTone/actions/workflows/android-release.yml)
[![下载](https://img.shields.io/badge/下载-公共仓库-5B4BE0)](https://github.com/LuckyLearning/Release/tree/main/WindTone)
[![License](https://img.shields.io/github/license/LuckyLearning/WindTone)](LICENSE)

## 下载安装

安装包放在公共分发仓库 **[LuckyLearning/Release](https://github.com/LuckyLearning/Release/tree/main/WindTone)**，每个版本固定提供 2 个 `arm64-v8a` 签名包：

| 文件 | 说明 |
|---|---|
| `WindTone-vX.Y.Z-arm64-v8a.apk` | 普通版（64 位 ARM 手机 / 车机） |
| `WindTone-vX.Y.Z-byd-iot-arm64-v8a.apk` | 比亚迪车机版（小迪语音适配，伪装包名 `com.netease.cloudmusic.iot`） |

普通版与车机版同目录、同批发布，均支持应用内检查更新且互不串包。车机版接入小迪 `AUTOVOICE_*` 与酷我车机两套广播协议，支持语音点歌、切歌、暂停/继续、收藏、随机播放。若车机已装官方网易云车机版，同包名不同签名需先卸载。发版不提供 32 位 / x86 包；本地 debug 仍保留四架构混合包。

> **升级说明**：不做跨版本数据迁移。同表结构覆盖安装数据保留；表结构变更会重建数据库（曲库重扫恢复，歌单、收藏、播放统计、歌词偏移会清空）。

## 主要功能

本地曲库（MediaStore / SAF 目录 / 路径深度扫描）· 五视图与拼音搜索 · 歌词与桌面悬浮歌词 · 播放队列与默认播放方式 · 队列播完暂停 / 静音自动暂停 · 三页调音台（均衡器 / 音效方案 / 淡入淡出与响度平衡）· 睡眠定时 · 在线音源与阿里云盘 · 桌面小组件与快捷磁贴 · 崩溃日志与启动诊断。

## 本地构建

- JDK 21（非 GraalVM）+ Android SDK platform 35 / build-tools 35.0.0；Gradle 8.9（用仓库 wrapper）
- Android Studio 直接打开仓库根目录；Windows 可先跑 `scripts\sdk-setup.bat`

```bash
./gradlew :app:testDebugUnitTest               # 单元测试
./gradlew :app:assembleDebug                   # debug 包（四架构混合）
./gradlew :app:assembleDebug -PbydIot=true     # 车机调试包

./gradlew assembleRelease -PabiSplits=true                  # 普通发版包（arm64-v8a）
./gradlew assembleRelease -PabiSplits=true -PbydIot=true    # 车机发版包（arm64-v8a）
```

## 协作

Issue / PR 欢迎。推送本仓库请使用 `bash scripts/push.sh`（配合本地 `.github-token`，见 `.github-token.example`），不要把 token 写进 remote URL 或提交。

协议：[MIT + NO CLAUDE License（MITNC-1.0）](LICENSE)。
