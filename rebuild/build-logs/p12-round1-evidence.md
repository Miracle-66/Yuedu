# 0.12：安卓阅读界面整改 + Legado 风格工具栏重排 | 2026-12-30

来源：用户两条需求（阅读界面 5 点问题 + 「工具栏太散乱，去看 Legado 怎么做的」），
参考截图 `C:\Project\Yuedu\示例1.jpg`（Legado 阅读菜单）与 `示例2.jpg`（Legado「界面」面板）——
**只做参考、不照抄**。本轮按要求**不跑真机点按验证**，以单元测试、桌面渲染快照与源码核对为准。

## 一、阅读界面 5 点整改（安卓）

1. **阅读时留出状态栏空间** — `app/src/jvmShared/kotlin/Reader.kt`：`BoxWithConstraints` 非桌面分支
   追加 `.statusBarsPadding().navigationBarsPadding()`，正文不再顶到状态栏；`ReaderWindow.kt` 保留系统栏、
   仅按纸色调整栏图标明暗（无沉浸式隐藏）。效果等同 legado「状态栏下留白」。
2. **底部阅读信息栏**（此前底栏一大片空）— `Reader.kt` 新增 `ReaderFooter`：三段式 `时间(HH:mm，每 15s 刷新)
   · 章节/页码(第 x/y 页，无页信息时回退为本章百分比) · 总进度% · 电量%`；`footerH=26.dp`，
   正文底部 `vBottom=footerH+6.dp` 让出空间；电量桌面端为 null 自动省略。`Fmt.kt clockText`、
   `androidMain/Battery.kt`（真机电量，占位 `desktopMain/Battery.kt` 返回 null）。
3. **目录改全屏 + 可搜索章节** — `app/src/jvmShared/kotlin/ReaderTools.kt` `AndroidTocOverlay`：由抽屉式改为
   全屏覆盖层，顶部标题 + `搜索章节` 输入框（`placeholder="搜索章节"`，实时过滤章节列表），点击章节 `jump`。
4. **删除亮度设置（跟随系统）** — 移除 per-app 亮度选项；`ReaderWindow.kt` 注释明确「No immersive hiding,
   no per-app brightness」。`rg -i brightness` 仅剩该注释，无实现残留。
5. **工具栏整体重排（见下）** — 解决「上面按钮几乎全废、下面功能相互包含冗余」。

## 二、工具栏重排（Legado 风格，参考示例1/2 不照抄）

### 顶部栏（`Reader.kt` 移动端分支）
- 结构：`[← 返回] + 书名(16sp SemiBold, weight=1) + 冲突/同步徽标 + ⋮ 更多`。
- **删掉了原来平铺的一排零散图标**；把低频操作收进 `⋮` 下拉（收藏/取消收藏、同步状态）。
- 章节名独立成一行置于顶栏下方（12sp，`ink.copy(.55f)`，单行省略）——对应示例1 顶栏下的 `第364章 飞天`。

### 底部栏
- 第一行：`上一章(TextButton) | 进度条(移动端隐藏「%」文字) | 下一章`；章节/上一页/下一页按钮仅桌面保留。
- 第二行 **labeled 工具行**：6 个 48dp 等距槽位（`SpaceBetween`，图标 22dp + 11sp 标签）：
  `目录 / 排版 / 书签 / 搜索 / 自动·暂停 / 夜间`；激活态（夜间、暂停）用主题色高亮。对应示例1
  `目录/朗读/界面/设置` 的「图标+小字」等距风格。
- 移除旧的假拖拽把手与圆角面板顶部留白 hack；面板遮罩降到 `Black.copy(.20f)` 更轻。

### 排版面板（`ReaderTools.kt TypeControls`，对齐示例2 结构）
- 字体 chips：`衬线/黑体/系统` + `粗体`；
- 滑杆（`Adjust`：`− 滑杆 ＋ 数值`）：`字号 / 字距 / 行距 / 段距 / 边距`；
- `缩进 0/1/2 字`、主题色圆点（`Themes`）、`双列(桌面)/滚动/两端对齐`。
- 未照搬示例2 的「翻页动画/简繁/信息/共用布局」——本项目无对应能力，保持精简。

### 逐按钮检查表（消除冗余）
|区|按钮|作用|结论|
|---|---|---|---|
|顶部|←|返回书架|保留|
|顶部|书名+章节行|定位信息|保留（章节独立一行）|
|顶部|冲突/同步徽标|冲突或同步异常时出现，点击进同步面板|保留（仅异常时显示，避免噪声）|
|顶部|⋮更多|收藏/取消收藏、同步状态|合并冗余项|
|底部|上一章 / 进度条 / 下一章|章间跳转与全书定位|保留|
|工具行|目录|全屏可搜索目录|保留|
|工具行|排版|字体/字号/行距/段距/边距/缩进/主题/滚动|保留（合一，替代原来分散入口）|
|工具行|书签|书签面板|保留|
|工具行|搜索|全文搜索|保留|
|工具行|自动·暂停|自动翻页开关|保留（状态切换同一按钮）|
|工具行|夜间|昼夜主题切换|保留|
|桌面|顶/底/边角悬停面板|原桌面交互|**不变**|

## 三、测试与产物

- `.\gradlew.bat :core:desktopTest :app:desktopTest` → **BUILD SUCCESSFUL**，**57 条全绿**
  （core 26 + app 31，failures/errors 0）。
- `.\gradlew.bat :app:assembleDebug :app:createDistributable` → **BUILD SUCCESSFUL**。
- 桌面渲染快照对照：`app/build/reader-snapshots/menu-Android.png`（顶栏[← 标题 ⋮]+章节行+上一章/滑杆/下一章+
  6 项带字工具行），结构与示例1 一致。
- 便携版：`dist/Yuedu-0.12.0-win-x64.zip`（99.8MB，内含 `Yuedu/Yuedu.exe + runtime/ + app/`）；旧 `Yuedu-0.11.0` 已删。
- 安卓：`app/build/outputs/apk/debug/app-debug.apk`（13.9MB），真机 `dumpsys` 显示 `versionCode=12 / versionName=0.12`。
- 版本：`versionCode=12 / versionName="0.12" / packageVersion="0.12.0"`；`Main.kt`、`App.kt` 默认版本、
  `ReaderRenderTest` 同步 0.12。

## 备注 / 后续

- 本轮按用户要求**未做真机逐按钮点按验证**；正确性由 57 条单测 + 桌面快照 + 源码核对保证，用户自测为准。
- 审计 P2 余项仍未做：安卓音量键翻页、翻页动画（覆盖/滑动/仿真/滚动）、TTS 朗读。
