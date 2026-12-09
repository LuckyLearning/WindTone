---
layout: default
title: 功能 · Album Artist 合辑浏览
---

# Album Artist 合辑浏览（G2）

曲库侧增加 **合辑艺人**（Album Artist）浏览入口，交互与「歌手 / 专辑 / 流派 / 年代」一致：列表聚合 → 点进组内曲目 → 可播该组全部。

## 口径

- 聚合字段优先曲目元数据里的 **albumArtist**；为空则**回退 artist**。
- Various Artists / 合辑 / 群星等标签**保留**（不当作未知占位丢掉），合辑曲目归到同一组，而不会按各演唱者拆开。
- 无 albumArtist 且无 artist 归「未知合辑艺人」；空库时列表诚实为空。
- 组内排序：专辑 → 曲序 → 标题（与歌手组内类似）。

## 持久化（v1.3.35 变更）

初版为回避升 schema，曾把 albumArtist 塞进 `music_player_prefs` 的 `album_artist_json`（`AlbumArtistCache`），
冷启动靠 `applyLibrary` 再盖一层 overlay。

**MusicDb v8 起改为随扫描直接落列**（`songs.albumArtist`），`AlbumArtistCache` 已删除；
`keepKnownMeta(prev)` 保证重扫缺值时不清旧值。

| 层 | 做法 |
|---|---|
| 内存 `Song` | 可选 `albumArtist: String?` |
| 扫描 | MediaStore `ALBUM_ARTIST`（API 30+）；MMR `METADATA_KEY_ALBUMARTIST` |
| 持久 | `songs.albumArtist` 列（`MusicDb` v8） |
| 冷启动 | 直接读 Room，无 overlay 层 |

## 实现要点

| 符号 | 作用 |
|---|---|
| `AlbumArtist.kt` | `normalizeAlbumArtist` / `effectiveAlbumArtist` / `buildAlbumArtistGroups` |
| `SongEntity.albumArtist` | 持久列；映射见 `SongMapping.kt` |
| `LibraryView.ALBUM_ARTIST` | 抽屉与车机导航随 `entries` 自动出现 |
| `LibraryCore.refreshGroups` / `openGroup` | 分组与进组播放列表 |

单测：`AlbumArtistTest`；抽屉 / 车机标签随枚举扩容已更新。

## 版本

代码已合入并随 **≥ v1.2.37** 出包。
