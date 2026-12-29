# 增量包 01 接入与无头验证 | 2026-12-29

来源：`Yuedu-Native-01.zip`（增量包，基线 `602b7c1`，只改 `rebuild/app`，未动 core/表/协议/Worker/局域网）。
包内 `README.md`、`验收.md`、`素材来源.md`、`tests.txt`、`manifest.json`、`LUCIDE-LICENSE.txt`
归档在 `build-logs/native-01/`，许可随源码 `rebuild/LUCIDE-LICENSE.txt`。

## 修改文件

- 覆盖/新增 `rebuild/app/src/**`（63 项，见 `build-logs/native-01/manifest.json`）：
  新增 `PageRanges.kt`、`ReaderLayout.kt`、`ReaderTools.kt`、`androidMain/ReaderWindow.kt`、
  `desktopTest/ReaderTest.kt`、`desktopTest/ReaderRenderTest.kt`、
  `commonMain/composeResources/drawable/ic_*.xml`（34 个 Lucide 图标）与 13 张 `yup*.jpg` 封面底图；
  更新 `App.kt`、`Reader.kt`、`ShelfScreen.kt`、`SettingsScreen.kt`、`Theme.kt`、`Metrics.kt`、
  `ReadTheme.kt`、`Icons.kt`、`desktopMain/Main.kt`、`app/build.gradle.kts`（接入 compose resources）。
- 保留未列出的本地文件：`Components.kt`、`Fmt.kt`、`RulesScreen.kt`、`StatsScreen.kt`、android 主题资源。
- 版本号：`versionCode=4` / `versionName="0.4"`（`app/build.gradle.kts`、`Main.kt`、`MainActivity.kt`、`App.kt` 默认值）。
- 新增工具：`checks/verify-pack.mjs`（按 manifest 校验基线与包内哈希）。

## 已实测证据

1. **合并前校验**：`node checks/verify-pack.mjs ../.native-01/manifest.json . ../.native-01`
   → `entries=63 ok=63 before_mismatch=0 zip_mismatch=0`（本地树与基线逐文件一致，无手工合并冲突）。
2. **测试**：`./gradlew :core:desktopTest :app:desktopTest` BUILD SUCCESSFUL。
   core 24 条（`core/build/test-results/desktopTest/*.xml`，与原基线相同）；
   app **5 条**全绿：`ReaderTest` tests=3、`ReaderRenderTest` tests=2，failures=0（`app/build/test-results/desktopTest/*.xml`）。
3. **无头渲染快照**（`ImageComposeScene`，不开窗口）：`app/build/reader-snapshots/` 14 张
   `shelf/read/menu/type/next/external/return × Desktop/Android`。SHA-256 前缀：
   `next-Desktop == external-Desktop`（900053414bd7）、`next-Android == external-Android`（033587b26d44）、
   `return-* == read-*`（逐字节一致，验证「注入位置=手动翻页」「退出面板回到原位」），其余屏互异。
   （Android 快照是同一 JVM 上选择手机布局，不是实机或模拟器。）
4. **APK**：`./gradlew :app:assembleDebug` BUILD SUCCESSFUL；
   `merged_manifests/debug/processDebugManifest/AndroidManifest.xml` → `versionCode="4"`、`versionName="0.4"`。
5. **桌面实跑一次**：`:app:run` 正常启动（标题「阅川」），打开既有书续读
   `YueduDiag open edition=v1-561ac00f1 ms=5 pos=1329 units=2674`（沿用原 checkpoint）。
6. **库契约未变**：`node checks/check-desktop-db.mjs` → `user_version=0`，
   `tables=book,bookmark,chapter,checkpoint,edition,imported,local_file,reading_session`，
   `book=1 edition=1 local_file=1 chapter=6 checkpoint=1 imported=0`。

## 取证方式调整

用户反馈桌面点击/截图脚本会抢占前台焦点。本轮起**停用**依赖 `SetForegroundWindow` 的
`checks/desktop-ui.ps1`、`checks/shot.ps1`、`checks/capture-window.ps1` 逻辑驱动；
桌面验证改用无头测试 + `reader-snapshots` + 日志/库断言，安卓验证只用 `adb`。

## 尚未完成

- 安卓实机：`adb devices` 当前无设备（此前无线调试连接已断开），0.4 未安装；
  语义 dump、库断言、只改字号 `state_json` 不变的真机回归待手机重新连上后执行。
- 手机端系统全屏/亮度恢复、横屏、软键盘、返回键等 `验收.md` 所列手测项未做。
- 跨端同步/冲突/局域网/Cloudflare 验收不在本轮范围，未做。

## 下一步

1. 手机打开无线调试（或插 USB）后：`adb install -r app/build/outputs/apk/debug/app-debug.apk` →
   `node checks/phone-ui.mjs list` 断言 我的书架/阅读统计/设置/更多：… 节点 →
   `node checks/pull-phone-db.mjs` 断言表与计数。
2. 按 `build-logs/native-01/验收.md` 的「接包后优先手测」清单逐项人工手测（可由用户自行操作）。
3. 仍延后：局域网传书（完整规范）、Legado 精细定位映射、Koodo 源、Cloudflare 上线、自动同步调度。
