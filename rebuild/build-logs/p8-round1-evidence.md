# 0.8：阅读页边距/排版对齐示例 | 2026-12-29

用户反馈：“这个边距太难受了 看一下示例.jpg”。

## 修改

- `app/src/jvmShared/kotlin/App.kt`：
  - `Prefs` 新增 `layoutRev: Int = 0`；`defaultPrefs(false)`（安卓）改为 `fontSize=19, lineSpacing=1.72, columns=1, marginDp=28, paragraph=12, layoutRev=1`，桌面 `marginDp=40, layoutRev=1`。
  - `loadPrefs`：安卓且 `layoutRev < 1` 时一次性迁移 `marginDp 13→28`、`paragraph 4→12`、`layoutRev=1` 并写回 `prefs.json`（只改旧默认值，不覆盖用户改过的字号等）。
- `app/src/jvmShared/kotlin/Reader.kt`：
  - 上下留白 `vertical = if(desktop) 46.dp else 32.dp`（安卓原 13.dp）。
  - 新增 `raw`（`pos` 所在行）与 `at`：翻页模式下 `at = pageStartAt(raw, …)` 吸附到规范页首（滚动模式保持原行为），保证 seek/同步/旧进度打开后仍落在规范页网格上，前后翻可逆。
- `app/src/jvmShared/kotlin/ReaderLayout.kt`：
  - 章节标题 `TextAlign.Center`；标题与书尾「— 全书完 —」改用固定列宽约束 `Constraints(minWidth=width, maxWidth=width)` 测量——`Constraints(maxWidth=width)` 时 Compose 会把布局宽度收缩为文字固有宽度，居中/对齐无效（body 行不变）。
- `app/src/jvmShared/kotlin/PageRanges.kt`：
  - `pageStartBefore` 改为按章首锚点重放页网格（`chapterAnchor` + `pageBoundaries` 取下标为 `columns` 倍数的起点）。原 `walkBack` 在“章首把上一页截短”时会多退一页（如安卓上从 886 回退得到 555 而非 714）。
  - 新增 `pageStartAt`：所在页的规范页首。
- 版本：`versionCode=8` / `versionName="0.8"`（build.gradle.kts、Main.kt、App.kt 默认；ReaderRenderTest screens 版本号同步）。
- 测试：`PageRangesTest` 新增 `positionsSnapToCanonicalPageStarts`（14 条断言）；`ReaderTest` 默认值断言改 `marginDp=28 / paragraph=12`。

## 实测证据

1. 全量测试：`./gradlew :core:desktopTest :app:desktopTest` BUILD SUCCESSFUL —— core 24 + app 22 = **46 条全绿**
   （ReaderRenderTest 8、PageRangesTest 5、ReaderTest 3、RuleDocTest 6）。20 张快照重新生成，
   不变量成立：next==external（Android `0190dd135f87` / Desktop `2d47ea28492e`），
   return==read（Android `2cdd672f607f` / Desktop `40c09696cb7c`）——标题居中使 read/return 哈希较 0.7 变化。
2. 无头快照 `app/build/reader-snapshots/read-Android.png`（390×844）：左右边距 28dp（7.2%）、居中加粗章节标题、
   段间距 12dp、顶部留白 32dp；对照 `C:\Project\Yuedu\示例.jpg`（侧边距 62/873≈7.1%、居中标题、明显段距）。
3. 真机 vivo V2408A（`192.168.5.62:41455`，0.8，versionCode=8 / versionName=0.8）：
   - 升级前 `prefs.json`（`build-logs/phone-08-prefs-before.json`）：marginDp 13、paragraph 4、无 layoutRev、fontSize 20、lineSpacing 1.72。
   - 安装 0.8 启动后（`build-logs/phone-08-prefs-after.json`）：marginDp 28、paragraph 12、layoutRev 1，fontSize 20 / lineSpacing 1.72 原样保留。
   - 截屏 `build-logs/android-08-read1.png`：p0-sample（升级前库中 pos=555）打开吸附到第二章页首 443，
     居中「第二章 晚风」、宽边距与段距、首行缩进。
   - 真机点击翻页（checkpoint 轨迹）：443 → 714 → 886（第三章页首），左点 886 → 714 → 443，双向可逆（`build-logs/phone-08-final.db`）。
   - logcat 无 FATAL；返回后留在书架。

## 尚未完成

- 示例底部页脚（章节名 + 页码/百分比）未做：本应用阅读页没有页脚条，且页码需跨窗口统计整章页数。
- 桌面端已有 `prefs.json` 不做边距迁移（仅新默认/新装生效）；桌面滚轮与新版窗口仍需用户重启 `gradlew.bat :app:run` 实测。
- `验收.md` 手测项、局域网传书等既有缺口未变。

## 下一步

1. 用户手机实测观感：边距/段距/居中标题是否接近示例，若还需微调只改 `Prefs` 默认值与 `layoutRev` 迁移。
2. 如需页脚信息条，再单独做（章节名 + 页 x/y + 百分比）。
