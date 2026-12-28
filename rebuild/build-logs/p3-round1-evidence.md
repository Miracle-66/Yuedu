# P3 界面重做（第一轮）证据 | 2026-12-28/29

取向：桌面外观参考 Koodo、安卓外观参考 Legado（只借外观数值，不搬功能与代码，
见 GUIDE.md:14「不复刻 Koodo」、docs/01-product.md:5）。功能语义与 P0/P1/P2 全部保持不变。

## 修改文件

新增 `app/src/jvmShared/kotlin/`：
- `Theme.kt`（桌面/安卓昼夜四套配色）、`Metrics.kt`（平台尺寸唯一来源 + `LocalPlatform`/`LocalMetrics`）
- `ReadTheme.kt`（纸页/纯白/米黄/护眼/夜间五套正文主题）、`Fmt.kt`（百分比/时长/相对日期）
- `Icons.kt`（Canvas 手绘 18 个字形 + 带语义描述的图标按钮）、`Components.kt`
  （SectionCard / StatusBadge / SyncChip / CoverPlaceholder / TopBar / PanelSheet / SliderRow / ProgressBar）
- `ShelfScreen.kt`、`StatsScreen.kt`、`RulesScreen.kt`、`SettingsScreen.kt`

改写：`app/src/jvmShared/kotlin/App.kt`（状态与回调保持原样，新增导航与读模型接线）、
`app/src/jvmShared/kotlin/Reader.kt`（`paginate`/`Page`/`RenderedLine`/`jump` 原样保留，chrome 改为可隐藏 + 抽屉/底部面板 + 页滑块）、
`app/src/desktopMain/kotlin/Main.kt`（1080×700dp 居中窗口、标题「阅读」）、
`app/src/androidMain/kotlin/MainActivity.kt`（enableEdgeToEdge + 版本号取自 packageInfo）、
`app/src/androidMain/AndroidManifest.xml`、`app/build.gradle.kts`（versionCode=3 / versionName="0.3"）。

core（只加查询，不动表）：
- `core/src/commonMain/sqldelight/yuedu/db/Library.sq` +`lastReadByBook` +`checkpointsOfProfile`
- `core/src/jvmStore/kotlin/ShelfView.kt`（`BookMeta` / `readBookMeta`，纯只读）
- `core/src/desktopTest/kotlin/ShelfViewTest.kt`（4 条）

工具：`checks/{png-pixel.ps1,print-window.ps1,shot.ps1,screen-info.ps1,session-state.ps1,check-desktop-db.mjs}`；
`checks/capture-window.ps1`、`checks/desktop-ui.ps1` 改为标题包含匹配（中文标题）。

## 已实测证据

1. `./gradlew :core:desktopTest` 全绿 **24 条**（原 20 + ShelfViewTest 4）：
   ShelfViewTest tests=4 failures=0；RuleSearchStatsTest 4；LibraryTest 9；MigrationTest 5；
   MigrationEvidenceTest 1；ProgressStoreTest 1（`core/build/test-results/desktopTest/*.xml`）。
   ShelfViewTest 含「投影前后 `checkpoint.state_json` 逐字节不变」的只读证明。
2. `./gradlew :app:compileKotlinDesktop :app:compileDebugKotlinAndroid` BUILD SUCCESSFUL；
   `./gradlew :core:desktopTest :app:assembleDebug` BUILD SUCCESSFUL。
3. 版本证据：`app/build/intermediates/merged_manifests/debug/processDebugManifest/AndroidManifest.xml`
   `android:versionCode="3"` `android:versionName="0.3"` `android:theme="@style/Theme.Yuedu"`（仍为开发包，非安装包）。
4. 库契约未变：`node checks/check-desktop-db.mjs` → `user_version=0`，
   tables=book,bookmark,chapter,checkpoint,edition,imported,local_file,reading_session（8 张，无新表），
   book=1 edition=1 local_file=1 chapter=6 checkpoint=1 reading_session=2 imported=0。
5. 图标零新依赖：`:app:dependencies --configuration desktopCompileClasspath` 显示 material3 1.8.2
   **不含** material-icons 工件，故 `YIcons` 用 Canvas 绘制（`ImageVector`/图标库均未引入）。
6. 桌面实跑：`:app:run` 无异常输出；`checks/shot.ps1`（PrintWindow，避免被其它窗口遮挡）取得
   `build-logs/p3-desktop-1.png`（书架）与 `p3-desktop-2.png`。像素采样：
   侧栏 `#FAFAFB`、内容区 `#FFFFFF`、选中项 `#DCEEFB`（与设计配色一致，浅色主题生效）。

## 尚未完成（明天继续）

- **手机锁屏（面部解锁）**：0.3 APK 安装被系统安装器拒绝（`adb install` exit 1），
  因此安卓侧「安装 → uiautomator 语义 dump 断言 → pull-phone-db 断言」本轮未做。
- 桌面各屏（阅读页 chrome / 目录·书签·查找抽屉 / 排版面板 / 页滑块 / 统计 / 设置四组）截图与**人工目视确认**：
  本轮只确认了书架屏与配色像素，其余屏尚未逐一点击取证。
- 「只改字号后 `checkpoint.state_json` 逐字节不变」的真机回归（代码层面已保证：
  排版写回只走 `onPrefs`→`savePrefs`，不调 `onMoved`；见 App.kt 与 Reader.kt 接线）。
- 门槛复测：大书再次打开计时（P1）、改规则同句可定位、迁移双跑计数——本轮由 24 条测试覆盖核心，
  真机复测待手机解锁后一并做。

## 边界声明

只取 Koodo（侧栏 190、书卡 133×201、封面 105×150、抽屉 299、圆角/间距节奏）与
Legado（封面 66×90、16/13sp 字号、点中心唤出顶底栏、目录/书签 Tab、色板卡）的**外观数值与交互习惯**，
未搬 Electron/账户/网盘/插件/书源引擎/ReadView 代码。正文主题与排版不参与 edition 身份与布局缓存键。

## 下一步

1. 手机解锁后：`adb install -r app/build/outputs/apk/debug/app-debug.apk`（必要时点「继续安装」）→
   `node checks/phone-ui.mjs list` 断言 书架/统计/设置/更多：…/目录/书签/排版 节点 →
   `node checks/pull-phone-db.mjs` 断言表与计数 → 只改字号后 `state_json` 不变。
2. 桌面逐屏截图 + 目视确认，必要时按反馈微调间距与配色。
3. 仍延后：局域网传书（完整规范：二维码+一次性会话+证书指纹）、Legado 精细定位映射、Koodo 源、
   Cloudflare 上线、自动同步调度。
