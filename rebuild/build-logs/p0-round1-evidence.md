# Rebuild P0 第一轮真机证据（2026-12-28）

## 环境
- Windows：Gradle 8.11.1 / Kotlin 2.1.21 / Compose 1.8.2 / AGP 8.9.2，JDK 17 toolchain；Lab 入口 `:app:run`（窗口 Yuedu Lab）。
- Android：APK `dev.personal.yuedu`，versionName 0.1 / versionCode 1，minSdk 26 / targetSdk 35；真机 V2408A（Android 17），无线 ADB。
- 服务：`server/local.mjs`（与 `worker.mjs` 同一 handler）+ Node SQLite，DB=`build-logs/p0-rebuild.sqlite`，端口 8787，随机测试令牌（`build-logs/test-token.txt`，48 hex，仅本地测试，未部署）。
- 手机访问路径：cloudflared 快速隧道 `https://locks-manhattan-cattle-reading.z1.trycloudflare.com` → 127.0.0.1:8787。
- 测试书：`fixtures/p0-sample.txt`，7802 bytes / 2674 UTF-16 单位；edition `v1-561ac00f166bb9a6b740b12e12232a36f6f906471907f57b88ae95f13cbbd1f8`（前缀 `v1-561ac00f166b`）。

## 1. 双向往返（PC 为 GUI 点击，手机为 adb 点击）
| 步骤 | PC journal / 屏幕 | 手机屏幕 | 服务端 |
|---|---|---|---|
| 两端同书同地址令牌，初始 | 0/2674 r0 | 0/2674 r0 | rev0 pos0 size0 |
| PC 下段×2 + 同步 | pos240 rev1 dirty=false | — | rev1 pos240 device=desktop op=6fd302eb |
| 手机同步 | — | 240/2674 r1 无待提交 | 不变 |
| 手机下段 + 同步 | — | 360/2674 r2 无待提交 | rev2 pos360 device=android op=688cd245 |
| PC 关闭重开、重选同书同地址令牌 + 同步 | pos360 rev2 dirty=false（采纳） | — | 仍 rev2 op=688cd245（无新写入） |

## 2. 规则切换（只在手机）
载入 `rules/default.json`，再载入 `fixtures/rules-example-ad-on.json`（example-ad enabled=true）：状态行仍 `v1-561ac00f166b · 360/2674 · r2 · 无待提交` → 摘要不变。

## 3. 冲突 + 保留本机（PC 用同一 core 的无界面驱动 `checks/P0Driver.kt`，手机 adb 点击）
- PC 本地移动到 720（rev2 dirty=true，未同步）→ PC 先同步 → 服务端 rev3 pos720 device=desktop op=c008aa50。
- 手机本地下段到 480（rev2 本地已改）→ 手机同步 → 屏幕 `480/2674 · r2 · 冲突`，出现按钮「保留本机 480」「采用远端 720」。
- 点「保留本机 480」→ `480/2674 · r3 · 本地已改`；再点同步 → `480/2674 · r4 · 无待提交`，服务端 rev4 pos480 device=android op=183f9123。

## 4. 采用远端不产生新写入（PC）
PC 上段到 600（rev3 dirty）→ sync 返回 `conflict{rev4,pos480}` → `adopt-remote` → pos480 rev4 dirty=false → 再 sync → 服务端仍 rev4 op=183f9123（无新写入）。

## 5. 离线本地移动仍保存 + 失败信息
停止本地服务（模拟断网，隧道返回 502）：
- PC `down` → journal 落盘 `pos600 rev4 dirty=true`；`sync` 失败：`javax.net.ssl.SSLHandshakeException: Remote host terminated the handshake`，退出码 1。
- 手机下段 → `600/2674 · r4 · 本地已改`（已保存）；点同步 → 屏幕红字 `HTTP 502`，状态仍 `600/2674 r4 本地已改`（未被破坏）。

## 6. 恢复与冷启动持久性
- 用同一 DB 重启服务 → PC 同步 → 服务端 rev5 pos600 device=desktop op=76fdb6a5；手机同步 → `600/2674 · r5 · 无待提交`。
- 手机 `am force-stop` → 重开 → 重填地址/令牌（内存态已清空）→ 重选同一 TXT → 状态行 `600/2674 · r5 · 无待提交`（读回持久化 journal）；再点同步无新写入。
- PC 新进程 `read` → pos600 rev5 dirty=false；服务端 op 仍 76fdb6a5。

## 7. 核心回归
`bash checks/run-windows.sh http://127.0.0.1:8788`（TOKEN=test、DB=:memory:）：
```
PASS encodings, identity, rule toggles, deletion, scope, source mapping
PASS local edition anchor, ambiguous match, network unavailable
PASS bidirectional, offline conflict, explicit rewind
PASS restart, lost ACK replay, later move, mismatched replay, auth and profile isolation
PASS concurrent CAS, accept remote, failed storage, session deduplication
Probe: decode + hash 10500000 bytes = 65 ms
```

## 缺口与说明
- `wrangler dev --local` 在本机启动后不监听端口（本次改用同 handler 的 `local.mjs`；D1 本地模式此前已通过同样五组）。
- PC 侧冲突/离线/冷启动步骤由无界面驱动执行，调用与 Lab 按钮完全相同的 `Journal.change` / `Sync.run`；GUI 已实测上传（r1/240）与采纳（r2/360）两条路径。
- 未做超大文件/不可信输入验收；正式阅读页、生产部署、书源/迁移 UI 不在 P0 范围。
- 手机输入法在测试期间切换为 AdbKeyboard（`com.android.adbkeyboard/.AdbIME`），测试后可切回原输入法。

## 本轮变更文件
- `app/src/jvmShared/kotlin/Lab.kt`：显式 `import yuedu.State`（修 Compose State 歧义导致的构建失败）。
- `local.properties`：Android SDK 路径。
- `checks/run-windows.sh`、`checks/capture-window.ps1`（DPI 感知）、`checks/desktop-ui.ps1`（DPI 感知/滚轮）、`checks/png-scan.ps1`、`checks/desktop-scan.ps1`、`checks/P0Driver.kt`、`checks/p0drv.sh`。
- `fixtures/p0-sample.txt`、`fixtures/rules-example-ad-on.json`。
- `build-logs/`：运行日志、截图、`p0-rebuild.sqlite`、`test-token.txt`、`tunnel-url.txt`、本文件。
- `core/`、`server/` 源码未改动。
