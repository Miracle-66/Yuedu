# Yuedu V5｜设置、书库与上云路径审查

2026-12-25 · [审查提交 7945b13](https://github.com/Miracle-66/Yuedu/tree/7945b13be3e937966df56376c46a6da9622c556e) · [上一轮：阅读性能和架构](/read/v4)

**先保护书。** 暂时关掉 Windows「禁用回收站功能」「永久删除图书时删除图书原始文件」，不要批量净化。Android 暂不用「使用云端更新」覆盖整库。下文给出复现、当前行为、改造位置和验收条件；没有改产品源码。

[下载带截图的离线 HTML](/download/reader-sync-v5.html) · [下载 Markdown 清单](/download/reader-sync-v5.md)

## 1. 现场：三个已复现的问题

**范围**：审查当前分支里保留的 Koodo 和 Legado 逻辑，不把它们推定为未修改的上游原版。Vite 启动原设置组件，Chromium 用桌面分支、简体中文、原样式、原 Zustand 与配置 API 逐页点击。Electron IPC、文件、数据库、硬件能力用隔离替身，阻止外部资源请求。以下“写入、删除”指截获的调用，不是实际磁盘数据损失。未跑完整 Windows 安装包；Android 无 SDK、模拟器及真机，按 XML、菜单、Kotlin 调用点静态核对。没有逐个执行所有开关、插件、云端或系统操作。压缩库内部未审。

### P0 说只从书架移除，实际请求永久删除

1. 测试库有正常书 active，另一本 trash 已在回收站。通用设置里开启“禁用回收站功能”和“永久删除图书时删除图书原始文件”，保持“直接删除从书架中移除的图书”关闭。测试实际点击了两个开关。
2. 在自定义书架模式挂载原删除对话框，选 active。显示“仅从此书架中删除本书，原图书不受影响”。
3. 点删除，拦截到数据库删除 active、trash 两条，以及两个原始路径的 unlink 请求。旧回收站内容也被带上了。没有打开“删除原始文件”时，不应推断一定删外部原件，但永久清理书库记录的分支仍在。

[删除确认框（在线截图）](https://c9fa2f-sandbox-session6358ea4d29004ea4a1-8879.agent.alibaba-inc.com/v5/tab-14.png)

证据：桌面 `src/components/dialogs/deleteDialog/component.tsx:271,303,338`。文案只判断书架模式和移除选项，执行还要求回收站启用；否则先加入删除列表，再调 `deleteAllBookInTrash:190`，`:139` 可删除原件。**修复**：先生成同一个 DeletePlan 给弹窗与执行器；优先判断“只移出分组”，永不受回收站影响。永久删除只处理选中 ID；清空回收站必须独立确认。外部原件默认永不删除，上次偏好不能代替本次确认。

### P0 回收站里的书也参加传书和净化

`src/store/useAppStore.ts:569` 的正常书架根据 deletedBooks 排除回收站；`src/containers/settings/dataSetting/component.tsx:383,533` 直接读 books 表。测试确认 deletedBooks 只有 trash，点“局域网传书”后 IPC 参数含 active 和 trash；点“净化书库 TXT”并确认后，写入目标也是两本。传书测试证明了候选清单问题，不代表手机实际下载了它们。

**修复**：让原书库提供 `listActiveBooks(purpose)`。全库操作排除回收站、临时打开、集合占位、失效文件；传书可读取获准的引用文件，净化只写新副本。不要直接使用 UI 当前分页或只含 key 的数组。先预览清单和排除原因，再操作；开始前复查版本和删除状态。

### P1 打开页面改变服务，旧路由显示错页

在测试环境预置手动 HTTPS 配置，模拟电脑服务已运行。仅切回“数据”，地址从 `https://example.invalid` 变成 `http://127.0.0.1:8787`，设备 ID 也改为 windows。`dataSetting/component.tsx:156-168` 在读服务状态的回调里写配置，非用户主动选择。启动入口 `src/index.tsx:33-45` 也会配置。停止本地服务不等于恢复公网配置。

另一次直接调用原 `handleSettingMode('sync')`，标题“同步和备份”，正文却是插件市场。`src/components/dialogs/settingDialog/component.tsx:65-100,188-224` 保留了旧标题但没有 sync 内容分支，默认回落到 PluginSetting。dict 同样缺少正文分支；account 仍可被程序打开。无效路由应回到明确的功能说明，不应借用插件页。

[旧同步路由实际落到插件市场（在线截图）](https://c9fa2f-sandbox-session6358ea4d29004ea4a1-8879.agent.alibaba-inc.com/v5/tab-13.png)

## 2. 你记得的同步教程还在吗

有两处容易混淆。**实际可见的是“切换书库”下面关于 Syncthing 的指引**，它让用户在添加数据源时选择本地文件夹，但侧栏已经没有这个设置。另一处字面名为“如何跨设备同步图书库”的旧教程写在 `syncSetting/component.tsx:1292`，当前设置对话框没有挂载它。不能仅凭翻译文件判定旧教程仍可点击。

[数据页首屏（在线截图）](https://c9fa2f-sandbox-session6358ea4d29004ea4a1-8879.agent.alibaba-inc.com/v5/tab-1.png)

实际首屏第一行是 KOReader，第二行是开一台电脑服务器，第三行才是自建进度客户端，然后是可改写整库文件的净化，再往后又是传书。没有显示当前生效的服务、可用范围和上次同步结果。左侧点“数据”右侧标题却是“设置”，原因是标题 switch 漏了 data。并非用户没看懂教程，而是页面没有给出足够信息。

[切换书库下的旧 Syncthing 指引（在线截图）](https://c9fa2f-sandbox-session6358ea4d29004ea4a1-8879.agent.alibaba-inc.com/v5/tab-15.png)

建议删旧引导，改成：“仅切换本机书库，不会把书传到手机。移动当前书库请使用迁移。”进度页只显示一个当前服务，注明“互联网可用”或“需电脑开机且同网”。状态来自实测连接，不从地址形式猜测。

## 3. 双端上云路径：哪些还会跑

桌面路径以 `koodo-reader/src/` 为根，D 代表 `containers/settings/dataSetting/component.tsx`。安卓以 `legado/app/src/main/java/io/legado/app/` 为根。以下“保留”是产品建议，不代表测试通过。

|Windows 路径|当前状态与证据|应如何处理|
|---|---|---|
|官方 Koodo Sync、网盘整库同步|`containers/header/component.tsx:502` 初始化关闭并清 defaultSyncOption。`:112,354,609` 还保留定时器、对比和注册。无默认源会短路，并非已证明后台仍定期上传。|本地构建不注册旧任务；升级记录一次迁移结果，不能每次渲染靠清配置维持。|
|旧同步配置页|`constants/settingList.tsx:142` 仍有禁自动同步、自动下载、冲突保本地、隐藏进度条。不是 TXT 策略。|旧配置只读迁移，不搬到 TXT。清理失效路由、提示和旧帮助，再删页面。|
|从云端导入|`components/importLocal/component.tsx:1104,1422`、`dialogs/importDialog/component.tsx:83,94,416` 无数据源会引去 sync；`koodo-reader/main.js:1319-1392` 仍有上传、下载、列目录等 IPC。|本地版隐藏云导入；OPDS、URL 作为独立可选导入，不冒充续读。IPC 存在不代表已经上传。|
|KOReader|`header:231,717` 顶栏只走此协议；关闭时无反馈。`containers/viewer/component.tsx:865` 开关开启且有 xpath 会跳过 TXT offset 恢复。|这是实际优先级冲突，不只重名。TXT 只允许一个进度提供者；不使用 KOReader 就取消顶栏及恢复分支对它的依赖。|
|一键同步服务|D:452、`index.tsx:33`，固定端口，重配客户端并可能初始化整张队列表。|改称“在此电脑运行局域网进度服务”，放实验项。运行服务不自动切换客户端。|
|TXT 进度同步|D:336,437、`utils/reader/txtProgressSync.ts:246,658,738`。未配置和空队列均可能得到空结果；有基线的干净书不用 GET。|拆开“检查远端”和“补传本机”；主按钮执行一次双向核对，显示已查询、跳过、失败。|
|局域网传书|D:383、主进程 main.js:2257，最多 200 项，检查路径与后缀。`scripts/lanServer.js:17,75` 批量同步读取文件生成清单。|从书库多选发起；清单分批，在工作线程生成。不能为了配对就读整库。|
|笔记、生词外部同步|`constants/settingList.tsx:137,140` 两个列表为空。D:103,592 仍有状态和配置函数。|从本地构建裁掉空 UI 和无用初始化；保留本地导出。不能因状态名存在断言仍外发。|
|自动快照、换库|`utils/file/backup.ts:97`、`file/configUtil.ts:520`、D:810。快照是数据库和配置，不是正文备份。换库读 config.json 并生成旧同步记录。|明确快照范围；活动队列、设备和凭据不随快照重放。换库先停止旧任务。|

|Android 路径|当前状态与证据|应如何处理|
|---|---|---|
|WebDAV 进度|`App.kt:123` 启动全库下载；`help/AppWebDav.kt:242-339` 按书名和作者找记录，直接改章号位置。需有效授权；默认进度开关 true 不等于已联网。|过滤使用新协议的 TXT，保留其他格式。循环中两处裸 return 遇无记录或旧记录会提前退出整个函数，应逐书跳过，并测试首书无记录、第二本有更新。|
|阅读器旧同步入口|`ui/book/read/ReadBookActivity.kt:354,367,382,456,606,1672`，包括返回前台、暂停、菜单拉取/覆盖、延迟任务；`ui/book/read/page/ReadView.kt:455` 触摸动作 12 也能触发。|菜单显示看 WebDAV 就绪，执行还看开关；不要只隐藏设置。所有入口查同一个提供者，禁用时解释原因。|
|Web 服务|`ui/main/my/MyFragment.kt:133`、`api/controller/BookController.kt:253`。网页端可按书名作者写章位置并走 WebDAV；阅读页返回时可接受 webBookProgress。|单独命名“网页管理书库”。TXT 进度写入也要经会话校验，不要把 Web 服务误认为 TXT 服务或收书。|
|WebDAV 整体备份|`help/storage/Backup.kt:108,140,184,249` 备份书架、配置等，本机复制后另尝试 WebDAV 上传。上传失败可写日志而不影响本地结果。|明确显示两个目的地的成功与失败；仅关闭 WebDAV 进度不等于关闭备份。|
|备份恢复对新协议的影响|`BackupConfig.kt:53,110` 忽略旧设备名但未列 TXT 档案键；`Restore.kt:117,247` 可回写同 URL 的书及偏好。`data/entities/Book.kt:123,475` 的 readConfig 含 txtSyncState。|默认排除设备标识、服务凭据与进行中的队列；恢复后保留可信位置、重新核对远端。应以虚拟档案做一次备份还原验收，未读取真实备份。|
|远程书库|`ui/book/import/remote/RemoteBookViewModel.kt:101-142` 可用自选服务或默认 WebDAV；`model/localBook/LocalBook.kt:79,488` 本地流失败且有远端来源时可同步等待下载。|本地书、远端缓存、压缩包成员分开标记。普通本地 TXT 不能仅凭此推断一定联网。|
|导出正文到 WebDAV|`ui/book/cache/CacheActivity.kt:149,209` 的独立开关 `webDavCacheBackup`，`service/ExportBookService.kt:266,373,830` 在导出后可上传正文。|与“正文仅局域网”的目标直接冲突。个人版停用该出口，旧偏好也不能绕过策略。|
|自动连接电脑同步|`ui/config/OtherConfigFragment.kt:93,332`，`model/ReadBook.kt:1120-1159`。开启时可发现、写配置并同步整库；关闭只关发现，地址和令牌仍在时保存仍可触发同步。|单独提供真正的“关闭进度同步”；发现成功只展示候选，选择服务需确认。|
|书架、单书和自动补传|`ReadBook.kt:1311,1414,1435,1592`，`BaseBookshelfFragment.kt:291-404`。下拉能写，设置拉取可退到最近一本，自检确认后重新扫库。|刷新只读；单书操作带书 ID；批量应用绑定预览版本。旧、新触发器不得各发一套请求。|
|局域网收书|Core 的 `TxtLanClient.kt:48,62,79` 有接口，但 App 未找到接收调用。|接现有导入器，绝不新增第三个书架。WebDAV 远程书库不等于此客户端。|

## 4. 书库生命周期：复用什么，修什么

|阶段|Koodo 现有行为|Legado 现有行为|整合规则|
|---|---|---|---|
|找书|`utils/common.ts:2562` 自动扫描同路径或同大小直接跳过；`components/importLocal:445` 手动导入走 MD5、重复书和回收站判断。|`ui/book/import/local/ImportBook.kt:8` 用文件名标记已在架，`BookDao.kt:164` 按 originName 或来源尾部判断；`LocalBook.kt:241` 真正入库却按 URI。|同大小不是同书，同名不是同版。大小只缩小候选集，字节身份用于传输去重，标准正文身份用于匹配进度，保留本地 key/URI。|
|打开与导入|`importLocal:275-341` 全局引用导入对 TXT 被强制关闭；外部直接打开还可不入库。`bookUtil.ts:211` 先找托管文件，找不到时回退原路径。|`LocalBook.kt:241-271` 同 URI 重导清缓存和目录，`latestChapterTime=0`；同路径不代表内容没换。|入库后再登记索引；临时打开不进整库任务；找不到副本时不能把只读回退路径拿来写。|
|阅读与规则|`utils/common.ts:1808,1830`、`viewer:594`、`importLocal:828` 已有展示规则、解析器，新净化另写文件。|`model/localBook/TextFile.kt:597` 原有目录规则；`help/book/ContentProcessor.kt:66,92` 原有标题/正文替换。|复用原规则编辑、作用域及阅读排版。统一交换规则样例与预期结果；不把 JS 正则直接当 Kotlin 正则。显示处理不改身份，永久校正另存新版并迁移。|
|保存与换版|D:533-578 只更新 size、charset 并写 UTF-8，未在此更新原导入 MD5、标准位置或清理旧索引。|`ReadBook.kt:1019` 页面片段反查原文，替换后可能找不到；旧进度仍可能留在 readConfig。|从展示位置映射回标准坐标，未解析不写 0。换版产生新 edition，迁移失败保留旧书与待确认位置。|
|删除与恢复|`deleteDialog:156-175` 删除原位置 recordLocation、书签等；新队列是 localStorage 的 `yuedu.txtSync.state`，未见逐书清理。|`ui/book/manage/BookshelfManageViewModel.kt:55` 先删库，`LocalBook.kt:387` 再按选项清文件，失败可能不反馈。|移出分组不删书；入回收站暂停上传；恢复复查内容；永久删除取消旧任务，远端记录不联删。原件删除单独列路径及结果。|
|搬家与换库|`utils/file/common.ts:26-98` 迁移覆盖复制后清空旧目录，切换仅检查 config 名称。D:810 换库，新队列没有 libraryId 分区。|书架恢复按 URL 插入或覆盖，目录权限及设备标识不一定可移植。|先校验目标、保留可回滚快照，再切库。旧任务取消并校验 libraryId；重绑 URI 不能当成删除远端书。|

**优先复用已有数据，而非再做一套管理库**：Windows 继续以原数据库、deletedBooks、shelfList、recordLocation 为基础；Android 用 Room Book、BookChapter、原生章位置。新表只记正文身份、映射、服务基线与待提交项。`libraryId + localBookId` 区分不同书库，`profileId + editionKey` 隔离服务，`sessionId + localSeq` 防止旧回调抢页。切服务不要沿用上一个服务的 revision。

## 5. Windows 逐页处置表

以下取自 13 个实际打开的侧栏页。项目名按现场顺序列出。列出的建议是针对个人双端 TXT 用途，并非声称这些原功能全部有错。插件条目、字体和背景资源不算独立系统开关。

### 通用 · 901 / 444 px

内容高度 / 可视高度，空白测试配置。

<details><summary>查看通用首屏与可见文字</summary>

[通用（在线截图）](https://c9fa2f-sandbox-session6358ea4d29004ea4a1-8879.agent.alibaba-inc.com/v5/tab-0.png)

<pre>禁用回收站功能

删除的图书会被永久删除，而不是移动到回收站

隐藏添加到书架的图书

当把图书添加到书架后，该图书就不会展示在主页书架中

直接删除从书架中移除的图书

在书架中执行删除操作时，不仅会从书架删除，还会直接将其删除到回收站

阻止电脑进入休眠模式

Koodo运行时，电脑不会进入休眠模式

窗口始终置顶

自动最大化主窗口

启动时自动最大化主窗口

开机自启动

关闭时最小化到托盘

关闭窗口时，应用将最小化到系统托盘，而不是退出

打开图书但不添加到书库

当您使用Koodo打开文件夹中的图书时，图书不会被添加到书库中

自动预缓存导入的图书

预缓存图书以提升图书打开速度，Koodo会在导入图书之后，自动生成图书缓存并存入书库

导出图书时使用原始文件名

关闭 AI 功能

使用文件名作为书名

导入图书时自动使用 AI 识别书名和作者

导入图书时，如果未能从图书元数据中解析出书名，将使用 AI 识别书名和作者

关闭更新提醒

永久删除图书时删除图书原始文件

使用内置浏览器打开链接

以引用的方式导入图书

打开图书时直接在原始路径打开图书，不会把图书再复制到图书库中

重置主窗口位置
重置
语言
简体中文
繁體中文
繁體中文-澳門
English
Pусский
Español
Français
Português
فارسی
日本語
Türkçe
عربي
čeština
Deutsch
한국어
Polski
Română
แบบไทย
italiano
Nederlands
বাংলা
български
bahasa Indonesia
հայերեն
བོད་སྐད།
हिंदी
Magyar
Gaeilge
Svenska
Tagalog
Slovenščina
Srpski
Українська
தமிழ்
ελληνικά
አማርኛ
Dansk
Suomi
Interlingue
Português(PT)
Tiếng Việt
默认搜索引擎
Google
Baidu
Bing
DuckDuckGo
Yandex
Yahoo
Naver
Baidu Baike
Wikipedia
启动时自动切换书架
禁用</pre></details>

|序号|界面项目|处置建议|
|---|---|---|
|1|禁用回收站功能|改为删除时选择，严禁连带清空旧回收站|
|2|隐藏添加到书架的图书|改名为主页筛选，不影响传书和索引|
|3|直接删除从书架中移除的图书|拆成移出书架和从书库删除两条命令|
|4|阻止电脑进入休眠模式|保留到窗口与电源|
|5|窗口始终置顶|保留窗口组|
|6|自动最大化主窗口|保留窗口组|
|7|开机自启动|按需开启；不等于启动同步服务|
|8|关闭时最小化到托盘|说明退出与驻留的区别，不能靠托盘保证异地可用|
|9|打开图书但不添加到书库|保留临时阅读，标明不入库时的同步范围|
|10|自动预缓存导入的图书|只在可缓存格式显示；与 TXT 标准索引不同|
|11|导出图书时使用原始文件名|移至导出对话框|
|12|关闭 AI 功能|应同时约束模型入口和导入识别|
|13|使用文件名作为书名|是显示名选择，不是跨端身份|
|14|导入图书时自动使用 AI 识别书名和作者|importLocal:388 还要求 isAuthed；未登录时不执行，建议隐藏|
|15|关闭更新提醒|与关于页合并，核实自用版更新源|
|16|永久删除图书时删除图书原始文件|高风险，取消持久授权，改为逐次明确勾选|
|17|使用内置浏览器打开链接|外部链接偏好，移至高级|
|18|以引用的方式导入图书|importLocal:277 对 TXT 强制改为 false。明确只适用其他格式|
|19|重置主窗口位置|与阅读窗口重置并排|
|20|语言|保留|
|21|默认搜索引擎|移至选词搜索|
|22|启动时自动切换书架|保留，区别于切换数据库|

### 数据 · 919 / 444 px

内容高度 / 可视高度，空白测试配置。

<details><summary>查看数据首屏与可见文字</summary>

[数据（在线截图）](https://c9fa2f-sandbox-session6358ea4d29004ea4a1-8879.agent.alibaba-inc.com/v5/tab-1.png)

<pre>自动将阅读进度与 KOReader 同步

点击同步按钮，借助 KOReader 同步服务器在 Koodo Reader 和 KOReader 之间同步阅读进度

一键同步服务
启动

启动内置同步服务（固定端口 8787）并自动连接，电脑和手机都无需手填地址或令牌。

TXT 进度同步
配置
立即同步

通过自建 HTTPS 进度服务同步 TXT 阅读位置。

TXT 净化
配置规则
净化书库 TXT

按可编辑的正则规则净化书库中的 TXT 文件，去除广告、水印和重复章节标题，并保留 .bak 备份。

局域网传书
启动

通过一次性配对码在局域网共享 TXT 书籍。

更改存储位置
打开书籍目录
定位
选择

导入的书籍会自动保存到下方“书籍目录”中；更改位置时现有书籍会一并迁移到新目录，支持空目录或已有目录。

数据目录: D:/Library
书籍目录: D:/Library/book
切换书库
定位
选择

在多个书库中切换，原书库不受影响。如果您需要借助 Syncthing 等工具实现多端同步，请勿修改此设置，您需要在添加数据源时选择本地文件夹作为数据源。

D:/Library
从快照恢复
请选择

您每次打开 Koodo Reader，都会自动创建图书库的快照（不包含图书和封面）。您可以使用这些快照将图书库恢复到先前的状态。请注意，从快照恢复将覆盖您当前的数据

导出所有图书
导出
导出所有笔记
选择格式
CSV
Markdown
TXT
HTML
PDF
JSON
导出所有高亮
选择格式
CSV
Markdown
TXT
HTML
PDF
JSON
导出所有查词历史
选择格式
CSV
JSON
导入笔记、高亮和生词
选择

选择之前导出的 CSV 或 JSON 文件，将笔记、高亮和生词导入回书库

清理听书缓存
0 MB
清除

听书音频会缓存到本地，并在不同会话间复用。清理缓存仅释放磁盘空间，不影响任何数据

清理临时缓存
0 MB
清除

漫画解包文件、OCR 识别结果和全文翻译缓存会存储到本地，并在不同会话间复用。清理缓存仅释放磁盘空间，不影响任何数据

清除所有数据
0 MB
清除</pre></details>

|序号|界面项目|处置建议|
|---|---|---|
|1|自动将阅读进度与 KOReader 同步|旧协议，收至兼容或禁用；不能抢占 TXT 恢复|
|2|一键同步服务|本机服务，改名并与公网配置完全隔离|
|3|TXT 进度同步|保留唯一主入口；配置与立即检查分开，显示真实结果|
|4|TXT 净化|暂停原地净化，合并规则编辑，输出新版本|
|5|局域网传书|改到书库多选；只传文件|
|6|更改存储位置|迁移当前库，先校验目标和备份，不能覆盖已有库|
|7|切换书库|切换已有库，删掉失效 Syncthing 教程并隔离队列|
|8|从快照恢复|保留，明确不含原书及封面；恢复前自动留快照|
|9|导出所有图书|移到导出；排除回收站，确认范围|
|10|导出所有笔记|保留笔记导出|
|11|导出所有高亮|与笔记共用导出面板，不混数据类型|
|12|导出所有查词历史|未启用词典时隐藏，历史数据仍可导出|
|13|导入笔记、高亮和生词|保留导入，增加预览和重复项处理|
|14|清理听书缓存|移维护，说明不影响正文|
|15|清理临时缓存|移维护，按需查容量|
|16|清除所有数据|高风险，独立危险操作，列出要删除的库和文件|

### 阅读 · 444 / 444 px

内容高度 / 可视高度，空白测试配置。

<details><summary>查看阅读首屏与可见文字</summary>

[阅读（在线截图）](https://c9fa2f-sandbox-session6358ea4d29004ea4a1-8879.agent.alibaba-inc.com/v5/tab-2.png)

<pre>重置阅读窗口的位置
重置</pre></details>

|序号|界面项目|处置建议|
|---|---|---|
|1|重置阅读窗口的位置|只有这一行；并入通用窗口设置，真正的阅读参数仍在阅读器内|

### 快捷键 · 1530 / 444 px

内容高度 / 可视高度，空白测试配置。

<details><summary>查看快捷键首屏与可见文字</summary>

[快捷键（在线截图）](https://c9fa2f-sandbox-session6358ea4d29004ea4a1-8879.agent.alibaba-inc.com/v5/tab-3.png)

<pre>下一页阅读时翻到下一页
自定义
↓
→
Space
PageDown
上一页阅读时翻到上一页
自定义
↑
←
PageUp
上一章阅读时跳转到上一章
自定义
Ctrl + Alt + ←
下一章阅读时跳转到下一章
自定义
Ctrl + Alt + →
一键隐藏阅读器（老板键）快速隐藏阅读器窗口
自定义
Tab
切换摸鱼模式和普通模式在摸鱼模式和普通模式之间切换
自定义
F12
进入和退出全屏模式进入或退出全屏阅读
自定义
F11
退出阅读关闭阅读器或退出全屏
自定义
Esc
书中搜索打开书中搜索面板
自定义
Ctrl + F
打开左侧阅读面板打开或关闭左侧阅读面板
自定义
F6
打开右侧阅读面板打开或关闭右侧阅读面板
自定义
F7
创建书签在当前阅读位置添加书签
自定义
Ctrl + Shift + B
切换书签列表打开或关闭左侧阅读面板中的书签列表
自定义
Ctrl + Alt + B
切换笔记列表打开或关闭左侧阅读面板中的笔记列表
自定义
Ctrl + Alt + N
切换高亮列表打开或关闭左侧阅读面板中的高亮列表
自定义
Ctrl + Alt + H
切换目录面板打开或关闭左侧阅读面板中的目录
自定义
Ctrl + Alt + T
翻译选中文字翻译当前选中的文字
自定义
Ctrl + Shift + T
词典查询在词典中查询选中的文字
自定义
Ctrl + Shift + D
为选中文字记笔记为选中的文字创建笔记
自定义
Ctrl + Shift + N
高亮选中文字高亮当前选中的文字
自定义
Ctrl + Shift + H
朗读选中文字朗读当前选中的文字
自定义
Ctrl + Shift + R
搜索选中文字在书中搜索选中的文字
自定义
Ctrl + Shift + F
恢复默认快捷键
重置</pre></details>

|序号|界面项目|处置建议|
|---|---|---|
|1|下一页阅读时翻到下一页|保留，检测重复键及作用域|
|2|上一页阅读时翻到上一页|保留，检测重复键及作用域|
|3|上一章阅读时跳转到上一章|保留，检测重复键及作用域|
|4|下一章阅读时跳转到下一章|保留，检测重复键及作用域|
|5|一键隐藏阅读器（老板键）快速隐藏阅读器窗口|保留，检测重复键及作用域|
|6|切换摸鱼模式和普通模式在摸鱼模式和普通模式之间切换|保留，检测重复键及作用域|
|7|进入和退出全屏模式进入或退出全屏阅读|保留，检测重复键及作用域|
|8|退出阅读关闭阅读器或退出全屏|保留，检测重复键及作用域|
|9|书中搜索打开书中搜索面板|保留，检测重复键及作用域|
|10|打开左侧阅读面板打开或关闭左侧阅读面板|保留，检测重复键及作用域|
|11|打开右侧阅读面板打开或关闭右侧阅读面板|保留，检测重复键及作用域|
|12|创建书签在当前阅读位置添加书签|保留，检测重复键及作用域|
|13|切换书签列表打开或关闭左侧阅读面板中的书签列表|保留，检测重复键及作用域|
|14|切换笔记列表打开或关闭左侧阅读面板中的笔记列表|保留，检测重复键及作用域|
|15|切换高亮列表打开或关闭左侧阅读面板中的高亮列表|保留，检测重复键及作用域|
|16|切换目录面板打开或关闭左侧阅读面板中的目录|保留，检测重复键及作用域|
|17|翻译选中文字翻译当前选中的文字|扩展禁用时同步停用绑定|
|18|词典查询在词典中查询选中的文字|扩展禁用时同步停用绑定|
|19|为选中文字记笔记为选中的文字创建笔记|保留，检测重复键及作用域|
|20|高亮选中文字高亮当前选中的文字|保留，检测重复键及作用域|
|21|朗读选中文字朗读当前选中的文字|扩展禁用时同步停用绑定|
|22|搜索选中文字在书中搜索选中的文字|保留，检测重复键及作用域|
|23|恢复默认快捷键|保留，检测重复键及作用域|

### 外观 · 753 / 444 px

内容高度 / 可视高度，空白测试配置。

<details><summary>查看外观首屏与可见文字</summary>

[外观（在线截图）](https://c9fa2f-sandbox-session6358ea4d29004ea4a1-8879.agent.alibaba-inc.com/v5/tab-4.png)

<pre>不使用 PDF 首页作为封面

不裁剪图书封面

显示每个书架中的图书数量

启用仿真封面

在书籍封面上显示仿真书脊和阴影，让书籍看起来像实体书

系统字体
内置字体
选择主题色
默认
碧落
苍翠
胭脂
紫苑
橘黄
芙蓉
流金
幽兰
霁蓝
烟岚
自定义
听书高亮样式

自定义听书时朗读文字的高亮样式

Aa
背景高亮
Aa
下划线
Aa
删除线
Aa
波浪线
搜索高亮样式

自定义书中搜索文字的高亮样式

Aa
背景高亮
Aa
下划线
Aa
删除线
Aa
波浪线
外观
追随系统
白天模式
黑夜模式
自定义应用样式

使用 CSS 自定义整个应用的外观</pre></details>

|序号|界面项目|处置建议|
|---|---|---|
|1|不使用 PDF 首页作为封面|个人 TXT 模式隐藏 PDF 专项|
|2|不裁剪图书封面|保留到书架外观|
|3|显示每个书架中的图书数量|保留到书架外观|
|4|启用仿真封面|可选；先量大量封面滚动开销|
|5|系统字体|界面字体与正文字体分开命名|
|6|选择主题色|保留主题色|
|7|听书高亮样式|未启用朗读时收起|
|8|搜索高亮样式|保留搜索高亮|
|9|外观|保留昼夜切换|
|10|自定义应用样式|高级选项，保留重置入口|

### 更多设置 · 444 / 444 px

内容高度 / 可视高度，空白测试配置。

<details><summary>查看更多设置首屏与可见文字</summary>

[更多设置（在线截图）](https://c9fa2f-sandbox-session6358ea4d29004ea4a1-8879.agent.alibaba-inc.com/v5/tab-5.png)

<pre>启用软件保护

启用后，应用程序每次启动都需要身份验证

网络代理

通过代理路由所有网络请求</pre></details>

|序号|界面项目|处置建议|
|---|---|---|
|1|启用软件保护|保留到本机与隐私|
|2|网络代理|仅在需要网络扩展时展开，需测各协议实际是否经过代理|

### 关于 · 444 / 444 px

内容高度 / 可视高度，空白测试配置。

<details><summary>查看关于首屏与可见文字</summary>

[关于（在线截图）](https://c9fa2f-sandbox-session6358ea4d29004ea4a1-8879.agent.alibaba-inc.com/v5/tab-6.png)

<pre>当前版本
2.5.1
检查更新
更新日志
访问
选择更新类型
请选择
开发版
稳定版
获取调试日志
定位
打开控制台
查看
快捷键
访问</pre></details>

|序号|界面项目|处置建议|
|---|---|---|
|1|当前版本|显示本地构建版本并校验更新渠道|
|2|更新日志|保留本分支日志|
|3|选择更新类型|自用版确认不会覆盖定制后再启用|
|4|获取调试日志|移到诊断|
|5|打开控制台|仅开发模式|
|6|快捷键|与快捷键页重复，改成内部跳转|

### 插件 · 3253 / 444 px

内容高度 / 可视高度，空白测试配置。以下包括市场列表，不等于安装数。

<details><summary>查看插件首屏与可见文字</summary>

[插件（在线截图）](https://c9fa2f-sandbox-session6358ea4d29004ea4a1-8879.agent.alibaba-inc.com/v5/tab-7.png)

<pre>已安装
官方翻译
官方词典
官方辅助
官方语音
插件市场
翻译
词典
语音
OCR
Pot 翻译
详细信息
安装
LibreTranslate
详细信息
安装
Ollama 翻译
详细信息
安装
Google 翻译
详细信息
安装
必应翻译
详细信息
安装
百度翻译
详细信息
安装
Deepl 翻译 (API Key)
详细信息
安装
Azure 翻译 (API Key)
详细信息
安装
Amazon 翻译 (API Key)
详细信息
安装
火山翻译 (API Key)
详细信息
安装
彩云翻译 (API Key)
详细信息
安装
谷歌翻译 (API Key)
详细信息
安装
小牛翻译 (API Key)
详细信息
安装
腾讯翻译 (API Key)
详细信息
安装
有道翻译 (通用版 - API Key)
详细信息
安装
有道翻译 (大模型版 - API Key)
详细信息
安装
阿里云翻译 (API Key)
详细信息
安装
百度翻译 (通用版 - API Key)
详细信息
安装
百度翻译 (大模型版 - API Key)
详细信息
安装
Yandex 翻译
详细信息
安装
Reverso 翻译
详细信息
安装
搜狗翻译
详细信息
安装
360 翻译
详细信息
安装
腾讯交互翻译
详细信息
安装
Wikipedia
详细信息
安装
Free Dictionary API
详细信息
安装
Wiktionary
详细信息
安装
剑桥词典
详细信息
安装
有道词典
详细信息
安装
必应词典
详细信息
安装
欧路词典
详细信息
安装
西语助手
详细信息
安装
法语助手
详细信息
安装
德语助手
详细信息
安装
Merriam-Webster 词典
详细信息
安装
百度百科
详细信息
安装
Google 词典
详细信息
安装
Jisho-日语词典
详细信息
安装
柯林斯词典
详细信息
安装
萌翻词典
详细信息
安装
汉语国学
详细信息
安装
漢典-汉语词典
详细信息
安装
CEDICT-汉语词典
详细信息
安装
Weblio辞書-日语词典
详细信息
安装
OpenRussian.org-俄语词典
详细信息
安装
Azure TTS (API Key)
详细信息
安装
Amazon Polly (API Key)
详细信息
安装
MiniMax TTS (API Key)
详细信息
安装
OpenAI TTS (API Key)
详细信息
安装
千问 TTS (API Key)
详细信息
安装
智谱 TTS (API Key)
详细信息
安装
DeepSeek TTS (API Key)
详细信息
安装
ElevenLabs TTS (API Key)
详细信息
安装
Grok TTS (API Key)
详细信息
安装
MiMo TTS (API Key)
详细信息
安装
豆包(火山引擎) TTS 2.0 (API Key)
详细信息
安装
豆包(火山引擎) TTS 3.0 (API Key)
详细信息
安装
MultiTTS
详细信息
安装
TTS Server Android
详细信息
安装
ChatTTS UI
详细信息
安装
ChatTTS
详细信息
安装
Coqui TTS
详细信息
安装
NaturalVoiceSAPIAdapter
详细信息
安装
OpenAI 兼容 OCR（硅基流动）
详细信息
安装
DeepSeek OCR (API Key)
详细信息
安装
OCR.space
详细信息
安装
百度通用文字识别（标准版）
详细信息
安装
百度通用文字识别（高精度版）
详细信息
安装
腾讯云通用文字识别
详细信息
安装
腾讯云通用文字识别（高精度版）
详细信息
安装
阿里云统一识别
详细信息
安装
阿里云通用文字识别
详细信息
安装
阿里云全文识别高精版
详细信息
安装
阿里云文字提取（Qwen-OCR）
详细信息
安装
Amazon Textract
详细信息
安装
Google Cloud Vision
详细信息
安装
Google Document AI
详细信息
安装
Azure 文档智能
详细信息
安装
Azure 图像 OCR
详细信息
安装
如何自定义插件添加自定义插件</pre></details>

|序号|界面项目|处置建议|
|---|---|---|
|1|官方翻译|按需启用；不把目录项当成已运行的后台任务|
|2|官方词典|按需启用；不把目录项当成已运行的后台任务|
|3|官方辅助|按需启用；不把目录项当成已运行的后台任务|
|4|官方语音|按需启用；不把目录项当成已运行的后台任务|
|5|Pot 翻译|按需启用；不把目录项当成已运行的后台任务|
|6|LibreTranslate|按需启用；不把目录项当成已运行的后台任务|
|7|Ollama 翻译|按需启用；不把目录项当成已运行的后台任务|
|8|Google 翻译|按需启用；不把目录项当成已运行的后台任务|
|9|必应翻译|按需启用；不把目录项当成已运行的后台任务|
|10|百度翻译|按需启用；不把目录项当成已运行的后台任务|
|11|Deepl 翻译 (API Key)|按需启用；不把目录项当成已运行的后台任务|
|12|Azure 翻译 (API Key)|按需启用；不把目录项当成已运行的后台任务|
|13|Amazon 翻译 (API Key)|按需启用；不把目录项当成已运行的后台任务|
|14|火山翻译 (API Key)|按需启用；不把目录项当成已运行的后台任务|
|15|彩云翻译 (API Key)|按需启用；不把目录项当成已运行的后台任务|
|16|谷歌翻译 (API Key)|按需启用；不把目录项当成已运行的后台任务|
|17|小牛翻译 (API Key)|按需启用；不把目录项当成已运行的后台任务|
|18|腾讯翻译 (API Key)|按需启用；不把目录项当成已运行的后台任务|
|19|有道翻译 (通用版 - API Key)|按需启用；不把目录项当成已运行的后台任务|
|20|有道翻译 (大模型版 - API Key)|按需启用；不把目录项当成已运行的后台任务|
|21|阿里云翻译 (API Key)|按需启用；不把目录项当成已运行的后台任务|
|22|百度翻译 (通用版 - API Key)|按需启用；不把目录项当成已运行的后台任务|
|23|百度翻译 (大模型版 - API Key)|按需启用；不把目录项当成已运行的后台任务|
|24|Yandex 翻译|按需启用；不把目录项当成已运行的后台任务|
|25|Reverso 翻译|按需启用；不把目录项当成已运行的后台任务|
|26|搜狗翻译|按需启用；不把目录项当成已运行的后台任务|
|27|360 翻译|按需启用；不把目录项当成已运行的后台任务|
|28|腾讯交互翻译|按需启用；不把目录项当成已运行的后台任务|
|29|Wikipedia|按需启用；不把目录项当成已运行的后台任务|
|30|Free Dictionary API|按需启用；不把目录项当成已运行的后台任务|
|31|Wiktionary|按需启用；不把目录项当成已运行的后台任务|
|32|剑桥词典|按需启用；不把目录项当成已运行的后台任务|
|33|有道词典|按需启用；不把目录项当成已运行的后台任务|
|34|必应词典|按需启用；不把目录项当成已运行的后台任务|
|35|欧路词典|按需启用；不把目录项当成已运行的后台任务|
|36|西语助手|按需启用；不把目录项当成已运行的后台任务|
|37|法语助手|按需启用；不把目录项当成已运行的后台任务|
|38|德语助手|按需启用；不把目录项当成已运行的后台任务|
|39|Merriam-Webster 词典|按需启用；不把目录项当成已运行的后台任务|
|40|百度百科|按需启用；不把目录项当成已运行的后台任务|
|41|Google 词典|按需启用；不把目录项当成已运行的后台任务|
|42|Jisho-日语词典|按需启用；不把目录项当成已运行的后台任务|
|43|柯林斯词典|按需启用；不把目录项当成已运行的后台任务|
|44|萌翻词典|按需启用；不把目录项当成已运行的后台任务|
|45|汉语国学|按需启用；不把目录项当成已运行的后台任务|
|46|漢典-汉语词典|按需启用；不把目录项当成已运行的后台任务|
|47|CEDICT-汉语词典|按需启用；不把目录项当成已运行的后台任务|
|48|Weblio辞書-日语词典|按需启用；不把目录项当成已运行的后台任务|
|49|OpenRussian.org-俄语词典|按需启用；不把目录项当成已运行的后台任务|
|50|Azure TTS (API Key)|按需启用；不把目录项当成已运行的后台任务|
|51|Amazon Polly (API Key)|按需启用；不把目录项当成已运行的后台任务|
|52|MiniMax TTS (API Key)|按需启用；不把目录项当成已运行的后台任务|
|53|OpenAI TTS (API Key)|按需启用；不把目录项当成已运行的后台任务|
|54|千问 TTS (API Key)|按需启用；不把目录项当成已运行的后台任务|
|55|智谱 TTS (API Key)|按需启用；不把目录项当成已运行的后台任务|
|56|DeepSeek TTS (API Key)|按需启用；不把目录项当成已运行的后台任务|
|57|ElevenLabs TTS (API Key)|按需启用；不把目录项当成已运行的后台任务|
|58|Grok TTS (API Key)|按需启用；不把目录项当成已运行的后台任务|
|59|MiMo TTS (API Key)|按需启用；不把目录项当成已运行的后台任务|
|60|豆包(火山引擎) TTS 2.0 (API Key)|按需启用；不把目录项当成已运行的后台任务|
|61|豆包(火山引擎) TTS 3.0 (API Key)|按需启用；不把目录项当成已运行的后台任务|
|62|MultiTTS|按需启用；不把目录项当成已运行的后台任务|
|63|TTS Server Android|按需启用；不把目录项当成已运行的后台任务|
|64|ChatTTS UI|按需启用；不把目录项当成已运行的后台任务|
|65|ChatTTS|按需启用；不把目录项当成已运行的后台任务|
|66|Coqui TTS|按需启用；不把目录项当成已运行的后台任务|
|67|NaturalVoiceSAPIAdapter|按需启用；不把目录项当成已运行的后台任务|
|68|OpenAI 兼容 OCR（硅基流动）|按需启用；不把目录项当成已运行的后台任务|
|69|DeepSeek OCR (API Key)|按需启用；不把目录项当成已运行的后台任务|
|70|OCR.space|按需启用；不把目录项当成已运行的后台任务|
|71|百度通用文字识别（标准版）|按需启用；不把目录项当成已运行的后台任务|
|72|百度通用文字识别（高精度版）|按需启用；不把目录项当成已运行的后台任务|
|73|腾讯云通用文字识别|按需启用；不把目录项当成已运行的后台任务|
|74|腾讯云通用文字识别（高精度版）|按需启用；不把目录项当成已运行的后台任务|
|75|阿里云统一识别|按需启用；不把目录项当成已运行的后台任务|
|76|阿里云通用文字识别|按需启用；不把目录项当成已运行的后台任务|
|77|阿里云全文识别高精版|按需启用；不把目录项当成已运行的后台任务|
|78|阿里云文字提取（Qwen-OCR）|按需启用；不把目录项当成已运行的后台任务|
|79|Amazon Textract|按需启用；不把目录项当成已运行的后台任务|
|80|Google Cloud Vision|按需启用；不把目录项当成已运行的后台任务|
|81|Google Document AI|按需启用；不把目录项当成已运行的后台任务|
|82|Azure 文档智能|按需启用；不把目录项当成已运行的后台任务|
|83|Azure 图像 OCR|按需启用；不把目录项当成已运行的后台任务|

### AI 服务 · 444 / 444 px

内容高度 / 可视高度，空白测试配置。另有添加模型、编辑提示词，统一放模型管理。

<details><summary>查看AI 服务首屏与可见文字</summary>

[AI 服务（在线截图）](https://c9fa2f-sandbox-session6358ea4d29004ea4a1-8879.agent.alibaba-inc.com/v5/tab-8.png)

<pre>已添加的 AI 模型
暂未添加任何 AI 模型
模型分配
AI 翻译模型
编辑提示词
请选择
AI 词典模型
编辑提示词
请选择
AI 辅助模型
编辑提示词
请选择
添加新模型</pre></details>

|序号|界面项目|处置建议|
|---|---|---|
|1|AI 翻译模型|扩展：仅在启用翻译时显示|
|2|AI 词典模型|扩展：仅在启用查词时显示|
|3|AI 辅助模型|扩展：仅在启用辅助时显示|

### 背景图片 · 3644 / 444 px

内容高度 / 可视高度，空白测试配置。外部背景资源被拦截，只核对布局和操作入口。

<details><summary>查看背景图片首屏与可见文字</summary>

[背景图片（在线截图）](https://c9fa2f-sandbox-session6358ea4d29004ea4a1-8879.agent.alibaba-inc.com/v5/tab-9.png)

<pre>尚未添加背景图片
下载精选背景
导入本地图片</pre></details>

|序号|界面项目|处置建议|
|---|---|---|
|1|下载精选背景|合并到外观；本地导入优先，在线资源按需加载|
|2|导入本地图片|合并到外观；本地导入优先，在线资源按需加载|

### 字体管理 · 1257 / 444 px

内容高度 / 可视高度，空白测试配置。

<details><summary>查看字体管理首屏与可见文字</summary>

[字体管理（在线截图）](https://c9fa2f-sandbox-session6358ea4d29004ea4a1-8879.agent.alibaba-inc.com/v5/tab-10.png)

<pre>尚未添加字体
下载精选字体
EB Garamond
Inter
Lora
Montserrat
Noto Sans
Noto Serif
Open Sans
Playfair Display
Poppins
PT Serif
Quicksand
Roboto
Ubuntu
霞鹜文楷
思源黑体
思源宋体
朱雀仿宋
京华老宋
汇文正楷
汇文宋体
导入本地字体</pre></details>

|序号|界面项目|处置建议|
|---|---|---|
|1|下载精选字体|合并到外观；本地导入优先，在线资源按需加载|
|2|导入本地字体|合并到外观；本地导入优先，在线资源按需加载|

### TXT 解析器 · 444 / 444 px

内容高度 / 可视高度，空白测试配置。

<details><summary>查看TXT 解析器首屏与可见文字</summary>

[TXT 解析器（在线截图）](https://c9fa2f-sandbox-session6358ea4d29004ea4a1-8879.agent.alibaba-inc.com/v5/tab-11.png)

<pre>内置解析器

默认解析器(适用于大多数 txt 文件)

中文小说解析器(适用于大多数中文小说，如：第一章，第2回)

^\s*(第[0-9一二三四五六七八九十百千万零壹贰叁肆伍陆柒捌玖拾佰仟]+[章回])\s*

英文小说解析器(适用于大多数英文小说，如：Chapter 1, Part II)

^\s*(Chapter|Part|Book|CHAPTER|PART|BOOK)\s*

数字目录解析器(适用于章节标题以数字开头的小说，如 1、2、一、二)

^\s*([0-9]+[\s.、：:·\-—]+|[一二三四五六七八九十百千万零]+[\s.、：:·\-—]+).+

自定义解析器
暂无自定义解析器
添加 TXT 解析器</pre></details>

|序号|界面项目|处置建议|
|---|---|---|
|1|默认解析器(适用于大多数 txt 文件)|保留分章规则；更换后失效目录，按标准位置恢复|
|2|中文小说解析器(适用于大多数中文小说，如：第一章，第2回)|保留分章规则；更换后失效目录，按标准位置恢复|
|3|英文小说解析器(适用于大多数英文小说，如：Chapter 1, Part II)|保留分章规则；更换后失效目录，按标准位置恢复|
|4|数字目录解析器(适用于章节标题以数字开头的小说，如 1、2、一、二)|保留分章规则；更换后失效目录，按标准位置恢复|
|5|自定义解析器：新增、编辑、删除|保留分章规则；更换后失效目录，按标准位置恢复|

### 文本规则 · 444 / 444 px

内容高度 / 可视高度，空白测试配置。

<details><summary>查看文本规则首屏与可见文字</summary>

[文本规则（在线截图）](https://c9fa2f-sandbox-session6358ea4d29004ea4a1-8879.agent.alibaba-inc.com/v5/tab-12.png)

<pre>替换规则
暂无替换规则
删除规则
暂无删除规则
高亮规则
暂无高亮规则
添加替换规则
添加删除规则
添加高亮规则</pre></details>

|序号|界面项目|处置建议|
|---|---|---|
|1|替换规则|复用现有全局/单书作用域，仅作用于展示，不覆盖原书|
|2|删除规则|复用现有全局/单书作用域，仅作用于展示，不覆盖原书|
|3|高亮规则|复用现有全局/单书作用域，仅作用于展示，不覆盖原书|

## 6. Android 逐项清单

来自 `legado/app/src/main/res/xml/` 下 pref_main、7 个 pref_config 文件和 about。涉及同步的非 XML 入口另列在第 3 节。标签按 values-zh 优先；默认值为 XML 声明，不是当前手机值。主题图标、仅更新已读完等有条件显示。未覆盖每个自定义弹窗内部的临时控件。

共 157 个非分组条目，按页面计数，同一个键出现在两页会计算两次。以下是资源定义，不等于所有机型同时可见。引用列由静态匹配 PreferKey、AppConfig 或字面键生成，不等于已证明功能有效，未匹配也不代表可以删除。

### 我的 · 14 项

文件：`pref_main.xml`

|页面文字|键与 XML 行号|建议归属|源码引用线索|
|---|---|---|---|
|书源管理|`bookSourceManage` :7|在线书源扩展；本地 TXT 模式收起，不改变本地索引|MyFragment.kt:147|
|TXT 目录规则|`txtTocRuleManage` :14|保留到 TXT 规则；分章、展示替换分开，不改原件|MyFragment.kt:150|
|替换净化|`replaceManage` :21|保留到 TXT 规则；分章、展示替换分开，不改原件|MyFragment.kt:148|
|字典规则|`dictRuleManage` :28|选词扩展；与查词能力一起开关|MyFragment.kt:149|
|主题模式|`themeMode` :35，默认 0|保留统一外观入口，复用现有主题|JsExtensions.kt:1183、AppConfig.kt:37|
|Web 服务|`webService` :45，默认 false|归入局域网网页管理；不是传书配对或进度服务|EventBus.kt:23、MyFragment.kt:81|
|备份与恢复|`web_dav_setting` :60|归备份恢复；本地与远端目的地分开，恢复时不重放设备队列|MyFragment.kt:156|
|主题设置|`theme_setting` :67|保留统一外观入口，复用现有主题|MyFragment.kt:160|
|其它设置|`setting` :74|拆成常用、扩展、维护，移出 TXT 同步|MyFragment.kt:152|
|书签|`bookmark` :92|保留为书库操作而非设置|BookmarkDialog.kt:25、BookmarkDialog.kt:44|
|阅读记录|`readRecord` :99|保留为书库操作而非设置|ReadRecord.kt:6、MyFragment.kt:165|
|文件管理|`fileManage` :106|保留到书库和导入；区分原件、托管副本与临时打开|MyFragment.kt:164|
|关于|`about` :113|保留导航或移到关于|MyFragment.kt:166|
|退出|`exit` :119|保留导航或移到关于|MyFragment.kt:167|

### 其它设置 · 43 项

文件：`pref_config_other.xml`

|页面文字|键与 XML 行号|建议归属|源码引用线索|
|---|---|---|---|
|语言|`language` :5，默认 auto|通用或高级；按实际用途分类|AppContextWrapper.kt:78、MobiBook.kt:64|
|自动刷新|`auto_refresh` :19，默认 false|在线书源扩展；本地 TXT 模式收起，不改变本地索引|AppConfig.kt:298、OtherConfigFragment.kt:314|
|仅更新已读完|`onlyUpdateRead` :26，默认 false|在线书源扩展；本地 TXT 模式收起，不改变本地索引|AppConfig.kt:301、OtherConfigFragment.kt:96|
|自动跳转最近阅读|`defaultToRead` :33，默认 false|保留到书库和导入；区分原件、托管副本与临时打开|WelcomeActivity.kt:103|
|显示发现|`showDiscovery` :40，默认 true|在线书源扩展；本地 TXT 模式收起，不改变本地索引|AppConfig.kt:292、OtherConfigFragment.kt:289|
|显示订阅|`showRss` :46，默认 true|在线书源扩展；本地 TXT 模式收起，不改变本地索引|AppConfig.kt:295、BackupConfig.kt:35|
|默认主页|`defaultHomePage` :52，默认 bookshelf|通用或高级；按实际用途分类|AppConfig.kt:571、MainActivity.kt:409|
|设置本地密码|`localPassword` :69|通用或高级；按实际用途分类|OtherConfigFragment.kt:206|
|用户代理|`userAgent` :74|在线书源扩展；本地 TXT 模式收起，不改变本地索引|BaseSource.kt:126、AppConfig.kt:106|
|自定义Hosts|`customHosts` :78|在线书源扩展；本地 TXT 模式收起，不改变本地索引|AppConfig.kt:33、AppConfig.kt:108|
|WebService唤醒锁|`webServiceWakeLock` :83，默认 false|归入局域网网页管理；不是传书配对或进度服务|WebService.kt:62、BackupConfig.kt:61|
|书籍保存位置|`defaultBookTreeUri` :89|保留到书库和导入；区分原件、托管副本与临时打开|BookExtensions.kt:132、BookExtensions.kt:176|
|源编辑框最大行数|`sourceEditMaxLine` :94|在线书源扩展；本地 TXT 模式收起，不改变本地索引|AppConfig.kt:666、AppConfig.kt:673|
|校验设置|`checkSource` :98|在线书源扩展；本地 TXT 模式收起，不改变本地索引|EventBus.kt:27、CheckSourceConfig.kt:126|
|直链上传规则|`uploadRule` :102|在线书源扩展；本地 TXT 模式收起，不改变本地索引|OtherConfigFragment.kt:172|
|Cronet|`Cronet` :107，默认 false|在线书源扩展；本地 TXT 模式收起，不改变本地索引|AppConfig.kt:30、CronetLoader.kt:53|
|抗锯齿|`antiAlias` :113，默认 false|通用或高级；按实际用途分类|AppConfig.kt:31、AppConfig.kt:120|
|图片绘制缓存|`bitmapCacheSize` :119|移到维护诊断；清理前显示范围，不能重置进度|ImageProvider.kt:44、ImageProvider.kt:45|
|漫画保留数量|`imageRetainNum` :124|非 TXT 媒体扩展，按需显示|BookHelp.kt:129、BookHelp.kt:133|
|预下载|`preDownloadNum` :129|在线书源扩展；本地 TXT 模式收起，不改变本地索引|ReadBook.kt:1743、ReadBook.kt:1752|
|默认启用替换净化|`replaceEnableDefault` :134，默认 true|保留到 TXT 规则；分章、展示替换分开，不改原件|Book.kt:215、AppConfig.kt:549|
|全程响应耳机按键|`mediaButtonOnExit` :141，默认 true|移到听书与按键，和音量键翻页定义优先级|MediaButtonReceiver.kt:103、AppConfig.kt:544|
|耳机按键启动朗读|`readAloudByMediaButton` :148，默认 false|移到听书与按键，和音量键翻页定义优先级|MediaButtonReceiver.kt:93、AppConfig.kt:547|
|忽略音频焦点|`ignoreAudioFocus` :155，默认 false|与另一页同 key；保留朗读页一个入口|AudioPlayService.kt:582、AudioPlayService.kt:717|
|自动清除过期搜索数据|`autoClearExpired` :161，默认 true|移到维护诊断；清理前显示范围，不能重置进度|App.kt:102|
|返回时提示放入书架|`showAddToShelfAlert` :167，默认 true|保留到书库和导入；区分原件、托管副本与临时打开|AppConfig.kt:559、VideoPlayerActivity.kt:740|
|检查更新查找版本|`updateToVariant` :173，默认 default_version|分支更新策略；自用构建确认更新来源后再开放|AppConfig.kt:573、AppUpdateGitHub.kt:20|
|自动更新|`autoUpdateVariant` :183，默认 true|分支更新策略；自用构建确认更新来源后再开放|AppConfig.kt:848、MainActivity.kt:235|
|漫画浏览|`showMangaUi` :189，默认 true|非 TXT 媒体扩展，按需显示|ContextExtensions.kt:73、FragmentExtensions.kt:101|
|视频设置|`videoSetting` :195|非 TXT 媒体扩展，按需显示|OtherConfigFragment.kt:138|
|Web 端口|`webPort` :200|归入局域网网页管理；不是传书配对或进度服务|WebService.kt:186、AppConfig.kt:450|
|清理缓存|`cleanCache` :205|移到维护诊断；清理前显示范围，不能重置进度|OtherConfigFragment.kt:171|
|清除 WebView 数据|`clearWebViewData` :211|移到维护诊断；清理前显示范围，不能重置进度|OtherConfigFragment.kt:205|
|压缩数据库|`shrinkDatabase` :217|移到维护诊断；清理前显示范围，不能重置进度|OtherConfigFragment.kt:207|
|更新和搜索线程数（太多会卡顿）|`threadCount` :223|在线书源扩展；本地 TXT 模式收起，不改变本地索引|JsExtensions.kt:129、JsExtensions.kt:148|
|文字操作显示搜索|`process_text` :228，默认 true|通用或高级；按实际用途分类|OtherConfigFragment.kt:69、OtherConfigFragment.kt:285|
|记录日志|`recordLog` :235，默认 false|移到维护诊断；清理前显示范围，不能重置进度|App.kt:90、AppLog.kt:59|
|记录堆转储|`recordHeapDump` :242，默认 false|移到维护诊断；清理前显示范围，不能重置进度|CrashHandler.kt:81、AppConfig.kt:555|
|自动连接电脑同步|`txtSyncAuto` :258，默认 false|改名“发现电脑进度服务”；不是同步总开关|ReadBook.kt:1154、AppConfig.kt:843|
|服务地址|`txtSyncBaseUrl` :265|移到进度服务档案；手动和局域网分开，不随备份迁移|ReadBook.kt:1122、ReadBook.kt:1131|
|访问令牌|`txtSyncToken` :270|移到进度服务档案；手动和局域网分开，不随备份迁移|ReadBook.kt:1132、ReadBook.kt:1152|
|设备 ID|`txtSyncDeviceId` :275|移到进度服务档案；手动和局域网分开，不随备份迁移|ReadBook.kt:1133、ReadBook.kt:1235|
|拉取当前书 TXT 进度|`txtSyncPull` :280|移到单书详情；先显示目标书，不隐式选最近一本|OtherConfigFragment.kt:226|

### 备份与恢复 · 14 项

文件：`pref_config_backup.xml`

|页面文字|键与 XML 行号|建议归属|源码引用线索|
|---|---|---|---|
|WebDav 服务器地址|`web_dav_url` :12|WebDAV 档案；仅在启用旧备份或远程书库时展开|AppWebDav.kt:63、BackupConfigFragment.kt:130|
|WebDav 账号|`web_dav_account` :18|WebDAV 档案；仅在启用旧备份或远程书库时展开|AppWebDav.kt:78、BackupConfigFragment.kt:131|
|WebDav 密码|`web_dav_password` :24|WebDAV 档案；仅在启用旧备份或远程书库时展开|AppWebDav.kt:79、AppWebDav.kt:97|
|子文件夹|`webDavDir` :30|WebDAV 档案；仅在启用旧备份或远程书库时展开|AppWebDav.kt:66、AppConfig.kt:551|
|设备名称|`webDavDeviceName` :37|WebDAV 档案；仅在启用旧备份或远程书库时展开|AppConfig.kt:553、Backup.kt:95|
|同步阅读进度|`syncBookProgress` :44，默认 true|旧 WebDAV 进度；改名并与新 TXT 提供者互斥|App.kt:123、AppWebDav.kt:248|
|同步增强|`syncBookProgressPlus` :53，默认 false，依赖 syncBookProgress|旧 WebDAV 进度；改名并与新 TXT 提供者互斥|AppConfig.kt:542、ReadMangaActivity.kt:351|
|备份路径|`backupUri` :71|归备份恢复；本地与远端目的地分开，恢复时不重放设备队列|CrashHandler.kt:148、AppConfig.kt:271|
|备份|`web_dav_backup` :77|归备份恢复；本地与远端目的地分开，恢复时不重放设备队列|BackupConfigFragment.kt:236|
|恢复|`web_dav_restore` :83|归备份恢复；本地与远端目的地分开，恢复时不重放设备队列|BackupConfigFragment.kt:136、BackupConfigFragment.kt:237|
|恢复忽略列表|`restoreIgnore` :89|归备份恢复；本地与远端目的地分开，恢复时不重放设备队列|BackupConfigFragment.kt:235|
|导入旧版数据|`import_old` :95|归备份恢复；本地与远端目的地分开，恢复时不重放设备队列|BackupConfigFragment.kt:238|
|仅保留最新备份|`onlyLatestBackup` :101，默认 true|归备份恢复；本地与远端目的地分开，恢复时不重放设备队列|AppConfig.kt:567、Backup.kt:229|
|自动检查新备份|`autoCheckNewBackup` :108，默认 true|归备份恢复；本地与远端目的地分开，恢复时不重放设备队列|AppConfig.kt:569、MainActivity.kt:313|

### 阅读更多 · 30 项

文件：`pref_config_read.xml`

|页面文字|键与 XML 行号|建议归属|源码引用线索|
|---|---|---|---|
|屏幕方向|`screenOrientation` :5，默认 0|保留阅读器内；不在全局重复|AppConfig.kt:231、BaseReadBookActivity.kt:149|
|屏幕超时|`keep_light` :14，默认 0|保留阅读器内；不在全局重复|ReadBookActivity.kt:1791、ReadBookActivity.kt:1828|
|隐藏状态栏|`hideStatusBar` :23，默认 false|保留阅读器内；不在全局重复|ReadBookConfig.kt:246、BackupConfig.kt:71|
|隐藏导航栏|`hideNavigationBar` :30，默认 false|保留阅读器内；不在全局重复|ReadBookConfig.kt:247、BackupConfig.kt:72|
|扩展到刘海|`readBodyToLh` :37，默认 true|保留阅读器内；不在全局重复|AppConfig.kt:100、AppConfig.kt:101|
|填充刘海区域|`paddingDisplayCutouts` :44，默认 false|保留阅读器内；不在全局重复|AppConfig.kt:596、MoreConfigDialog.kt:174|
|平板/横屏双页|`doubleHorizontalPage` :51，默认 0|保留阅读器内；不在全局重复|AppConfig.kt:578、MoreConfigDialog.kt:150|
|进度条行为|`progressBarBehavior` :60，默认 page|保留阅读器内；不在全局重复|AppConfig.kt:581、ReadBookActivity.kt:1083|
|使用自定义中文分行|`useZhLayout` :69，默认 false|保留阅读器内；不在全局重复|AppConfig.kt:103、AppConfig.kt:104|
|文字两端对齐|`textFullJustify` :76，默认 true|保留阅读器内；不在全局重复|ReadBookConfig.kt:239、MoreConfigDialog.kt:135|
|文字底部对齐|`textBottomJustify` :83，默认 true|保留阅读器内；不在全局重复|ReadBookConfig.kt:244、MoreConfigDialog.kt:136|
|适配特殊样式|`adaptSpecialStyle` :90，默认 true|保留阅读器内；不在全局重复|ContentProcessor.kt:150、AppConfig.kt:57|
|鼠标滚轮翻页|`mouseWheelPage` :97，默认 true|保留阅读器内；不在全局重复|AppConfig.kt:593、ReadBookActivity.kt:929|
|音量键翻页|`volumeKeyPage` :104，默认 true|保留阅读器内；不在全局重复|AppConfig.kt:587、ReadBookActivity.kt:944|
|朗读时音量键翻页|`volumeKeyPageOnPlay` :111，默认 false|移到听书与按键，和音量键翻页定义优先级|AppConfig.kt:590、ReadBookActivity.kt:947|
|按键长按翻页|`keyPageOnLongPress` :118，默认 false|保留阅读器内；不在全局重复|AppConfig.kt:584、ReadBookActivity.kt:955|
|滑动翻页阈值|`pageTouchSlop` :125|保留阅读器内；不在全局重复|AppConfig.kt:611、AppConfig.kt:613|
|边缘点击阈值|`pageTouchClick` :132|保留阅读器内；不在全局重复|AppConfig.kt:617、AppConfig.kt:619|
|自动换源|`autoChangeSource` :139，默认 true|在线书源扩展；本地 TXT 模式收起，不改变本地索引|AppConfig.kt:474、ReadMangaViewModel.kt:161|
|长按选择文本|`selectText` :146，默认 true|保留阅读器内；不在全局重复|AppConfig.kt:222、ReadBookActivity.kt:1794|
|显示亮度调节控件|`showBrightnessView` :153，默认 true|保留阅读器内；不在全局重复|ReadBookActivity.kt:1797、ReadMenu.kt:108|
|禁用滚动点击动画|`noAnimScrollPage` :160，默认 false|保留阅读器内；不在全局重复|AppConfig.kt:339、MoreConfigDialog.kt:164|
|点击图片方式|`clickImgWay` :167，默认 0|非 TXT 媒体扩展，按需显示|AppConfig.kt:532、ContentTextView.kt:267|
|启用绘制优化|`optimizeRender` :176，默认 false|保留阅读器内；不在全局重复|ReadBook.kt:547、AppConfig.kt:50|
|点击区域设置|`clickRegionalConfig` :183|保留阅读器内；不在全局重复|MoreConfigDialog.kt:183|
|禁用返回键|`disableReturnKey` :189，默认 false|保留阅读器内；不在全局重复|ReadBookActivity.kt:299|
|自定义翻页按键|`customPageKey` :196|保留阅读器内；不在全局重复|MoreConfigDialog.kt:182|
|展开文本选择菜单|`expandTextMenu` :202，默认 false|选词扩展；与查词能力一起开关|TextActionMenu.kt:49、TextActionMenu.kt:71|
|展示顶部工具栏附加区域|`showReadTitleAddition` :209，默认 true|保留阅读器内；不在全局重复|AppConfig.kt:654、AppConfig.kt:656|
|工具栏样式跟随页面|`readBarStyleFollowPage` :214，默认 false|保留阅读器内；不在全局重复|ReadBook.kt:226、AppConfig.kt:659|

### 朗读 · 8 项

文件：`pref_config_aloud.xml`

|页面文字|键与 XML 行号|建议归属|源码引用线索|
|---|---|---|---|
|忽略音频焦点|`ignoreAudioFocus` :11，默认 false|与另一页同 key；保留朗读页一个入口|AudioPlayService.kt:582、AudioPlayService.kt:717|
|来电期间暂停朗读|`pauseReadAloudWhilePhoneCalls` :17，默认 false|保留到听书，未启用时折叠|BaseReadAloudService.kt:182、BaseReadAloudService.kt:707|
|朗读服务唤醒锁|`readAloudWakeLock` :23，默认 false|保留到听书，未启用时折叠|BaseReadAloudService.kt:96、BackupConfig.kt:62|
|媒体按钮•上一首/下一首|`mediaButtonPerNext` :30，默认 false|保留到听书，未启用时折叠|MediaButtonReceiver.kt:51、MediaButtonReceiver.kt:59|
|按页朗读|`readAloudByPage` :37，默认 false|保留到听书，未启用时折叠|BaseReadAloudService.kt:241、ReadAloudConfigDialog.kt:117|
|流式播放音频|`streamReadAloudAudio` :44，默认 false|保留到听书，未启用时折叠|HttpReadAloudService.kt:122、HttpReadAloudService.kt:522|
|朗读引擎|`appTtsEngine` :51|保留到听书，未启用时折叠|ReadAloud.kt:24、AppConfig.kt:444|
|系统 TTS 设置|`sysTtsConfig` :57|保留到听书，未启用时折叠|ReadAloudConfigDialog.kt:107|

### 主题 · 22 项

文件：`pref_config_theme.xml`

|页面文字|键与 XML 行号|建议归属|源码引用线索|
|---|---|---|---|
|切换图标|`launcherIcon` :5，默认 ic_launcher|外观子页；昼夜共用编辑器|BackupConfig.kt:59、Restore.kt:305|
|启动界面样式|`welcomeStyle` :15|外观子页；昼夜共用编辑器|ThemeConfigFragment.kt:215|
|沉浸式状态栏|`transparentStatusBar` :20，默认 true|外观子页；昼夜共用编辑器|AppConfig.kt:225、ThemeConfigFragment.kt:148|
|沉浸式导航栏|`immNavigationBar` :27，默认 true|外观子页；昼夜共用编辑器|BaseActivity.kt:191、AppConfig.kt:228|
|导航栏阴影|`barElevation` :34|外观子页；昼夜共用编辑器|AppConfig.kt:371、AppConfig.kt:375|
|字体大小|`fontScale` :40|外观子页；昼夜共用编辑器|AppContextWrapper.kt:36、ThemeConfigFragment.kt:88|
|封面设置|`coverConfig` :46|外观子页；昼夜共用编辑器|BackupConfig.kt:25、ConfigTag.kt:8|
|主题列表|`themeList` :54|外观子页；昼夜共用编辑器|ThemeConfigFragment.kt:207|
|主色调|`colorPrimary` :70，默认 @color/md_brown_500|外观子页；昼夜共用编辑器|ThemeConfig.kt:287、ThemeConfig.kt:318|
|强调色|`colorAccent` :78，默认 @color/md_red_600|外观子页；昼夜共用编辑器|ThemeConfig.kt:288、ThemeConfig.kt:320|
|背景色|`colorBackground` :86，默认 @color/md_grey_100|外观子页；昼夜共用编辑器|ThemeConfig.kt:289、ThemeConfig.kt:322|
|底部操作栏颜色|`colorBottomBackground` :94，默认 @color/md_grey_200|外观子页；昼夜共用编辑器|ThemeConfig.kt:290、ThemeConfig.kt:324|
|背景图片|`backgroundImage` :104|外观子页；昼夜共用编辑器|ThemeConfig.kt:108、ThemeConfig.kt:246|
|沉浸式操作栏|`transparentNavBar` :108，默认 false|外观子页；昼夜共用编辑器|ThemeConfig.kt:291、ThemeConfig.kt:326|
|保存主题配置|`saveDayTheme` :115|外观子页；昼夜共用编辑器|ThemeConfigFragment.kt:208、ThemeConfigFragment.kt:232|
|主色调|`colorPrimaryNight` :133，默认 @color/md_blue_grey_600|外观子页；昼夜共用编辑器|ThemeConfig.kt:278、ThemeConfig.kt:353|
|强调色|`colorAccentNight` :141，默认 @color/md_deep_orange_800|外观子页；昼夜共用编辑器|ThemeConfig.kt:279、ThemeConfig.kt:358|
|背景色|`colorBackgroundNight` :149，默认 @color/md_grey_900|外观子页；昼夜共用编辑器|ThemeConfig.kt:280、ThemeConfig.kt:362|
|底部操作栏颜色|`colorBottomBackgroundNight` :157，默认 @color/md_grey_850|外观子页；昼夜共用编辑器|ThemeConfig.kt:281、ThemeConfig.kt:364|
|背景图片|`backgroundImageNight` :165|外观子页；昼夜共用编辑器|ThemeConfig.kt:109、ThemeConfig.kt:244|
|沉浸式操作栏|`transparentNavBarNight` :169，默认 false|外观子页；昼夜共用编辑器|ThemeConfig.kt:282、ThemeConfig.kt:366|
|保存主题配置|`saveNightTheme` :176|外观子页；昼夜共用编辑器|ThemeConfigFragment.kt:209、ThemeConfigFragment.kt:236|

### 封面 · 9 项

文件：`pref_config_cover.xml`

|页面文字|键与 XML 行号|建议归属|源码引用线索|
|---|---|---|---|
|仅 WiFi|`loadCoverOnlyWifi` :5，默认 false|书架外观子页；不改书籍身份|AppConfig.kt:557、BackupConfig.kt:104|
|封面规则|`coverRule` :11|书架外观子页；不改书籍身份|CoverConfigFragment.kt:102、CoverRuleConfigDialog.kt:61|
|总是使用默认封面|`useDefaultCover` :19，默认 false|书架外观子页；不改书籍身份|BookCover.kt:90、BookCover.kt:185|
|默认封面|`defaultCover` :36|书架外观子页；不改书籍身份|BookCover.kt:73、BackupConfig.kt:54|
|显示书名|`coverShowName` :43，默认 true|书架外观子页；不改书籍身份|BookCover.kt:71、BackupConfig.kt:105|
|显示作者|`coverShowAuthor` :52，默认 true|书架外观子页；不改书籍身份|BookCover.kt:72、BackupConfig.kt:106|
|默认封面|`defaultCoverDark` :71|书架外观子页；不改书籍身份|BookCover.kt:69、BackupConfig.kt:55|
|显示书名|`coverShowNameN` :78，默认 true|书架外观子页；不改书籍身份|BookCover.kt:67、BackupConfig.kt:107|
|显示作者|`coverShowAuthorN` :87，默认 true|书架外观子页；不改书籍身份|BookCover.kt:68、BackupConfig.kt:108|

### 启动页 · 8 项

文件：`pref_config_welcome.xml`

|页面文字|键与 XML 行号|建议归属|源码引用线索|
|---|---|---|---|
|欢迎页显示时间|`welcomeShowTime` :5，默认 500|折叠到启动外观|WelcomeActivity.kt:38|
|自定义欢迎页|`customWelcome` :18，默认 false|折叠到启动外观|WelcomeActivity.kt:56|
|背景图片|`welcomeImagePath` :35|折叠到启动外观|AppConfig.kt:789、AppConfig.kt:791|
|显示文字|`welcomeShowText` :42，默认 true|折叠到启动外观|AppConfig.kt:795、AppConfig.kt:797|
|显示图标|`welcomeShowIcon` :51，默认 true|折叠到启动外观|AppConfig.kt:801、AppConfig.kt:803|
|背景图片|`welcomeImagePathDark` :70|折叠到启动外观|AppConfig.kt:807、AppConfig.kt:809|
|显示文字|`welcomeShowTextDark` :77，默认 true|折叠到启动外观|AppConfig.kt:813、AppConfig.kt:815|
|显示图标|`welcomeShowIconDark` :86，默认 true|折叠到启动外观|AppConfig.kt:819、AppConfig.kt:821|

### 关于 · 9 项

文件：`about.xml`

|页面文字|键与 XML 行号|建议归属|源码引用线索|
|---|---|---|---|
|开发人员|`contributors` :5|关于与维护|AboutFragment.kt:58|
|更新日志|`update_log` :11|关于与维护|AboutFragment.kt:47、AboutFragment.kt:59|
|检查更新|`check_update` :18|分支更新策略；自用构建确认更新来源后再开放|AboutFragment.kt:60|
|崩溃日志|`crashLog` :32|移到维护诊断；清理前显示范围，不能重置进度|AboutFragment.kt:66|
|保存日志|`saveLog` :37|移到维护诊断；清理前显示范围，不能重置进度|AboutFragment.kt:67|
|创建堆转储|`createHeapDump` :42|移到维护诊断；清理前显示范围，不能重置进度|AboutFragment.kt:68|
|用户隐私与协议|`privacyPolicy` :47|关于与维护|AboutFragment.kt:64|
|开源许可|`license` :52|关于与维护|AboutFragment.kt:62|
|免责声明|`disclaimer` :57|关于与维护|AboutFragment.kt:63|


## 7. 改造顺序与回归门槛

**最终导航建议**：书库与导入、阅读与排版、进度同步、备份与存储、外观与快捷键、扩展与维护。传书在书库选书后发起；清洗移到单书工具。设置只处理偏好，不因进入页面而保存配置、触发传输或迁移数据。

1. **先修数据损失**。统一删除预览与执行；禁用原地批净化；传书、净化、补传统一筛选。测试书架/主页/回收站 × 三个删除开关的 8 种组合，加入历史回收站书和外部引用书，确认不误删非目标。清空数据要显示绝对目录并区别缓存，`utils/common.ts:1691-1712` 先清存储再取路径，需验证自定义库下的实际目标。
2. **让页面和行为一一对应**。一张路由表生成侧栏、标题和组件，未注册页面返回明确错误；同步总开关拦住手动、定时、前后台、下拉、发现和旧菜单。关闭时统计请求数为零；开启一种提供者后其它提供者对 TXT 的写入次数为零。保留用户已有档案，只禁用任务，不清空用户数据。
3. **复用旧书库边界**。用两本同长度不同正文、同名不同版、不同编码同正文、同路径换版、跨库重复 key、回收站同名书、未读新书验证。每项给出“已拥有、待索引、另一版、待重绑、不可读”等理由；没有状态不等于没有书。
4. **分离恢复与同步**。备份恢复不复制设备身份或待发请求；换库后让旧请求延迟返回，确认不会更新新库。Android 以“第一本无 WebDAV 记录、第二本有更新”验证早退；手机关闭旧同步、仅开 TXT 后后台再进不得被网页或旧进度抢回。
5. **最后瘦身与测性能**。先关入口和后台注册，再删除无调用路径的代码。统计启动时设置组件加载、插件初始化、快照打包、自动目录扫描、同步任务数。打开“数据”还会查询三种缓存大小和服务状态（D:135-201）；改为维护页按需查。Android 单独测目录、标准索引、首屏，不能把 157 个设置直接等同于卡顿原因。

验收记录固定写：提交、设备、前置偏好、入口、预期作用范围、实际文件/数据库变化、网络请求类型、重开结果。功能存在、界面可见、调用正确、真机通过分列记录。
