# Cloudflare 生产部署证据 | 2026-12-30

部署对象：`rebuild/server/worker.mjs`（Workers + D1）。步骤说明见 `cloudflare-setup-brief.md`。
执行：用户完成 `wrangler login` + `d1 create yuedu`；其余由 Qoder 在本机执行（Cloudflare 账号 2560739188@qq.com）。

## 部署结果

| 入口 | 地址 | 说明 |
|---|---|---|
| **Cloudflare Pages（主用）** | `https://yuedu-progress-pages.pages.dev` | 同一 `worker.mjs` 作为 Pages Function（`server/pages/dist/_worker.js` + `server/pages/wrangler.toml`），绑定同一个 D1 `yuedu`（binding `DB`）与 secret `TOKEN` |
| Cloudflare Workers（备用） | `https://yuedu-progress.yuedu-560594d4.workers.dev` | 由 `server/wrangler.toml` 部署（version `7a7a721e-9358-491b-a385-2f62a1726c75`） |

- D1：`yuedu`，id `dafd3e2b-2079-438f-a825-ba06fe115f67`，表 `progress` 由 `schema.sql` 创建。
- Workers 首次部署因账号无 workers.dev 子域失败 → 用 wrangler 登录态调 API 注册子域 `yuedu-560594d4`（PUT 200）；新子域证书约 1 分钟后生效。
- **为什么加 Pages**：手机 Wi-Fi 下 `*.workers.dev` 被 DNS 污染（`workers.dev` → 118.184.26.113，`yuedu-progress.…workers.dev` → 148.163.48.215，连接 4000ms 超时）；
  而 `cloudflare.com` / `pages.dev` 解析到真实 Cloudflare 边缘 IP 且可达（`yuedu-progress-pages.pages.dev` → 172.66.44.161，ping 173ms）。
  Pages 部署后手机实测可直连。两端 App 统一填 Pages 地址（`profile` 含地址，两端必须相同）。
- Pages 的 secret `TOKEN` 用 `wrangler pages secret put TOKEN --project-name yuedu-progress-pages` 设置后**需再 `pages deploy` 一次**才生效（首次 401，重部署后 200）。
- **令牌与配置**：同步令牌只存在 `rebuild/server/.env`（`YUEDU_SYNC_URL` / `YUEDU_SYNC_URL_WORKERS` / `YUEDU_SYNC_TOKEN`，根 `.gitignore` 已加 `.env`、`.env.*`、`/rebuild/server/.env`，确认 git 忽略）。
  `wrangler.toml` 只有 `database_id`（非密钥）。仓库/证据/日志中不出现令牌。

## 自测

- Workers 端（PC curl）：无令牌 401、错令牌 401、正确令牌 GET 200 `{"…","rev":0,"pos":0,"size":0}`；POST `{"base":0,"device":"probe","op":"probe-0","pos":10,"size":100}` → 200 rev=1，GET 读回，`d1 execute --remote DELETE` 清理后回到 rev 0。
- Pages 端（PC curl）：同上四步全部通过（401 / 200 / POST rev=1 / 清理后 rev 0），确认 D1 绑定与 TOKEN 生效。
- 手机（vivo V2408A，0.9）：设置 → 进度同步显示 `https://yuedu-progress-pages.pages.dev` 与「令牌（保存在本机）」（密文圆点），点「验证连接」→「连接正常（未上传）」（截屏 `build-logs/android-09-sync.png`）；
  打开「仙人消失之后」翻页后「立即同步」成功：云 D1 出现 android 的 rev1 `pos=1352183`、rev2 `pos=1352476`（edition `v1-660026e4…ae7e`，size 8997267），手机 journal 为 rev=2 / dirty=false。
- 桌面：`~/.yuedu/prefs.json` 已写入同一 URL + 令牌（进程未运行，下次 `gradlew.bat :app:run` 生效）。

## 尚未完成 / 备注

- 无自有域名（CF 账号 zones 为空），所以用 pages.dev；若日后有域名可给 Worker 绑自定义域并两端改地址。
- 手机曾用 workers.dev 地址试同步失败一次，切到 pages.dev 后成功；旧的 `workers.dev|personal` profile 残留一条 dirty checkpoint（不被使用，因为 profile 不同）。
- 免费额度/账单限制以 Cloudflare 当前政策为准；轮换令牌：改 `server/.env` → `wrangler secret put TOKEN`（worker）/ `wrangler pages secret put TOKEN` + 重新 `pages deploy`，再更新两端设置。
- `server/pages/dist/_worker.js` 是 `worker.mjs` 的副本；改 worker 逻辑后需重新复制再 `pages deploy`。
