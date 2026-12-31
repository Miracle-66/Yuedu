# 0.13：0.12 核心增量包应用 + Android/桌面平台适配与翻页动画 | 2026-12-31

来源：用户交付 `Yuedu-0.12-core-fix.zip`（基于提交 `674b8aa` 的核心代码改造包），要求先按包内 README
检查基线、应用 `yuedu-core.patch` 并跑完整 desktopTest；核心模块不重新设计同步协议/同步管理器/分页逻辑；
保留数据库与用户数据兼容性；通过后按 README 第四节做 Android、Windows 平台适配与剩余交互功能。
**未实机验证的功能不得标记为已验收**；禁止清库、删测试、降低断言。

## 一、基线检查与补丁应用

- 仓库 HEAD：`674b8aa`（`Apply 0.10 audit fixes and add P11-P12 evidence`），与包内 README 基线一致。
- `git apply --check` / `git apply` 成功；由于本机 `core.autocrlf=true` 会把补丁结果写成 CRLF，
  按包内说明改用 `overlay/rebuild/` 的 18 个 LF 文件覆盖，**18/18 SHA-256 与 manifest.json 一致**。
- 新增 5 文件：`app/.../CoordinatorTest.kt`、`ReviewReader12.kt`、`PageCheckpoints.kt`、`SyncCoordinator.kt`、
  `core/.../Review12.kt`；修改 13 文件（`Reader.kt`、`App.kt`、`Sync.kt`、`ProgressStore.kt`、`Library.kt` 等）。
- 增量测试：`core 33 + app 35 = 68 条全绿`（较补丁前 57 + 11）。未改动数据库结构与同步协议。

## 二、0.13 平台适配与交互功能（本轮新增）

版本：`versionCode=13 / versionName="0.13" / packageVersion="0.13.0"`；`Main.kt`、`App.kt` 默认版本、
`ReaderRenderTest` 同步 0.13。

### 1. Android 系统栏沉浸与稳定 Insets（`androidMain/ReaderWindow.kt`、`desktopMain/Main.kt`、`Reader.kt`）
- 新增按平台声明的 `@Composable fun stableBarsPadding(): Modifier`：安卓用
  `WindowInsets.statusBarsIgnoringVisibility` + `navigationBarsIgnoringVisibility` 的 `windowInsetsPadding`
  （菜单开闭/栏显隐不影响占位，避免重排）；桌面返回 `Modifier`。`Reader` 根容器非桌面分支改用它。
- `ReaderWindow(full, night, reading, volumeTurn, onTurn, back)`：
  - `reading = (panel=="")`：正文态 `controller.hide(systemBars)` + `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`；
    菜单态 `show(systemBars)` + `BEHAVIOR_DEFAULT`。
  - `DisposableEffect` 进入时记住原始 `systemBarsBehavior` 与状态/导航栏图标明暗；`onDispose` 恢复
    `show(systemBars)` 与 `systemBarsBehavior`（离开阅读页交还系统）。
  - `night` 变化只调 `isAppearanceLightStatusBars/NavigationBars = !night`，`onDispose` 恢复初始明暗。
  - `BackHandler(onBack)` 保留旧返回键接管。
- 桌面 `ReaderWindow` 仅保留全屏逻辑（新签名占位）。

### 2. 音量键翻页（默认关闭，`App.kt`、`Reader.kt`、`ReaderTools.kt`、`ReaderWindow.kt`、`MainActivity.kt`）
- `Prefs` 新增 `volumeKeys: Boolean = false`（旧 prefs.json 无该字段时 Gson 走缺省构造保持默认关闭；
  `ReaderTest.defaultsAndLegacyPreferences` 增加 `assertFalse(old.volumeKeys)` 与往返断言）。
- 排版面板（仅安卓）新增「音量键翻页」chip，默认未选中（快照 `type-Android.png` 可见）。
- `ReaderWindow`：`reading && volumeTurn && 窗口聚焦` 时才设置 `VolumeKeys.handler`，其余情况/离开组合时清空，
  后台自动交还系统；handler 用 `rememberUpdatedState` 取最新 `turn`。
- `MainActivity.dispatchKeyEvent`：仅当 handler 非空且为 `KEYCODE_VOLUME_UP/DOWN` 时拦截——只对
  `ACTION_DOWN && repeatCount==0` 调用 `handler(-1/+1)`（单次按下走 `turn`），`ACTION_UP` 与长按
  （`repeatCount>0`）直接吞掉不重复提交；handler 为空时 `super` 交还系统。面板打开（`reading=false`）、
  非阅读页、失焦均不截获。

### 3. 翻页短平移动画（`Reader.kt` 新 `PageTurn`/`PageSlice`/`turnProgress`）
- 仅分页模式（`!prefs.scroll`）：`turn(dir)` 在目标页已由当前 `rows/starts` 准备好后创建 `PageTurn`，
  用 `PageSlice` 画出旧页/新页两层，`graphicsLayer{ translationX }` 做 160ms 短横移（三次缓出）。
- 完成时仅当该 turn 仍是当前项才 `pageTurn=null` 并调用一次 `onMoved(target)`（提交原文位置）；
  提交前比较 `livePos`，外部已到达同位置不重复提交。
- 取消：排版/尺寸/列数/滚动模式等布局键变化（`LaunchedEffect(width,height,count,prefs…布局字段)`）、
  外部位置变化（`LaunchedEffect(pos)` 且 `pos != ownCommit`）、切书（`key(edition)` 整棵组合重建）、
  显式 `jump()` 均立即清空 `pageTurn`，不提交；后台窗口重载（`anchor` 平移换 `rows`）**不取消**，
  以首行字符偏移 `fromSource/toSource` 在新 `rows` 中重定位切片。
- 调试中修复的 3 个实现问题：
  1. Compose `Animatable` 在 `ImageComposeScene`（测试）的帧时间戳不前进，动画永不结束 →
     改为 `withFrameNanos` 逐帧推进 + `System.nanoTime()` 计时（真机仍按帧调度，测试可完成）。
  2. `ReviewReader12.movingWindow` 逐点往返出现重复值：`anchor` 平移导致的后台窗口重载换 `rows` 时把
     进行中的动画取消（吞吐一页丢失）→ 改为偏移重映射、仅布局键取消。
  3. 提交后若在重组前再次点击，`LaunchedEffect(pos)` 重启会误杀新动画 → 增加 `ownCommit` 判定只取消
     非自身提交的位置变化；`livePos` holder 解决陈旧闭包下重复/漏提交。
- 新增 `app/src/desktopTest/kotlin/ReaderAnimationTest.kt` 3 条：动画完成前不提交、完成后仅一次提交；
  修改字号立即取消不提交；外部跳转立即取消不提交。断言未放宽。

### 4. 视觉微调（`Reader.kt`、`ReaderTools.kt`、`App.kt`）
- Windows/桌面：顶部工具栏背景 `Color.Transparent`（透明图标层，不再有顶栏色带），顶部分隔线仅安卓显示；
  底部面板 `theme.bg.copy(.95f)`。
- 手机：顶/底工具栏用独立面板色 `panelBg = lerp(bg, fg, .05)`（夜间 `.10`）。
- 目录「准备中」与「空目录」分离：`App` 维护 `chaptersLoading`（进入阅读页后台建章期间为 true，
  完成/离开复位），传给 `Reader`→`ReaderPanel`/`AndroidTocOverlay`：加载中显示「正在准备目录…」，
  加载完无章显示「当前规则未识别到章节」。
- 桌面渲染快照复核：`app/build/reader-snapshots/{read,menu,type}-{Android,Desktop}.png` —— 手机面板色与
  「音量键翻页」chip、桌面透明顶栏均可见。

## 三、测试与产物

- `.\gradlew.bat :core:desktopTest :app:desktopTest --rerun-tasks` → **BUILD SUCCESSFUL**，
  **71 条全绿**（core 33 + app 38 = 补丁 68 + 新增 `ReaderAnimationTest` 3；failures/errors 0）。
- `.\gradlew.bat :app:assembleDebug :app:createDistributable` → **BUILD SUCCESSFUL**。
- 安卓：`app/build/outputs/apk/debug/app-debug.apk`（14.0MB，versionCode=13 / versionName=0.13）——**未能安装到真机**。
- 便携版：`dist/Yuedu-0.13.0-win-x64.zip`（98.9MB，含 `Yuedu/Yuedu.exe + runtime/ + app/`）；旧 `Yuedu-0.12.0` 已删。
- 临时调试文件（`ScratchAnimTest.kt`、`ScratchLongBookTest.kt`）均已删除，未进入仓库。

## 四、长书基准（仅 Windows/JVM desktopTest 场景，非真机）

同一场景 390x844 安卓布局、默认手机 prefs、真实 `LibraryRepository.importTxt(rules=默认规则)` + `Reader` 场景；
生成书每 40 行一章。三轮结果一致（下方取第三轮）：

|大小|导入(含索引+目录)|章数|重开 open|目录读取|首个可读帧|连续翻页均值/最大|随机远跳首帧|
|---|---|---|---|---|---|---|---|
|1 MB|157 ms|141|2 ms|8 ms|280 ms|187 / 235 ms|36 ms|
|10 MB|265 ms|1384|2 ms|5 ms|139 ms|175 / 179 ms|35 ms|
|50 MB|1008 ms|6884|4 ms|14 ms|115 ms|176 / 185 ms|33 ms|

说明：桌面 JVM 结果，**不代表安卓真机**（首次导入、低端机首屏/目录耗时与翻页流畅度未实测）。
翻页均值≈160ms 动画 + 5ms 轮询步长；随机远跳为首个非空渲染帧。

## 五、未验证 / 剩余风险（如实标注）

- **真机验证未执行**：本轮 `adb connect 192.168.5.62:41455` 连接失败、`ping 100% 丢包`，
  `adb devices` 仅残留 `offline` → 0.13 APK **未安装**，以下功能仅代码实现 + JVM 渲染/单测验证，
  **未实机验收**：① 沉浸系统栏隐藏/菜单显示/离开恢复与图标明暗；② 稳定 Insets 菜单开闭不重排；
  ③ 音量键开关默认关、正文截获/长按不重复/面板与后台不截获；④ 动画真机观感、旋转、手势导航、Windows 高 DPI、
  触控板连续小增量；⑤ 安卓长书（导入/首屏/目录/翻页）实测。
- README 第四节 1、2（双端真实同步/局域网互传联合验收）本轮未执行（需第二端与在线设备）。
- 恢复真机后复测步骤：`adb connect 192.168.5.62:41455` → `adb install -r app/build/outputs/apk/debug/app-debug.apk`
  → 开书看状态栏隐藏、点中心出菜单看栏恢复、返回书架看图标明暗恢复；排版面板开「音量键翻页」后
  `adb shell input keyevent 24/25` 翻页且长按不连翻；关开关后按键恢复系统音量；`run-as` 读
  library.db 核对 checkpoint 位置与 `moves` 仅 +1；后台切回后音量键交还系统。

## 六、本轮改动文件

- 平台适配：`app/src/androidMain/kotlin/ReaderWindow.kt`、`MainActivity.kt`；`app/src/desktopMain/kotlin/Main.kt`；
  `app/src/jvmShared/kotlin/{Reader.kt,ReaderTools.kt,App.kt}`；`app/build.gradle.kts`。
- 测试：`app/src/desktopTest/kotlin/{ReaderAnimationTest.kt(新),ReaderRenderTest.kt,ReaderTest.kt}`。
- 补丁本体：见第一节（18 文件，SHA-256 与清单一致）。
