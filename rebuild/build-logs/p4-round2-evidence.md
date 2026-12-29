# 增量包 01 / 0.4 安卓真机验证 | 2026-12-29

设备：vivo V2408A（PD2408，1440x3168），无线调试
`192.168.5.62:41455`（同时出现 mDNS 传输，命令用 `-s` 指定 IP 那条）。
安装：`adb -s … install -r app/build/outputs/apk/debug/app-debug.apk` → `Success`；
`dumpsys package dev.personal.yuedu` → `versionCode=4 minSdk=26 targetSdk=35 versionName=0.4`。
全部验证只用 `adb` + 语义 dump + 截图 + 拉库，无桌面键鼠注入。

## 1. 书架（冷启动）

`node checks/phone-ui.mjs list`（`build-logs` 未存原始 dump，关键节点如下）：

- 标题「我的书架」、搜索、导入 TXT、「4 本」、仅看收藏、排序「阅读时间」、网格/列表切换；
- 三列网格：`打开：big-phone`（徽章「本机待传」、进度「1.12%」）、`打开：迁移书一`（未读）、
  `打开：迁移书二`（未读）、`打开：p0-sample`（未读），每卡带「更多」；
- 底部导航：书架 / 统计 / 设置。

## 2. 统计页

点「统计」→ 本机设备 android、今日「不足 1 分钟」、近七天「1 分钟」、总计「4 分钟」、
近七天柱状图（12-23…12-29）、按书：迁移书一 2 分钟 · 1 段、big-phone 1 分钟 · 3 段、
迁移书二 不足 1 分钟 · 1 段。

## 3. 设置页（四组齐全）

- 阅读默认：衬线/黑体/系统、粗体；字号 19、字距 0.0、行距 1.72、段距 4、边距 13；
  缩进 0/1/2 字；纸白/雾蓝/纯白/米黄/护眼/夜间；滚动、两端对齐、深色界面、还原阅读默认；
- TXT 规则卡片（说明文案可见）；
- 进度同步：服务根地址/令牌/设备名 android/验证连接/立即同步/待处理列表「big-phone 本机已保存」；
- 关于与诊断：折叠态「展开」+「版本 0.4 · 书籍 4 本」。

## 4. 库基线（`build-logs/phone-04-before.db`）

- `book=4`（p0-sample / big-phone / 迁移书一 / 迁移书二）、`imported=6`、`bookmark=2`、
  `reading_session=5`、`edition=4`、`local_file=4`；
- `checkpoint`（offline，v1-c36d3cc3…）：
  `{"dirty":true,"pos":13809,"profile":"offline","rev":0,"size":1229384}`。

## 5. 阅读页与只改字号回归

1. 点「打开：big-phone」开书。阅读正文用 Canvas 视觉行绘制（语义树为空属设计），
   截屏 `build-logs/android-04-read.png`：纸白主题、首行缩进 2 字、两端对齐、emoji 正常。
2. 点屏幕中心 → 工具条语义齐全：返回书架/添加书签/收藏/同步状态；全文搜索/自动翻页/书签/昼夜切换；
   上一章/50%/下一章；目录/背景/界面/设置。
3. 点「界面」→ 排版面板（字号 19 等）→ 点「增加字号」一次 → dump 显示「20」。
4. 关闭面板 → 回书架 → 拉库 `build-logs/phone-04-after-type.db`：
   **checkpoint.state_json 与基线逐字节相同**（pos=13809, rev=0, dirty=true）；
   新增一条 `reading_session`（active_ms=103789）；`files/prefs.json` 已落盘 `"fontSize":20`。

## 6. 翻页、重启续读、目录、返回键

1. 重开 big-phone，点正文右侧（1300,1700）→ 翻到下一页（`build-logs/android-04-read-next.png`，
   字号 20，段落 31→39 起）；回书架 → `phone-04-after-turn.db`：
   checkpoint pos **13809 → 14217**（+408），rev=0、dirty=true；书架卡片进度变「1.16%」。
2. `am force-stop` 后重启 → 书架仍「1.16%」→ 开书 logcat：
   `YueduDiag open edition=v1-c36d3cc33 ms=2 pos=14217 units=1229384`；
   `build-logs/android-04-resume.png` 与 `android-04-read-next.png` **SHA-256 完全相同**
   （`ad977d89ed10d4dd963ec0d79f96277e44e0b832cb9ab7101516dd674d2f02f8`）→ 冷启动续读像素级一致。
3. 目录面板：目录/书签/全文搜索三标签；章节列表「第5章 山径5」…「第17章 山径17」（当前章定位）。
4. 阅读页按系统返回键 → 回到书架；最终库 `phone-04-final.db` checkpoint 仍 pos=14217。

## 7. 桌面端目视（无头快照）

未开桌面窗口。逐张查看 `app/build/reader-snapshots/` 中 Desktop 快照：
`shelf-Desktop`（8 本封面网格、搜索、排序「阅读时间」）、`read-Desktop`（双列衬线）、
`menu-Desktop`（顶部图标 + 底部进度条）、`type-Desktop`（界面面板）、`external-Desktop`，
与 0.4 设计一致；Android 快照同 JVM 布局，替代不了实机（实机见上）。

## 尚未完成 / 手测项

- `build-logs/native-01/验收.md` 的人工手测项未做：刘海/横屏、软键盘、自动翻页计时、
  系统亮度恢复、千章目录性能等（需用户手持操作）。
- 跨端同步/冲突/局域网/Cloudflare 仍不在本轮范围。

## 下一步

1. 用户按 `build-logs/native-01/验收.md` 手测清单抽测。
2. 仍延后：局域网传书（完整规范）、Legado 精细定位映射、Koodo 源、Cloudflare 上线、自动同步调度。
