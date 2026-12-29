# 0.5：质感重做 + 滚轮翻页 + 分章规则管理 | 2026-12-29

用户反馈三点：界面质感差、桌面无鼠标滚轮翻页、手机端没有分章规则；并清理任务清单（#10–#53 旧仓库任务删除）。

## 修改文件

- `app/src/jvmShared/kotlin/Theme.kt`：修复 `when` 分支（原安卓亮色误用桌面配色）；重写四套配色
  （桌面 Koodo 暖纸：bg `#F6F3ED`、surface `#FFFDF9`、primary `#1F6C59`；安卓 Legado 蓝 `#039BE5`），
  补齐 surfaceContainer/outline/errorContainer 等槽位（避免默认紫灰）；统一 Typography 字号/字重/行高。
- `Metrics.kt`：railW 208 / cellW 150 / drawerW 312 / radiusCover 5(桌)4(安) / radiusCard 12(桌)14(安) /
  screenPad 28(桌)16(安) / gap 16(桌)10(安)。
- `Components.kt`：SectionCard（桌面 1dp 边框 + 1dp 阴影、圆角、标题区收束）；StatusBadge 圆角 5dp；
  ChipToggle；TopBar（24/22sp 标题、与内容左对齐）；PanelSheet 圆角与 32% 遮罩。
- `ShelfScreen.kt`：页头层级；搜索框 38dp 圆角 10dp；分段式网格/列表切换；网格卡片
  （封面 4dp 阴影 + 圆角、标题+更多、3dp 进度条+百分比/未读、徽章）；列表卡片（边框圆角、进度条、徽章）；
  空态（图标圆底 + 按钮）。
- `App.kt`：桌面侧栏（「阅」方标、阅川/TXT 本地阅读、42dp 选中项 10dp 圆角、右分隔线、暖纸底）；
  安卓底部 NavigationBar（surface 底、primaryContainer 指示器、顶部分隔线、Scaffold 背景）。
- `Reader.kt`：顶/底栏加底衬与 1dp 分隔；安卓底栏顶部 20dp 圆角 + 拖拽条、圆底工具按钮、
  图标+11sp 标签的底部入口；遮罩 16%→32%；**桌面鼠标滚轮翻页**（非滚动模式，
  `PointerEventType.Scroll`，>110ms 节流，下滚下一页/上滚上一页；滚动模式仍由 LazyColumn 滚）。
- `ReaderTools.kt`：RoundTool 圆底；Brightness 面板 24dp 圆角 + 描边 + 阴影；ReaderPanel 桌面 14dp
  圆角浮层 + 14dp 阴影、手机顶部 20dp 圆角 + 拖拽条；主题选中 2dp 描边。
- `ReaderLayout.kt`：章节标题前留段距。
- `SettingsScreen.kt`：「深色界面」改 Switch 行；TXT 规则卡「管理 ›」；输入框/按钮圆角 10dp。
- `StatsScreen.kt`：统计卡数值 20sp(桌)/16sp(安) 单行；柱状图（今日高亮、圆角、空日基线）；
  按书列表分隔线。
- `RulesScreen.kt`（重写）：分「分章规则」「显示规则」两区；`＋ 新增`（按分区默认 kind，
  对话框可切 分章/标题/正文，预填对应正则模板）；编辑对话框；**保存前 `store.parse` 校验**
  （重复 id、空 id、空正则、坏正则都拒绝并显示原因，原文档不动）；启停 Switch；同区内上移/下移；
  删除后重排；预览样章、保存、单书覆盖、高级 JSON、载入内置默认；纯逻辑抽成 `RuleDoc`。
- `app/src/desktopTest/kotlin/ReaderRenderTest.kt`：新增 `wheelTurnsPages`、`screens`（settings/rules/stats
  双端快照），snapshot 空帧阈值 20KB→8KB（stats 页近白）。
- `app/src/desktopTest/kotlin/RuleDocTest.kt`（新，6 条）：默认 2 分章 + 3 显示；新增分章规则并
  验证 `chapterOf("第7话 新的开始")=="chapter-1"`；重复 id/坏正则/空正则/空 id 被拒；损坏 JSON 返回 null；
  编辑保留 book 作用域与 enabled；同区移动只交换同类、边界 no-op；删除重排 order 10..40。
- 版本：`versionCode=5` / `versionName="0.5"`（build.gradle.kts、Main.kt、MainActivity.kt、App.kt 默认值）。

## 实测证据

1. `./gradlew :core:desktopTest :app:desktopTest` BUILD SUCCESSFUL：
   core 24 + app 13（ReaderTest 3、ReaderRenderTest 4、RuleDocTest 6）= **37 条全绿**。
2. 无头快照 `app/build/reader-snapshots/` 共 20 张：原 14 张 + `settings/rules/stats × Desktop/Android`。
   不变量仍成立（SHA-256 前 12 位）：`next-Desktop==external-Desktop`（900053414bd7）、
   `return-Desktop==read-Desktop`（2033b4821f48）、`next-Android==external-Android`（033587b26d44）、
   `return-Android==read-Android`（47bd6d4691c3）。
3. 滚轮：`wheelTurnsPages` 通过（Scroll dy=+1 → pos>0，dy=-1 → 回 0）；此前发现
   `rememberUpdatedState(::turn)` 在各重组间拿到的是首帧（rows 为空）的引用，改用 `turnRef` 数组在每次重组刷新。
4. 目视快照：桌面「我的书架」暖纸底 + 白色卡片；安卓书架 Legado 蓝；设置/规则/统计三屏双端正常
   （rules-Android 可见 分章规则 2 条 cn/en + 显示规则 3 条、编辑/上移/下移/删除/开关）。
5. APK：`./gradlew :app:assembleDebug` SUCCESS；`adb install -r` Success；
   `dumpsys package dev.personal.yuedu` → `versionCode=5 versionName=0.5`。

## 安卓 0.5 真机复测（vivo V2408A，无线 adb，用户启动阅川后执行）

- 书架：`我的书架` / `共 4 本` / 搜索 / 导入 TXT / 仅看收藏 / 排序「阅读时间」/ 分段 网格·列表；
  三列卡片：p0-sample 91.06%、big-phone 1.16%、迁移书一 未读、迁移书二 未读，前两张带「本机待传」；
  底部导航 3 项（蓝底胶囊指示器）。截屏 `build-logs/android-05-shelf.png`。
- 统计：今日 5 分钟 / 近七天 6 分钟 / 总计 9 分钟；柱状图 12-23…12-29；按书 4 行（big-phone 5 分钟 · 5 段 等）。
- 设置：字号 20、六主题、「深色界面」行、TXT 规则卡「管理 ›」。
- TXT 规则（设置 → 管理 ›）：`分章规则 2 条`（cn / en，badge「分章」）、`显示规则 3 条`
  （heading-space 标题 / example-ad 正文·字面 / private-fix 正文·单书·字面），每条 编辑/上移/下移/删除 + 开关，`＋ 新增`。
  - 真机操作：分章区 `＋ 新增` → 对话框（分章/标题/正文、chapter-1、预填分章正则）→ 确定 → `分章规则 3 条`；
    上移 chapter-1 → 顺序 cn, chapter-1, en；删除 chapter-1 → 回到 2 条；
    编辑 cn → 清空 id → 确定 → 红字「规则无效：Duplicate/empty id: 」，对话框不关闭；取消。
  - 未点「保存」，`run-as ... ls files/rules` 为空（未落盘）。
- 阅读页：打开 p0-sample → 工具条语义齐全（返回书架/添加书签/收藏/同步状态；全文搜索/自动翻页/书签/昼夜切换；
  上一章/91%/下一章；目录/背景/界面/设置），圆角底部面板 + 拖拽条 + 圆底按钮；返回书架。
- 库 `build-logs/phone-05-final.db`：checkpoint big-phone pos=14217、p0-sample pos=2435（91.06%）、rev=0、dirty=true；
  reading_session 新增本次 30s 会话；logcat 无 FATAL。

## 尚未完成

- `验收.md` 手测项（横屏、软键盘、亮度恢复、千章目录等）；桌面实际窗口的观感与滚轮手感需用户实测
  （桌面端只做了无头快照与滚轮单测，未开窗口）。
- 未改：局域网传书、Legado 精细定位、Koodo 源、Cloudflare、自动同步调度。

## 下一步

1. 用户实测桌面窗口（滚轮翻页、侧栏/卡片/面板观感）并按反馈继续调。
2. 仍延后：局域网传书（完整规范）、Legado 精细定位映射、Koodo 源、Cloudflare 上线、自动同步调度。
