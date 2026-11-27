# legado-E（阅读 Sigma）代码分析与精简可行性报告

> 分析对象：`ctyfrank/legado-E`（fork 自「阅读 Sigma」，legado `gedoor/legado` 的延续分支）
> 方式：全量静态阅读（只读，未改源码、未执行构建）
> 基线：源码已解包到本机并建立本地 git 基线提交，后续任何裁剪都可 `git diff` 审阅

---

## 0. 摘要

1. **体量**：968 个 `.kt/.java`，**140,286 行**。`app` 126,348 行；`modules/book`（EPUB/UMD）12,009；`modules/rhino`（JS 引擎封装）2,360。另有未纳入构建的 Vue 前端工程 `modules/web`（95 文件）。
2. **架构是"平台型"**：核心 = 书源规则引擎 + 阅读排版引擎；其它功能都是挂在骨架上的独立业务块。**多数功能可整块摘除，无需重构核心**。
3. **裁剪点很干净**：打开书籍分派、底部导航、设置入口、Manifest 声明这 4 类"缝线"各集中在 1~2 个文件。
4. **但有 12 处隐形耦合**会在删功能后导致编译失败或运行时崩溃（§6），其中 3 处是死代码级陷阱：
   - `AppDatabase` 开库回调里写死 `update rssSources ...` 原生 SQL → 删表后**每次启动崩**
   - `data/entities/BookSource.kt:19` 一行**无用的** `import io.legado.app.model.AudioPlay` → 删音频后**数据层编译失败**
   - `TextActionMenu` 硬编码 `subList(0, 5)` → 精选菜单项少于 5 个时**点选正文即崩**
5. **可裁剪空间**：媒体栈 9,444 行、RSS 域 8,406 行、外围杂项约 11,500 行。三档方案见 §7（−7% / −18% / −26%）。
6. **零成本收益**：Firebase analytics/perf 在代码中 **0 引用**（纯挂载），可直接删；`assets/web` 里 **1.15 MB** 只为 Web 服务存在；7 个 Launcher 变体占 Manifest 92 行。
7. **构建现状**：本机可编（JDK17 已有，Java TLS 正常）；但缺 **Android SDK Platform 36**，且 **git 的 HTTPS 被 schannel 问题阻断**（本次用 GitHub tarball 取源码）。

---

## 1. 工程与构建

| 模块 | 内容 | 文件 | 行数 |
|---|---|---:|---:|
| `:app` | 业务与 UI | 1,649 | 126,348 |
| `:modules:book` | epublib + umdlib（EPUB/UMD 解析，纯 Java） | — | 12,009 |
| `:modules:rhino` | Rhino JS 引擎封装（书源脚本） | — | 2,360 |
| `modules/web` | Vue3 + Vite 前端源码，**不在 `settings.gradle` 里**，由 CI（`.github/workflows/web.yml`）构建后产出到 `app/src/main/assets/web/vue/` | 95 | — |

`app/src/main/java/io/legado/app/` 分层：

```
App.kt(238)   Application：Rhino 注册 / Cronet 预下载 / 崩溃处理 / 通知渠道
data/(4,536)  39 实体 + 21 DAO + AppDatabase(v89) + 迁移链
help/(15,395) 横切：config / http / storage / glide / exoplayer / gsyVideo / source / book / coroutine
lib/(9,940)   基础设施：theme / dialogs / prefs / webdav / cronet / icu4j / mobi / permission
model/(12,481) 领域：analyzeRule(规则引擎) / webBook / localBook / rss / ReadBook / AudioPlay / VideoPlay / ReadManga
service/(4,571) 11 个 Service
ui/(65,194)   界面，按业务域分包
utils/(10,056) / api/(758)
```

组件规模：**Activity 49 / Fragment 89 / ViewModel 60 / Dialog 72 / Adapter 41 / Service 11**。
资源：布局 216 个、菜单 88 个、`strings.xml` 8 份（约 9,660 行）、`res` 1.7 MB、`assets` 2.4 MB。

---

## 2. 核心骨架（不可删）

| 层 | 关键文件 | 行数 | 地位 |
|---|---|---:|---|
| 规则引擎 | `model/analyzeRule/*`（`AnalyzeRule` 889、`AnalyzeUrl` 891、jsoup/XPath/JSONPath/regex + `RuleAnalyzer`） | 3,813 | **心脏**：书源规则 DSL 解释器 |
| 书源抓取 | `model/webBook/*`（`WebBook` 497、`BookList`、`BookInfo`、`BookChapterList`、`BookContent`、`SearchModel`） | 1,760 | 书源 → 书/目录/正文 |
| 网络层 | `help/http/*` | 2,360 | 全局唯一网络出口 |
| 本地书 | `model/localBook/*` + `modules/book` + `lib/mobi` | 2,099 + 12,009 | TXT/EPUB/UMD/MOBI |
| 数据层 | `data/entities`(39) / `dao`(21) / `AppDatabase` | 4,536 | Room v89 |
| 阅读引擎 | `model/ReadBook`(984)、`read/page/*`、`page/provider/{TextChapterLayout 1312,ChapterProvider,ZhLayout}`、`page/delegate/*` | ~7,300 | 排版/分页/翻页 |
| 阅读界面 | `ReadBookActivity`(1,842)、`ReadMenu`(695)、`help/config/ReadBookConfig`(884) | ~3,400 | 阅读器 |
| UI 组件库 | `ui/widget`(10,576) + `lib/{theme,dialogs,prefs}` | 13,910 | 被 103 个 kt / 124 个 layout 引用 |
| 书架 | `ui/main/bookshelf` + `ui/book/info` | 5,430 | 书架/详情 |
| 搜索 | `ui/book/search` | 1,741 | 书源搜索 |

> 注意：`ui/widget` 名字易误解，它**不是桌面小部件**（全仓无 `AppWidgetProvider`），而是自绘控件库，属核心基建。

---

## 3. 功能域量化清单

"外部引用"= 域外文件中 import 该域包/类的文件数（衡量耦合度）。

| 功能域 | 文件 | 行数 | 外部引用 | 可裁剪性 |
|---|---:|---:|---:|---|
| UI 组件库 | 105 | 13,910 | 156 | 骨架 |
| 阅读界面/排版 | 58 | 13,495 | 13 | 骨架 |
| 规则引擎 | 17 | 5,573 | 62 | 骨架 |
| 书架/书籍信息 | 24 | 5,430 | 6 | 骨架 |
| 网络层 | 25 | 3,689 | 37 | 骨架 |
| 书源管理/调试 | 17 | 3,432 | 40 | 骨架（书源是核心资产） |
| 搜索 | 11 | 1,741 | 15 | 骨架 |
| 缓存下载 | 6 | 1,306 | 5 | 骨架 |
| 封面 | 5 | 759 | 16 | 骨架 |
| **RSS 订阅** | 45 | 6,721 | 27 | 可裁，但牵 DB/备份/视频 |
| **导入导出** | 41 | 6,175 | 20 | 部分可裁（本地导入是核心，远程书可裁） |
| **本地书 epub/umd/mobi** | 43 | 4,218 | 21 | 可裁（若只读在线） |
| **视频播放** | 16 | 3,598 | 10 | 可裁 |
| **漫画** | 22 | 2,957 | 9 | 可裁 |
| **备份/WebDav** | 13 | 2,478 | 29 | 可裁但**不建议**（嵌入 3 个阅读内核） |
| **音频播放** | 8 | 1,970 | 12 | 可裁 |
| **朗读 TTS** | 7 | 1,874 | 22 | 可裁，改动面最大 |
| 换源 | 7 | 1,855 | 4 | 建议保留 |
| **文件管理** | 8 | 1,344 | 34 | 只可删 `FileManageActivity`（`HandleFileContract` 被 37 文件使用，是 SAF 基建） |
| **探索发现** | 7 | 1,256 | 4 | 可裁（注意 `exploreInfoMapList` 被 `WebBook` 反向引用） |
| **内置浏览器** | 5 | 1,228 | 12 | 可裁（登录验证码链路会用） |
| 替换净化 | 8 | 1,197 | 14 | **建议保留**（去广告核心体验） |
| **代码编辑器** | 8 | 1,195 | 6 | 可裁（删后书源编辑降级为纯文本弹窗） |
| **登录** | 5 | 1,084 | 17 | 可裁（14 处入口，会让部分书源不可用） |
| **字典** | 7 | 918 | 8 | 可裁 |
| **Web 服务/前端** | 9 | 778 | 10 | 可裁（+1.15 MB assets） |
| **ContentProvider API** | 7 | 758 | 1 | 可裁（**对外契约**，见 §6.9） |
| 书签 | 6 | 401 | 9 | 小，随目录界面 |
| **更新检查** | 4 | 267 | 4 | 可裁（GitHub 通道本就是死代码） |
| 字体 | 2 | 257 | 1 | 可裁（仅 `ReadStyleDialog` 一处入口） |
| **二维码** | 4 | 96 | 9 | 小，但拖 `zxing-lite` 依赖 |
| 阅读记录 | 2 | 18 | 6 | 小（入口 1 处） |

### 3.1 媒体栈

| 子块 | 文件 | 行数 | 备注 |
|---|---:|---:|---|
| 视频（`help/gsyVideo` + `ui/video` + service + model） | 16 | 3,939 | GSY + Exo2 + 弹幕 |
| 漫画（`ui/book/manga` + `model/ReadManga` + `MangaMenu`） | 23 | 3,580 | 独立渲染栈 |
| 音频（`ui/book/audio` + service + model） | 8 | 1,925 | ExoPlayer + 歌词 + 倍速 + 定时 + 跳过片头 |
| 合计 | 47 | 9,444 | +约 2.0k 行 XML + 30 个字符串 |

**关键事实**：媒体类型不是独立表，而是 `Book.type` 位掩码（`constant/BookType.kt`：`video=0b100`、`audio=0b100000`、`image=0b1000000`），音/视频章节复用 `BookChapter.resourceUrl / imgUrl / variable`。
→ **删媒体功能不需要改 Room schema**，但老库里这些 type 的书会"看得见打不开"，建议同时隐藏类型选项。

### 3.2 RSS 域

| 子块 | 文件 | 行数 |
|---|---:|---:|
| `ui/rss/**`（文章/收藏/阅读/源管理/编辑/调试/RuleSub） | 33 | ~5,100 |
| `ui/main/rss/**`（底部 tab） | 3 | 423 |
| `model/rss/**`（解析） | 3 | 430 |
| 实体 + DAO（RssSource/RssArticle/RssStar/RssReadRecord/RuleSub） | 11 | 788 |
| 域外专属（导入对话框 / WebSocket 调试 / API controller） | 5 | 725 |
| 资源（31 个 layout/menu + 5 drawable） | — | 1,651 |

---

## 4. 四条"裁剪缝线"

### 4.1 打开书籍的分派（媒体栈唯一出口）

`utils/ContextExtensions.kt:66-81` 与 `utils/FragmentExtensions.kt:94-109` 各有一份**完全相同**的分派：

```kotlin
val cls = when {
    book.isVideo -> VideoPlayerActivity::class.java
    book.isAudio -> AudioPlayActivity::class.java
    !book.isLocal && book.isImage && AppConfig.showMangaUi -> ReadMangaActivity::class.java
    else -> ReadBookActivity::class.java
}
```

→ 收敛这 2 处为 `ReadBookActivity`，书架/详情页/快捷方式/Intent 关联自动降级。

### 4.2 底部导航

`ui/main/MainActivity.kt`：4 tab（书架/发现/RSS/我的），`realPositions`(:97)、`onNavigationItemSelected`(:161-176)、`upBottomMenu`(:391-423) + `res/menu/main_bnv.xml`。
→ 删 tab 只需改 1 个 Activity + 1 个 xml。且 `AppConfig.showDiscovery / showRSS` 已有开关（`pref_config_other.xml:42-49`），**不改代码也能先隐藏**。

### 4.3 设置入口

底层开关集中：`constant/PreferKey.kt`（212 个 key）、`help/config/AppConfig.kt`（677 行）。
界面集中：`res/xml/pref_main.xml`（我的页）、`pref_config_{read,other,aloud,backup,welcome,theme,cover}.xml`。
点击分发集中：`ui/main/my/MyFragment.kt:145-167`。
→ 删除顺序：**先删 xml 条目 → 再删 key → 最后删代码**。

### 4.4 Manifest

`app/src/main/AndroidManifest.xml`（567 行）：49 Activity + 11 Service，均有注释标明用途。
→ 删类前先删声明，避免 `ActivityNotFoundException`。

---

## 5. 依赖 → 功能映射

| 依赖 | 用途 | 引用文件 | 结论 |
|---|---|---:|---|
| `androidx.media3:exoplayer` | 音频播放 / 朗读流 / `AnalyzeUrl.getMediaItem` | 10 | **不能删**（核心层与 HTTP 朗读依赖） |
| `gsyvideoplayer`(java+exo2) | 视频 | 7 | 删视频即去 |
| `danmakuFlameMaster` | 弹幕 | 3 | 删视频即去 |
| `LyricViewX` | 歌词 | 1 | 删音频即去 |
| `zxing-lite` | 扫码 | 2 | 删扫码即去 |
| `sora-editor`(+textmate) | 书源编辑器 | 4 | 删代码编辑器即去 |
| `libarchive` | zip/rar/7z 导入 | 1 | 随导入 |
| `quick-chinese-transfer` | 简繁转换 | 3 | 保留（内容管线） |
| `hutool-crypto` | 书源加解密 | 13 | **必须保留** |
| **Firebase analytics/perf** | 统计 | **0** | **纯冗余，可直接删** |
| `splitties` | 全局工具 | 169 | 必须保留 |
| `nanohttpd`×2 | Web 服务 | 6 | 随 Web 服务去 |
| `markwon` | Markdown（帮助/关于/RSS 正文） | 6 | 保留 |
| `androidsvg`/`glide-svg` | SVG 封面 | 1 | 可简化 |
| Cronet（`lib/cronet` 1,329 行 + `cronetlib` 5 jar 1.77 MB） | 可选网络引擎 | 1 | 可删（设置里有开关） |

### 5.1 两个"体积大户"的真实机制

- **Cronet**：`.so` **不进 APK**，由 `CronetLoader` 在**运行时**从 `storage.googleapis.com` 下载并按 `assets/cronet.json` 校验 MD5；仓库里只有 5 个 jar（1.77 MB）。删它需要同步删 `app/build.gradle:16` 的 `apply from 'download.gradle'`、`de.undercouch.download` 插件、`cronet.json`、`cronet-proguard-rules.pro`、`App.kt` 的 `Cronet.preDownload()`。
- **Web 服务**：`assets/web` 共 1,439 KB，其中 **1,151 KB 只服务 Web 端**（`vue/` 685 + `uploadBook/` 229 + `assets/` 182 + `images/` 50 + `index.html`）；`help/` 288 KB 是 App 内帮助文档，**15+ 处 `showHelp` 在用，不能一起删**。

---

## 6. 地雷清单（按严重度）

### 6.1 【致命】`AppDatabase` 开库回调里写死原生 SQL

`data/AppDatabase.kt:228-242`：

```kotlin
db.execSQL("update book_sources set loginUi = null where loginUi = 'null'")
db.execSQL("update rssSources  set loginUi = null where loginUi = 'null'")   // ← 删表后每次启动崩
db.execSQL("update httpTTS      set loginUi = null where loginUi = 'null'")   // ← 删朗读后同理
```

### 6.2 【致命】Room 版本链

`AppDatabase.kt:60-76`：`version = 89`，`entities` 含 5 张 RSS 表与 `httpTTS`；`DatabaseMigrations.kt`（377 行）里有 8 处 `ALTER TABLE rss*`，还有 `Migration_80_81` 重建 `rssArticles`；只对 v1~v9 开了破坏性迁移回退。

- **保守（推荐）**：只删 UI/解析层，**保留实体与表**，version 不动 → 零迁移风险。
- **彻底**：version→90 + `Migration(89,90)` 显式 `DROP TABLE`，同步清 `ALTER` 与 6.1 的 SQL，并重新导出 schema。

### 6.3 【致命】`TextActionMenu` 硬编码 `subList(0, 5)`

`ui/book/read/TextActionMenu.kt:66-67`：

```kotlin
visibleMenuItems.addAll(menuItems.subList(0, 5))
moreMenuItems.addAll(menuItems.subList(5, menuItems.size))
```

正文选中菜单现有 8 项；若同时砍掉替换/书签/朗读/字典使可见项 **< 5**，`subList(0,5)` 抛 `IndexOutOfBoundsException` → **点开正文即崩**。裁剪时必须改成 `min(5, size)`。

### 6.4 【高】死 import 引发的编译失败

`data/entities/BookSource.kt:19` 有一行**完全未使用**的 `import io.legado.app.model.AudioPlay`。
→ 删 `model/AudioPlay.kt` 后整个数据层编译失败，报错指向 `BookSource` 而非音频模块，极易误导。

同类"跨域静态依赖"：
- `help/http/HttpHelper.kt` 引用 `ReadManga.rateLimiter`（漫画限流器插在全 App HTTP 拦截链上）
- `help/glide/{LegadoDataUrlLoader,OkHttpStreamFetcher}` 引用 `ReadManga.book`
- `help/webView/{WebJsExtensions,WebViewPool,PooledWebView}`、`ui/login/SourceLoginJsExtensions` 引用 `ui/rss/read/{RssJsExtensions,VisibleWebView}`

### 6.5 【高】备份清单硬编码

`help/storage/Backup.kt` / `Restore.kt` 写死 `rssSources.json`、`rssStar.json`、`sourceSub.json`、`httpTTS.json`、`bookmark.json`、`readRecord.json` 等，并直接 `appDb.rssSourceDao.all`。
→ 删表后备份/恢复会 NPE 或 `no such table`。

### 6.6 【高】备份/WebDav 嵌在阅读内核里

`AppWebDav` 被 `ReadBook`、`ReadManga`、`LocalBook`、`ExportBookService`、`BookInfo*`、`RemoteBook*` 共 **10+ 文件**直接调用（进度同步、WebDav 书源）。
→ **不建议删备份**；若要删，得先把这些调用改成空实现。

### 6.7 【中】默认分组与位掩码

`AppDatabase.kt:195-219` 开库时插入「音频」「视频」等默认分组；`BookGroupDao` 用 `type & audio/video` 计数。
→ 保留 `BookType` 常量与分组，只删 UI，否则老库里 type=4/32/64 的书会消失。

### 6.8 【中】书源 JS 契约

`help/JsExtensions.kt:302-315`（`java.openVideoPlayer`）、`help/source/SourceHelp.kt:188-205` 是**书源脚本可调用的 API**。删掉不报编译错，但用户书源运行时抛异常。

### 6.9 【中】ContentProvider 是对外契约

`api/ReaderProvider.kt`（`exported=true`，17 条 UriMatcher 路由），第三方「阅读助手/书源注入」类 App 硬编码 `io.legado.app.readerProvider`；`proguard-rules.pro` 显式 keep `ReturnData`。另：**动态快捷方式** `ShortCuts.buildShortCuts()` 的唯一调用点在 `ReaderProvider.onCreate():55`，删 provider 要把它迁到 `App.onCreate`。

### 6.10 【中】`google-services.json` 缺 `.releaseA` 变体

该文件只有 `.debug/.release/.releaseS` 三个包名，没有 `.releaseA`。
→ 删 Firebase 时若只删依赖不删插件会构建失败；反过来，任何要做 `.releaseA` 变体的构建本身也会失败。

### 6.11 【低但坑新环境】`build.gradle` 依赖 git 提交数

`app/build.gradle:24`：`versionCode 10000 + git rev-list HEAD --count`。
→ 源码包没有 `.git`（或浅克隆）会构建失败；浅克隆还会让 versionCode 偏小，导致无法覆盖安装旧包。
当前完整克隆 7,243 提交 → versionCode 17,243；`slim` 分支又加了若干提交，实际为 17,25x。

### 6.12 【低】保留项不要误删

- `res/xml/network_security_config.xml`（Manifest 全局引用，`cleartextTrafficPermitted` 是 HTTP 书源/WebView 的前提）**不要随 Web 服务删**。
- `assets/web/help/**`（288 KB）是 App 内帮助，被 15+ 处 `showHelp` 使用。
- `ui/file` 的 `HandleFileContract`/`FilePickerDialog`（37 文件 / 154 处）是 SAF 基建，只能删 `FileManageActivity` 这一个界面。

---

## 7. 三档精简方案

> 收益按"删除的 Kotlin 行数 / 可去掉的依赖 / 可减的 assets"估算；**APK 体积需实际构建后测量**（本机尚无构建产物，估算仅供参考）。

### 档位 A：轻量（性价比最高，只摘明确不用的整块）

| 删除项 | 行数 | 依赖/体积收益 | 风险 |
|---|---:|---|---|
| 视频播放 + 弹幕 + `help/gsyVideo` | 3,939 | 去 `gsyvideoplayer`×2、`danmakuFlameMaster` | 低（2 处分派点） |
| 漫画 | 3,580 | — | 中（需清 `HttpHelper`、Glide 2 个 Fetcher、`BookCover`、`MangaMenu`） |
| 音频播放 + 歌词 | 1,925 | 去 `LyricViewX` | 低 |
| Web 服务 + 前端 | 731 | 去 `nanohttpd`×2、**assets −1.15 MB**、可删 `modules/web` | 低（书源调试的 Web UI 失去） |
| Firebase 统计 | 0 | 去 3 依赖 + 1 插件 + `google-services.json` | **极低** |
| S-Pen 声明 + 死代码（`BookChapterReview`、`ReviewColumn`） | ~110 | — | **极低** |
| 欢迎页 7 个图标变体 | 174 | Manifest −92 行、`mipmap` 7 个 | **极低**（保留 `WelcomeActivity` 主入口） |
| **合计** | **≈ 10,300 行（−7%）** | 6 个依赖 + 1.15 MB | 改动面几乎只在 §4 的缝线上 |

### 档位 B：中等（A + RSS + 朗读 + 阅读器附属功能）

| 追加删除项 | 行数 | 备注 |
|---|---:|---|
| RSS 全域（UI + 解析 + 实体 + 迁移 + 备份项 + API 路由） | 8,406 | 最重的一刀；若已删视频则无「视频依赖 RSS」的拖累 |
| 朗读（TTS + HTTP 朗读 + 引擎管理） | 1,874 | 动 22 个文件，牵 `App`/`AppConfig`/`Manifest`/`ReadMenu` |
| 正文搜索（阅读内搜索） | 1,067 | **最难**：动 11 个骨架文件（`TextLine/TextPage/TextChapter/TextColumn`） |
| 字典 | 918 | 入口 1 处，表可留 |
| 自动翻页 / 亮度 / 音量键翻页 / 页眉页脚 | ~900 | 都在 `ReadBookActivity`/`ReadMenu` 内 |
| 探索发现 / 更新检查 / 二维码 / 字体 | ~2,400 | 顺带可去 `zxing-lite` |
| **累计（含 A）** | **≈ 25,600 行（−18%）** | 需 3~5 轮编译验证 |

### 档位 C：极限最小阅读器

再删：导入导出（6,175，**注意含 `legado://` Intent 关联**）、文件管理界面、登录（1,084）、内置浏览器（626）、代码编辑器（1,195）、ContentProvider API（758）、备份（2,478）、换源（1,855）、RuleSub（267）。

| 累计 | **≈ 37,000 行（−26%）**，剩约 103,000 行 |
|---|---|
| 若同时放弃 EPUB/UMD/MOBI | 再 −16,200 行（`modules/book` 12,009 + `model/localBook` 4,218），仅剩 TXT |

> 提醒：**备份/WebDav 与换源是"实用性强、代码小"的功能**，删它们省不了多少行却显著降低可用性。`备份` 还嵌在阅读内核里（§6.6）。

### 7.1 我的推荐

**先做 A 档 → 构建+真机验证 → 再决定 B 档。**

理由：
1. A 档改动全部落在 4 条缝线上，不碰 Room / 备份 / JS 契约，回滚成本低；
2. A 档已能去掉 6 个依赖 + 1.15 MB 资源，是性价比最高的一刀；
3. RSS 与朗读的删除面横跨 `App`/`AppDatabase`/`Backup`/`Manifest`，属结构性改动，值得单独一轮 PR；
4. B 档里的**正文搜索**建议最后做（唯一会碰排版骨架的功能）。

---

## 8. 环境事实与构建可行性

| 项 | 状态 |
|---|---|
| JDK 17 | ✅ `E:\Program Files\Java\jdk-17`（Temurin 17.0.21） |
| Android SDK | ✅ 已装 `platforms/android-36` + `build-tools/36.0.0`（都在 E 盘） |
| Gradle | ✅ wrapper 8.14.4 已缓存到 `E:\Program\github\.gradle-home` |
| Gradle 缓存体积 | 约 560 MB（`GRADLE_USER_HOME` 指到 E 盘，不占 C 盘） |
| 网络（Java/HTTPS） | ✅ 正常（Java 自带 TLS 栈，不受 schannel 影响） |
| 网络（git HTTPS） | ✅ 沙箱以 full-access 运行时（Medium IL）可正常 clone/push；沙箱降权到 Low IL 时 schannel 会报 `SEC_E_NO_CREDENTIALS` |
| `.git` | ✅ 完整克隆（7,243 提交），分支 `main` / 工作分支 `slim` |
| versionCode | `10000 + git rev-list HEAD --count` → 当前 17,25x（随提交数增长） |
| Firebase | 🗑 已移除（依赖 + 插件 + `google-services.json`） |
| Cronet `.so` | 运行期下载，不阻塞构建 |

---

## 9. 若要动手，建议的落地顺序

1. **基线**：先 `assembleDebug` 成功一次，记录 APK 体积与 versionCode。
2. **零风险批**：S-Pen（Manifest 2 段 + `spen_remote_actions.xml`）、`BookChapterReview`、`ReviewColumn`、Firebase、7 个 Launcher 变体、字体选择。
3. **媒体栈**：先改 §4.1 两处分派 → 删 Manifest → 删 UI/Service/model → 删布局/菜单/字符串 → 去 gradle 依赖。**每删一块编译一次**。
4. ~~**Web 服务**~~：**按需求保留**（Web 阅读要用）。若要删：`WebService`/`WebTileService`/`web/**`/`assets/web/{vue,uploadBook,assets,images,index.html}`/`nanohttpd`/`modules/web`（`assets/web/help` 要留）。
5. **RSS**：先做 §6.1/§6.2（DB）与 §6.5（备份），再删 UI 与解析层。
6. **朗读**：服务 → 菜单 → Activity → 配置 → Manifest（22 个文件）。
7. **最后**才动正文搜索等"碰骨架"的功能。

---

## 附录 A：数据表（Room v89，21 张）

`books` `chapters` `book_groups` `book_sources` `bookmarks` `caches` `cookies` `dictRules` `httpTTS` `keyboardAssists` `readRecords` `replaceRules` `rssArticles` `rssReadRecords` `rssSources` `rssStars` `searchBooks` `searchKeys` `servers` `sourceSubs` `txtTocRules`

与可裁功能对应：`rss*`/`sourceSubs`（RSS 与规则订阅）、`httpTTS`（朗读）、`dictRules`（字典）、`servers`（远程书/Web 服务）、`searchBooks`/`searchKeys`（搜索历史）。

## 附录 B：默认数据资产

`assets/defaultData/`：`bookSources.json`(5 KB)、`rssSources.json`(4 KB)、`dictRules.json`(6.5 KB)、`httpTTS.json`(10 KB)、`txtTocRule.json`(9 KB)、`keyboardAssists.json`(2 KB)、`readConfig.json`(2.8 KB)、`themeConfig.json`、`coverRule.json`、`directLinkUpload.json`
→ 删功能时同步删对应 json，否则 `DefaultData.kt` 会继续导入"已不存在功能"的默认数据。

## 附录 C：外围功能入口速查（删除资产）

| 功能 | 入口/声明 | 关键引用 |
|---|---|---|
| Web 服务 | `MyFragment.kt:81-104`、Manifest:487-501、`web/HttpServer.kt:54-91`（19 路由） | `App.kt:202-218` 通知渠道、`OtherConfigFragment.kt:125-132` 端口 |
| ContentProvider | Manifest:526-531、`api/ReaderProvider.kt:30-51` | `ShortCuts.buildShortCuts` 唯一调用点 |
| 二维码 | Manifest:185-188、`ui/qrcode/*` | 9 处 `QrCodeResult`（书源/订阅源/替换/字典/目录规则/调试） |
| 登录 | Manifest:313-318、`ui/login/*` | 14 处调用 + `RssJsExtensions` 内部跳转 |
| 内置浏览器 | Manifest:308-312、`ui/browser/*` | 4 处：`ReadMenu`/`MangaMenu`/`ReadBookActivity`/`SourceVerificationHelp`（验证码） |
| 代码编辑器 | Manifest:211-216、`ui/code/*` | 6 处（书源/订阅源/替换/字典/HTTP TTS 编辑、`TextDialog` 通用"编辑"） |
| 检查更新 | `AboutFragment.kt:60,89-102`、`MainActivity.kt:238-253` | GitHub 通道是死代码，仅 Gitee 在用 |
| 欢迎页多图标 | Manifest:36-127（92 行）、`LauncherIconHelp.kt` | `ThemeConfigFragment.kt:147`、`Restore.kt:305`、`BackupConfig.kt:59` |
| 字体 | `ReadStyleDialog.kt:118` | `PreferKey.fontFolder` |
| RuleSub | Manifest:189-192、`RssFragment.kt:131-139` | `RuleUpdate` 与书源订阅共用 |

---

## 10. 已执行的裁剪（实测记录）

> 分支 `slim`，基线 `main`。所有改动均通过 `:app:assembleDebug` 编译验证。

### 10.1 结果总览

| 指标 | 裁剪前 | 裁剪后 | 变化 |
|---|---:|---:|---:|
| APK（debug，未混淆） | 36.96 MB | 31.32 MB | **−5.64 MB（−15.3%）** |
| APK（release，R8 + 资源压缩，未签名） | 19.07 MB | 16.18 MB | **−2.89 MB（−15.2%）** |
| dex 条目（debug） | 24 | 21 | −3 |
| 代码行（app 模块） | 126,348 | 115,342 | **−11,006 行（−8.7%）** |
| 代码行（含 modules） | 140,286 | 约 129,280 | −11,006 行 |
| 代码文件 | 968 | 798 | −170 |
| 变更文件 | — | 167 | +151 / −14,844 |
| 提交数（main..slim） | — | 15 | — |
| 第三方依赖 | — | 减少 7 个 | firebase×3、gsyvideoplayer×2、danmaku、LyricViewX |

验证：`:app:assembleDebug` ✅、`:app:assembleRelease`（含 lintVital + R8）✅。
产物：`legado-E-slim-debug.apk`（可直接安装，包名 `io.legado.app.debug`，可与原版共存）、`legado-E-slim-release-unsigned.apk`（需自行签名）。

远程：已推送至 `ctyfrank/legado-E` 的 **`slim`** 分支（`main` 未改动）。

### 10.2 提交清单（按顺序，均可单独 revert）

| # | 提交 | 内容 | 行数 |
|---|---|---|---:|
| 1 | `docs:` | 本分析报告 | +380 |
| 2 | `chore:` | 移除 Firebase 统计（代码 0 引用）+ google-services 插件 | −93 |
| 3 | `refactor:` | 清理章节评论死代码（BookChapterReview / ReviewColumn / reviewPaint） | −99 |
| 4 | `chore:` | 移除 Samsung S-Pen 遥控声明 | −43 |
| 5 | `feat:` | 移除检查更新（含 AppVariant/签名判定、UpdateTest） | −331 |
| 6 | `feat:` | 移除 7 个备用启动图标 | −174 |
| 7 | `feat:` | **本地 TXT 就地打开，不再整本复制** | +18 / −2 |
| 8 | `feat:` | 移除视频播放（含弹幕、悬浮窗） | −4,990 |
| 9 | `build:` | 本机构建参数（-Xmx4g + 依赖下载重试） | +5 |
| 10 | `feat:` | 移除漫画阅读 | −4,483 |
| 11 | `feat:` | 移除音频播放（保留朗读 TTS） | −2,691 |
| 12 | `fix:` | 清理语言包里孤立的 icon_names（lint ExtraTranslation） | −4 个数组 |
| 13–15 | `docs:` | 报告更新 + release 体积实测 | — |
| 16 | `feat:` | 移除字典查询（保留数据层） | −1,607 |

### 10.3 本地 TXT「不再复制」的改动说明

问题：从其它 App 用「打开方式」打开 txt 时，`FileAssociationActivity.importBook` 会先要求指定「书籍目录」，再把整本书复制进去（`contentResolver.openOutputStream(...).copyTo(...)`），实测并不会变快。

改动：优先 `takePersistableUriPermission` 拿持久化读权限，成功则**直接引用原文件**（`bookUrl = 原 URI`），不复制；拿不到持久化权限（来源未授予）时保留原复制流程兜底，避免重启后读不到书。

注意：
- 书架内「导入本地书」本来就不复制（走 `HandleFileActivity`，已持久化权限）。
- 就地引用后，若源 App 删除了该文件，这本书会读不到 —— 这是不复制换来的代价。

### 10.4 保留项（按你的要求 + 判断）

- **本地阅读**：`model/localBook/*`、`modules:book`（EPUB/UMD）、`lib:mobi`、`ui/book/import/local`、`FileAssociationActivity` 全部保留（仅第 7 步改了复制策略）。
- **Web 阅读（Web 服务）**：`service/WebService`、`web/*`、`assets/web/*`、`modules/web` 源码、`nanohttpd` 依赖全部未动。
- **朗读 TTS**：`TTSReadAloudService`、`HttpReadAloudService`、`BaseReadAloudService`、`ReadAloud`、`help/exoplayer`、朗读设置未动；仅 `MediaButtonReceiver` 去掉了音频分支。
- **字体选择**（`ui/font`）：**未删**。它只占 257 行、无可去依赖，但属于真实可用的阅读功能，删除收益低；如需删除，改动点是 `ReadStyleDialog.kt:117-119` + `FontSelectDialog.CallBack` 实现。

### 10.5 下一批候选（未做，等你决定）

| 候选 | 行数 | 风险 | 说明 |
|---|---:|---|---|
| RSS 订阅 | 8,406 | 中高 | 要动 Room v89→90、备份清单；视频已删，少了一个牵连 |
| 朗读 TTS | 1,874 | 中 | 22 个文件；若你不用听书可删 |
| 正文搜索 | 1,067 | **高** | 动 11 个排版骨架文件 |
| 字典 | 918 | 低 | 入口 1 处，表可留 |
| 探索页 / 二维码 / 登录 / 内置浏览器 / 代码编辑器 | ~4,800 | 低-中 | 可去 zxing-lite、sora-editor |
| 导入导出 / 文件管理界面 | ~1,600 | 低 | 注意 `legado://` Intent 关联会失效 |
| ContentProvider API | 758 | 中 | 外部工具兼容性；动态快捷方式需迁移调用点 |

### 10.6 回滚方式

```bash
git checkout main            # 回到未裁剪状态
git revert <sha>             # 或逐条回滚某一项功能
```

---

## 11. 第二阶段：纯本地化（移除在线书源 / RSS / 规则引擎）

> 分支 `local-only`（后续合并进 `slim` 与 `main`）。目标：只读本地书，保留 Web 服务。

### 11.1 删除范围

| 层 | 删除内容 |
|---|---|
| 订阅 | `ui/rss`、`ui/main/rss`、`model/rss`、`RssSource/RssArticle/RssStar/RssReadRecord/RuleSub` 实体与 DAO、规则订阅、RSS 调试 WebSocket、RSS API controller |
| 书源 | 书源管理/编辑/调试/校验、`ui/book/search`、`ui/main/explore`、`ui/book/explore`、`ui/book/changesource`、`ui/login`、`ui/browser`、`ui/book/cache` |
| 抓取 | `model/webBook`、`model/analyzeRule`、`model/CacheBook`、`model/SourceCallBack`、`model/Debug`、`model/CheckSource`、`model/remote` |
| 规则引擎 | `help/source`、`help/rhino`、`help/webView`、`help/JsExtensions`、`help/RuleBigDataHelp`、整包 `data/entities/rule/**`、`modules:rhino` 模块 |
| 数据 | `BookSource/BookSourcePart/Cache` 实体、`BookSourceDao/CacheDao`、`SearchBook` 实体与 DAO；Room **89 → 90** + `migration_89_90`（DROP 表） |
| 资源 | 47 个布局/菜单、RSS 图标、`assets/defaultData/{bookSources,rssSources,dictRules,coverRule,directLinkUpload}.json` |

### 11.2 实测

| 指标 | slim 分支 | 纯本地版 | 变化 |
|---|---:|---:|---:|
| debug APK | 31.32 MB | **29.47 MB** | −1.85 MB |
| 代码（相对 `main`） | — | — | **−48,699 行**（412 文件） |
| 底部导航 | 书架/发现/RSS/我的 | **书架 / 我的** | −2 |
| Room 版本 | 89 | **90** | 破坏性迁移 |

### 11.3 因移除 JS 引擎而降级的能力

| 能力 | 现状 | 处理方式 |
|---|---|---|
| 替换规则 `@js:` / `<js>` | 不再生效 | `ReplaceRule.isJsReplacement()` 判定后**跳过**该规则（不会把脚本写进正文） |
| TXT 目录规则 JS 表达式 | 不再生效 | 仅纯正则规则可用；内置 26 条默认规则均为正则 |
| 朗读引擎 `{{js}}` 模板 | 不再生效 | HTTP 朗读仅支持 `{{speakText}}` / `{{speakSpeed}}` |
| 书籍简介 `<useweb>` | 不可用 | 仅 `<usehtml>` / `<md>` |
| 正文图片解密（imageDecodeJs） | 不可用 | 直接按普通图片加载 |

### 11.4 保留清单（刻意不动）

本地阅读链路：`model/localBook/**`、`modules:book`（EPUB/UMD）、`lib:mobi`、`ui/book/read/**`、`ui/book/toc/**`、`ui/book/searchContent/**`、
替换净化、书签、阅读记录、朗读 TTS（系统 + HTTP）、备份/WebDAV、Web 服务（`service/WebService` + `web/**` + `assets/web/**`）、Cronet。

### 11.5 回滚

```bash
git checkout slim     # 回到「只删媒体/外围」状态（仍有书源与 RSS）
git checkout main     # 回到原始上游
```