# 先让一对客户端完成往返

解压至独立目录。测试用 Node 22.24、JDK 21、Bash、curl；Windows 可用 WSL 执行脚本。首次下载编译器到 `~/.cache/yuedu-kotlin`。以下命令从包根目录开始。只在临时本地库用 `test`，不得部署此令牌。

## 1. 本地模拟 Cloudflare（首选）

```bash
cd server
npx --yes wrangler@4.54.0 d1 execute yuedu --local --file schema.sql
npx --yes wrangler@4.54.0 dev --local --var TOKEN:test --port 8787
```

另开终端，回到包根目录：

```bash
bash checks/run.sh http://127.0.0.1:8787
```

应有五组 PASS 和一行耗时。测试使用随机正文、独立临时目录，不会碰旧程序。失败先看第一个异常；不要在 HTTP 错误后清空本地文件。仅验证核心无需 Gradle 或 Android SDK。

## 2. 自托管对照组

```bash
TOKEN=test PORT=8788 DB_FILE=:memory: node server/local.mjs
# 另一终端
bash checks/run.sh http://127.0.0.1:8788
```

两种服务二选一。对照测试通过不表示两个服务彼此同步。`:memory:` 重启清空，生产不得使用。

## 3. 双端联调入口

安装 JDK 17、Android SDK Platform 35、Build Tools，设置 ANDROID_HOME 或 `local.properties` 的 sdk.dir。根目录运行 `./gradlew :app:run` 和 `./gradlew :app:assembleDebug`，Windows 用 `gradlew.bat`。先检查 `:app:tasks`。若 Gradle 官方分发跳转不可达，用已核对 wrapper 配置中 SHA-256 的同版本 Gradle 运行，不删除校验。

1. 按 [部署说明](GUIDE.md) 第 5 节设置个人 HTTPS 服务。手机的 127.0.0.1 是手机自身，不能填电脑回环地址。先用一份非隐私的 2–20 KB TXT，超过 600 字，两端各自选取同一内容，不依赖 LAN 功能。
2. 两端先填写同一服务根地址和令牌，再打开 TXT。令牌只在内存；重新启动需重填。留空地址是单独的 offline 空间，Lab 不会自动迁往云端。暂时断网时仍填原地址。Lab 一套地址只配置一个私人库，不要替换成另一个人的库。
3. 核对摘要前缀和总长度。电脑点两次下段再同步，预期新书 r1、位置 240；关电脑。手机点同步，预期 r1/240。手机再下段同步，电脑重开同文件、同步，应为 r2/360。已用过的书按现有版本递增。
4. 只在手机载入 `rules/default.json`，再载入把 example-ad 启用后的文件，确认摘要不变。Lab 按固定 120 个 UTF-16 单位步进，最多预览约 480 个单位，仅用于协议联调，不是分页器。关闭重开需重选 TXT；规则也需重新载入。不要用超大文件或不可信输入做 Lab 验收。
5. 双端在 r2 离线前后移动到不同位置，电脑先上线同步，手机随后同步必须提示冲突。保留本机后再点同步才上传；采用远端不产生新写入。关闭、重开检验持久性。断网时本地移动仍可保存；Lab 手动同步期间按钮会暂时锁定，正式版必须拆分网络忙与阅读操作。

正式开发不要以 Lab 为最终页面。第一轮交付证据为两台真机的版本号、摘要前缀、位置、网络状态、失败信息和冷启动复测，不是单张成功提示截图。
