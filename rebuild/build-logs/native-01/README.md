# 阅川 · 原生阅读器增量包 01

基线：Miracle-66/Yuedu `602b7c137dbc064cfb06534091e94dc9d7b4f8e3`，仅面向根目录下的 `rebuild/`。这是 Compose 源码，不是 APK、EXE 或网页。包内 `rebuild/app` 是变更文件集合，不是独立工程。未更改 core、数据库表、网络协议、Worker 或局域网服务。没有提交 Git。

## 建议接入顺序

1. 退出应用，复制一份工程和用户数据（Windows：用户目录 `.yuedu`；Android：使用调试环境可访问的应用私有 files 目录）。保留 `prefs.json`、数据库和 books。不要清数据/卸载正式版做测试。
2. 在仓库外解压。`manifest.json` 记录每个文件的基线和目标 SHA-256。可用下方 PowerShell 先无写入核对；如果某些文件不是基线，不要直接覆盖。尤其对照 `App.kt` 的打开书籍、进度回调、导入和设备传输入口，保留你本地未推送的逻辑。
3. 在独立工作副本中合并压缩包 `rebuild/` 到仓库同名目录，保留未列出的文件；不要用目录替换、镜像删除或复制到 `rebuild/rebuild`。`app/build.gradle.kts`、`commonMain/composeResources`、`Icons.kt` 必须同时接入。若你自己新增了图标，合并枚举和映射，不要删除新增项。
4. JDK 17，Android SDK 35。仓库的 wrapper 在 `rebuild`：Windows 进入该目录执行 `./gradlew.bat :core:desktopTest :app:desktopTest :app:run`；另执行 `./gradlew.bat :app:assembleDebug`。Linux 用 `bash gradlew`。不需要另装 Koodo、Electron、kookit-extra 或网页依赖。首次构建需要获取 Gradle 依赖。
5. 旧版偏好继续保留，所以老设备可能仍是列表、宽边距。想看新默认值：设置 → 阅读默认 → 还原阅读默认；书架另切网格。无需删除配置。回退时恢复备份源码，并仅删除清单中 before 为空的新增文件；如要回退偏好，恢复之前的 prefs.json。数据库没有迁移，不要覆盖此后新读的进度。

```powershell
# 在已解压包的根目录执行，只列冲突，不会写项目
$repo = 'D:\src\Yuedu'
$files = Get-Content -Raw -Encoding UTF8 .\manifest.json | ConvertFrom-Json
foreach ($file in $files) {
    $target = Join-Path $repo $file.path
    $hash = if (Test-Path -LiteralPath $target) { (Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash } else { $null }
    if ($hash -ne $file.before -and $hash -ne $file.after) { "请手工合并: $target" }
}
```

## 代码导航

- `App.kt`：沿用单一 `ProgressHolder`/Journal。切换到阅读页之前先成功打开进度。阅读时跳过整架元数据、待传清单和诊断列表；返回后重新计算。统计读取窗口焦点，退出阅读时暂停。同步完成后从当前 Journal 读取状态，不使用网络返回时的旧快照。没有改变同步状态机。
- `ShelfScreen.kt`、`Theme.kt`、`Metrics.kt`、`Icons.kt`：三列手机网格、桌面自适应网格、列表、书名筛选、阅读时间/书名/进度排序及倒序、收藏筛选、文件夹导入。未添加第二个最近阅读区。收藏按 bookId 本机保存，点击阅读顶部心形添加/移除；不会云同步。封面是本地图片加书名，不是假装命中的网络封面。
- `Reader.kt`：桌面四边 40dp，左右仅中段 40%。手形与轻提示、停留 500ms 或直接点开，悬停打开的面板移出 450ms 后收起。点击打开的菜单保留到手动关闭。中间点按显隐，左右点击/滑动翻页。正文有焦点时方向键/PageUp/PageDown、Ctrl+F、Esc。全屏由 `desktopMain/Main.kt` 控制，退出恢复。窄于 700dp 自动单列。
- `androidMain/ReaderWindow.kt`：隐藏系统栏、临时滑出系统栏、返回键、应用窗口亮度及退出恢复。手机菜单有亮度、搜索、定时翻页、书签、夜间、前后章、目录、背景、界面、设置。顶部书签添加，底部书签查看。同步图标先打开状态面板，再手动执行。手机进度条默认按章内原文比例，设置可改全书；桌面按全书。不是虚构的分页总数。
- `ReaderTools.kt`、`SettingsScreen.kt`：排版共用 TypeControls，滑条松手后提交并重排。衬线、黑体、系统由设备字体回退，可能相同；不内置字体包。字号、字距、行距、段距、边距、缩进、对齐、粗体、六色背景。搜索原文防抖 300ms，在 IO 调度器执行，最多展示 100 条。目录/书签按需创建行。
- `ReaderLayout.kt`、`PageRanges.kt`：原文窗口取前 6000、后 12000 UTF-16 单位，完整段落可越界。规则渲染保留 source 映射，按 `TextLayoutResult` 逐视觉行裁切，不把整篇长段强塞进一列。字号和主题不修改原文或版本号。排版仍由 UI 线程测量；不要据此宣称已解决所有低端机卡顿。

## 下一轮边界

本轮没有实现自定义字体导入、翻页动画、书架分组、作者/添加时间排序、在线封面、书源搜索和换源。后续如有书源返回 coverUrl，建议把缓存放在 bookId 的本地元数据层，优先用户封面、书源缓存、最后内置模板，不要把下载放入列表重组。作者、添加时间需先有真实字段。网络章节与 TXT 原文偏移不能直接互换。

现有 offline 与服务地址是两个 profile。首次填地址前先备份本地阅读记录；本包不提供跨 profile 自动迁移。云端、双设备冲突、局域网、不同清洗版本之间的进度迁移均未验收。不要把本次外部位置注入测试等同于真实同步。
