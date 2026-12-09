# 在线接口抓包样本（fixtures）

这里的每个 `.json` 都是一次**真实响应**（必要时裁掉无关条目，但字段名与层级一个字都不改）。
单测通过 `data/online/Fixtures.kt` 读取，替代过去直接写在测试里的手写 JSON。

## 命名

`<源>-<接口>-<场景>.json`

| 段 | 取值 |
|---|---|
| 源 | `kw` / `kg` / `tx` / `wy` / `mg` |
| 接口 | `search` / `sheet-list` / `sheet-detail` / `board-list` / `board-detail` / `comments` / `lyric` / `cover` / `tags` |
| 场景 | `ok` / `empty` / `error` / `nologin` 等，说明这份样本要复现什么 |

例：`wy-sheet-list-nologin.json`（网易云未登录时歌单列表返回空）、`kg-sheet-detail-ok.json`。

## 怎么取

1. **先看请求参数**：各 `data/online/*.kt` 里的 URL / 常量就是完整地址（多数是 GET，少数是 POST body）。
2. 取一份：
   - 桌面浏览器打开地址 → 复制响应；或
   - `curl -s '<url>' -H 'User-Agent: ...' > out.json`；或
   - 手机装抓包工具（Charles / mitmproxy），点一次界面上的对应操作，导出响应。
3. 裁剪：只保留 1~2 条列表项、以及所有影响解析分支的字段（`code` / `total` / `has_more` / 空数组等）。
   **不要**把字段改成「看起来合理」的名字 —— 那是这个文件存在的意义。
4. 放进本目录，在测试里：

```kotlin
val json = Fixtures.text("online/wy-sheet-list-nologin.json")
val page = OnlineSonglists.parseWySheets(json, 1)
assertTrue(page.items.isEmpty())
assertNotNull(page.error)   // 关键：断言「这是失败」而不是「真的没有」
```

## 平台改接口了怎么办

线上报「空白」时：按上面的方式重抓一次，**覆盖同名文件**，跑单测 —— 失败的就是要改的解析分支。
不要为了让它通过而去改样本。

## 当前覆盖

| 文件 | 用途 |
|---|---|
| `kw-detail-ok.json` | 酷我歌单详情：`musiclist` + `N_MINFO` 音质分档 |
| `tx-recommend-sheets-ok.json` | QQ 推荐档：`FeedRsp.List[].Playlist.basic` 与分类档不同层 |

> 待补（优先级按踩坑次数）：`wy-sheet-list-*`（网易云匿名接口 `order` 无效、`total=0`）、
> `kw-sheet-detail-noresult`（部分响应没有 `result` 字段）、`kg-sheet-list-*`（`t` 兼两用）。
