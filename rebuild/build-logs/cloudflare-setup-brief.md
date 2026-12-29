# 阅川（Yuedu）Cloudflare 生产部署交接说明

> 给执行部署的人 / 另一个 AI：本文自包含，照做即可。目标是把 `rebuild/server/worker.mjs` 这个
> Cloudflare Workers + D1 同步服务部署到用户自己的 Cloudflare 账号，并让 Windows 桌面端和 Android 手机端
> 用同一个 HTTPS 根地址 + 令牌双向同步阅读进度。**不要改协议、不要改 worker.mjs 的行为**（已通过本地测试）。

## 1. 背景与现状

- 项目根目录：`C:\Project\Yuedu\rebuild`（Windows；Git Bash 可用）。应用是 KMP + Compose 阅读器「阅川」。
- 已有且已验证的云端代码（都在 `rebuild/server/`，不要重写）：
  - `worker.mjs`：Worker 入口。`export default { async fetch(req, env) }`；用 `env.TOKEN` 校验 Bearer 令牌，用 D1 绑定 `env.DB` 读写表 `progress`。
  - `schema.sql`：建表 `progress(edition, rev, pos, size, device, op)`，主键 `(edition, rev)`、唯一 `(edition, op)`。
  - `wrangler.toml`：`name = "yuedu-progress"`、`main = "worker.mjs"`、`compatibility_date = "2025-10-01"`、
    `[[d1_databases]] binding = "DB", database_name = "yuedu", database_id = "00000000-0000-0000-0000-000000000000"`（**占位，必须替换**）。
  - `local.mjs`：Node 22 本地跑同一 handler（本地测试用，不用于生产）。
  - `server/.wrangler/`、`server/node_modules/` 是之前本地测试的残留，与生产无关。
- 该 Worker 已在本机用本地 D1（wrangler 本地模式）与 Node SQLite 两套方式通过 HTTP 联调；**尚未部署到真实 Cloudflare**。
- 环境：本机 Node v24.15.0（GUIDE 写 Node 22+ 即可）。需要能访问 npm registry 和 Cloudflare API。

## 2. 部署步骤（在 `C:\Project\Yuedu\rebuild\server` 下执行）

```bash
cd /c/Project/Yuedu/rebuild/server

# 1) 登录（弹出浏览器 OAuth，用用户自己的 Cloudflare 账号）
npx --yes wrangler@4.54.0 login

# 2) 创建 D1 数据库
npx --yes wrangler@4.54.0 d1 create yuedu
#    → 输出里有 database_id = "xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx"
#    → 把这个 id 填进 wrangler.toml 的 [[d1_databases]]，替换全零占位值（只改这一行）

# 3) 在远端 D1 建表
npx --yes wrangler@4.54.0 d1 execute yuedu --remote --file schema.sql

# 4) 部署（得到 HTTPS 地址）
npx --yes wrangler@4.54.0 deploy
#    → 输出形如 https://yuedu-progress.<账号子域>.workers.dev
#    如果账号还没注册 workers.dev 子域，按提示到 Cloudflare 控制台 Workers & Pages 里设置一次

# 5) 设置访问令牌（交互输入，不要把令牌写进代码/日志/git）
npx --yes wrangler@4.54.0 secret put TOKEN
#    提示输入时粘贴一个足够长的随机串（例如 openssl rand -hex 32 生成）
#    令牌由用户自己生成和保存；两端 App 都要填同一个
```

说明：
- 第 5 步放在 deploy 前后都可以；没设 TOKEN 时接口一律 401（符合预期）。
- 全部命令带 `--yes` 避免交互确认卡住；`secret put` 本身是交互输入。
- 部署后 worker 名称/路由就是 `yuedu-progress`；`wrangler.toml` 里不要加 `routes`（用默认 workers.dev 即可，可选自定义域名）。

## 3. 部署后自测（可选，用 curl；Windows 用 Git Bash 自带 curl）

把 `<URL>` 换成第 4 步得到的 https 根地址（不带结尾斜杠），`<TOKEN>` 换成第 5 步的令牌：

```bash
# 无令牌 → 期望 401
curl -s -o /dev/null -w '%{http_code}\n' <URL>/v1/progress/v1-0000000000000000000000000000000000000000000000000000000000000000

# 错令牌 → 期望 401
curl -s -o /dev/null -w '%{http_code}\n' -H "Authorization: Bearer wrong" <URL>/v1/progress/v1-0000000000000000000000000000000000000000000000000000000000000000

# 正确令牌 → 期望 200，JSON 为 {"edition":"v1-000…","rev":0,"pos":0,"size":0}
curl -s -w '\n%{http_code}\n' -H "Authorization: Bearer <TOKEN>" <URL>/v1/progress/v1-0000000000000000000000000000000000000000000000000000000000000000
```

（可选）确认表存在：`npx --yes wrangler@4.54.0 d1 execute yuedu --remote --command "SELECT COUNT(*) FROM progress"`。

## 4. 同步协议（App 与 Worker 的既成约定，勿改）

- 根地址：`https://<host>`，**不带路径、不带 `/v1`、不带结尾 `/`**（App 的 `Endpoint` 会校验：仅主干 host，https，无 path/query/fragment）。
- 认证：请求头 `Authorization: Bearer <TOKEN>`；Worker 比较 `env.TOKEN`，不一致/缺失返回 401。
- 路径：`/v1/progress/{edition}`，`edition` 形如 `v1-` + 64 位小写十六进制（规范文本 SHA-256，非书名/非正文）。
- GET：返回 `{edition, rev, pos, size}`；无记录返回 `{edition, rev:0, pos:0, size:0}`。
- POST：请求体必须恰好 5 个键 `{base,device,op,pos,size}`，UTF-8 JSON ≤1024 字节；`base>=0, pos>=0, size>0, pos<=size`；`device`/`op` 匹配 `[a-zA-Z0-9_-]{1,80}`。
  - 成功 200 返回新行（rev=base+1）；竞争/落后返回 409 + 最新行；同 op 内容不同返回 422；校验失败 400。
- 云端只存摘要、长度、位置、版本、设备代号、操作 ID，**不存正文、片段、书名**。

## 5. 两端 App 配置（部署完成后由用户在手机上/电脑上做）

1. 打开应用 → 设置 → 「进度同步」：
   - 服务根地址：`https://yuedu-progress.<子域>.workers.dev`（不带 `/v1`、不带结尾 `/`；输入框会自动去掉结尾 `/`）。换地址等于换同步空间，两端必须一致。
   - 令牌：粘贴第 5 步的同一个 `TOKEN`。
2. 点「验证连接」→ 期望显示「连接正常（未上传）」。
   - 无打开的书时 App 用假 edition `v1-000…0` 做 GET；有书时用当前书 edition 做 GET。失败显示「连接失败：HTTP 401」等。
3. 打开一本书 → 底部/顶栏菜单「同步状态」→「立即同步」，或设置页「立即同步」。
4. Windows 桌面端与 Android 手机端填**同一个地址 + 同一个令牌**，各同步一次即可双向续读。

已知限制（现状，不必修）：
- 令牌只存在内存（`token by remember`），**重启 App 后要在设置里重新粘贴令牌**；地址持久化在 prefs.json。
- 免费额度/账单限制以 Cloudflare 当前政策为准，不保证永久免费；个人用量极小（每条进度一行元数据）。

## 6. 禁止事项

- 不要把令牌写进仓库、规则文件、日志、截图或聊天记录；不要提交 `wrangler.toml` 之外的账号信息。
- 不要改 `worker.mjs` / `schema.sql` 的接口语义；不要用 `wrangler dev` 替代生产部署。
- 不要动 App 代码（如果确实需要改，改前先跑 `./gradlew :core:desktopTest :app:desktopTest` 确保全绿）。

## 7. 完成后回报给用户的信息

- 部署成功的根地址（`https://…workers.dev`，可公开，不含令牌）。
- 三步 curl 自测结果（401 / 401 / 200 + JSON）。
- 两端「验证连接」结果截图或文字（「连接正常（未上传）」）。
- 令牌由用户自行保存，不要贴出来。
