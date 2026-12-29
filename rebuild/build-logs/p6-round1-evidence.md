# 0.6：新章另起一页 + 章节目录自愈 + 翻页闭包修复 | 2026-12-29

用户反馈：依旧不分章（测试文本也不分章）、新章节不会另起一页、电脑端依旧滚轮无法翻页、手机端只能往后翻不能往前翻。

## 根因

1. **新章节不另起一页**：`layoutRows` 只给章节行加段距，`columnStarts` 只按高度换列，章节标题随正文流排。
   阅读页里“看不出分章”，目录/上一章/下一章虽在但阅读页无章节页界。
2. **手机端 p0-sample 没有任何章节行**：真机 `chapter` 表里 `v1-561acf…`（p0-sample）0 行（旧版本导入、当时还没有分章重建；
   big-phone 有 400 行）。`repo.chapters(edition, chapterKey())` 为空 → 目录为空、上一章/下一章错乱（chapter=-1）。
3. **滑动翻页闭包过期**：拖动手势与自动翻页使用 `rememberUpdatedState(::turn)`（`turnNow`）。无头复现（调试打印）：
   `YEDU-DRAG end dx=402` 之后 `YEDU-TURN dir=-1 at=0 pos=0`（实际 pos=847）——状态变化后 `turnNow` 仍是旧 `turn`，
   滑动翻页无反应/错位。0.5 的滚轮已改用 `turnRef[0]=::turn`，其余入口未改。
4. **桌面滚轮**：0.5 代码无头测试通过；本轮另用一次性 scratch 验证真实 AWT 窗口路径（`ComposeWindow` 1080x700，
   向 SkiaLayer 派发 `MouseWheelEvent`，不注入系统输入、不置前台）：pos 0 → 822（scroll）→ 1627（move+scroll），
   真实窗口路径可用。用户 21:46 的桌面进程启动于 21:23（滚轮代码完成）之前，判断为旧进程未重启。

## 修改文件

- `app/src/jvmShared/kotlin/ReaderLayout.kt`：`VisualRow` 增 `chapter`（章节首行）；
  `layoutRows` 跳过空白行（`line.text.isBlank()`），避免 p0-sample 章前空行独占一页。
- `app/src/jvmShared/kotlin/PageRanges.kt`：`columnStarts(count,height,rowHeight,gap,breakBefore,columns)`——
  章节行强制另起一列，双列时补空列让新章落在下一页左列；新增 `walkBack`、
  `pageStartBefore(from,count,height,columns,rowHeight,gap,breakBefore)`——回翻在章节/页高停，
  先 walkBack 再按真实页界前移校准（章节前右列只剩单行时不丢行）。
- `app/src/jvmShared/kotlin/Reader.kt`：`starts` 传 `chapter` 与列数；`turn(-1)` 改用 `pageStartBefore`；
  删除 `turnNow`，tap / 键盘方向键 / 拖动 / 自动翻页 / 桌面滚轮全部统一 `turnRef[0]?.invoke(...)`。
- `app/src/jvmShared/kotlin/App.kt`：`openBook` 打开前检查当前规则快照下章节为空则
  `repo.rebuildChapters(...)` 自愈（打印 `YueduDiag chapters rebuilt`）；默认版本 0.6。
- `app/src/desktopTest/kotlin/ReaderRenderTest.kt`：新 `chapterStartsNewPage`（390x844 + p0-sample：
  每个章节起点都必须是一页的起点，任何一页不得跨过章节起点）、`turnsAreReversible`（双端 4 页前进再逐页后退）、
  `swipeTurnsPages`（双端触摸滑动：右滑回上一页、左滑下一页，各两次）；`drag` 触摸辅助；screens 版本号 0.6。
- `app/src/desktopTest/kotlin/PageRangesTest.kt`（新，4 条）：章节断列（单列）；双列时左列中段断章补空列、
  右列中段断章进下一页左列；回翻停在章节/页高；章节前右列只剩单行时回翻到上一页。
- 版本：`versionCode=6` / `versionName="0.6"`（build.gradle.kts、Main.kt、MainActivity.kt、App.kt 默认值）。

## 实测证据

1. `./gradlew :core:desktopTest :app:desktopTest` BUILD SUCCESSFUL：
   core 24 + app 20（ReaderRenderTest 7、RuleDocTest 6、PageRangesTest 4、ReaderTest 3）= **44 条全绿**。
2. 无头快照 20 张不变量不变（SHA-256 前 12 位）：`next==external` Desktop `900053414bd7` / Android `033587b26d44`；
   `return==read` Desktop `2033b4821f48` / Android `47bd6d4691c3`。
3. 无头复现 → 修复：Android 390x844 + p0-sample + DEFAULT 规则：
   - 修复前：`swipeTurnsPages` 滑动无反应（`YEDU-DRAG` 后 `YEDU-TURN` 的 at/pos 为旧值）；`chapterStartsNewPage` 跳过 443/885 等章节起点。
   - 修复后：`chapterStartsNewPage` visited 精确含 0/443/886/1329/1772/2215，无跨章页；`turnsAreReversible` 双端逐页可逆；
     `swipeTurnsPages` 双端正反滑动都通过。
4. 真机（vivo V2408A，0.6，versionCode=6 / versionName=0.6，`adb install -r`）：
   - 书架点 p0-sample：自愈重建，`chapter` 表新增 6 行（0..2215，ruleset `r1-e610d3c`）。
   - 翻页（p0-sample，从 2435 起）：tap 左 2435→**2215**（第六章 雨声起始）→1887；tap 右 2215→2535；
     swipe 右 2535→2215；swipe 左 2215→2535；再 swipe 右 →2215。
   - 连续 tap 左：2215→1887→**1772**→1439→**1329**→995→**886**→555→**443**→124→0；连续 tap 右：0→309→**443**→745→**886**→1186→**1329**。
   - 截屏 `build-logs/android-06-chapter.png`：第六章 雨声 标题在页面最顶部（新章另起一页）。
   - 目录面板列出 6 章（第一章 天光 … 第六章 雨声），点第六章雨声 → pos 2215。
   - big-phone：打开 18944 → tap 右 19352 → 19760 → tap 左 19352 → 18944 → swipe 右 18543 → swipe 左 18944。
   - 库 `build-logs/phone-06-final.db`：p0-sample 2215、big-phone 18944，rev=0 dirty=true；logcat 无 FATAL；应用留在书架。

## 尚未完成

- 桌面端：需**重启**应用（关闭旧窗口后 `gradlew.bat :app:run`）再试滚轮——21:46 的进程早于 0.5 滚轮代码；
  真实窗口路径已用一次性 scratch 验证，未保留自动测试（避免测试开窗）。
- 回翻的页界以“当前进入位置”为锚，与从书首一路翻来的页界可能差一页（章节起点总是精确对齐）。
- `验收.md` 手测项（横屏、软键盘、亮度恢复、千章目录等）仍待用户；局域网传书、Legado 精细定位、Koodo 源、
  Cloudflare、自动同步调度未做。

## 下一步

1. 用户重启桌面窗口实测滚轮翻页与新章另起一页（双列时新章落在下一页左列）。
2. 按反馈继续调（如需：回翻全局页界对齐、章节页眉样式加强）。
