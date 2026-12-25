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

## 10. V5 收束与验收记录

本节按 `reader-sync-v5.md` 第 7 节的顺序记录本轮（2026-12-25）收束结果。验收字段固定为：提交、设备、前置偏好、入口、预期作用范围、实际文件／数据库变化、网络请求类型、重开结果；并单独区分“功能存在／界面可见／调用正确／真机通过”，未做的项目写“未验证”，不用代码存在或界面可见冒充实机结论。

### 10.1 收束内容与实现位置

| V5 步骤 | 实现位置 | 当前含义 |
| --- | --- | --- |
| 1 先修数据损失 | Koodo `src/utils/common.ts` 的 `buildDeletePlan` + 删除对话框与执行器共用同一计划；`clearAllData` 在清空 `localStorage` 之前解析书库目录；`common.deletePlan.test.ts`、`common.clearData.test.ts` | 删除预览文案与实际执行的目录／记录清单来自同一份计划，回收站书籍不再被当作传书、净化、同步候选；“清空数据”真正删掉对话框里显示的那个自定义书库，而不是回落到默认目录 |
| 2 页面与行为一一对应 | Koodo `src/components/dialogs/settingDialog/component.tsx` 的 `SETTING_PAGES` 单表；`src/utils/common.ts` 的 `applyTxtSyncPolicy` 实时闸门；Legado `PreferKey.txtSyncEnabled` + `ReadBook` 八处入口检查 | 设置侧栏、标题与内容分支由同一张表生成；TXT 同步总开关在每次取队列、每次发请求时重新读取，不是快照 |
| 3 复用旧书库边界 | Koodo `listActiveBooks(purpose)`（实际调用点为 `clean`／`export`／`transfer`）、`src/utils/reader/lanTransfer.ts` 的 `startLanTransferWithBooks`、新增 `common.activeBooks.test.ts` | 净化、导出、传书共用同一份带身份理由的候选清单，局域网传书启动前有预览与排除计数；同步候选由实时闸门（总开关＋回收站）决定，不另开一条筛选路径；每条被跳过的记录带 `collection`／`trash`／`no_metadata`／`not_txt`／`no_file`／`file_missing`／`file_unreadable` 理由，原文件回退只用于传书，净化与导出不会碰没有书库副本的外链书 |
| 4 分离恢复与同步 | Legado `Backup.stripTxtSyncState`、`BackupConfig.ignorePrefKeys`、`Restore`、`AppWebDav.shouldDownloadWebDavProgress`；Koodo `txtProgressSync.ts` 的 `setTxtSyncNamespace`／`libraryChanged` | 备份不再携带设备身份与服务地址，恢复丢弃待发队列；WebDAV 逐本跳过而非整体早退；换库后的迟到回执被丢弃 |
| 5 最后瘦身 | Koodo `dataSetting` 开页逻辑、`header/component.tsx` 的 `handleTxtSyncCheck`；Legado `BaseBookshelfFragment.syncTxtProgressOnRefresh`、`BookInfoActivity`、`CacheActivity` | 数据页开页不再扫描三类缓存大小；书架下拉改为只读自检；单本拉取移到书籍详情；导出正文到 WebDAV 入口移除 |

### 10.2 自动化验证统计

| 项目 | 命令 | 结果 |
| --- | --- | --- |
| Koodo 单元测试 | `node node_modules/vitest/vitest.mjs run` | 24 个文件 / 201 项通过 |
| Koodo 类型检查 | `node node_modules/typescript/bin/tsc --noEmit -p tsconfig.json` | 无错误 |
| 内置服务脚本 | `node scripts/lanServer.test.cjs`、`node scripts/txtSyncServer.test.cjs` | 2 项 + 8 项通过 |
| kookit 引擎 | `node --experimental-strip-types --test test/textProcessor.test.ts test/txtSourceMap.test.ts test/textColor.test.ts test/footnote-content.test.ts` | 27 项通过 |
| Legado 纯 JVM 核心 | `./gradlew :modules:legado-core:test` | 7 个套件 / 37 项通过 |
| Legado 应用单元测试 | `./gradlew :app:testAppDebugUnitTest` | 3 个套件 / 12 项通过（含 `WebDavProgressDownloadTest` 4 项） |
| Legado 静态编译 | `./gradlew :app:compileAppDebugKotlin :app:assembleAppDebug` | 构建成功，产物 `app/build/outputs/apk/app/debug/legado_app_3.26.122512.apk` |
| 参考进度服务 | `python -m unittest discover -p "test*.py"`（`sync-service`） | 6 项通过 |
| 校正本工具 | `python -m unittest discover -s .`（`tools`） | 15 项通过 |
| 文案完整性 | 顶层键比对 `en.json` / `zh-CN.json` | 各 1356 键，互为补集为空；另按 V5 改动面逐串比对（`tmp-i18n-v5.cjs`，113 串）双语皆全 |

上表不是历史快照：本轮最后一次改动（主进程 `clear-all-data` 停服务并删进度文件）落盘后又整套重跑了一遍——Koodo `vitest run` 23 文件／197 项、`tsc --noEmit` 无错误、`lanServer.test.cjs` 2 项、`txtSyncServer.test.cjs`（`PORT=18787`）8 项、kookit 27 项、`legado-core` 7 套件／37 项、`:app:testAppDebugUnitTest` 3 套件／12 项（Gradle 报告目录 `build/test-results`）、sync-service 6 项、tools 15 项，全部为绿且 0 跳过；第二次打包（`app.asar` 05:59:43Z）与这些重跑用的是同一份源码，打包之后工作树里再没有动过任何会被打进包的文件（只改了本文档与 `tmp-*.mjs` 跑测脚本），包内另按字节确认过改动存在（见 10.4「本轮构建产物」）。

这条口径在桌面实测阶段又被兑现了一次：上表之后又发现并修掉了删除对话框的一处授权默认值（详见 10.4 末「桌面删除入口与回收站隔离实测」），改动落在 `src/store/useAppStore.ts`（`initialBook.isDeleteAllBooksInTrash` 与 `handleDeleteDialog` 的形参默认值都从 `true` 改为 `false`）、`src/containers/lists/deletedBookList/component.tsx`（回收站页的「全部删除」显式传 `true`）与两份词典（各补 1 键，1355→1356），随后第三次打包（`app.asar` 07:12:09Z）前先重跑了 Koodo `vitest run`（23 文件／197 项全绿）与 `tsc --noEmit`（无错误）；`lanServer`/`txtSyncServer`/kookit/Android/sync-service/tools 这几套没有被重跑，因为这一批改动没有触碰它们对应的源码。

第四次改动同样是被实测逼出来的：验「换库→退出→再进」时发现「切换书库」会把目标库 `config/config.json` 里的**每一个**键无条件灌进本机存储，于是一个来历不明的书库目录就能悄悄改掉本机的进度服务器地址与令牌、把设备身份换成别人的（`deviceId=borrowed-device`）、再塞进一条别处的待发队列，甚至把 `storageLocation` 改写成一个完全不同的目录。修法是新增一个无依赖的判定模块 `src/utils/file/deviceLocalConfig.ts`（`isDeviceLocalConfigKey`：`allowScriptBooks` 这类安全开关 + `storageLocation` + 一切以 `yuedu.txtSync.` 开头的键），并替换掉原来的四处使用点——`src/utils/file/configUtil.ts` 的备份写出、`src/utils/file/restore.ts` 的三个恢复合并循环，以及 `src/containers/settings/dataSetting/component.tsx` 里 `handleSwitchLibrary` 的合并循环（原先它连 `BACKUP_SKIP_CONFIG_KEYS` 都没查）；`txtProgressSync.ts` 里的两个存储键前缀改成导出的 `TXT_SYNC_KEY_PREFIX`，让判定与写入共用同一个字面量。补了 `deviceLocalConfig.test.ts` 4 项（安全开关、书库路径、同步配置与队列三类都拦下，`theme`/`fontSize`/`txtSyncEnabled`/自定义键照常放行），Koodo `vitest run` 从 23 文件／197 项涨到 **24 文件／201 项全绿**、`tsc --noEmit` 仍无错误，随后第四次打包（`app.asar` 07:56:39Z，111,076,240 字节）。打包之后又把上表里不依赖 Gradle 的那几套整套重跑了一遍，全部为绿且 0 跳过：kookit 27 项、`sync-service` 6 项、`tools` 15 项、`lanServer.test.cjs` 2 项、`txtSyncServer.test.cjs`（`PORT=18787`）8 项——这一批只动 Koodo 渲染进程，重跑是为了让"表格与最后一次落盘同源"这条口径继续成立。`legado-core`（7 套件／37 项）与 `:app:testAppDebugUnitTest`（3 套件／12 项）本轮也重跑过并再次全绿、0 失败 0 跳过——其中 `legado-core` 必须先 `cleanTest`，否则 Gradle 判定 `test` 为 UP-TO-DATE、报告文件还是上一轮 1072 分钟前的旧 XML，读旧文件冒充新结论是这轮差点踩到的坑；`app` 那侧的报告 XML 时间戳确认是本次生成的（`ExampleUnitTest` 1 项、`help.WebDavProgressDownloadTest` 4 项、`JsTest` 7 项）。Android 真机回归按使用者要求本轮挂起。

### 10.3 场景验收记录

统一前置：**提交** 为工作树 `7945b13` 之上的未提交改动（本轮不提交）；**设备** 为 Windows 10.0.26300 x64 + Node v24.3.0，Android 侧通过无线 ADB 连接真机 vivo V2502DA（`192.168.5.3:46823`，`io.legado.app.debug` 3.26.122512debug 已安装并冷启动无崩溃，TXT 服务偏好经 `run-as` 写入，331,656 字节 40 章样本已推到 `/sdcard/Download`），进度服务为本机 `sync-service`（`http://192.168.5.2:8787`，独立测试库）。真机上导入并打开了阅读器，但随后手机熄屏进入密码锁，翻页与开关两组数据都没能驱动，因此设备侧没有记录到任何进度请求。

下表“实际文件／数据库变化”与“重开结果”两列主要来自单元测试断言和代码审查：真机虽然已连接并安装了产物，但没有走完“导入→打开书→翻页保存”这一步，Android 相关行因此仍只证明“调用正确”，不等于 10.4 中的“真机通过”。场景 A、场景 D、场景 I 与“清空数据”（场景 H）四行例外，都在真实打包产物上跑过：A 与 I 用的是本轮早先构建的那一版，H 用的是修完清空逻辑后重新打包的那一版，D 用的是修完删除授权默认值后的第三版，且删除结果逐个目录核对过磁盘（见 10.4 末）。

| 场景 | 前置偏好 | 入口 | 预期作用范围 | 实际文件／数据库变化 | 网络请求类型 | 重开结果 |
| --- | --- | --- | --- | --- | --- | --- |
| A 关闭 TXT 总开关 | `txtSyncEnabled=no`（Koodo `isTxtSyncEnabled()` 为假） | 翻页保存、立即同步、定时扫描、下拉刷新、书架自检、旧菜单 | 仅拦住 TXT 进度队列，不影响本地阅读与其它书籍类型 | `yuedu.txtSync.state.*` 队列不被写入 | 零（单元测试断言 `fetch` 次数为 0；桌面实测开书／`syncBook`／`pullBook` 后 `/v1/txt/` 计数仍为 0，开关打开时为 3→5） | 重新打开仍为零请求 | 
| B 回收站书籍 | 总开关开启，书目在 `deletedBooks` 中 | 打开书、立即同步、全量检查 | 回收站书不参与同步、传书、净化 | 队列无该 key；已有条目不再被更新 | 零（该 key 无请求） | 移出回收站后恢复可同步 |
| C 换库后迟到回执 | 服务已配置，书库目录从 `D:/LibraryA` 改为 `D:/LibraryB` | 请求发出后切换目录再返回响应 | 旧库队列不变，新库队列不产生 | 两个命名空间的存储串完全一致（断言旧库未变、新库键不存在） | 已发出的那次 GET/PUT 各 1 次 | 结果按 `skipped` 返回，重开新库无残留进度 |
| D 删除预览与执行一致 | 总开关开启，回收站空，书架 1 本 TXT | 书架多选 → 「删除」 | 对话框写什么就做什么：「移入回收站」只做软删除，不碰正文 | 确认后的真实变化只有 `deletedBooks` 多了该 key、书架清空并跳 `#/manager/empty`、回收站页列出这本书；`tmp-boundary-lib/book` 仍是 1 个文件 15,349,069 字节，未出现 `.cleaned.txt`，也没有任何非目标文件被删（`tmp-boundary3.mjs`，第三份产物） | 零（删除路径不访问进度服务，只 `dropTxtSyncState(key)` 清本地队列条目） | 重开后回收站与磁盘状态一致（书架 0 本、回收站 1 本、正文仍在） |
| E 备份／恢复隔离（Android） | 已配置 TXT 服务且有待发队列 | 备份到本地 → 恢复 | 备份不含 `txtSyncBaseUrl`/`txtSyncToken`/`txtSyncDeviceId`，`bookshelf.json` 中 `readConfig.txtSyncState` 为空 | 备份 JSON 无上述键；恢复后队列为空 | 零（恢复过程不访问进度服务） | 换设备恢复后不会重放他机请求 |
| F WebDAV 逐本跳过 | 开启旧进度同步 | `downloadAllBookProgress` | 第一本无远端记录只跳过本书，第二本仍被处理 | 仅第二本更新进度 | 每本最多 1 次读 | 循环不因单本早退 |
| G KOReader 兜底停用 | `isEnableKoReaderSync=yes` 且 TXT 同步开启 | 顶部同步按钮、云同步收尾、设置行开关 | TXT 书只有一个进度来源 | 不发起 KOReader 请求；提示“TXT 进度同步是 TXT 书籍唯一进度来源” | 仅 TXT 服务请求 | 关掉 TXT 同步后 KOReader 才可用 |
| H 清空数据目标目录 | Electron，`storageLocation=C:/Project/Yuedu/koodo-reader/tmp-clear-lib`（自定义书库，真实参考库的副本） | 数据页“清空数据”→ 输入 `CLEAR` | 对话框显示的绝对目录就是被删目录 | 对话框实拍列出三个绝对目录（书库=临时库、听书缓存＝临时档案的 `uploads/tts`、应用偏好设置＝临时档案根），未出现参考库路径；确认后 `THROWAWAY_LIB_DELETED true`，默认目录与预埋 `marker-default.txt` 均完好（`DEFAULT_LIB_INTACT {dir:true,marker:true}`），`config.json` 从含 `appVersion`/`url` 等整段缩为 `{"appSkin":"system"}`，预埋 211 字节的 `txt-sync-progress.json` 被删除且重启 20 秒后仍未复现，`uploads/tts` 消失；参考库 36 个文件（正文 15,349,069 字节、5 个库、30 个快照）逐表行数不变（`books=1`，其余 0） | 清空动作自身零请求（`clear-all-data` 与 `close-database`/`rmSync` 都不访问进度服务；管理器窗口侧的 `/v1/` 计数为空，阅读器窗口的开书 GET/PUT 见 10.4） | 重开后 `storageLocation` 已清空并回落到 `<档案目录>/uploads/data`，路由为 `#/manager/empty`，`localStorage` 只剩 10 个键且没有任何 `yuedu.txtSync.state.*` 队列；书架 0 本 |
| I 远端领先且本地有未上传进度 | 总开关先关，本地翻过页；外部设备用同一 revision 抢先 PUT | 重开阅读器 | 必须先问「是否采用远端进度」，不许任一方静默覆盖 | 队列记下 `pendingRemote`；选“确认”则本地对齐远端标准偏移，选“取消”则 30 秒后把本地偏移写回服务（revision +1） | 预览 GET 1 次，决断后 PUT 1 次 | 未决状态存盘，重开仍会再问（桌面打包产物多轮实测，最终那次重打包产物也复验过，见 10.4 末） |

两条口径补充：其一，待发队列的命名空间就是 `storageLocation` 原始字符串，因此同一目录的分隔符／大小写变体会得到两个互不相干的命名空间——没有做归一化，因为归一化会让既有用户的未上传队列变成孤儿；真实跑测时观察到的“旧串长度未变但内容不同”属于切库前那段正常同步写入，不能当成越界证据，该项仍以单元测试为准（本轮清空数据用的是全新临时档案，切库前没有旧队列可比，所以“旧库串不变”在这轮是空断言，只有“新库命名空间＝`yuedu.txtSync.state.C:/Project/Yuedu/koodo-reader/tmp-clear-lib`”是真实观察）。其二，“清空数据”已在真磁盘上跑过两轮，两轮都有价值：第一轮执行的其实是**过期的打包产物**（`app.asar` 比源码修复更早），于是把 V5 §7.1 那个缺陷在磁盘上原样复现了一遍——删掉的是默认目录 `<档案>/uploads/data`，对话框里写的自定义书库反倒留着；重建产物后第二轮才变成上表的结果。同一轮还暴露出第二处残留：旧版 `clear-all-data` 只清 `store`，不碰内嵌服务写在自己档案目录里的 `txt-sync-progress.json`，与对话框“永久删除”的承诺不符，现在该处理器会先 `stop()` 内嵌服务再删掉这个文件（Windows 上服务不放句柄就删不掉），本轮预埋 211 字节的进度文件确认清空后消失、20 秒后仍未复现。

### 10.4 结论分层

| 条目 | 功能存在 | 界面可见 | 调用正确 | 真机／桌面实测 |
| --- | --- | --- | --- | --- |
| TXT 同步总开关零请求 | 是 | 是 | 是（单元测试） | 桌面：是（打包产物阅读器窗口，六次真实右方向键翻页后 `/v1/` 仍为 0 次且队列保留 `dirty`，开关开＝真实 GET/PUT 往返，见下方实测）；Android：未验证（设备熄屏进密码锁，本轮不绕过） |
| 冲突确认弹窗两条分支 | 是 | 是（vex 确认框「远端进度与本地不同，是否采用远端进度？」＋确认／取消） | 是（`txtProgressSync.test.ts` 冲突用例） | 桌面：是（上一版打包产物两轮 + 最终重打包产物复验：停用期间六次真实翻页后 `/v1/` 计数仍为 `[]` 且队列 `dirty:true`；外部抢先 PUT 后弹窗出现，点「确认」队列与页面都落到远端 `2400000`/第874章、服务端保持外部那次 rev 16 不被本地覆盖；点「取消」本地 `2402176`/第875章保留且 `dirty:true`，重启后 `pendingRemote:true` 再次弹窗，20 秒内把本地偏移冲回服务（rev 17→18，外部的 `900000` 被 `2402176` 覆盖））；Android：未验证 |
| 清空数据删的是对话框显示的目录 | 是 | 是（列出书库／听书缓存／配置三个绝对目录，需输入 `CLEAR`） | 是（`common.clearData.test.ts` 2 项，旧顺序下失败） | 桌面：是（重打包产物上真实点完整个流程：对话框逐字列出临时书库／`uploads\tts`／临时档案根且不含参考库路径，输入 `CLEAR` 后确认目录真的从磁盘消失，默认目录与预埋 `marker-default.txt` 完好，`config.json` 被缩成空壳、`uploads/tts` 与预埋进度文件一并删除，重开为 `#/manager/empty`；旧产物同一操作删的是默认目录，缺陷已复现并修复）；Android：不适用（该入口只在 Electron 显示） |
| 旧 KOReader 兜底让位给 TXT 同步 | 是 | 是（打包产物数据页实拍：KOReader 行自带说明「同步服务器的旧协议。开启 TXT 进度同步后它不可用，因为 TXT 图书只保留一个进度来源。」） | 是（`handleKOReaderSyncSetting` 在 `isTxtSyncEnabled()` 为真时直接 toast「TXT 进度同步是 TXT 书籍唯一进度来源」并返回，不写 `isEnableKoReaderSync=yes`；顶部同步按钮与云同步收尾同样跳过 `KOReaderUtil`） | 桌面：是（拒绝分支已真实点击：数据页该行开关位为 `.single-control-switch`，`opacity 0.6`／`.single-control-button` 停在 `translateX(0px)`；连点两次每次都 toast「TXT 图书的阅读进度只由 TXT 进度同步写入」，开关位移与说明文字（「同步服务器的旧协议。开启 TXT 进度同步后它不可用，因为 TXT 图书只保留一个进度来源。」）在点击后完全不变，`readerConfig.isEnableKoReaderSync` 始终没有被写入）；Android：不适用 |
| 本地服务自动发现 + 真实 PUT 落盘 | 是 | 是（数据页服务状态卡片） | 是 | 桌面：是（health 200、配置自动写入、进度文件 `1:<sha256>` revision 1）；Android：未验证 |
| 书库边界逐条给理由 | 是 | 是（传书预览含排除计数） | 是（`common.activeBooks.test.ts` 4 项） | 桌面：是（最终产物数据页实拍两份预览原文：「净化将为 1 本图书写入 .cleaned.txt 副本；原文件与图书记录保持不变。已排除 0 条记录。」与「要在本地网络共享 1 本 TXT 图书吗？已排除 0 条记录。」，按钮「确认／取消」，两次都只点取消；回收站里那本被排除时传书提示逐字为「所选图书都无法共享（已排除 1 项：1 回收站）」——排除 reason 走的是 `describeRejections` 的逐条计数，见下方实测）；Android：不适用 |
| 回收站候选隔离 | 是 | 是 | 是（`common.txtSyncPolicy.test.ts`） | 桌面：是（用书架多选→「删除」把唯一一本书真实移入回收站后，数据页「净化书库 TXT」不再弹确认框、只 toast「没有可共享的 TXT 书籍」，「局域网传书」同样只 toast 并给出排除计数；`tmp-boundary-lib/book` 目录仍是 1 个文件、原文件 15,349,069 字节未变、没有生成任何 `.cleaned.txt`，回收站页该书仍列出（`covers:1`））；Android：不适用 |
| 换库迟到回执丢弃 | 是 | 不适用 | 是（`txtProgressSync.test.ts` 新增 3 项） | 桌面：是（队列按书库目录命名空间隔离已在打包产物上真实复验——真实翻页写出的 `localOffset=1056/localSeq=4/dirty` 条目挂在 `yuedu.txtSync.state.…tmp-switch-libA` 键上，切库到 B 并两次重启后该串只在 `retryAt` 上变化、B 的命名空间键始终不存在）。"请求在途时换库"这一时序本轮已搭好专用夹具：`tmp-stall-server.cjs` 是一个只在本地 18999 端口应答、对 `/v1/txt/…` 的 GET／PUT 一律延迟 7 秒（`REQUEST_TIMEOUT_MS=10000` 之内）才回包的临时服务，`tmp-inflight.mjs` 用它把阅读器里的 `syncBook()` 挂成在途请求，再真实点击数据页「切换书库」切到 B，最后比对 A 条目与 B 命名空间键。第一跑没走通——全新的空档案目录会让应用停在首启页而不是 `#/manager/`，脚本等不到入口就超时；这一跑顺带留下一条有用的证据：`KEYS_ON_ERROR` 显示 `yuedu.txtSync.config` 已经是 `{"baseUrl":"http://127.0.0.1:8787","token":"yuedu-local","deviceId":"windows"}` 且 `yuedu.txtSync.source="local"`，即应用自己就把服务身份写好了，全程没有任何人手填地址。第二跑到第五跑依次暴露了四个各自的坑，都已修进脚本：其一，「切换书库」那一行里有**两个** `.change-location-button`（先「定位」后「选择」），`querySelector` 取到的是「定位」，于是一整跑根本没换库（`storageLocation` 原地不动），改成按文案匹配「选择／Select」、兜底取行内最后一个后，日志变成 `clicked 选择 of [定位,选择]` 且 `storageLocation` 真的落到 `tmp-inflight-libA`；其二，书架上的 `.book-item-cover` 是**真实鼠标点击**才开阅读器，但换库后设置弹窗还开着，Playwright 报 `setting-dialog-sidebar-item … intercepts pointer events` 重试 29 次无果，现在先 `evaluate` 点掉 `.setting-close-container` 再点封面；其三，强杀留下的实例仍占着 `tmp-inflight-libA`，脚本开头的 `rmSync` 直接 `EPERM`；其四，脚本抓的是应用启动时那个**随后被应用自己关掉**的窗口句柄，于是 `page.$: Target page, context or browser has been closed`，现在每次关键节点都用 `resolveWin()` 重新按 `#/manager/` 定位活窗口、复制种子档案后清掉 `SingletonLock` 等陈旧锁文件、并挂上 `APP_EXIT` 监听。队列键也不再是拼接出来的：脚本改为从实际观察到的 `yuedu.txtSync.state.*` 键里按斜杠无关的方式挑（`STATE_KEYS_PRE/MID/POST` 三行），因为应用写入的键里目录分隔符方向与 `path.resolve` 并不总是一致。另有一处按源码得到的重要前提需要说清：`libraryNamespace` 是**每个渲染进程各自的模块状态**（`txtProgressSync.ts:145`，只在 `index.tsx:39` 的 `applyTxtSyncPolicy()` 引导时赋值，`pauseTxtSyncQueue`／`setTxtSyncNamespace` 又只在管理窗口生效），所以换库后仍然活着的阅读器窗口手里的命名空间**还是旧库 A**——老请求的回执因此只可能写进 A 的键、天然进不了 B 的命名空间，真正要实测确认的是"它写回 A 时不会把 B 当成当前库、也不会把 A 的待发队列搅乱"。第六跑跑通了，`VERDICT {"bNamespaceExists":false,"bHasOldBook":false,"bEntryCount":0,"aEntryKept":true,"aBookKeyMatches":true,"aContentHashMatches":true,"aDirtyPreserved":true,"aLocalSeqMatches":true,"aInFlightCleared":true}`：真实翻页先写出 A 的条目（`localOffset=1056`、`localSeq=4`、`dirty=true`、`contentHash=ec2d4fef…39c5`），再把 `syncBook()` 挂成在途请求，延迟服务一共回了三次包（`08:28:27.869→34.878`、`08:28:43.913→50.928`、`08:28:50.931→57.932`，每次 `after=7001ms` 左右），**其中后两次的收发完全落在换库完成（`08:28:43.106`，`storageLocation` 已切到 `tmp-inflight-libB` 并读到注入的 `yueduHarnessMarker=INFLIGHT_B`）之后**，而阅读器窗口全程存活（`READER_ALIVE true`）；换库前后的队列键清单逐字相同（`STATE_KEYS_MID` 与 `STATE_KEYS_POST` 都只有 `…tmp-boundary-lib` 与 `…tmp-inflight-libA` 两个键），B 的命名空间键自始至终没被创建，A 条目也仍是那条 dirty 记录（`inFlight` 清空、正文 15,349,069 字节不变）。这条实测的边界要写清：延迟服务对 GET 一律回 404，所以 `SYNC_RESULT` 是 `{"status":"error"}`、A 条目上留下的是 `lastError="network"` 与新的 `retryAt`，被证明的是"在途回执跨换库不会写进新库、也不会搅乱旧库队列"，而不是"一条成功的远端记录会在换库后被丢弃"——后一半由 `txtProgressSync.test.ts` 新增的 3 项单元测试覆盖；机制也与源码一致：活着的阅读器窗口手里的命名空间仍是 A，所以它只会写 A 的键，真正 `libraryChanged` 闸门作用在命名空间确实变更的管理窗口，那一侧已由上一行 `tmp-switch-libA` 的复验覆盖 |
| 切换书库 → 退出 → 重开落到新库 | 是 | 是（数据页「切换书库／选择」） | 是 | 桌面：是（打包产物真实点击「选择」→ toast「切换成功」、`storageLocation` 落到 B 并读到 B 的 `config/config.json`（注入的 `yueduHarnessMarker=LIBRARY_B` 出现在渲染进程），退出重开仍在 B；再真实切回 A，二次退出重开落到 A；两轮 A 目录文件清单与 15,349,069 字节正文前后一致，证明切换不移动不删除文件）；Android：不适用 |
| 换库／恢复不吞下本机设备身份与待发队列 | 是（`deviceLocalConfig.ts` 的 `isDeviceLocalConfigKey`，被备份写出、三处恢复合并与换库合并共用） | 不适用（正确表现就是"本机设置纹丝不动"） | 是（`deviceLocalConfig.test.ts` 4 项） | 桌面：是（第三份产物复现缺陷：换到夹带 `yuedu.txtSync.config`/`yuedu.txtSync.state.C:\OtherLibrary`/`storageLocation=C:\Windows` 的书库后，`VERDICT {"landedOnB":false,"rejectedHostilePath":false,"serverKept":false,"serverHostile":true,"hostileQueueImported":true}`——进度服务器真被换成 `http://127.0.0.1:9999`＋`deviceId=borrowed-device`；第四份产物同脚本复验 `{"landedOnB":true,"rejectedHostilePath":true,"serverKept":true,"serverHostile":false,"hostileQueueImported":false,"prefTravels":true}`，本机 `yuedu-local/windows@127.0.0.1:8787` 原样保留，而普通偏好键 `harnessPref=OK_PREF_TRAVELS` 仍然照导入）；Android：不适用（同语义由 Legado `Backup.stripTxtSyncState` 承担，真机那侧本轮按使用者要求挂起） |
| 统一删除计划 | 是 | 是 | 是（`common.deletePlan.test.ts` 7 项） | 桌面：是（书架选中态工具条逐字为「取消／添加到喜爱／添加到书架／添加到合集／删除／发送到手机／更多操作／导出图书包／导出图书／导出笔记」；删除对话框标题「移入回收站」、正文「将图书以及图书的书签，笔记，高亮移至回收站」、确认按钮不透明度 1，点下去 `deletedBooks` 立刻变成该 key 且书架转 `#/manager/empty`；在回收站页勾选「确认清空整个回收站」后同一对话框改为标题「清空所有图书」并多出「同时删除原始图书文件」，未勾选时确认按钮不透明度只有 0.4 且点击只 toast——本轮据此发现旧默认值把书架删除也套进了回收站授权，修完已复验，见下方实测）；真机磁盘上的彻底删除仍未执行 |
| Android 备份不携带身份／队列 | 是 | 不适用 | 代码审查通过 | 未验证（真机已装产物，但书目未导入，未跑备份／恢复） |
| Android WebDAV 逐本跳过 | 是 | 不适用 | 是（`WebDavProgressDownloadTest` 4 项） | 未验证 |
| “发现电脑进度服务”显式确认 | 是 | 是（其它设置页） | 代码审查通过 | 未验证 |
| 单本拉取移入书籍详情、书架下拉只读自检 | 是 | 是 | 代码审查通过 | 未验证 |
| 导出正文到 WebDAV 停用 | 是 | 是（菜单隐藏） | 是（`AppConfig.exportToWebDav` 固定 false） | 未验证 |
| 数据页瘦身（缓存大小按需查询） | 是 | 是 | 代码审查通过 | 桌面：是（打包产物数据页 DOM 实拍：听书缓存／临时缓存／全部数据三行的大小位都是 `-`，每行右侧各自带「计算大小」按钮，进入页面不触发统计；`tmp-cleardata-page.png`）；服务状态一栏按源码核对（`main.js` 的 `txt-sync-service-status`／`lan-transfer-status` 在未启动时直接 `return null`，启动后也只读内存里的 server 对象与 `os.networkInterfaces()`，`getSnapshots()` 只有一次 `readdirSync(snapshot)`，开页没有目录递归统计也没有网络探测）；Android：不适用 |

**本轮构建产物**：Koodo `vite build` 成功，`electron-builder --win portable --x64 --config.npmRebuild=false` 产出 `koodo-reader/dist/Koodo Reader-2.5.1-x64-Portable.exe`；Legado 产出 `legado/app/build/outputs/apk/app/debug/legado_app_3.26.122512.apk`。桌面产物本轮打了四次：第一次支撑了阅读器层与冲突弹窗的实测，修完清空逻辑后打第二次（`app.asar` 05:59:43Z，清空数据的真实执行只用这一份），修完删除授权默认值后打第三次（`app.asar` 07:12:09Z，边界／回收站／删除入口的实测用这一份），修完换库吞下本机身份后打第四次（`app.asar` 07:56:39Z，111,076,240 字节，身份泄漏的复现与复验各跑一份）。每次打完都按字节搜包内文本确认改动确实在包里：渲染层 `clearAllData` 先取 `storageLocation` 再清 `localStorage`，主进程 `clear-all-data` 先 `txtSyncServer.stop()` 再 `fs.unlinkSync(txt-sync-progress.json)`，第三份另核到 `isDeleteAllBooksInTrash:!1`，第四份核到 `["allowScriptBooks"]`、`["storageLocation"]` 与 `"yuedu.txtSync."` 各出现一次（压缩后是 `Hh=["allowScriptBooks"],Uh=["storageLocation"],xs=n=>Hh.includes(n)||Uh.includes(n)||n.startsWith(ss)`）——字面量被提到常量 `ss` 上，所以直接搜 `startsWith("yuedu.txtSync.")` 必然落空，判定是否真在包里要看这个箭头函数与它的调用点。

**桌面新产物阅读器层实测**：用 `.dev-userdata` 的隔离副本（434MB）启动 `dist/win-unpacked/Koodo Reader.exe`，书架点击封面后在**第二个窗口**打开 `#/txt/1797954541702`，`window.__yueduTxtDebug` 挂载成功；渲染进程包装 `window.fetch` 统计 `/v1/` 请求。

- **服务与自动发现**：置 `localTxtSync=yes` 后 `txt-sync-service-start` 返回 `{running:true, port:8787, token:"yuedu-local", external:false}`，`GET /v1/health` 为 **200**，`yuedu.txtSync.config` 由应用自行写成 `baseUrl=http://127.0.0.1:8787 / token=yuedu-local / deviceId=windows`——全程没有手填地址或令牌。
- **开关打开的完整往返**：开书即发出带 Bearer 头的 `GET /v1/txt/1/ec2d4fef…`（首查 404，记为控制台里那条 404）随后 PUT 落盘，临时用户目录下的 `txt-sync-progress.json` 出现 `{"1:ec2d4fef…":{"offset":151382,"totalLength":4822106,"revision":1,"deviceId":"windows","mutationId":"425e77c2-…","updatedAt":"2026-12-25T04:54:36Z"}}`；再调 `syncBook()` 返回 `clean`（无待发），`jumpToOffset(20000)` 返回 `true` 并把标准位置写进队列（`localSeq` 1→2、`localOffset` 151382→19692、`dirty:true`）。
- **开关关闭**：`txtSyncEnabled=no` 并重载后开同一本书，`/v1/` 请求计数为 **0**，`syncBook()` 与 `pullBook()` 均返回 `skipped`，且 `yuedu.txtSync.state.<库目录>` 队列串仍在（保留未上传的 `dirty` 条目）——即 V5 §7.2 的“关闭时统计请求数为零”“只禁用任务、不清空用户档案”两条同时在真实产物上成立。
- **冲突弹窗（确定性场景）**：先前两轮用 `jumpToOffset` 造不出弹窗，原因已查清——那是「本地干净、远端领先」，按设计应当静默采用远端；真正的冲突要求本地在停用期间动过。于是第四轮改成产品自身的动作：置 `txtSyncEnabled=no` 开书，连按六次右方向键，视图从 `1499520`（第539章 岑夫人驾到）走到 `1503403`（第541章 入局者），`getSyncState()` 变为 `dirty:true / localOffset:1503403 / baseOffset:1499520`，而这 9 秒里 `/v1/` 请求计数仍为 **0**；随后由外部用当前 revision 抢先 PUT 到 `2400000`（服务端 rev 10→11），把开关打开并重载阅读器，弹窗出现：**「远端进度与本地不同，是否采用远端进度？」**（`en.json` 原文 `Remote progress differs from local progress. Use remote progress?`，按钮「确认／取消」，截图 `tmp-conflict5-dialog.png`），队列同步记下 `pendingRemote`。
- **「确认」分支**：点「确认」后队列为 `localOffset=baseOffset=2400000 / baseRevision=11 / dirty:false`，阅读器真的跳到标准偏移 `2400000`＝**第874章 都跑不了**，服务端保持外部写入的 rev 11——本地没有把远端覆盖掉。
- **「取消」分支**：同样前置下点「取消」，队列保留本地 `2402176`（第875章 消息汇总）并保持 `dirty:true`；30 秒定时冲刷随即发出 `PUT {baseRevision:14, offset:2402176, mutationId:acb55c21-…}`，服务端最终变成 `offset 2402176 / revision 15`，外部的 `900000` 被本地覆盖——「本地优先」不只是提示语，确实回写到了服务。
- **跨重启不丢**：下一轮启动时 `getSyncState()` 读到的仍是 `pendingRemote:true`（`tmp-conflict6` 的 `SNAP_OPEN`），未决冲突不会因为关窗口而蒸发，重开仍会再问一次。两轮（`tmp-conflict5`、`tmp-conflict6`）弹窗与两条分支结果完全一致。
- 探针口径说明：渲染进程重载后 `window.fetch` 包装会被再装一层，同一条请求在计数日志里出现两次；以服务端最终 revision 只 +1 为准，真正落地的是一次。
- **最终产物复验（`tmp-conflict7.mjs` + `tmp-flush.mjs`）**：换到修完清空逻辑后重打包的那份产物再走一遍。停用态下六次右方向键把视图推到 `2405762`（第876章 这地方我要定了），`getSyncState()` 变 `dirty:true / baseRevision:15`，而阅读器侧 `/v1/` 计数是空数组——闸门在这份产物上照样生效；外部用 rev 15 抢先 PUT 到 `2400000`（→rev 16）后重载，弹窗复现（原文与按钮一字不差），点「确认」得到 `localOffset=baseOffset=2400000 / baseRevision:16 / dirty:false`、视图＝第874章 都跑不了，服务端仍是外部那次 rev 16，本地没盖上去。第二轮同样前置下点「取消」，本地 `2402176`（第875章）与 `dirty:true` 保留；那次运行只等到 18 秒就退出，所以当时服务端还停在 `900000/rev 17`——下一次启动（`tmp-flush.mjs`）读到的 `SNAP_OPEN` 是 `pendingRemote:true` 且开书即再弹一次窗，说明未决冲突确实跨进程存盘，点掉「取消」后 **20 秒内**（不是固定的 30 秒，取的是冲刷定时器的下一次触发）服务端变成 `offset 2402176 / revision 18 / mutationId 3899fae4-…`，外部的 `900000` 被本地覆盖，队列也转为 `dirty:false`。

**桌面清空数据真实执行（重打包产物 `app.asar` 05:59:43Z）**：`tmp-cleardata.mjs` 用全新临时档案启动 `dist/win-unpacked/Koodo Reader.exe`，把 `storageLocation` 指到参考库的一份副本 `tmp-clear-lib`，打开书后从数据页点「清除所有数据」，弹出的 vex 输入框逐字为：`以下文件夹将被永久删除:` / `书库: C:/Project/Yuedu/koodo-reader/tmp-clear-lib` / `听书缓存: C:\Project\Yuedu\koodo-reader\tmp-clear-userdata\uploads\tts` / `应用偏好设置: C:\Project\Yuedu\koodo-reader\tmp-clear-userdata` / `以链接方式导入的图书只会从书库中移除，原文件仍保留在磁盘上。` / `请键入 'CLEAR' 以确认`，按钮「确认／取消」（`tmp-cleardata-prompt.png`）——列出的正是被删的目录，且没有泄漏参考库路径（`PROMPT_LEAKS_REAL_LIBRARY false`）。为把“不误删”变成可核对的断言，事前在默认目录 `<档案>/uploads/data` 预埋 `marker-default.txt`、在档案根预埋 211 字节的 `txt-sync-progress.json`；输入 `CLEAR` 确认并等 25 秒后：`THROWAWAY_LIB_DELETED true`、`DEFAULT_LIB_INTACT {dir:true,marker:true}`、`PREFS_AND_PROGRESS {profile:true,configJson:'{ "appSkin": "system" }',progressStore:false,ttsDir:false}`，再过 20 秒（应用已自行重开）进度文件仍未复现（`PROGRESS_STORE_AFTER_REOPEN {exists:false}`），`localStorage` 只剩 10 个键、路由 `#/manager/empty`、书架 0 本。参考库这一侧：目录仍在，逐文件核对为 36 个条目、正文 `1798042265411.txt` 仍是 15,349,069 字节、30 个快照、5 个库打开只读后行数不变（`books=1`，`bookmarks/notes/words/plugins` 均 0）——跑测前后唯一的差值是 SQLite 的 `-wal`/`-shm` 边车被检查点并删除（40→36 个文件）。对照实验同样重要：第一次跑的时候命中的是**修复前的旧打包产物**，它删掉的是默认目录而留下了对话框写的自定义书库，即 V5 §7.1 描述的事故；因此“产物必须与源码同步”也算这轮验收的一条。

**桌面删除入口与回收站隔离实测**：跑测用的还是隔离副本——书库 `tmp-boundary-lib`（`C:/Project/koodo-reader/.dev-userdata/uploads/data` 的拷贝，1 本 TXT、原文件 15,349,069 字节）、档案 `tmp-boundary-userdata`，参考库全程没被写过。三份脚本依次是 `tmp-boundary.mjs`（边界预览＋回收站隔离）、`tmp-boundary2.mjs`（KOReader 拒绝＋删除对话框两种形态）、`tmp-boundary3.mjs`（真的按下「删除」，并在修复后用第三份产物重跑）。

- **边界预览**：数据页两行按钮逐字弹出「净化将为 1 本图书写入 .cleaned.txt 副本；原文件与图书记录保持不变。已排除 0 条记录。」和「要在本地网络共享 1 本 TXT 图书吗？已排除 0 条记录。」（按钮都是「确认／取消」），两次都只点「取消」，所以局域网端口没有真的开起来、磁盘上也没有出现 `.cleaned.txt`。
- **回收站隔离**：先按产品路径把唯一这本书移进回收站（`deletedBooks` 变成该 key、书架转 `#/manager/empty`、回收站页 `covers:1` 仍列着它），再回数据页——「净化书库 TXT」不再弹确认框，只 toast「没有可共享的 TXT 书籍」；「局域网传书」同样只 toast，原文是「书库中没有可共享的 TXT 图书（已排除 1 项）」，若那本仍在选中集里则变成带理由的「所选图书都无法共享（已排除 1 项：1 回收站）」，理由串来自 `lanTransfer.ts` 的 `REASON_KEYS`→`describeRejections` 逐条计数。全程 `tmp-boundary-lib/book` 只有 1 个文件、字节数不变、零副本。第一轮（`tmp-boundary.mjs`）当时 UI 删除点不动，隔离是靠脚本写 `deletedBooks` 镜像出来的，这条后来在修复后的产物上改用真实按钮重跑过。
- **新发现的缺陷（已修）**：`useAppStore.ts` 里 `handleDeleteDialog(mode, isDeleteAllBooksInTrash = true)` 与 `initialBook.isDeleteAllBooksInTrash = true` 让**书架**的「删除」也被套上回收站清空授权——实拍表现为对话框多出一个「确认清空整个回收站」勾选框、确认按钮不透明度只有 0.4，真实鼠标按下只得到 toast「请确认清空回收站」，也就是书架用户根本没法把书移入回收站；更危险的是勾上那个框会把同一个对话框翻成「清空所有图书」（标题、说明和「同时删除原始图书文件」选项、不透明度 1 都在 `tmp-boundary2` 的实拍里出现），等于一次点击可能把回收站里所有图书连正文一起删掉。修法是把两处默认都改成 `false`，只让回收站页的「全部删除」显式传 `handleDeleteDialog(true, true)`；`DeleteDialog` 本身按 `isOpenDeleteDialog` 条件挂载，所以每次打开 `useState` 都从未勾选开始，授权不会被上一次沿用。
- **修复复验（第三份产物 `app.asar` 07:12:09Z）**：包内按字节搜到 `isDeleteAllBooksInTrash:!1`；书架「删除」对话框不再出现回收站勾选框（options 只剩「将图书以及图书的书签，笔记，高亮移至回收站」），确认按钮不透明度回到 1，按下后 `deletedBooks` 立即写入该 key、书架归零、原文件 15,349,069 字节完好。
- **顺带修的文案缺口**：清空回收站那句说明串在 `en.json` 和 `zh-CN.json` 里都没有条目，中文界面直接漏出英文原句（实拍 `This action will permanently delete all books in the recycle bin, together with their notes, bookmarks and digests`），两份词典各补 1 键后顶层键数同为 1356；另写了一次针对性核对（`tmp-i18n-v5.cjs`，只扫 V5 改动面的 5 个文件），113 个 `t()`／`<Trans>` 字面串在双语里全部命中。
- **这一层仍未覆盖**：真机上的彻底删除没有执行（回收站确认框只观察到形态，点了取消）；`isDeleteAllBooksInTrash` 的新默认值没有单元测试——`vitest` 是 `node` 环境，`useAppStore` 一导就会拉起 localforage 与 `react-device-detect`，所以这条只有打包产物实拍支撑。

**切换书库与重启落库实测（`tmp-switch.mjs`、`tmp-switch2.mjs`，均跑在 `app.asar` 07:12:09Z 产物上，档案与书库全为一次性副本）**：
- 队列真的脏：把 A（`tmp-switch-libA`，参考库副本）设为当前库后双击进阅读器，三次翻页经 `__yueduTxtDebug` 写出 `localOffset=1056`、`localSeq=4`、`dirty:true`、`contentHash=ec2d4fef…539c5`、`totalLength=4822106`；把服务配成不存在的 `http://127.0.0.1:8787` 后 `syncBook()` 返回 `{"status":"retry"}`，条目落下 `lastError:"network"` 与 `retryAt`，命名空间键就是 `yuedu.txtSync.state.C:\Project\Yuedu\koodo-reader\tmp-switch-libA`。
- 隔离复验（`tmp-switch`）：这台机器上 `window.electronAPI` 由 contextBridge 暴露、`invoke` 不可改写（探针返回 `not-stubbable`），所以那一轮改用「写 `storageLocation` 再重启」完成换库；重启两次后应用停在 B，A 的脏条目整串保持 `localOffset=1056/localSeq=4` 仅 `retryAt` 推进，`yuedu.txtSync.state.…tmp-switch-libB` 这个键从头到尾不存在——旧库待发队列没有被灌进新库。
- 真实换库入口（`tmp-switch2`）：原生选目录框在 Electron 主进程侧被替身应答（只替掉人点的目录选择框），渲染进程仍是真实点击数据页「切换书库」行的「选择」，`select-path` IPC、`changeLibrary`、目标库 `config/config.json` 合并、`applyTxtSyncPolicy`、队列暂停与跳转全部照跑；toast「切换成功」，`storageLocation` 变 B 且注入的 `yueduHarnessMarker=LIBRARY_B` 出现在渲染进程，证明新库配置确实是从磁盘读进来的。
- 重启持久性：切到 B 后退出重开仍落在 B，再真实切回 A、二次退出重开落在 A；两轮结束时 A 的 `book/1797954541702.txt` 仍是 15,349,069 字节、文件清单不变，参考库 `.dev-userdata/uploads/data` 也未被碰，说明「切换书库」确实只改打开哪个目录，不搬运也不删除文件。
- 这一层没做到的：`tmp-switch2` 里双击没再唤出阅读器窗口（同一档案第二次冷启动的时序），所以真实 UI 换库那一轮没有自带脏队列，脏队列证据来自 `tmp-switch` 那一轮；「请求已经发出、回执在换库之后才到」的丢弃只在单元测试里成立（`txtProgressSync.test.ts` 的 upload／pull／preview 三项），要真机复现得有一个故意延迟的服务端，本轮没有搭。

**换库吞下本机身份的复现与复验（`tmp-switch3.mjs`，一次性副本 `tmp-switch3-libA`／`tmp-switch3-libB`，档案 `tmp-switch3-userdata`）**：
- 造一个来历不明的库：A 是参考库副本，先在真实应用里翻页把队列弄脏（`localOffset=1056/localSeq=4`），并确认本机进度服务器是 `http://127.0.0.1:8787`＋`token=yuedu-local`＋`deviceId=windows`；B 只是 A 的一份拷贝再改 `config/config.json`，往里面加了 `yuedu.txtSync.config={"baseUrl":"http://127.0.0.1:9999","token":"hostile","deviceId":"borrowed-device"}`、一条 `yuedu.txtSync.state.C:\OtherLibrary` 队列和一个 `storageLocation":"C:\\Windows"`，另外放一个普通偏好键 `harnessPref=OK_PREF_TRAVELS` 作为对照——偏好本来就该随库走，只有身份类键不该走。
- 换库仍然是真实点击：主进程只替身应答目录选择框，渲染进程照旧走数据页「切换书库／选择」→ `select-path` → `changeLibrary` → 读目标库 `config/config.json` 合并 → `applyTxtSyncPolicy`。
- **修复前（第三份产物 `app.asar` 07:12:09Z）逐条命中缺陷**：`VERDICT {"landedOnB":false,"rejectedHostilePath":false,"serverKept":false,"serverHostile":true,"hostileQueueImported":true,"prefTravels":true}`——本机配置里的 `deviceId` 变成 `borrowed-device`、`baseUrl` 变成 `http://127.0.0.1:9999`，B 的 `C:\OtherLibrary` 队列被写进本机 `localStorage`，且 `storageLocation` 真被改成了 `C:\Windows`（`landedOnB:false` 就是应用被那个库骗到了没落在 B）。一个只是打开来看看的目录，改掉了这台机器的进度服务器身份。
- **修复后（第四份产物 `app.asar` 07:56:39Z）同一脚本同一夹具**：`{"landedOnB":true,"rejectedHostilePath":true,"serverKept":true,"serverHostile":false,"hostileQueueImported":false,"prefTravels":true}`——本机 `yuedu-local/windows@127.0.0.1:8787` 一字不变，敌意队列没有落进本机，`storageLocation` 保持 B，A 的脏条目仍在自己的命名空间键上（整串只有 `retryAt` 从 1798183642868 推进到 1798185525188，`localOffset/localSeq` 不动），而普通偏好键照导入。
- **包内调用点核对**（第四份 asar 按字节）：判定压缩成 `xs=n=>Hh.includes(n)||Uh.includes(n)||n.startsWith(ss)`，被三处循环用到——备份写出（`for(let o=0;o<i.length;o++){let r=i[o];xs(r)||s.getItem(r)&&(a[r]=s.getItem(r))}`）、快照恢复（`for(const d in h)xs(d)||s.setItem(d,h[d])`）、换库合并（`…readFileSync(path.join(T,"config","config.json"))…for(let me in ee)xs(me)||s.setItem(me,ee[me])`）。源码里另外两处合并循环（`restore.ts` 的 `restoreFromfilePath`、`restoreFromBrowser`）**没有进桌面包**，因为唯一引用它们的 `src/containers/settings/syncSetting/component.tsx` 在 V5 停用旧兜底路由后已无人 import，rollup 把整条链摇掉了（包内搜 `Skipping non-string config value`、`Old backup format detected`、`restoreFromfilePath` 全部为 0 次）；也就是说这两处守卫目前只是"源码正确"，真正的桌面恢复入口是数据页快照恢复那一处，已实测。这个死代码页面本身是下一轮瘦身的候选。

**Android 真机连接实测**：本轮确实连上了真机——经 `adb mdns services` 找到无线 TLS ADB（`192.168.5.3:46823`，vivo V2502DA），安装调试产物 `legado_app_3.26.122512.apk`（独立包名 `io.legado.app.debug`，与本机正式包共存，安装需使用者在手机弹窗上确认），冷启动进入 `io.legado.app.ui.main.MainActivity` 无崩溃；用 `run-as io.legado.app.debug` 改写默认偏好文件写入 `txtSyncBaseUrl=http://192.168.5.2:8787`、`txtSyncToken`、`txtSyncDeviceId=android` 并回读确认；推送 331,656 字节 40 章样本到 `/sdcard/Download` 后，`file://` 入口会先要存储权限（已 `pm grant android.permission.READ_EXTERNAL_STORAGE` 放行），改用 `content://media/external/file/1000031502` 时导入走通——`dumpsys activity` 出现以 `io.legado.app.ui.book.read.ReadBookActivity` 为栈底的任务 #465，即真机上「本地 TXT → 导入 → 打开阅读器」链路成立。到此只证明三件事：产物可安装可启动、偏好写入生效、TXT 导入能进入阅读器。**没有**证明的是设备侧请求：阅读器打开后手机被使用者放下，`mWakefulness=Asleep` 且 `isKeyguardShowing=true`，上滑不能解锁（设了密码），本轮不绕过锁屏，所以「开关打开时设备发出 PUT」与「开关关闭时零请求」两组真机数据都没拿到；本机参考服务 `progress` 表（`norm_version, book_id, offset_units, total_units, revision, device_id, mutation_id, updated_at`）整轮保持 **0 行**，而用于计数请求的转发探针是 13:11 才挂上的，早于它的打开请求无法追溯。续测环境已就位：真实服务在 `127.0.0.1:8788`（测试库 `%LOCALAPPDATA%/Temp/yuedu-phone-test.db`），解锁手机后只要重启转发探针（`python %LOCALAPPDATA%/Temp/yuedu_tap.py %LOCALAPPDATA%/Temp/yuedu_tap.log`，绑定 `0.0.0.0:8787`，手机偏好不用改），再走四步：重发同一 `content://` 意图进阅读器 → 翻两页退出（期望探针日志出现 PUT、服务多出 `device_id='android'` 的行）→ 写 `txtSyncEnabled=false` 重复（期望日志零行、本地待发队列保留）→ 备份配置与「发现电脑进度服务」确认框。

**仍未完成**：Android 真机回归（设备已连接、产物已安装、导入已能进阅读器，只差解锁手机后前台约一分钟走完翻页／开关关闭／备份／服务发现四步，设备侧 `txtSync*` 偏好是否仍在也待回读确认）、在途回执跨换库只验到一半（打包产物上已确认"延迟 7 秒的回执落在换库之后也不会新建／写入新库命名空间、旧库队列条目原样保留"，但延迟夹具对 GET 一律回 404，所以"一条**成功**的远端记录在换库后被丢弃"这条分支仍只有单元测试加源码推断）、回收站里“彻底删除”连正文一并删掉的真机执行（本轮只观察到对话框形态并点了取消）、两端正式 HTTPS 部署、V5 设计中的防剧透搜索、人物回忆、清洗换版与会话统计，以及本轮为跑实测留下的临时产物清理（`tmp-*.mjs`、`tmp-i18n-*.cjs`、`tmp-*-result*.txt`、`tmp-*.png`、`tmp-build*.log`、`tmp-conflict-userdata/`、`tmp-clear-userdata/`、`tmp-clear-lib/`、`tmp-boundary-lib/`、`tmp-boundary-userdata/`、`tmp-switch-libA/`、`tmp-switch-libB/`、`tmp-switch-userdata/`、`tmp-switch-userdata2/`、`tmp-switch3.mjs`、`tmp-switch3-before.txt`、`tmp-switch3-after.txt`、`tmp-switch3-libA/`、`tmp-switch3-libB/`、`tmp-switch3-userdata/`、`tmp-verify-asar.cjs`、`tmp-inflight.mjs`、`tmp-stall-server.cjs`、`tmp-inflight-result.txt`、`tmp-stall.log`、`tmp-gradle-rerun.log`、`tmp-gradle-core-rerun.log`、`tmp-inflight-libA/`、`tmp-inflight-libB/`、`tmp-inflight-userdata/`，还有 `%TEMP%` 下的手机转发探针与 `yuedu-phone-test.db`、手机上的 `io.legado.app.debug` 调试包与 `/sdcard/Download/yuedu_regression.txt`——卸载调试包需使用者点头）。
