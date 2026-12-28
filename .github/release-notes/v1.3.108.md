## 更新内容

- **「不加载封面」彻底禁网**：流畅模式下关闭「不加载封面」（即开启降级）时，不再发出任何封面网络请求。
  - `LxCover` / `LxTrackCover` 接入 `LocalSmoothFlags.coverOff`：开启时跳过缓存查询与图片下载，只画确定性渐变 + 首字占位；子开关切换即时生效。
  - `CoverRepository.loadRaw` 新增 `allowOnlineFetch`：为 `false` 时在线歌曲缓存未命中直接返回空，不解析图片地址、不下载封面（内存缓存命中仍可用，不联网）。
  - 通知栏 / 锁屏封面与封面取色（`PlaybackEngineSession.loadArtwork`）、边播边存与整单 / 直连下载内嵌封面（`OnlineSongSaver`）全部改为遵循该开关，不再在后台偷偷下载封面。
  - 播放页中心封面按设计保留（`keepInSmooth = true`），背景大图与模糊仍不加载。
- **流畅模式开关精简**：原六个子开关中的「关闭按压回弹 / 页面即时切换 / 歌词取消过渡动画 / 横滑松手直接切页 / 关闭阴影玻璃与渐变」五项并入「流畅模式」总开关，打开总开关即全部生效；设置 → 外观 → 性能与流畅度现在只保留「流畅模式」与「不加载封面」两个开关。旧版本遗留的五个子开关键不再影响行为，对应存储项与 setter 已清理。
- **验证**：全量 `testDebugUnitTest`（`-PbydIot=true`）通过，含 `PerformanceModeTest` 合并开关与旧键忽略用例、`SettingsDefaultsTest` 默认值检查；真机（v1.3.107 车机 benchmark，高配平板 144Hz）复测：外观页仅剩两个开关；开启「不加载封面」时首页热门歌单（`LxCover`）与搜索 `love` 结果（`LxTrackCover`）均为占位图，关闭后两处均正常加载封面；在线歌曲播放正常、通知栏不再出现封面、播放页中心封面保留、无崩溃日志，见 W-38。
