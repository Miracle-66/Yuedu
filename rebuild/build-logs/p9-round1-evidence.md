# 0.9：同步令牌保存在本机 + Cloudflare 上线 + 两端直接写入配置 | 2026-12-30

用户要求：把 Cloudflare 同步配置直接写进两端 App；以后注意隐私，配置放 `.env` 一类不入库文件。

## 修改

- `app/src/jvmShared/kotlin/App.kt`：
  - `Prefs` 新增 `var token: String = ""`（旧 prefs.json 无该字段时由无参构造默认 `""`，Gson 兼容）。
  - 去掉 `var token by remember { mutableStateOf("") }` 的仅内存写法：初值取 `prefs.token`，`onToken` 同时 `prefs = prefs.copy(token=...)` 并 `savePrefs` → 重启后令牌还在。
- `app/src/jvmShared/kotlin/SettingsScreen.kt`：令牌标签「令牌（仅内存）」→「令牌（保存在本机）」；「还原阅读默认」保留 `token`。
- 版本：`versionCode=9` / `versionName="0.9"`（build.gradle.kts、Main.kt、App.kt 默认、ReaderRenderTest screens）。
- `app/src/desktopTest/kotlin/ReaderTest.kt`：旧版无 token 的 prefs JSON 默认 `token==""`；`token` 参与 Gson 往返断言。
- `server/pages/`（新增）：Pages 部署目录——`wrangler.toml`（`yuedu-progress-pages`，`pages_build_output_dir="dist"`，D1 binding `DB` → `yuedu`）、`dist/_worker.js`（`worker.mjs` 副本）、`dist/index.html`。
- `.gitignore`（根）：新增 `.env`、`.env.*`、`/rebuild/server/.env`。
- `server/wrangler.toml`：`database_id = dafd3e2b-2079-438f-a825-ba06fe115f67`（0.9 期间部署 Workers 用；非密钥）。

## 配置写入与部署（详见 `cloudflare-deploy-evidence.md`）

- 令牌集中到 `rebuild/server/.env`（git 忽略，已用 `git check-ignore` 确认；仓库内已 grep 确认仅此一处含令牌）；原 `build-logs/cloudflare-token.txt` 已删除。
- Workers 部署地址 `https://yuedu-progress.yuedu-560594d4.workers.dev`（手机 Wi-Fi 下 `*.workers.dev` DNS 被污染、连接超时）→
  改部署 Cloudflare Pages 同一份 Worker（共用 D1 `yuedu`）：`https://yuedu-progress-pages.pages.dev`（手机可解析可达）。
- 两端写入同一地址 + 令牌：
  - 手机：安装 0.9，`run-as` 注入 `files/prefs.json`（url/token，保留 theme=Green、fontSize=20、边距 28 等原值），重启后设置页显示地址与「令牌（保存在本机）」，点「验证连接」→「连接正常（未上传）」。
  - 桌面：`~/.yuedu/prefs.json` 写入 url+token（桌面进程未运行，下次启动生效）。

## 实测证据

1. 全量测试：`./gradlew :core:desktopTest :app:desktopTest` BUILD SUCCESSFUL —— core 24 + app 22 = **46 条全绿**。
2. 云端（PC curl）：Pages 与 Workers 两入口均 无令牌 401 / 错令牌 401 / 正确令牌 200；POST rev=1 → GET 读回 → 删除后 rev=0。
3. 真机（vivo V2408A，0.9）：`android-09-sync.png` 显示 URL、令牌（密文圆点）、「连接正常（未上传）」「版本 0.9」；
   打开「仙人消失之后」翻页 →「立即同步」→ 云 D1 出现 android 的 rev1 `pos=1352183`、rev2 `pos=1352476`（edition `v1-660026e4…`），手机 journal rev=2、dirty=false。
4. 隐私自查：令牌仅存在于 `rebuild/server/.env`（git 忽略）；`wrangler.toml` 只有 database_id；截图/日志无令牌。

## 尚未完成 / 备注

- 切服务地址会切 profile（`url|personal`），离线期间的旧进度不迁移到新 profile；手机号原 offline 进度仍在库中，新 profile 从用户之后的阅读位置同步。
- 桌面端 App 的「验证连接/立即同步」需用户启动桌面端后自行点一次确认（本机未驱动桌面 GUI）。
- 令牌加解密存储（Android Keystore / Windows 凭据管理器）仍未做，目前为 App 私有目录明文 prefs.json。
- `server/pages/dist/_worker.js` 为 `worker.mjs` 副本，改逻辑后要重新复制并 `pages deploy`。

## 桌面端 exe / MSI 打包（同日补充）

- `app/build.gradle.kts`：`compose.desktop.application.nativeDistributions` 新增 `targetFormats(TargetFormat.Msi)`、`packageName="Yuedu"`、`packageVersion="0.9.0"`、`includeAllModules=true`、`windows { shortcut; menuGroup="Yuedu"; dirChooser; perUserInstall }`；`buildTypes.release.proguard { isEnabled=false }`（ProGuard 12 条未解析引用告警导致 `proguardReleaseJars` 失败，个人应用不混淆）。
- 构建命令：`./gradlew :app:createDistributable` → `app/build/compose/binaries/main/app/Yuedu/Yuedu.exe`（便携目录含 runtime，194MB）；
  `./gradlew :app:packageReleaseDistributionForCurrentOS` → `app/build/compose/binaries/main-release/msi/Yuedu-0.9.0.msi`（99MB）。
- 产物（`dist/` 已 gitignore）：`rebuild/dist/Yuedu-0.9.0-win-x64.zip`（便携版压缩 98MB，解压运行 `Yuedu\Yuedu.exe`）、`rebuild/dist/Yuedu-0.9.0.msi`。
- 打包版读取同一个 `~/.yuedu`（含已写入的同步 URL+令牌与书库）；按约定未在无人值守下启动桌面 GUI 实测，由用户运行验证。

