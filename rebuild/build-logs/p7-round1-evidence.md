# 0.7：读完全书收尾（全书完 + 读完 100%） | 2026-12-29

用户反馈：手机翻到最后一页没有收尾提示；退出看书架进度也不是 100%。

## 根因

- 进度 `pos` 是「当前页第一行的字符偏移」。最后一页的起始偏移必然 `< units`（如 p0-sample 最后一段从 2535 开始，units=2674），
  所以读完仍是 94.8%；`State` 没有“读完”态，翻过最后一页的 `turn(1)` 只是 `close()`，无提示、无落盘。
- 书架百分比 `pct(pos,size)` 已有 `pos >= size -> "读完"` 分支，但没有任何路径会把 `pos` 设置为 `units`。

## 修改

- `app/src/jvmShared/kotlin/ReaderLayout.kt`：`layoutRows(..., end:Int=-1)`——当本次窗口已到书尾（`last >= units`）时在最后追加一行
  「— 全书完 —」居中标记（居中、0.9 字号、前留两倍段距），行 `source = units`；窗口没到书尾时不加（不影响已有快照）。
- `app/src/jvmShared/kotlin/Reader.kt`：
  - `finished = pos >= units`；`at` 在读完态改用 `pageStartBefore(rows.size, rows.size, ...)` 定位最后一页（显示最后一页正文 + 全书完），
    而不是“最后一行单独一页”。
  - 自动收尾：`endReached = last >= units && starts.getOrNull(count) == null && !prefs.scroll` 且 `pos < units` 时
    `LaunchedEffect` 调 `jump(units)` → 看到最后一页即记 100%（重开旧书签落在最后一页时同样生效）。
  - 翻过最后一页（`turn(1)` 无下一页且 `last >= units`）：`jump(units)` 并弹出提示 `notice = "已读完 · 进度 100%"`
    （底部胶囊，1.8 秒自动消失）。
  - `endMarker` 传入 `layoutRows` 并作为 `rows` 的 remember key。
- 版本：`versionCode=7` / `versionName="0.7"`（build.gradle.kts、Main.kt、MainActivity.kt、App.kt 默认；ReaderRenderTest screens 的版本号同步）。

## 实测证据

1. 全量测试：`./gradlew :core:desktopTest :app:desktopTest` BUILD SUCCESSFUL —— core 24 + app 21
   （ReaderRenderTest 8：新增 `finishingMarksRead`）= **45 条全绿**。快照 20 张不变量不变
   （next==external `900053414bd7`/`033587b26d44`，return==read `2033b4821f48`/`47bd6d4691c3`）。
2. `finishingMarksRead`（新增）：Android 390×844 + p0-sample，一路点右翻到书尾 → `pos == units(2674)`，`pct(pos,units)=="读完"`；
   再点右仍为 2674；点左离开读完态；直接以 `pos=units` 重开仍为读完且点左可退；桌面 1280×800 双列 `pos=units` 重开也可点左退回。
3. 无头末页快照（临时渲染后已删除）：最后一页正文下方居中「— 全书完 —」；再点右出现底部胶囊「已读完 · 进度 100%」。
4. 真机（vivo V2408A，0.7，versionCode=7 / versionName=0.7）：
   - 0.6 遗留 checkpoint p0-sample=2215：打开后该页即为最后一页（含全书完），自动收尾 → checkpoint 变 2674。
   - 截屏 `build-logs/android-07-end.png`：最后一页底部「— 全书完 —」；`android-07-end-notice.png`：点右后胶囊「已读完 · 进度 100%」。
   - 返回书架：p0-sample 卡片进度条满格、文字「读完」（截屏 `build-logs/android-07-shelf.png`；语义 dump 亦为 `TextView "读完"`）。
   - 库 `build-logs/phone-07-final.db`：p0-sample 2674/2674、big-phone 18944/1229384，rev=0 dirty=true；logcat 无 FATAL；应用留在书架。

## 尚未完成

- 读完态的“未读完/重读”入口未单独做（把进度点回前面或向左翻一页即离开读完态）。
- 桌面端滚轮/新版窗口仍需用户重启 `gradlew.bat :app:run` 后实测；`验收.md` 手测项、局域网传书等既有缺口未变。

## 下一步

1. 用户手机复测：翻到最后一页看「全书完」与提示，回书架确认「读完」。
2. 若希望书架显示「100%」而非「读完」，改 `Fmt.pct` 一处即可（当前沿用既有「读完」文案）。
