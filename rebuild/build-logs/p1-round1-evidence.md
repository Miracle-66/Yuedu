# P1 日常阅读 — 第一轮真机验收证据（2026-12-28）

方法：adb + uiautomator 语义 dump + run-as 拉取 SQLite + logcat 计时（headless 为主，避免逐像素 GUI 点击）。
设备：vivo 真机 1440x3168（adb-10AF95129900AMJ）；Windows 桌面 JVM。
令牌/服务：本轮 P1 门槛聚焦本地阅读，未启用云同步（P0 已验双向续读）。

## 门槛 1：大书再次打开不整本扫描 — PASS（双端）

桌面 JVM 单测（core:desktopTest，14/14 通过）：
- 导入：3496584 bytes / 1229384 units / 54 blocks / 400 chapters，218 ms。
- 重开：pos=614692，lines=11，2 ms（import 141 ms）；只读目标块，不整本扫描。

真机（logcat System.out / YueduDiag）：
- 导入 big-phone.txt：`ms=502 bytes=3496584 units=1229384 reused=false`。
- 重开（首次打开）：`open edition=v1-c36d3cc33 ms=5 pos=0 units=1229384`。
- 冷启动后重开：`open edition=v1-c36d3cc33 ms=5 pos=968 units=1229384`。
- 重开 5 ms ≪ 导入 502 ms（约 100×），证明开书走稀疏索引而非整本解码。

身份一致：big-phone edition `v1-c36d3cc3341417480a78adff817c6279e8220ec521cdce3e10b51c510a40ddc7`
与桌面测试夹具完全相同；p0-sample edition `v1-561ac00f166b…`（2674 units）双端一致。
导入即建 400 章（ruleset r1-e610d3c3…，start 0..1226310）。

## 门槛 2：改规则后同一句可定位 — PASS

桌面单测 ruleChangeKeepsIdentityAndRelocatesSameSentence：改显示规则后 edition 不变，
保存用 Line.source[可见起点]、恢复用 displayIndex(规范位置)，同句可定位。

真机：UI 规则页启用 example-ad（去广告）显示规则 → “规则已保存”。
- edition 身份不变：v1-c36d3cc33414…，1229384 units。
- 进度不变：checkpoint pos=968 保留（改规则未写云、未移位）。
- 书内搜索返回规范源位置 3065 / 6135 / 9205 / 12275 …（“【示例广告】春天来了”行），
  跳转到 3065 后状态栏显示 3065/1229384，规范位置不受显示规则影响。

## 日常阅读功能真机抽查

- 托管导入：UI 选文件（文档分类）→ importTxt 流式解码 → 原子入库；书架显示 big-phone（1229384 单位）/p0-sample。
- 分页：双列翻页，3×下一页 → pos 968；状态“本地已改”；checkpoint 落盘 dirty=true。
- 统计：reading_session device=android active_ms=5070（前台有效阅读计时）。
- 冷启动持久：force-stop + 重启 → 重开恢复到 pos=968（5 ms）。
- 目录/查找/书签对话框均可打开；搜索命中规范位置并可跳转。
- 桌面 UI 冒烟：导入 p0-sample（DB book/edition/local_file/6 章），翻页写 checkpoint，
  目录第 4 章跳转 → checkpoint pos=1329（第四章 灯火 起点）。

## 本轮发现并修复的缺陷

1. 规则保存不重建派生目录：App.kt 规则页“保存”只 commit 快照，未调用 rebuildChapters，
   改章节规则后目录不更新。已修复：保存后按单书/全局重建受影响 edition 的目录。
2. 状态栏 insets：应用边到边绘制，顶栏按钮落在状态栏遮挡区（y<143）导致部分不可点。
   已修复：根 Column 加 statusBarsPadding()（桌面无状态栏 inset，不受影响）。

## 已知残留 / 说明

- 手机上 p0-sample 早期一次导入未建目录（0 章）；大书导入已证明导入即建 400 章正常，
  规则保存重建修复可补建。非当前导入路径缺陷。
- 真机规则测试时手输 cn 正则反斜杠转义多写一层，产生第二套 ruleset（chapter 共 800 行=400×2）；
  属测试数据瑕疵，身份与进度不受影响。
- 旧 P0 进度 JSON（pos=600 rev=5，旧 tunnel profile）仍在 files/，待配置相同服务地址后由
  migrateLegacyJournal 一次性迁入 checkpoint（P0 已验迁移逻辑）。

## 修改文件（本轮）

- app/src/jvmShared/kotlin/App.kt：导入/开书计时诊断 println；规则保存后重建目录；根 Column statusBarsPadding。
- checks/phone-ui.mjs：新增 adb 语义 dump/tap/swipe/文本输入助手（headless 真机驱动）。

## 收尾复核（已执行）

- 安装含 insets 修复的新包（lastUpdateTime 22:25:21）：书架顶栏下移到 y≈279，
  “规则”在自然中心 (771,279) 可点并进入 TXT 规则页；“返回”可回书架；
  “导入 TXT”在 (466,279) 可点并打开系统文件选择器。问题关闭。
- 真机测试残留的 per-book 规则覆盖文件已删除，规则回落到内置 DEFAULT；派生目录缓存多余行无害。
- core:desktopTest 复跑 exit=0（14/14 通过）。

## 下一步

- 如需 P1 完整回归：配置服务地址+令牌，跑新包双向续读/冲突/离线/令牌错误/进程被杀（复用 P0 驱动）。
- P2 传书与迁移（局域网临时传书、旧库迁移）待开工。