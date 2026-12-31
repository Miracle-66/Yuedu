# 0.11：0.10 审计整改（会话隔离 / 去掉自动完读 / 只读刷新 / 零章节 / 滚轮边缘）| 2026-12-30

来源：`C:\Project\Yuedu\Yuedu-0.10-audit.zip`（解压到 `build-logs/audit-010/`：`Yuedu-0.10-audit.md` 报告、
`RUN.md`、`audit.gradle`、`app/AuditUi.kt`、`core/Audit.kt`、3 张 0.10 基准截图）。按审计「交付顺序」先消除两条 P0，
再处理零章节重扫与 Windows 滚轮边缘。用户本轮要求：不再跑慢验证，直接出便携版自测。

## 修改

- **P0-1 会话隔离（A 书翻页写成 B 书）** — `core/src/jvmStore/kotlin/ProgressStore.kt`
  - `ProgressHolder` 改为 `private val journals = HashMap<String, Journal>()`，`open(profile,edition,units)` 以
    `"$profile|$edition"` 为键返回稳定同一 `Journal`；删除无键 `change()`；保留 `sync(j,endpoint)`。
  - `app/src/jvmShared/kotlin/App.kt`：新增 `var currentJournal by remember { mutableStateOf<Journal?>(null) }`，
    `openBook` 捕获 `currentJournal = j`；`change(f)` 改为 `currentJournal?.change(f)`——阅读页回调只写当前书的会话，
    整架刷新/其它书 open 不再污染阅读指针。
  - 只读刷新：`core/src/jvmShared/kotlin/Sync.kt` 新增 `fun pull():State`——`pending!=null` 直接返回，否则 GET 头 →
    `observe`，**不上传**；`App.refreshProgress()` 由 `holder.sync` 改为 `Sync(j,ep,device).pull()`，书架刷新不再把 dirty 推上去。
- **P0-2 显示末页即写完读** — `app/src/jvmShared/kotlin/Reader.kt`
  - 删除 `endReached` 的 `LaunchedEffect { jump(units) }`；进入/布局到最后一页不再写进度。
  - 用户明确翻过末页（`turn(+1)`）仍 `jump(units)` + 提示「已读完 · 进度 100%」，`finishingMarksRead` 语义保留。
- **只读刷新防护** — `App.kt`：`openBook` 在 `refreshing` 时拒绝打开；`doSync` 在 `refreshing` 时提示稍后再试。
- **零章节重扫** — `core/src/commonMain/sqldelight/yuedu/db/Library.sq` 新增 `chapterIndexCount`；
  `core/src/jvmStore/kotlin/Library.kt`：`chapters()` 过滤 `start>=0`，新增 `chapterIndexed()`；`rebuildChapters`
  零章节时写哨兵行 `(-1,"")` 记录「已扫过」；`App.openBook` 改 `if (!repo.chapterIndexed(...)) rebuildChapters(...)`，
  真正零章节的书不再每次打开都扫全文。
- **Windows 滚轮边缘漏翻** — `Reader.kt`：滚轮处理从正文 body 移到 `BoxWithConstraints` 根容器（`rootWheel` +
  `wheelTurn`/`wheelGate`），条件 `panel=="" && !prefs.scroll && e.changes.none{it.isConsumed}`，正文与边缘热区共享；
  删除旧 body 内滚轮块。
- **测试** — 新增 `core/src/desktopTest/kotlin/ProgressIsolationTest.kt`（2 条：绑定 change 只写自己的书、`open` 同键
  返回同一实例）；`ProgressStoreTest.kt` 改用 `j.change{}`；`ReaderRenderTest.kt` 新增 `opensSinglePageWithoutMarkingRead`
  （单页打开不写读完），`version="0.11"`。
- **版本** — `app/build.gradle.kts` `versionCode=11` / `versionName="0.11"` / `packageVersion="0.11.0"`；
  `Main.kt`、`App.kt` 默认版本、`ReaderRenderTest` 同步 0.11。
- `build-logs/audit-010/core/Audit.kt` 改为绑定会话版（`val ja=h.open(A); h.open(B); ja.change{...}`），配套新接口。

## 实测证据

1. 全量测试：`./gradlew :core:desktopTest :app:desktopTest` → **BUILD SUCCESSFUL**；core 26 + app 31 = **57 条全绿**
   （原 54 条 + ProgressIsolationTest 2 + ReaderRenderTest 新增 1）。两条 P0 审计用例转绿。
2. 桌面便携版：`./gradlew :app:createDistributable` → `app/build/compose/binaries/main/app/Yuedu/`（`Yuedu.exe` + `runtime/` + `app/`）
   → 打包 `rebuild/dist/Yuedu-0.11.0-win-x64.zip`（98.8MB）；旧 `Yuedu-0.10.0-win-x64.zip` 已删。
3. 安卓 0.11 debug APK：`./gradlew :app:assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk`（13.4MB），
   `adb install -r` 到 vivo V2408A（无线调试 serial `adb-10AF95129900AMJ-HfIFTy._adb-tls-connect._tcp`），
   `dumpsys package dev.personal.yuedu` 显示 `versionCode=11 / versionName=0.11`，`am start` 后 `topResumedActivity`
   为 `dev.personal.yuedu/yuedu.app.MainActivity`。0.11 修复均在 `jvmShared`/`jvmStore`/`core` 共享层，安卓同样生效。
4. 本轮按用户要求**未跑** 0.10 审计 harness（`-DauditRoot`）与真机点按验证翻页/同步行为；上述正确性结论来自单元测试与源码核对。

## 尚未完成 / 备注（来自审计，后续）

- P1 自动同步：开书/退书/停翻约 2 秒合并上传、退避、鉴权停止、冲突暂停——目前仍是手动同步 + 手动/下拉刷新。
- P1 状态显示拆分：`message` 当失败原因、`verifyConnection` 不能证明本次成功、切换 profile 时 offline 的 pos 不能当已确认 rev。
- P1 手机默认边距/段距恢复紧凑值；桌面阅读页 95% 不透明底。
- P2 Android：`ReaderWindow` 系统栏跟随菜单、去 screenBrightness、音量键翻页、菜单/目录全屏+过滤、页脚页码、翻页动画。
- 桌面 MSI 未重打 0.11（本轮只出便携 zip）；安卓出的是 debug APK（未签名发布包）。
