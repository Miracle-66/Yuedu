# 0.10：局域网互传 + 安卓书架下拉刷新 + 桌面书架刷新按钮 | 2026-12-30

用户要求：把局域网互传补上；安卓端书架下拉自动刷新进度；Windows 书架加刷新按钮。

## 修改

- 新增 `app/src/jvmShared/kotlin/Lan.kt`（局域网传书核心）
  - `LanUri`：配对码 `yuedu-lan://v1?h=<ip>&p=<port>&s=<sid>&f=<fp>&e=<epochSec>`（sid 16 hex、fp 64 hex 校验）。
  - 发送端 `LanHost`：临时 HTTPS 服务（EC P-256 自签证书，手写 DER；指纹 = 证书 DER SHA-256）；一次性 sid；
    初始有效期 180 秒，到期自动停服（phase=expired）；批准后有效 15 分钟；`X-Lan-Session` 校验；
    路由 `GET /v1/lan/hello`（把 waiting→request，显示「对方请求连接」）、`GET /v1/lan/shelf`（未批准 403 pending、
    拒绝后 403 denied，批准后返回 Edition 清单 edition/title/units/bytes/rawSha）、`GET /v1/lan/file/{edition}`
    （流式正文 + Content-Length + X-Lan-Sha256）；关闭/过期即 `stopServer()`；同时每 800ms UDP 41988 广播发现包。
  - 接收端 `LanClient`：TLS 只信任配对码里的证书指纹（自定义 X509TrustManager），HostnameVerifier 仅做指纹固定；
    `hello()` / `shelf()` / `download()`；`LanDiscovery`（UDP 41988 发现附近发送端）；`LanReceiver`
    （connect 先 hello 再轮询 shelf 等批准/拒绝/过期；pull 下载到 `repo/tmp/lan-<uuid>.part`，校验大小 +
    原始字节 SHA-256，再走统一 `repo.importTxt(...)`，再核对规范 edition 与字节数，不符则回滚已导入的书并删除临时文件；
    成功文案「已接收：《…》」/「已在书架：《…》」）。
- 新增 `app/src/jvmShared/kotlin/QrCode.kt`（zxing core 生成二维码 Canvas）、`LanUi.kt`（局域网发送/接收对话框）、
  `app/src/androidMain/kotlin/QrScan.kt`（CameraX + zxing 扫码，运行时申请相机权限）、`app/src/desktopMain/kotlin/QrScan.kt`（桌面无相机占位）。
- `app/src/jvmShared/kotlin/ShelfScreen.kt`：安卓书架 `PullToRefreshBox` 下拉刷新；桌面书架头部新增「刷新 / 发送 / 接收」按钮；
  安卓头部新增「局域网互传」图标，点击弹「发送书籍（显示配对码）/ 接收书籍（扫码或选择附近设备）」选择框。
- `app/src/jvmShared/kotlin/App.kt`：`refreshProgress()`（逐本 `holder.open` + `holder.sync`，重新读取 meta，提示
  「已刷新进度：N 本有更新 / 已刷新：N 本冲突待处理 / 已刷新：进度已是最新 / 刷新失败：…」；url 为空时只刷本地书架）；
  `lanOpenSend/lanOpenReceive/lanClose/lanPull` 与 `LanSendDialog/LanReceiveDialog`、局域网编码确认 `AlertDialog`
  （与本地导入同一套 `NeedsConfirmation` 确认流程）。局域网互传只在用户从书架主动打开时启动服务，关闭/过期即停；成功消息
  「已接收：《…》」只作为导入结果，不显示为同步成功。
- `app/src/jvmShared/kotlin/Icons.kt` + `commonMain/composeResources/drawable/ic_upload.xml`：新增 `Upload` 图标。
- `app/src/androidMain/AndroidManifest.xml`：`CAMERA` 权限 + `uses-feature camera required=false`。
- `app/build.gradle.kts`：jvmShared 加 `com.google.zxing:core:3.5.3`，androidMain 加 CameraX 1.4.2（core/camera2/lifecycle/view）；
  版本 `versionCode=10` / `versionName="0.10"` / `packageVersion="0.10.0"`；`Main.kt`、`App.kt` 默认版本、`ReaderRenderTest` 同步为 0.10。
- 新增 `app/src/desktopTest/kotlin/LanTransferTest.kt`（8 条）。

## 实测证据

1. 全量测试：`./gradlew :core:desktopTest :app:desktopTest` BUILD SUCCESSFUL —— core 24 + app 30 = **54 条全绿**。
   `LanTransferTest` 8 条：URI 往返/非法拒绝、审批门槛（hello→request、未批准 shelf=pending、批准后可下载、大小+SHA 一致、
   接收端 import 后 edition 一致、关闭后停服）、端到端 `LanReceiver` 接收+去重（第二次「已在书架」、tmp 清零）、
   篡改摘要/大小/edition 均「接收失败」且书架不变、错误指纹握手失败、错误会话 403、400ms 过期自动停服、拒绝后 shelf=denied、
   回环 UDP 发现（`discoveryFindsLocalSender`）。
2. 安卓真机（vivo V2408A，0.10 调试包已装）：书架头部出现「局域网互传」图标（`android-10-shelf.png`）。
   下拉刷新：下拉出现指示（`android-10-pull.png`），完成后提示「已刷新：进度已是最新」（`android-10-refreshed.png`），
   本机待传的「迁移书二」被推送（checkpoint rev0 dirty→rev1 dirty=false，云 D1 出现 android rev1）；
   云端模拟另一设备写入 rev2(pos=0) 后再下拉 → 「已刷新进度：1 本有更新」（`android-10-refresh-pull-ok.png`）；
   恢复 rev3(pos=35) 再下拉 → 「已刷新进度：1 本有更新」，再下拉 → 「已刷新：进度已是最新」（`android-10-refresh-latest.png`）。
3. 手机发 → PC 收（真机 + 临时 JVM 接收脚本，验证后已删）：截图二维码用 OpenCV 解码得到
   `yuedu-lan://v1?h=192.168.5.62&p=…&s=…&f=…`，指纹与界面「证书指纹 7D0E-AB5F」一致；PC `hello` 后手机显示
   「对方请求连接 192.168.5.4 / 拒绝 / 允许」（`android-10-lan-request.png`），未允许时 PC `shelf` 被拒 pending；
   点「允许」后 PC 取得 5 本书清单并下载 big-phone 3496584 字节，长度与 SHA-256 校验一致；手机显示
   「已连接：192.168.5.4 · 已发送：《big-phone》」（`android-10-lan-connected.png`）；「断开并关闭」后二维码消失、服务停止。
4. 桌面便携版：`./gradlew :app:createDistributable` → `app-desktop-*.jar` 含 `yuedu/app/Lan*` 类 →
   打包 `rebuild/dist/Yuedu-0.10.0-win-x64.zip`（98.8MB，422 文件/87 目录，解压运行 `Yuedu\Yuedu.exe`）。
   桌面书架快照 `shelf-Desktop.png` 可见「刷新 / 发送 / 接收」按钮（`ReaderRenderTest.shelf`）。
5. 隐私：配对码/会话随对话框关闭与过期作废；临时配对码文件和测试截屏（含二维码）已删；令牌仍只在 git 忽略的 `server/.env`。

## 尚未完成 / 备注

- 手机作接收端（扫码/附近发送端/粘贴配对码 → 接收）与 Windows 作发送端的真实点按联测本轮未做（用户要求先出便携版自行测试）；
  协议、鉴权、摘要校验、发现与界面渲染已由 8 条单测和桌面快照覆盖；Android 扫码相机链路（CameraX）未在真机走过。
- 桌面 MSI 未重打 0.10（`packageReleaseDistributionForCurrentOS` 未执行），`dist/` 仅保留 0.10 便携 zip；旧 0.9 zip/msi 已删。
- 进行中刷新复用单一 `ProgressHolder`，逐本串行同步；书架很多时耗时与书数成正比（每本 1–3 个 HTTPS 请求）。
