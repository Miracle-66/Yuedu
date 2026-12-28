# 产品边界与工程所有权

## 已确认的决定

新建 KMP + Compose Multiplatform；Windows 用 JVM/Skia，不带 Electron，Android 原生应用。首版只读本地 TXT，保留 EPUB 接口方向。Windows 单列/双列分页与滚动，Android 分页与滚动。支持书签、最近阅读、全文查找、基础统计。搜索书源、换源以后做，TTS 仅预留。Workers + D1 是默认进度端，正文只走局域网或用户自行拷贝。保留旧数据迁移能力。视觉以克制、清楚、阅读面积为主，不复刻 Koodo。笔记和高亮第二阶段。

## 旧项目怎么取舍

|来源|保留的价值|明确不搬的实现|
|---|---|---|
|Koodo|双列布局、快捷翻页、留白等交互参考；只读导出旧记录|Electron、React、kookit-extra、账户、网盘、全格式解析、旧设置和同步进程|
|Legado|参考 `app/src/main/assets/defaultData/txtTocRule.json` 和 `ReplaceRule` 的规则数据形态；后续单独评估书源引擎|WebService/WebTileService、NanoHTTPD、WebSocket、整套 Room/服务/设置、ReaderProvider 进度写入|
|旧自研同步|V6/V7 失败用例、旧记录导出格式|`TxtProgressSync`、旧 `/v1/txt/...` 客户端和待传队列，不并行双写|
|其余|仅保存用户确需迁移的书籍与记录|RSS、文章订阅、漫画、审批、网络视频、词典翻译、网页阅读、WebDAV、本地全量备份恢复、常驻手机服务|

新项目不依赖旧仓库。迁移是一次性只读导入，不是恢复整套旧设置。旧项目保留原样供取证和回退。若将来移植 Legado 代码或分发规则，先按具体目录核对许可证、依赖及开源义务。本包独立编写规则和引擎，Gradle Wrapper 许可证在 gradle/LICENSE。

## 每份数据只有一个写入者

|所有者|输入 → 输出|禁止|
|---|---|---|
|LibraryRepository|选文件/LAN/迁移 → 同一 import，产出 Book、Edition、LocalFile|按文件名、路径或已读记录推导书架|
|RuleRepository|内置 JSON + 用户规则 → 校验过的不可变快照|在平台页面另写一份清洗正则|
|ReaderSession|可见源位置和用户动作 → moved；布局 → 可视范围|用页码、百分比、章节索引上云|
|ProgressRepository|每 profile + edition 一个 Journal/数据库事务、一个 Sync|UI、后台任务和关闭钩子直接调用 Endpoint|
|TransferSession|临时传文件 → LibraryRepository|把传书成功显示成进度成功|
|StatsRepository|前台有效阅读片段 → 会话、日聚合|根据云端位置差值计算阅读时长|

生产版将 Journal 存储替换为 SQLite `checkpoint`，由一个仓储持有 StateFlow；不要长久保留 JSON 和 SQL 双写。切换时一次事务导入旧 JSON，核对后标记完成。Android 与 Desktop 两个 source set 引用同一 `jvmShared` 目录，平台代码只管文件选择、窗口、生命周期、密钥与输入。决策逻辑留在 commonMain。Room KMP/SQLDelight 二选一，建议本轮用 SQLDelight 并沿用 SQL 契约；骨架不提前绑数据库框架。

## 成品导航与设置

- 书架：最近阅读、全部、搜索、批量导入、管理本机副本。进度未同步不影响书籍出现。书卡显示未读、本机待传、冲突或缺少正文；点书直接读，点冲突才进入比较。
- 阅读页：目录、书签、书内查找、进度、排版。字体大小、行段距、缩进、页边距、主题、列数、滚动方式只在本机保存；阅读页与全局默认写同一个偏好仓储，单书覆盖可还原。
- 统计独立视图：今日、近七天、总计、按书；先显示本机，跨端聚合有足够数据后再展示。
- 设置四组：阅读默认、TXT 规则、进度同步、关于与诊断。同步页仅服务根地址、令牌、设备名、验证连接、立即同步、待处理列表；说明用内联帮助，不做第二个“同步教程”入口。验证连接不上传、不改变上次成功时间。
- 局域网传书是书架动作“发送 / 接收”，不在同步页放第二组开关。移除本机文件、从书架移除和删除远端进度必须分开；v1 无远端删除接口，不显示该按钮。

## 扩展边界

`SourcePort` 和 `SpeechPort` 为占位契约，不启动服务。将来用 sourceId + remoteBookId + 章节标识 + 章内偏移，换源按标题和上下文给候选，不能直接沿用章节下标。正文按需取，失效只影响该源；离线固化为 TXT 是一次显式导入。EPUB 用独立 locator 类型，不能伪装成 TXT。TTS 消费显示文本及映射，暂停回写仍走相同 ReaderSession。
