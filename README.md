# Yuedu · 私人双端 TXT 阅读器

本仓库是独立的自包含代码仓库。`koodo-reader/`（桌面端，基于 Koodo Reader 精简改造）、`legado/`（Android 端，基于阅读修改）和 `kookit/`（TXT 阅读引擎）均为直接源码目录，不提交到各自上游仓库。上游自带的 README、LICENSE 说明文档已清理，仅保留 App 内运行时读取的帮助文档与打包资产中的许可文件。

`rebuild/` 是并存的**独立重构工程**（Yuedu 重建开发包 1.0，Kotlin Multiplatform + Compose），不是对 V7 旧基线的补丁；两套工程都在本仓库内统一版本化。详见第 7 节。

核心目标：以长篇中文 TXT 为主，本地离线可读、Windows 与 Android 跨端续读；正文只在局域网传输、不上公网，公网仅交换位置与版本信息。不另建第二套阅读器、书架或同步状态系统。

---

## 1. 目录结构

根目录只保留源码目录和固定分类的产物/资料目录：

```text
Yuedu/
├── README.md               顶层项目说明（各子工程另有自身文档）
├── koodo-reader/           Windows 桌面端（Electron 35 + React 19 + Vite 6 + Zustand）
├── legado/                 Android 端（Kotlin + Room）
├── kookit/                 阅读引擎源码
├── rebuild/                独立重构工程 1.0（Kotlin Multiplatform + Compose，详见第 7 节）
├── sync-service/           Python 标准库参考进度服务（带测试）
├── tools/                  校正本生成与局域网传输 Python 工具（带测试）
├── deliverables/           当前接入基线手册（仅 reader-sync-v7.zip）
├── dist/                   最终构建产物
│   ├── windows-owner-final-20261226/win-unpacked/Koodo Reader.exe
│   └── android/legado_app_3.26.122517.apk
├── test-artifacts/         测试夹具、统一验证输出证据与历史归档
│   ├── fixtures/tmp-v7-live-OeIOny/   固定合成测试书（仅 library 种子）
│   └── evidence/                      统一脚本输出目录
└── backups/                接入前源码/运行档案备份（非 Git 跟踪）
```

`deliverables/`、`dist/`、`test-artifacts/`、`backups/` 均在 `.gitignore` 中。源码目录内不堆放 `tmp-*` 探针或测试用户数据；临时运行数据统一写入系统临时目录 `yuedu-sync-verify/`，验证通过后自动清理。

---

## 2. TXT 坐标与同步协议

### 2.1 文本标识与位置

- `fileHash`：原始文件字节 SHA-256，仅用于文件完整性校验，不作进度键。
- `contentHash`：规范化全文（UTF-8 无 BOM）的 SHA-256；远端位置键为 `(normalizeVersion, contentHash)`。同名文件不等于同一本书。
- `txt-v1` 规范化：严格解码后去除一个起始 BOM，以及 `CR`、`LF`、Tab、半角空格、全角空格；不删标题、标点，不做繁简或 Unicode 合并。界面始终显示原文。
- 位置单位为 **UTF-16 代码单元**，范围 `0..totalLength`，不能落在代理对中间；`offset == totalLength` 表示完读。

```text
保存：屏幕位置 → 原生位置 → 解码原文行起始偏移（txtRawStart）→ 标准偏移（txtOffset）
恢复：标准偏移 → 原文行起始偏移 → rendition.goToTxtRawOffset → 实际落点读回确认
```

### 2.2 同步队列与并发约束

- 本地先落库再联网；PUT 携带 `baseRevision` 与幂等 `mutationId`，服务端做 CAS 条件更新，不按设备时间覆盖。
- 远端状态包含 `revision`、`offset`、`totalLength`、`mutationId`。未查询过远端不得假定基准版本为 0。
- 队列按 `profileId`（服务配置）隔离；`incarnation` 隔离版本实例，`generation` 使过期任务失效，`localSeq` 防止旧回执覆盖翻页后的新位置。
- 冲突不自动取最大值：本地脏时弹出预览，用户确认采用远端后，必须在阅读器实际跳转并读回 `recordLocation.txtOffset` 等于远端偏移才确认提交；取消远端不会隐式授权上传本机。
- 总开关、回收站、当前书库命名空间在任何网络请求前即时生效；切库或关闭总开关后到达的旧 GET/PUT 回执直接丢弃。
- **桌面端唯一写入者（已落地）**：原 `txtProgressSync.ts` 编译到 `build/main/`，由 Electron 主进程独占状态队列和唯一周期任务；可信管理窗、书库绑定的阅读窗和内嵌标签通过定长 IPC 调用。旧 `localStorage` 中的 `yuedu.txtSync.*` 仅在首次启动按原键导入 `electron-store` 并逐键读回校验，不重播、不双写。
- **端口与协议区分**：
  - 新 TXT 进度协议：`GET/PUT /v1/txt/{normalizeVersion}/{contentHash}`（桌面内置服务默认端口 8787，token `yuedu-local`）。
  - 旧 KOReader `/syncs/progress` 与局域网传书 `/lan/*` 是不同协议，互不复用端点，也不上传正文到进度服务。

---

## 3. 当前实现状态

### 已完成并有测试支撑

- **双端坐标与映射**：`normalizeV1`、`TxtLocation` 源映射、清洗规则版本映射（`compileBody` / `editionMap`）和换版偏移映射。
- **Windows 桌面端**：官方账号/令牌解耦；TXT 保存与恢复；预览-跳转-读回确认；数据设置按 通用／阅读与排版／书库管理／阅读进度／局域网传书／高级 分组，各页面只查询本页状态；导出/恢复/切库保留本机配置（服务地址、令牌、同步开关不进便携配置）；回收站与删除安全（DB 删除失败不删原文件、不报错成功，净化文件以 `wx` 写入不覆盖原文件）；主进程单一同步写入者，关窗/关标签只等末次本地落盘（不等 HTTP），写入失败取消关闭。
- **Android 端**：`TXT 进度同步` 独立配置入口（`我的 → TXT 进度同步`，无新增 Activity）；`profileId` 绑定与切换失效；显式局域网服务发现与确认接管；ReadBook 请求前后核对当前书库状态与完整预览；备份排除 `txtSyncState` 与服务凭据；WebDAV 不包含本地 TXT。

### 尚未完成 / 未验收

1. **Android 真机 V7 未验收**：设备 `vivo V2502DA` 仍安装旧调试包 `3.26.122512debug (20005)`。V7 包 `3.26.122517debug (20006)` 曾执行 `adb install -r` 被系统中止（`INSTALL_FAILED_ABORTED: User rejected permissions`，用户未见弹窗，未重试或绕过）。**不要用旧包代替 V7 真机结论。**
2. **V7 手册第六节后续任务（按顺序未开始）**：
   - §6.2 旧队列迁移与新书身份索引、稳定书库 ID、旧路径对齐。
   - §6.3 Android 1/10/50 MB 首屏计时（冷/热/离线/关闭同步各 5 次）与针对性优化。
   - §6.4 换版重定位（歧义处理，不继承旧 revision）。
   - §6.5 手机端局域网接收入现有导入器，以及旧进度写点核查。
   - §6.6 发布前 UI 文案国际化与展示组件收敛。
3. 桌面端到端验收均使用隔离书库副本与本地测试服务，未对参考正式档案做破坏性测试；Windows 测试包未做代码签名、未做安装器覆盖安装。

---

## 4. 构建与运行

### 4.1 Windows 桌面端（Node ≥ 22.12，PowerShell 执行）

```powershell
Set-Location .\koodo-reader
npm install

# 类型检查与单元测试
npm run typecheck
npm test

# 生产构建（Vite + 编译主进程 TXT 同步核心到 build/main/）
npm run build

# 隔离用户数据目录运行桌面版
$env:ELECTRON_IS_DEV = "0"
.\node_modules\.bin\electron . "--user-data-dir=$PWD\.dev-userdata"
```

打包（先完成 `npm run build` 再串行打包，勿与 Vite 并行；本机可选依赖 `cpu-features` 缺 gypi，测试包跳过原生重编译）：

```powershell
.\node_modules\.bin\electron-builder --win --x64 --dir --publish never --config.npmRebuild=false --config.directories.output=..\dist\win-build
```

### 4.2 Android 端（JDK 17，Gradle Wrapper 8.14.4）

```powershell
Set-Location .\legado
.\gradlew.bat :modules:legado-core:test --offline
.\gradlew.bat :app:testAppDebugUnitTest --offline
.\gradlew.bat :app:assembleAppDebug --offline
```

APK 输出在 `legado/app/build/outputs/apk/app/debug/`。

### 4.3 参考服务与离线工具

```powershell
# Python 参考进度服务（仅监听 127.0.0.1，公网部署需自行加 HTTPS）
Set-Location .\sync-service
python server.py --db .\sync-progress.db --port 8787 --token "windows=随机令牌" --token "android=随机令牌"
python -m unittest -v test_server.py

# 校正本与局域网工具测试
Set-Location ..\tools
python -m unittest -v test_edition_builder.py test_lan_server.py test_lan_client.py
```

---

## 5. 统一验证入口

所有桌面同步与设置验收探针已收束到一个入口：`koodo-reader/scripts/verify-sync.mjs`（具体实现在 `scripts/verify-sync/`）。不再使用零散的 `tmp-*.mjs`。

```powershell
Set-Location .\koodo-reader

# 全量验证（含类型检查、Vitest、Node 服务测试、真实三窗口 Electron、边界、关闭、迁移、浏览器 UI）
npm run test:sync -- all --exe "..\dist\windows-owner-final-20261226\win-unpacked\Koodo Reader.exe"

# 只跑部分子项（空格分隔）
# 可选子项：typecheck | vitest | node-server | two | multiwindow | boundaries | close | migration | ui
npm run test:sync -- multiwindow boundaries --exe "..\dist\windows-owner-final-20261226\win-unpacked\Koodo Reader.exe"
```

说明：
- 不带 `--exe` 时，Electron 测试使用项目内的 Electron 加载 `koodo-reader/build/`（需先 `npm run build`）。
- `two` 需要 Node `--experimental-strip-types` 以直接导入 TypeScript 源；统一入口已提示该参数。
- 证据（截图、`summary.json`、事件 `jsonl`）写入 `test-artifacts/evidence/verify-<时间戳>/`；通过用例的临时书库与用户数据自动清理，失败保留现场与错误日志。

**最近一次合并入口验证结果（2026-12-26，Windows）**：`typecheck`、Vitest **25 文件 / 223 项**、Node 服务测试 **11/11**、`two`（切服务后 B 保持 offset 95，1 冲突 0 上传）、`multiwindow`（三窗口共享同书峰值 1，GET/PUT 各 1，服务 offset 11 / revision 1）、`boundaries`（换库 GET/PUT 丢弃、关开关/回收站零 PUT、只读与预览票据、内置 8787 服务启停接管）、`close`（独立窗口与内嵌标签的待落盘关闭、冷启动恢复、模拟写盘失败取消关闭、换窗与应用退出）、`migration`（原键逐字导入、31 秒静默重启无重播、读回故障拒绝接管）、`ui`（六组设置与二级开关、无关页零查询、便携配置、DB 失败不删原文件）全部通过。

---

## 6. 主要源码入口速查

| 功能 | 位置 |
| --- | --- |
| 桌面主进程与窗口/IPC | `koodo-reader/main.js`、`koodo-reader/preload.js` |
| 桌面 TXT 同步核心与 owner | `src/utils/reader/txtProgressSync.ts`、`src/utils/main/txt-sync-owner.js`、`src/utils/reader/txtProgressSyncClient.ts` |
| 桌面 TXT 位置与队列测试 | `src/utils/reader/txtLocation.ts`、`src/utils/main/txt-sync-owner.test.ts` |
| 桌面阅读器位置与预览确认 | `src/containers/viewer/component.tsx`、`src/pages/reader/component.tsx` |
| 设置页与策略隔离 | `src/components/dialogs/settingDialog/component.tsx`、`src/containers/settings/dataSetting/component.tsx`、`src/utils/file/deviceLocalConfig.ts` |
| 内置服务与局域网服务 | `koodo-reader/scripts/txtSyncServer.js`、`scripts/lanServer.js`、`scripts/txtDurability.test.cjs` |
| 引擎 TXT 渲染与偏移 | `kookit/src/renders/TxtRender.ts`、`kookit/src/utils/navigationUtil.ts`、`kookit/src/libs/textProcessor.ts` |
| Android TXT 状态机与坐标 | `legado/modules/legado-core/src/main/kotlin/io/legado/core/txt/`（`TxtProgressSync.kt`、`TxtLocation.kt`） |
| Android 配置与阅读绑定 | `legado/app/src/main/java/io/legado/app/help/config/AppConfig.kt`、`model/ReadBook.kt`、`res/xml/pref_config_txt_progress.xml` |
| 参考 Python 进度服务 | `sync-service/server.py`、`sync-service/test_server.py` |

---

## 7. 独立重构工程 `rebuild/`

`rebuild/` 是从零重建的独立工程（Yuedu 重建开发包 1.0，基于 Kotlin Multiplatform + Compose，2026-12-28 起）。它以本仓库 `a199799` 为基线，但**不是旧基线的补丁或可安装版**；本包联测通过不代表 V7 旧版已修复（旧版双向失败的根因未在原设备复现）。

| 先看什么 | 用途 |
| --- | --- |
| `rebuild/START_HERE.md` | 双端往返复测、本地/自托管服务与联调步骤 |
| `rebuild/README.md` | 阶段进度（P0–P3）、已实现与尚待实现边界 |
| `rebuild/docs/01-product.md`、`rebuild/GUIDE.md` | 产品与架构、规则、同步、部署、迁移和验收 |
| `rebuild/AI_DEVELOPMENT_PROMPT.md` | 交给下一轮实现者的开发提示词 |
| `rebuild/build-logs/p0-round1-evidence.md` … `p3-round1-evidence.md` | 各轮修改文件、实测证据与下一步 |

源码结构：`core/src/commonMain`（状态机、锚点、统计去重）、`core/src/jvmShared`（双端共用 TXT 解码、规则、稀疏索引、书内搜索与 HTTP）、`core/src/jvmStore`（导入、规则快照、进度落盘、旧库只读迁移）、`app`（Android 与桌面共用界面与引擎）、`server`（Cloudflare Worker 与 Node 本地服务共用同一 Worker）、`checks`（双实例测试与取证脚本）、`migration` 与 `rules`。

快速复测（从 `rebuild/` 目录，Node 22.24、Bash、curl；核心验证无需 Gradle 或 Android SDK）：

```bash
cd server
npx --yes wrangler@4.54.0 d1 execute yuedu --local --file schema.sql
npx --yes wrangler@4.54.0 dev --local --var TOKEN:test --port 8787
# 另一终端，回到 rebuild/
bash checks/run.sh http://127.0.0.1:8787
```

双端联调需 JDK 17 / Android SDK Platform 35，在 `rebuild/` 运行 `./gradlew :app:run` 与 `./gradlew :app:assembleDebug`（Windows 用 `gradlew.bat`）；`TOKEN=test` 只用于临时本地库，不得部署。完整步骤与验收口径以 `rebuild/START_HERE.md` 为准。

`rebuild/` 的 Gradle/Wrangler 缓存、`tools/cloudflared.exe`、`build-logs/` 中的截图、数据库快照、合成测试书副本与临时 token/隧道文件，以及根目录 `Yuedu-Rebuild-1.0.zip` 归档包均在 `.gitignore` 中，不入库。
