# Yuedu · 私人双端 TXT 阅读器

> **仓库性质：本仓库是独立、自包含的代码仓库**，托管于 `https://github.com/Miracle-66/Yuedu`。`koodo-reader/`、`kookit/`、`legado/` 三个目录是本项目的源码组成部分（按当前工作树归档，不是 submodule，也不指向上游仓库）；**所有开发与版本记录只提交到本仓库，不向这三个子目录各自原有的 Git 仓库或远程 origin 提交、推送。**

基于 **Windows 精简版 Koodo Reader** 与 **Android 修改版 Legado（阅读 Sigma）** 的个人阅读项目。以长篇中文 TXT 为主，目标是离线可读、跨端续读、正文不上云，并在不增加常驻负担的前提下提供小说阅读工具。

> **当前阶段：已按 V3 手册完成两端 `txt-v1` 位置捕获／恢复、清洗规则版本映射、本地最小进度服务及 Koodo 同步队列端到端验证；Legado 恢复链路已编译通过但尚未真机验证，Legado 同步客户端与局域网传书仍待实现。** 本文依据 V3／V2 设计包、12 月 22-24 日进度记录及当前源码整理。设计目标不代表已交付功能；历史验证结果不代表本次重新验收。

## 1. 项目目标与边界

核心体验：电脑读到某句话并同步后关机，手机在外面用移动网络接着读；没有网络时照常阅读，恢复网络后补交进度。

- **阅读优先**：导入、翻页、定位和本地持久化是必需能力。关闭同步、没有账号或未启用可选模块，仍能关书后从原处继续。
- **文件与进度分离**：正文在自有设备之间通过局域网传输，每端保留本地副本；互联网默认只交换不透明的内容标识、位置、版本和必要同步信息。
- **设备独立运行**：正常续读不依赖电脑开机，也不要求手机常驻后台；只有传书时需要两端同时在线。
- **保留原阅读器能力**：不统一两端账号、目录、字体或分页；复用现有渲染和存储，不重建第二套阅读器。
- **功能按需加载**：清洗、搜索、人物卡和统计不应阻塞阅读，不引入常驻模型服务或第二套 UI 框架。

两个客观限制：手机未缓存文件时，仅有进度不能阅读正文；电脑离线阅读后直接关机，手机只能取得电脑最后一次成功上传的位置。因此界面需要区分“已保存到本机”和“已同步”。

首个跨端版本仅针对**同一份完结中文 TXT**。连载、换版及扩展数据同步分阶段建设；现有阅读器支持的其他格式并未因此全部删除。

## 2. 当前进度

### 已完成的桌面端改造

| 日期 | 内容 | 当前含义 |
| --- | --- | --- |
| 2026-12-22 | 审查自建数据源改造，调整设备指纹获取，移除首次同步后的推广弹窗，定位 Windows 构建环境问题 | 当时仍在探索自建网盘方案，不是最终文件传输路线 |
| 2026-12-23 · 第一轮 | 切断官方用户、令牌和账号请求；移除登录路由与入口、Pro 横幅及通知入口；禁用 401 清理本地数据源的逻辑 | 本地阅读不再依赖官方账号服务，账号设置只保留本地版说明占位 |
| 2026-12-23 · 第二轮 | 隐藏“同步与备份”“本地词典”入口及相应内容分支；禁用官方第三方鉴权中转；清除旧 `defaultSyncOption`；精简同步设置 | 顶部同步按钮仅调用现有 KOReader 进度同步，且需要启用相应开关 |

12 月 23 日进度记录载明：类型检查通过，原生 Windows 环境生产构建成功，发布模式 Electron 启动正常，启动日志未出现所记录的账号、路由、设备指纹等错误。

**这些结果的边界：**

- 隐藏入口不等于删除底层模块、SDK 或打包资源，尚无包体、启动速度、内存改善的量化结论。
- 原有云盘相关代码、原生 IPC 和部分设置仍在；当前不能把网盘同步作为项目已交付的使用路径。
- “切断账号依赖”不等于“彻底去联网”：更新检查、AI、插件等其他联网能力仍有代码，需要后续逐项决定保留或裁剪。
- 上述验证来自历史进度文档；本 README 下方的 TXT 定位内容另外记录了新一轮构建、单元测试与桌面端实测结果，但尚未完成双端完整实机验收。

### 已完成的 TXT 坐标基础

- Koodo 新增 `src/utils/reader/txtLocation.ts`，提供 `normalizeV1`、UTF-16 边界校验、`toRawOffset` / `toCanonicalOffset` 和 `contentHashV1`。
- Legado 在纯 JVM 模块 `modules/legado-core` 中新增等价的 `io.legado.core.txt.TxtLocation`，包含 `buildTxtSourceMap`、标准偏移／原始行起始偏移双向查询、`locateNormalizedSnippet` 和 V3 `compileBody`/`editionMap`，使用与 Koodo 相同的样例和哈希预期。
- 2026-12-23 验证：Koodo `txtLocation.test.ts` 4 项通过、`v3-mapping.test.ts` 8 项通过，`tsc --noEmit` 通过；Legado `TxtLocationTest` 5 项通过、`V3MappingTest` 5 项通过。
- kookit 引擎源码已位于工作区 `kookit/`：`textProcessor.ts` 为 TXT 标题／正文块写入 `data-kookit-raw-start`（原始文本 UTF-16 偏移），`navigationUtil.ts` 的 `handleRecord` 将当前可见块偏移记录为 `tempLocation.txtRawStart`；切片解析与整篇解析的偏移保持一致。超长文件切片支持 `txtRawStart` 提示直接定位目标行，kookit `textProcessor`／`txtSourceMap` 测试共 6 项通过。
- Koodo 宿主新增 `src/utils/reader/txtSource.ts`，缓存当前 TXT 原文并构建行起始索引；`viewer` 的 `handleLocation` 将 `txtRawStart` 映射为 `recordLocation` 中的 `txtOffset`、`txtNormalizeVersion`、`txtTotalLength`，并用序号与 `txtRawStart` 校验防止迟到结果覆盖新位置。
- 恢复基础已加入：kookit `makeHtmlBook` 在 `book.txtChapterRawStarts` 中保留各章节原始偏移，`TxtRender.goToTxtRawOffset(rawStart)` 可加载对应章节并调用 `handleScrollPosition` 的 `txtRaw` 定位分支；Koodo 宿主新增 `getRawStartAtCanonicalOffset` 将标准偏移转回原文行起始偏移。
- 恢复流程已接入 Koodo Viewer：`handleRest` 在未启用 KOReader xpath 优先恢复时，读取 `recordLocation.txtOffset`，校验 `txtNormalizeVersion` 和 `txtTotalLength` 后调用 `goToTxtRawOffset`；引擎不支持、内容不匹配或定位失败时回退原有 `goToPosition`。恢复期间保留目标标准位置，自动排版/页首回写不会覆盖；底部工具栏保存原生位置时合并保留标准字段；`page-changed` 现在也会触发标准位置更新。超大书目标行不在切片内时 `goToTxtRawOffset` 会先完整解析目录再定位。
- 桌面端 Debug 入口：浏览器控制台可使用 `window.__yueduTxtDebug.getLocation()` 查看当前 TXT 位置字段，使用 `window.__yueduTxtDebug.jumpToOffset(offset)` 按 `txt-v1` 标准偏移跳转，供离线定位验收。
- 桌面端 kookit 产物已重建并回写 `src/assets/lib/kookit.min.js`（以宿主原产物基线 `6226722` 合入本次 5 个改动文件，未带入 kookit HEAD `8042c89` 的 noteUtil 修复）；Koodo `vite build` 成功，Electron 启动烟测存活。
- 桌面端 Playwright 实测（隔离复制 `.dev-userdata`，真实 15MB TXT，规范化长度 4,822,106）：初始 `txtOffset` 对应片段可见；翻页跨章后 `txtRawStart`／`txtOffset` 更新到第 2 章且对应片段可见；`jumpToOffset(70%)` 后目标片段可见，跳回原偏移后片段一致；无效偏移返回 `false`；控制台无 error。实测中修复了 `GeneralRender.next()` 章末切章漏调 `record()` 以及切章残留 `txtRawStart`/`count` 的问题。
- 关于页入口已精简：移除帮助文档、常见问题、联系我们、网页版、官网主页、发送邮件、翻译和 GitHub 仓库；保留快捷键、更新检查、Changelog、调试日志和打开控制台入口。Koodo 重新构建成功。
- Legado 位置适配：`TxtCanonicalLocator` 严格解码并缓存内容哈希／源映射，`ReadBook.saveRead` 原子捕获快照并用唯一命中片段（旧偏移作 hint）写入 `txtOffset`/`txtTotalLength`/`txtNormalizeVersion`/`txtContentHash`/`txtStatus`；定位异常与原生保存隔离，失败标记 `unresolved`。`ReadBookViewModel` 在非显式跳转时准备标准位置恢复，排版完成后用片段反查显示页；`Book.ReadConfig` 新增字段复用 JSON 列，无 Room 迁移。`:modules:legado-core:test` 与 `:app:compileAppDebugKotlin` 通过，Legado 真机恢复与失败回退尚未验证。
- Koodo 同步队列：新增 `src/utils/reader/txtProgressSync.ts`，实现本地持久化状态、首次 GET 建档、PUT 条件提交、`mutationId` 重试、`pullTxtBook` 拉取远端更新、40x 冲突／长度错误保存、`resolveTxtConflict("local"|"remote")` 与 30 秒定时扫描；同位置重新打开不重复标脏。响应返回后重读最新队列状态，请求期间继续翻页不会被旧回执覆盖；打开本地 TXT 时会异步预览远端进度：本地队列干净且用户未改变位置时先 `acceptRemoteTxtBook` 再跳到目标位置；本地脏导致冲突时弹出确认框，用户选择采用远端或保留本机，选择结果写回队列。数据设置页新增「TXT 进度同步」配置（服务地址、令牌、设备 ID）和「立即同步」入口，令牌保存后留空可保留；调试入口新增 `configureSync`、`syncBook`、`pullBook`、`applyRemote`、`syncNow`、`getSyncState`、`resolveConflict` 等；`applyRemote` 会拉取远端或接受远端冲突后跳转并保留目标标准位置；`txtProgressSync.test.ts` 6 项通过。
- 桌面端同步端到端实测（隔离用户数据 + 本地 `sync-service`）：首同步创建 revision 1 并校验服务端；模拟手机端提交 revision 2 后本机跳转产生 revision 3 冲突，客户端返回 `conflict` 且不覆盖服务端；选择 `"local"` 后重试成功写入 revision 3 且 `dirty=false`。另实测远端进度应用与自动续读：手机提交目标偏移后，手动 `applyRemote()` 与重新打开书时的自动预览路径都能跳到目标位置，`recordLocation.txtOffset` 保持目标值，队列 `baseRevision=1`、`dirty=false`，目标片段可见。
- Legado 同步队列：`legado-core/TxtProgressSync` 提供状态机、HTTP 传输（Bearer、条件版本、幂等、409/422、拉取与冲突处理）与只读云端检查 `check`；`TxtProgressSyncTest` 5 项通过。`Book.ReadConfig.txtSyncState` 持久化状态，`ReadBook.saveRead` 更新本地队列并在配置齐全时节流（15s）自动后台同步，响应后重读最新书籍状态合并队列；新增尾部补传调度与独立同步协程作用域，避免连续翻页漏传或退出阅读页取消同步；同步与保存通过锁合并状态，修复 `baseRevision` 被旧配置覆盖的竞态。「其它设置」新增 TXT 进度同步配置项（服务地址／令牌／设备 ID）、「拉取当前书 TXT 进度」及冲突选择弹窗；未打开书籍时自动选择最近阅读的本地 TXT 书并给出结果提示。书架顶部新增「同步 TXT 进度」按钮，溢出菜单新增「云端进度自检」（列出本地与云端百分比差异并支持一键使用云端更新），下拉刷新自动同步 TXT 进度。真机（Android 17 / V2408A）已验证导入、冷启动与章节边界恢复、远端/本地冲突选择、自动与尾部补传、设置页拉取、书架自检与刷新同步；恢复片段匹配兼容章节标题与边界。
- 校正本工具：`tools/edition_builder.py` 实现严格解码、字面规则编译、代理对安全的 UTF-16 未改区段映射、内容/文件哈希、manifest 与 changes JSON 原子输出；`test_edition_builder.py` 新增未改区段迁移校验后 7 项通过。Koodo／Legado 同步实现 `migrateOffset`／`migrateRange` 与范围合法性校验（Koodo 4 项、Legado 4 项测试通过）。尚未接入桌面清洗 UI 和旧版进度自动迁移。
- 局域网传书服务端／客户端：`tools/lan_server.py` 与 `koodo-reader/scripts/lanServer.js` 实现一次性配对码、Bearer 令牌、目录清单（`since` 增量）、白名单 `transferId`、强 ETag、`Range`/`If-Range`（206/200/416）与文件变更保护；`tools/lan_client.py` 与 Legado `TxtLanClient.kt` 实现配对、目录、断点续传、哈希/长度严格校验与原子写入。Python 服务端 5 项、Node 服务端 2 项、Python 客户端 3 项、Kotlin 客户端 3 项测试通过；Koodo 主进程 IPC（`lan-transfer-start/stop/status`）和设置页启停/配对码展示已接入，Playwright 实测启动、配对、目录与 15MB 文件下载一致。尚未接入二维码展示、Android 界面接收与预约队列。
- 位置状态核心：Koodo `src/utils/reader/txtPositionState.ts` 与 Legado `TxtPositionState.kt` 实现 `reducePosition`（main/peek/furthest/seq/dirty）、`mergeRanges` 和时间线裁剪（保留固定／冲突项及最近 10 个可恢复位置）；Koodo 7 项、Legado 5 项测试通过。尚未接入阅读器主进度写入。
- 当前 Koodo 同步队列、远端应用与打开书自动续读已端到端验证；Legado 已完成真机验证（进度定位、恢复、自动同步、冲突处理、书架自检与刷新同步）；两端正式 HTTPS 部署尚未完成。

### 尚未完成的新能力

- 两端统一的 `txt-v1` 标准文本标识及原文／原生位置映射：Koodo 捕获／恢复／同步队列已有桌面实测；Legado 已完成保存、恢复链路与 V3 清洗规则坐标映射，仍需真机验证、有界搜索优化和恢复失败回退。
- 主进度、临时浏览、恢复目标的状态隔离与时间线：两端纯 reducer 与裁剪测试已有，阅读器写入路径接入未完成。
- 进度服务与 Koodo 队列已有；Legado 客户端队列、远端进度应用和正式部署待做。
- 局域网配对、文件校验与导入、目录快照、预约传书。
- 与上述坐标体系配套的防剧透搜索、人物回忆、清洗换版及会话统计。

现有阅读器已具备本地阅读、书签、笔记、搜索、统计等基础功能，但不能据此认为 V2 设计中的约束、数据模型和跨端行为已实现。

## 3. 目录与现有架构

本目录是两个子项目与设计资料的工作区，**没有统一的根级构建命令**。

```text
Yuedu/
├── README.md                       项目总览、现状与开发入口
├── reader-sync-v3.zip               当前设计手册（V3）与 V2/V1 参考原型
├── sync-service/                    个人进度服务（Python 标准库 + SQLite）
├── tools/                           校正本生成等离线工具
├── kookit/                          阅读引擎源码（构建回写 koodo-reader）
├── koodo-reader/                    当前桌面端与 Web 源码
│   ├── main.js                     Electron 主进程、IPC、原生集成
│   ├── preload.js                  渲染进程 IPC 白名单
│   ├── src/                        React UI、Zustand、阅读与存储逻辑
│   │   └── assets/lib/             预构建阅读引擎及类型定义
│   ├── httpserver/                 可选 Go 文件／OPDS／KOReader 服务
│   ├── public/                     静态资源
│   ├── scripts/                    构建辅助脚本
│   ├── .workbuddy/memory/          历史进度记录
│   └── .dev-userdata/              本机开发数据，不是项目资源
└── legado/                         当前 Android 阅读 Sigma 源码
    ├── app/                        Android 应用与本地 TXT 阅读
    ├── modules/book/               书籍模块
    ├── modules/rhino/              脚本引擎模块
    ├── modules/legado-core/        核心模块
    ├── modules/web/                现有 Web 书架／书源界面
    └── .qoder/worktrees/desktop-v1/ 历史 JVM 桌面方案，独立工作树
```

| 部分 | 当前技术与职责 |
| --- | --- |
| Koodo 桌面壳 | Electron 35；主进程负责 SQLite、文件、窗口、IPC 等原生能力 |
| Koodo UI | React 19、TypeScript、Vite 6、Zustand 5、React Router 7 |
| 阅读引擎 | `kookit/` 源码负责解析与渲染；`koodo-reader/src/assets/lib/` 存放预构建产物，不要直接修改压缩文件 |
| Koodo 存储 | 桌面数据库操作通过 `database-command` IPC；阅读器原生位置现存于 `recordLocation` 配置 |
| 可选 Go 服务 | Go 1.25、SQLite；独立于桌面 UI，不是启动本地阅读的前提 |
| 进度服务（开发中） | `sync-service/server.py`；Python 标准库 + SQLite，实现 `GET/PUT /v1/txt/1/{contentHash}` 条件更新、幂等重试和冲突响应 |
| Legado Android | Kotlin、Android 原生 UI、Room；保留原生进度并保存／恢复 `txtOffset` 等标准位置字段 |

### 不要混淆三条同步路线

1. **当前 KOReader 路线**：Koodo 客户端调用 `KOReaderUtil`；Go 服务使用 `/syncs/progress` 和 KOReader 的认证方式。它不是下文的新 TXT 协议，也不意味着已与当前 Legado 打通。
2. **历史 JVM 桌面路线**：独立工作树中的 Vue + JVM 桌面服务，通过 `/sync/progress` 手动连接手机。历史方案包含书源引擎和按时间合并进度，不能直接作为 TXT 内容坐标与版本冲突策略。
3. **本项目的新目标路线**：保留 Koodo 桌面壳，增加两端 TXT 位置适配和独立 HTTPS 进度服务；正文由临时局域网服务传输。

当前 `legado/settings.gradle` 只注册 `app`、`book`、`rhino`、`legado-core`，未注册历史 `desktop`、`desktop-ui`、`rule-core` 模块。历史工作树的运行和打包命令不可直接在当前 Legado 主目录执行。

## 4. 双端设计概要（目标）

```text
Windows / Koodo                            Android / Legado
原生阅读与本地文件                          原生阅读与本地文件
        ↕                                          ↕
TXT 位置适配器                             TXT 位置适配器
        ↕                                          ↕
本地主进度、恢复点、提交队列                本地主进度、恢复点、提交队列
        └──────── HTTPS 进度服务 ──────────────────┘

Windows 临时传书服务 ───── 同一局域网 ────→ Android 本地书库
```

### TXT 身份与坐标

- `fileHash`：原始文件字节的 SHA-256，用于传输校验。
- `contentHash`：标准化全文以 UTF-8 无 BOM 编码后计算的 SHA-256，用于共享位置。V1 文档称它为 `bookId`。
- `bookUuid`：本地逻辑书籍；`editionId`：正文版本；`nativeId`：设备上的导入实例。它们与内容哈希不能混用。
- 远端位置键为 `(normalizeVersion, contentHash)`；文件同名不代表正文相同。

`txt-v1` 严格解码后只去除一个起始 BOM，以及 `CR`、`LF`、Tab、半角空格、全角空格；不删除标题、标点或广告，也不做繁简转换和 Unicode 合并。显示仍使用原文。

位置按 **UTF-16 代码单元**计算，范围为 `0..totalLength`，不能落在代理对中间。`offset == totalLength` 表示用户明确完读，不等于刚进入最后一页。此规则以中文网文为目标，不能默认用于空格有语义的英文、诗歌或代码。

```text
保存：屏幕位置 → 原生位置 → 解码原文位置 → 标准位置
恢复：标准位置 → 解码原文位置 → 原生位置 → 排版并展示目标
```

不能交换页码、章节号或直接使用两端的原生章内位置。导入时建立稀疏索引，翻页时不要重算全文哈希；改字号只重排版，不产生新的用户进度。

### 主阅读与临时浏览

- `main` 是持久化、可同步的主位置；`peek` 是搜索、目录、人物卡及历史回看的临时位置。
- 从第 500 章预览第 200 章，退出后仍从第 500 章继续；只有明确选择“从这里继续”才修改主进度。
- 自动恢复、布局变化、预览和迟到的网络响应不能把页首反写成新进度。
- 时间线本地优先：默认每书保留最近 100 个普通事件，保护至少 10 个可恢复位置，以及固定、未上传和未决冲突记录。
- `furthest` 不是已读范围；防剧透需要真实已读区间 `readSpans`，不能填补跳章留下的空洞。

### 进度接口与冲突

设计接口只有两个，**目前未作为新服务实现**：

| 方法 | 路径 | 用途 |
| --- | --- | --- |
| GET | `/v1/txt/1/{bookId}` | 查询该正文版本的进度 |
| PUT | `/v1/txt/1/{bookId}` | 按 `baseRevision` 条件提交新位置 |

设备使用独立、可撤销的 Bearer 凭据。PUT 提交 `baseRevision`、`offset`、`totalLength`、`mutationId`；服务端原子检查版本并递增 `revision`，不以设备时间判断谁更新。

本地先落库，再请求网络。同一本书最多一个写请求；超时重试沿用原请求快照及 `mutationId`。提交期间继续阅读产生的新位置不能被旧回执标为已同步。未查询过远端时不能假定基准版本为 0，也不能用首次打开的默认位置覆盖已有记录。

离线冲突保留双方快照，提供“继续本机”“采用另一端”“稍后决定”。**不自动取最大位置，不用最后修改时间强行覆盖**；主动回看可以提交更小的位置，恢复历史则基于当前版本产生新提交。

服务端可采用单表 SQLite、Workers + D1 等支持条件更新的方案；具体平台尚未定案，免费额度和移动网络可达性需要实际验证。12 月 22 日的“空间码、改造 Go 服务”属于早期设想，不是已实现或最终确定的认证方案。

### 局域网传书与预约

先建设电脑发、手机收：扫码配对、电脑确认、指定文件白名单、短期授权、大小与文件哈希校验，成功后再导入。接口仅接受不透明传输 ID，不接受客户端磁盘路径。

预约传书依赖手机此前缓存的局域网目录快照。外出时勾选已知书籍，回家两端在线后接收；电脑离线就等待，不通过公网传正文。后续支持 `.part`、Range、ETag 校验、断点续传和崩溃补导，避免混接不同版本或重复生成书架记录。

### 长篇小说工具

以下均为 V2 规划，优先复用同一套位置、版本和已读区间数据：

| 能力 | 首版约束 |
| --- | --- |
| 上下文恢复 | 按离开时间提供已读片段回顾；回顾是预览，不改变主位置 |
| 防剧透搜索 | 默认只检索当前主位置之前的真实已读区间；标题、计数和片段同样受限 |
| 人物回忆 | 用户维护别名，本地查询已读出现位置和个人备注，不依赖联网模型 |
| TXT 清洗 | 电脑手动扫描、预览并勾选补丁，另存新版，原件不改；默认不自动清洗 |
| 换版迁移 | 同标准内容复用位置；纯追加保留旧位置；其他情况预览并确认，可回退 |
| 阅读统计与剩余时间 | 排除锁屏、预览和跳章；双端时段去重，样本不足不显示估计值 |
| 书架状态、书签、笔记 | 本地优先，状态与进度独立更新；删本机文件不删除阅读历史 |

基础互联网同步不上传正文、书名、路径、笔记、人物、清洗补丁、索引或传输队列。跨端时间线、会话、状态和笔记属于未来独立事件协议，需单独授权，默认不部署。

## 5. 本地开发

### Windows 桌面端

环境：Node.js **≥ 22.12.0**、Yarn，必要时安装原生模块编译工具。以 `koodo-reader/package.json` 和 `yarn.lock` 为准。

**请在原生 PowerShell 中执行。** 历史记录显示 Git Bash 的 MSYS 路径转换曾触发 Vite HTML 内联代理 500／构建失败；宿主的 `ELECTRON_RUN_AS_NODE=1` 也会影响 Electron 启动。

以下命令从工作区根目录运行：

```powershell
Set-Location .\koodo-reader
Remove-Item Env:ELECTRON_RUN_AS_NODE -ErrorAction SilentlyContinue
yarn
```

当前推荐用生产构建加独立用户数据目录检查本地桌面行为：

```powershell
yarn build
$env:ELECTRON_IS_DEV = "0"
yarn ele "--user-data-dir=$PWD\.dev-userdata"
```

该模式读取 `build/`，改代码后需要重新构建。`.dev-userdata` 与日常书库隔离；不要把个人数据、快照或凭据当作资源打包。切换数据目录时书架可能为空，不代表原书库被删除。

热更新开发和纯 Web 模式：

```powershell
Remove-Item Env:ELECTRON_IS_DEV -ErrorAction SilentlyContinue
yarn dev
```

```powershell
yarn start
```

Vite 默认端口为 3000，被占用时可能选择其他端口；以终端输出为准。Web 模式不能替代 Electron 文件、数据库和窗口行为的验收。

常用检查和打包命令：

| 命令 | 用途 |
| --- | --- |
| `yarn typecheck` | TypeScript 检查 |
| `yarn test` | Vitest 单元测试 |
| `yarn test:e2e` | 构建后运行 Playwright；需要对应浏览器环境 |
| `yarn analyze` | 生成构建体积报告 |
| `yarn rebuild` | 重编译 `better-sqlite3` 原生模块 |
| `yarn release` | 先构建再由 electron-builder 打包；不同平台需要相应环境 |

### 阅读引擎（kookit）

引擎源码位于 `kookit/`，修改后通过 `yarn build` 生成桌面端 `koodo-reader/src/assets/lib/kookit.min.js` 等产物。`kookit/rollup.config.js` 目前把输出路径硬编码为 `D:\Project\...`，重建前应按 `koodo-reader/AGENTS.md` 的要求校验源码与仓内产物一致，或临时改到临时目录后比对再回写。当前可直接运行纯逻辑测试：

```powershell
Set-Location .\kookit
node --experimental-strip-types --test test/textProcessor.test.ts test/txtSourceMap.test.ts
```

### Android 端

在 Android Studio 打开 `legado/`，配置 JDK 17、Android SDK 36，使用仓库 Gradle Wrapper（当前 8.14.4）。最低目标设备版本为 Android 5.0 / API 21。

从工作区根目录执行：

```powershell
Set-Location .\legado
.\gradlew.bat :modules:legado-core:test --tests "io.legado.core.txt.TxtLocationTest"
.\gradlew.bat :app:compileAppDebugKotlin
.\gradlew.bat :app:assembleAppDebug
.\gradlew.bat :app:testAppDebugUnitTest
```

当前已验证 `:modules:legado-core:test` 与 `:app:compileAppDebugKotlin`；`assembleAppDebug` 等完整打包/真机流程依据构建文件列出，尚未执行。APK 位于 `app/build/outputs/apk/app/debug/`，文件名按构建配置生成。构建还依赖该子项目的 Git 元数据；发布签名等本机配置自行准备，不提交私钥和密码。

### 可选 Go 服务

`koodo-reader/httpserver/` 是现有文件／OPDS／KOReader 服务，不是新 TXT 进度服务。默认不开启服务：文件服务需要 `ENABLE_HTTP_SERVER=true`，KOReader 需要 `ENABLE_KOREADER_SERVER=true`，OPDS 还依赖文件服务。开发前先阅读服务配置与容器文件，不应把它未经访问控制和 HTTPS 配置直接暴露到公网。

### 进度服务（sync-service）

开发阶段可用 Python 标准库启动个人进度服务，默认仅监听 `127.0.0.1`；设备凭据通过 `--token 设备ID=随机令牌` 传入，公网部署前需自行加 HTTPS 反向代理：

```powershell
Set-Location .\sync-service
python server.py --db .\sync-progress.db --port 8787 --token "windows=请替换" --token "android=请替换"
python -m unittest -v test_server.py
```

### 校正本生成工具

`tools/edition_builder.py` 可按 V3 字面规则生成校正本、清单与未改区段映射，不覆盖原文件：

```powershell
Set-Location .\tools
python edition_builder.py --input book.txt --rules rules.json --output book-clean.txt
python -m unittest -v test_edition_builder.py
```

输出 `book-clean.txt`、`book-clean.manifest.json`、`book-clean.changes.json`；严格解码、字面规则、UTF-16 标准坐标与未改区段校验均已覆盖。

### 局域网传书服务

`tools/lan_server.py` 提供临时配对、书架清单与支持 Range/ETag 的白名单下载：

```powershell
Set-Location .\tools
python lan_server.py --file "书名=book.txt" --host 127.0.0.1 --port 8790
python -m unittest -v test_lan_server.py
```

手机端需先 `POST /lan/pair` 用一次性配对码换取短期令牌，再请求 `/lan/catalog` 与 `/lan/books/{transferId}`；不接受客户端磁盘路径。`tools/lan_client.py` 提供配对、目录、Range 断点续传、`If-Range`、文件/内容哈希与总单元校验、原子写入：

```powershell
python lan_client.py --server http://127.0.0.1:8790 --code 123456 --catalog
python lan_client.py --server http://127.0.0.1:8790 --code 123456 --download <transferId> --output .\book.txt
python -m unittest -v test_lan_client.py
```

桌面主进程内通过 `scripts/lanServer.js`（Node 标准库）实现同样协议，IPC 已接入 `lan-transfer-start`／`stop`／`status`（`preload.js` 白名单同步登记）；「数据设置」新增「局域网传书」启动／停止与配对码／地址展示。Playwright 已验证 IPC 启动、配对、目录和 15MB 文件完整下载一致。Android 接收界面与预约流程尚未接入。

### 设计原型

解压 `reader-sync-v3.zip` 到独立目录后，可用 Node.js 20+ 运行参考函数测试，无需安装 npm 包：

```sh
node --test core.test.mjs v3-mapping.test.mjs
```

安装 SQLite CLI 后，可在空内存库检查示例模式：

```sh
sqlite3 :memory: ".read local-schema.sql" "PRAGMA integrity_check;" "PRAGMA foreign_key_check;"
```

这些只是原型检查，不等于两端集成验收。**不要将 `local-schema.sql` 直接用于现有生产库，也不要把 `serve.py` 当作进度或传书服务**；它只负责生成、下载设计文档。

## 6. 实施路线与验收

| 阶段 | 交付内容 | 进入下一阶段前的条件 |
| --- | --- | --- |
| 1 · 基线与减法（进行中） | 已完成账号解耦、关于页入口精简；继续确认共享依赖、旧数据兼容，量化包体／启动／内存 | 无账号、断网时旧书仍能导入、关书、重启续读；有可重复的性能基线 |
| 2 · 定位与状态（进行中） | Koodo 捕获／恢复已桌面实测；Legado 已接入保存、hint 消歧与恢复链路；V3 清洗规则／版本映射两端测试通过；继续真机验证、状态机与事件 | 样本哈希一致；位置 11、16 双向可见；长书随机 20 个位置互输稳定，改字号不回写 |
| 3 · 进度与传书（进行中） | `sync-service` 与 Koodo 客户端队列已连通并通过端到端冲突测试；继续接入 Legado 客户端、远端进度应用，再做局域网传书与预约 | 电脑关机后手机能续读已同步位置；离线重试不丢新位置，默认 0 不覆盖远端 |
| 4 · 小说工具 | 已读区间、受限搜索、上下文、人物卡、清洗与迁移 | 不泄露未读内容；原件和旧进度可回退，不能撤销则不开放批量操作 |
| 5 · 书库与数据 | 本地状态、书签、会话统计；确有需要再扩展事件同步 | 状态不覆盖进度，锁屏和重叠会话不虚增，关闭扩展后请求无额外私密字段 |

每一阶段都要回归本地导入、阅读、关闭重启和旧库恢复，并重新量测性能。定位未通过就不接云端，旧书不可读就停止下一轮裁剪。

设计包含 V1 的 **T01–T16 同步验收场景**与 V2 的 **V01–V16 扩展场景**。重点验证代理对、重复段落、不同分页、迟到回包、超时重试、双端离线冲突、进程回收、传输中断、换版和隐私字段白名单；参考单元测试不能代替真实 Windows／Android 双端验收。

## 7. 继续开发时的入口

| 任务 | 当前源码入口 |
| --- | --- |
| 两端 TXT 标准坐标纯函数 | `koodo-reader/src/utils/reader/txtLocation.ts`、`legado/modules/legado-core/src/main/kotlin/io/legado/core/txt/TxtLocation.kt` |
| V3 清洗规则与版本映射 | 同名 `txtLocation.ts`／`TxtLocation.kt` 中 `compileBody`、`applyApproved`、`editionMap`；用例见 `v3-cases.json` |
| 位置状态与时间线裁剪 | `koodo-reader/src/utils/reader/txtPositionState.ts`、`legado/modules/legado-core/src/main/kotlin/io/legado/core/txt/TxtPositionState.kt` |
| 进度服务 | `sync-service/server.py`、`sync-service/test_server.py` |
| 校正本生成与迁移 | `tools/edition_builder.py`、`koodo-reader/src/utils/reader/txtEditionMigration.ts`、`legado/modules/legado-core/src/main/kotlin/io/legado/core/txt/TxtEditionMigration.kt` |
| 局域网传书 | `tools/lan_server.py`、`tools/lan_client.py`、`legado/modules/legado-core/src/main/kotlin/io/legado/core/txt/TxtLanClient.kt` |
| TXT 引擎分章与渲染 | `kookit/src/libs/textProcessor.ts`、`kookit/src/renders/TxtRender.ts` |
| TXT 位置记录与跳转 | `kookit/src/utils/navigationUtil.ts`、`kookit/src/renders/GeneralRender.ts` |
| 桌面导入 TXT | `koodo-reader/src/components/importLocal/component.tsx` |
| 桌面渲染与原生位置保存 | `koodo-reader/src/containers/viewer/component.tsx:965`，重点查看 `handleLocation`；恢复入口在 `handleRest` |
| 当前同步按钮与旧配置清理 | `koodo-reader/src/containers/header/component.tsx` |
| 账号、鉴权及 401 行为 | `koodo-reader/src/utils/request/{user,thirdparty,common}.ts` |
| 状态与设置 | `koodo-reader/src/store/useAppStore.ts`、`koodo-reader/src/components/dialogs/settingDialog/component.tsx` |
| Electron 数据和文件操作 | `koodo-reader/main.js`、`koodo-reader/preload.js` |
| 现有 KOReader 服务 | `koodo-reader/httpserver/koreader.go` |
| Android 本地 TXT 解码与分章 | `legado/app/src/main/java/io/legado/app/model/localBook/TextFile.kt` |
| Android TXT 标准位置定位 | `legado/app/src/main/java/io/legado/app/model/localBook/TxtCanonicalLocator.kt` |
| Android 原生进度保存 | `legado/app/src/main/java/io/legado/app/model/ReadBook.kt:911`，重点查看 `saveRead` |
| Android 书籍配置与进度结构 | `legado/app/src/main/java/io/legado/app/data/entities/Book.kt:453`、`BookProgress.kt`、`legado/app/src/main/java/io/legado/app/web/HttpServer.kt` |

先沿真实 TXT 导入与进度读写链确认单位、加工顺序和存储行为，再添加位置适配。当前 Android Web 服务中的 `/saveBookProgress` 不是新协议；不能把原生章节字段直接套进标准坐标。

桌面修改需保持渲染隔离，数据库仍通过 IPC 操作；新增 IPC 必须同时登记主进程处理器与预加载白名单。对旧数据库使用备份副本验证，不通过删库、清令牌或覆盖旧文件解决兼容问题。

## 8. 设计资料与历史记录

### 设计包

[reader-sync-v3.zip](./reader-sync-v3.zip) 为当前 V3 手册（含 `v3-mapping.mjs`、`v3-mapping.test.mjs`、`v3-cases.json` 等）；历史 [reader-sync-v2.zip](./reader-sync-v2.zip) 包含：

| 文件 | 作用 |
| --- | --- |
| `reader-sync-v2.md` | V2 合并手册：上篇功能设计，下篇保留 V1 同步基线；冲突处以上篇为准 |
| `reader-sync-v1.md` | 原始双端 TXT 定位、同步协议、部署与验收设计 |
| `features.md` | V2 功能、状态、存储和实施顺序 |
| `core.mjs`、`core.test.mjs` | 标准化映射、预览状态、受限搜索、补丁、迁移及估时的独立参考函数与测试 |
| `local-schema.sql` | 空库 SQLite 演练模式，不是生产迁移 |
| `serve.py` | 文档打包与下载脚本，不是项目后端 |

V2 是**手册版本**，沿用 V1 的 `txt-v1` 算法和进度 API，不意味着已有服务器必须升级，也不证明这些能力已集成到本工作区。

### 进度与子项目文档

- [2026-12-22 进度记录](./koodo-reader/.workbuddy/memory/2026-12-22.md)
- [2026-12-23 进度记录](./koodo-reader/.workbuddy/memory/2026-12-23.md)
- [2026-12-24 进度记录](./koodo-reader/.workbuddy/memory/2026-12-24.md)
- [Koodo 原项目中文说明](./koodo-reader/README_cn.md)：其中账号、网盘和商业版描述不代表本地精简版现状。
- [Legado／阅读 Sigma 原项目说明](./legado/README.md)
- [历史 JVM 桌面方案](./legado/.qoder/worktrees/desktop-v1/DESKTOP.md)：仅供对照，不属于当前主目录构建；历史文档中的测试数字不计作本项目 TXT 验收。

## 9. 隐私与许可证

书籍由用户自行提供，本项目不附带内容或个人书库。不要提交或分发 `.dev-userdata`、数据库、快照、书籍正文、访问令牌、真实账号配置和签名私钥。诊断日志不应包含正文、笔记、完整路径或凭据；内容哈希不是加密，也不能当作访问凭据。

Koodo Reader 子项目使用 [AGPL-3.0](./koodo-reader/LICENSE)，Legado 子项目使用 [GPL-3.0](./legado/LICENSE)。二次开发和分发需保留版权、许可证及第三方声明，并遵守相应源码提供义务；个人使用或隐藏界面入口不会改变原有许可要求。设计包未在本次核对中发现独立授权声明，不应推定它与任一子项目自动采用相同许可证。
