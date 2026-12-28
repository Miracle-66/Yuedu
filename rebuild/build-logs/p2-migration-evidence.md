# P2 迁移核心 — 证据（2026-12-28）

范围：旧库只读迁移核心（书 + 书签 + 统计 + `imported` 防重复）。源限定 Legado `legado.db` 副本。
延后：精细定位映射（chapterIndex/百分比）、Koodo、局域网传书（届时按完整规范：二维码+一次性会话+证书指纹）、待确认项解决 UI。

## 硬约束落实

- 只读打开旧库副本：desktopMain 用 xerial `open_mode=1`（SQLITE_OPEN_READONLY），androidMain 用
  `SQLiteDatabase.openDatabase(..., OPEN_READONLY)`；预览+执行前后旧文件 SHA-256 不变；只读连接写抛异常。
- 书统一走 `LibraryRepository.importTxt`（编码确认/临时清理/edition 去重）。
- 书签用 bookText `searchBook` 定位：唯 1 命中写规范 pos，多处/未找到→待确认不猜。
- 统计按 deviceId+bookName 聚合，会话 id=`mig-legado-$deviceId-$bookName`，max-merge 幂等；readRecord.readTime 毫秒 1:1。
- `imported(source,old_id,target)` 防重复；Migration 内无 Sync/Endpoint、不写 checkpoint/token/队列/revision。

## 单元测试（core:desktopTest — 19 用例全绿）

- LibraryTest 9、RuleSearchStatsTest 4、ProgressStoreTest 1、MigrationTest 5；failures=0 errors=0 skipped=0。
- MigrationTest 5 用例：
  - importsBooksBookmarksStatsAndDedupes：书走 importTxt 身份一致；书签 pos==searchBook 唯一命中；统计 active_ms；
    **门槛**：重复跑 2 次，shelf 数/书签数/totalActive/importedCount 全不变，二次 bookmarksImported=0 sessionsMerged=0。
  - statsMaxMergeIsIdempotent：readTime 60000→90000 抬升(不求和 150000)、→50000 不变；totalActive 一致。
  - nonTxtSkippedAndAmbiguousPending：http/epub 书→skip；重复摘文书签→多处匹配待确认零插入；读记录匹配不到/同名→歧义待确认无会话。
  - legacyFileIsReadOnlyAndUnchanged：preview+execute 前后旧库哈希不变；经 openLegacyDb 写→抛异常且哈希不变。
  - reusedExistingEditionNoDuplicate：先 importTxt 同 TXT 再迁移→不重复书，imported 指向已有 bookId，书签/统计仍挂接。

## 构建

- `:core:desktopTest` BUILD SUCCESSFUL；`:app:assembleDebug :app:compileKotlinDesktop` BUILD SUCCESSFUL（双端 UI 编译通过，APK 生成）。

## 改动文件

- core/src/jvmStore/kotlin/Migration.kt（新）：LegacyDb 接口 + LegacyMigration preview/execute。
- core/src/desktopMain/kotlin/LegacyDb.kt（新）、core/src/androidMain/kotlin/LegacyDb.kt（新）：只读工厂。
- core/src/commonMain/sqldelight/yuedu/db/Library.sq：+bookmarkById、+importedCount。
- core/src/desktopTest/kotlin/MigrationTest.kt（新）：5 用例。
- app/src/jvmShared/kotlin/App.kt：settings「迁移旧库（只读副本）」小节（路径框/选择文件/预览/确认迁移/候选项/报告）；编码策略 safe（猜测编码→待确认）。
- app/src/desktopMain/kotlin/Main.kt：pickLegacy FileDialog；app/src/androidMain/kotlin/MainActivity.kt：pickLegacy SAF→复制到 filesDir/legacy-copy.db。
- checks/make-legacy-fixture.mjs（新）：生成 Legado 模式夹具库（2 TXT 书 + 1 epub + 2 书签 + 2 条读记录）。

## 真实副本 headless 双跑证据（MigrationEvidenceTest，已通过）

对真实生成的 `legado.db` 文件（2 TXT 书 + 1 epub + 1 书签 + 2 读记录）连续迁移 3 次，SQL 计数逐次一致：

```
run1 booksImported=2 reused=0 bookmarks=1 sessions=2 skipped=1 pending=0
afterRun1 shelf=2 importedBook=2 importedBm=1 importedStats=2 totalActiveMs=90000
afterRun1 sessions=mig-legado-dev1-书一|60000;mig-legado-dev1-书二|30000
afterRun1 bookmarks[书一]=11|我的书签
run2 booksImported=0 reused=0 bookmarks=0 sessions=0
afterRun2 shelf=2 importedBook=2 importedBm=1 importedStats=2 totalActiveMs=90000
afterRun3 shelf=2 importedBook=2 importedBm=1 importedStats=2 totalActiveMs=90000
legacySha256=b9e2a3d8c9dbecd88f9a0c1f91d10453cfd3f122ff9ab486945bb2a6b3f1fff5 unchanged=true
```

门槛「重复迁移不重复计数」与「只读副本」均以真实 SQLite 文件 + 哈希验证。

## 安卓真机验证（已完成，vivo 1440×3168）

- 新 APK 安装成功（lastUpdateTime 23:59:56），settings「迁移旧库（只读副本）」小节正常渲染。
- 夹具预置 `files/legacy/legado.db`+book1/book2.txt；路径框填
  `/data/user/0/dev.personal.yuedu/files/legacy/legado.db`（注意 adb 文本需 MSYS_NO_PATHCONV=1，否则被 Git Bash 改写）。
- 预览：`可迁移 2 · 已迁移 0 · 跳过 1 · 待核 0 · 待确认 2`；
  迁移书一 ready 书签1 统计120秒；迁移书二 ready 书签1 统计45秒；远程EPUB skip（非本地 TXT（epub））。
  → 证明 androidMain `SQLiteDatabase.OPEN_READONLY` 在真机可读外部副本。
- 确认迁移：`书 2（复用 0）· 书签 2 · 统计 2 · 待确认 0`。
- 拉库（after1）：book +迁移书一/书二；imported 6 行（2 book+2 bookmark+2 stats）；
  bookmark mig-legado-bm-1001 pos=11「春天的书签」、bm-1002 pos=24「乙的书签」（bookText 唯一定位）；
  reading_session mig-legado-phoneDev1-迁移书一 active_ms=120000、书二 45000，device=legado:phoneDev1。
- **门槛**：再迁一次 `书 0 · 书签 0 · 统计 0 · 待确认 0`；after2 各表与 after1 完全一致。
- 只读：旧库 SHA-256 迁移前后均为 `a0b81c2add4cb6cc01f3fbf1086025e8c3ac9d87610e301f161e888e44a0b032`，不变。
- 输入法已恢复 WeType。

## 下一步

- 后续子步：Legado 定位映射（durChapterIndex/durChapterPos→Anchor 候选）、Koodo 源、待确认项解决 UI、局域网传书（完整规范）。