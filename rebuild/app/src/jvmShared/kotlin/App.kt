package yuedu.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import yuedu.Endpoint
import yuedu.Journal
import yuedu.LegacyMigration
import yuedu.LibraryRepository
import yuedu.MigrationPreview
import yuedu.MigrationReport
import yuedu.NeedsConfirmation
import yuedu.ProgressHolder
import yuedu.RuleStore
import yuedu.ShelfRow
import yuedu.StatsRepository
import yuedu.State
import yuedu.Sync
import yuedu.migrateLegacyJournal
import yuedu.readBookMeta

typealias Picker = ((String, () -> InputStream) -> Unit) -> Unit

data class Prefs(
    var url: String = "",
    var token: String = "",
    var fontSize: Int = 18,
    var lineSpacing: Float = 1.5f,
    var columns: Int = 2,
    var marginDp: Int = 24,
    var scroll: Boolean = false,
    var dark: Boolean = false,
    var indent: Boolean = true,
    var theme: String = "Paper",
    var grid: Boolean = true,
    val sort: Int = 0, val reverse: Boolean = false,
    val favorites: Set<String> = emptySet(),
    val typeface: Int = 0, val bold: Boolean = false, val tracking: Float = 0f,
    val paragraph: Int = 4, val indentSize: Int = 2, val justify: Boolean = true,
    val tapPages: Boolean = true, val chapterSeek: Boolean = true, val autoSeconds: Int = 30,
    val dayTheme: String = "Paper", val layoutRev: Int = 0
)

fun defaultPrefs(desktop: Boolean) = if (desktop) Prefs(fontSize=20,lineSpacing=1.85f,marginDp=40,layoutRev=1)
    else Prefs(fontSize=19,lineSpacing=1.72f,columns=1,marginDp=28,paragraph=12,layoutRev=1)

private val gson = Gson()

private fun loadPrefs(dir: File, platform: Platform): Prefs {
    val file = File(dir, "prefs.json")
    val loaded = if (file.isFile) runCatching { gson.fromJson(file.readText(), Prefs::class.java) }.getOrNull() else null
    val p = loaded ?: defaultPrefs(platform == Platform.Desktop)
    if (platform == Platform.Android && p.layoutRev < 1) {
        val next = p.copy(
            marginDp = if (p.marginDp == 13) 28 else p.marginDp,
            paragraph = if (p.paragraph == 4) 12 else p.paragraph,
            layoutRev = 1)
        savePrefs(dir, next)
        return next
    }
    return p
}

private fun savePrefs(dir: File, p: Prefs) {
    runCatching { File(dir, "prefs.json").writeText(gson.toJson(p)) }
}

enum class Tab { Shelf, Stats, Settings }

@Composable
fun App(
    repo: LibraryRepository,
    dir: File,
    device: String,
    legacyDir: File? = null,
    version: String = "0.12",
    pick: Picker,
    pickLegacy: (((File) -> Unit) -> Unit)? = null
) {
    val platform = if (device == "android") Platform.Android else Platform.Desktop
    val store = remember { RuleStore(dir) }
    val holder = remember { ProgressHolder(repo, device) }
    val statsRepo = remember { StatsRepository(repo.db, device) }
    var prefs by remember { mutableStateOf(loadPrefs(dir, platform)) }
    var url by remember { mutableStateOf(prefs.url) }
    var token by remember { mutableStateOf(prefs.token) }
    var updated by remember { mutableStateOf(0) }
    var screen by remember { mutableStateOf("shelf") }
    var current by remember { mutableStateOf<ShelfRow?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var syncError by remember { mutableStateOf<String?>(null) }
    var syncState by remember { mutableStateOf<State?>(null) }
    var currentJournal by remember { mutableStateOf<Journal?>(null) }
    var pendingConfirm by remember { mutableStateOf<Triple<String, () -> InputStream, Pair<String, String>>?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var lanMode by remember { mutableStateOf("") }
    var lanRev by remember { mutableStateOf(0) }
    var lanHost by remember { mutableStateOf<LanHost?>(null) }
    var lanRecv by remember { mutableStateOf<LanReceiver?>(null) }
    var lanConfirm by remember { mutableStateOf<Triple<String, String, CompletableDeferred<Boolean>>?>(null) }
    var lastInteraction by remember { mutableStateOf(0L) }
    var migPath by remember { mutableStateOf("") }
    var migPreview by remember { mutableStateOf<MigrationPreview?>(null) }
    var migReport by remember { mutableStateOf<MigrationReport?>(null) }
    var migBusy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun profile() = if (url.isBlank()) "offline" else "$url|personal"
    fun touch() { lastInteraction = System.currentTimeMillis() }
    val shelf = remember(updated) { repo.shelf() }
    val meta = remember(updated, url, screen, busy) { if (screen == "read") emptyMap() else readBookMeta(repo.db, profile()) }
    val rules = remember(current?.editionId, updated) { store.load(current?.editionId) }
    val chapters = remember(current?.editionId, rules) {
        current?.let { repo.chapters(it.editionId, rules.chapterKey()) } ?: emptyList()
    }
    val bf = remember(current?.editionId, updated) { current?.let { repo.open(it.editionId) } }
    val marks = remember(current?.editionId, updated) {
        current?.let { repo.bookmarks(it.editionId).map { m -> m.pos.toInt() to m.label } } ?: emptyList()
    }
    val tab = when (screen) {
        "stats" -> Tab.Stats
        "settings", "rules" -> Tab.Settings
        else -> Tab.Shelf
    }
    val waiting = if (screen == "read") emptyList() else shelf.mapNotNull { row ->
        val mm = meta[row.bookId] ?: return@mapNotNull null
        when {
            mm.conflict -> row.title to "冲突"
            mm.pending -> row.title to "等待上传"
            mm.dirty -> row.title to "本机已保存"
            else -> null
        }
    }
    val diags = if (screen == "read") emptyList() else shelf.map { row ->
        Triple(
            row.title, row.editionId.take(12),
            "${meta[row.bookId]?.pos ?: 0}/${row.units} · r${meta[row.bookId]?.rev ?: 0}"
        )
    }

    fun startImport(name: String, open: () -> InputStream, confirmed: Boolean) {
        busy = true; message = ""
        scope.launch {
            try {
                val t0 = System.nanoTime()
                val res = withContext(Dispatchers.IO) {
                    repo.importTxt(open, name, rules = store.load(), confirm = { _, _ -> confirmed })
                }
                println("YueduDiag import name=$name ms=${(System.nanoTime() - t0) / 1_000_000} bytes=${res.bytes} units=${res.units} reused=${res.reused}")
                message = if (res.reused) "已在书架：${res.edition.take(15)}" else "导入完成：$name（${res.units} 单位）"
                updated++
            } catch (e: NeedsConfirmation) {
                pendingConfirm = Triple(name, open, e.sample to e.encoding)
            } catch (e: Exception) {
                message = "导入失败：${e.message}"
            } finally {
                busy = false
            }
        }
    }

    fun doPick() { pick { name, open -> startImport(name, open, false) } }

    fun migDoPreview(path: String) {
        if (path.isBlank()) { message = "请先填写或选择 legado.db 副本路径"; return }
        migBusy = true; message = ""; migReport = null
        scope.launch {
            try {
                val pv = withContext(Dispatchers.IO) { LegacyMigration(repo, store.load()).previewLegado(File(path)) }
                migPreview = pv
                val ready = pv.books.count { it.status == "ready" }
                val imported = pv.books.count { it.status == "imported" }
                val skip = pv.books.count { it.status == "skip" }
                val review = pv.books.count { it.status == "review" }
                val amb = pv.stats.count { it.status == "ambiguous" } + pv.bookmarks.count { it.status == "pending" }
                message = "预览：可迁移 $ready · 已迁移 $imported · 跳过 $skip · 待核 $review · 待确认 $amb"
            } catch (e: Exception) {
                message = "预览失败：${e.message}"; migPreview = null
            } finally {
                migBusy = false
            }
        }
    }

    fun migDoExecute() {
        val pv = migPreview ?: return
        migBusy = true; message = ""
        scope.launch {
            try {
                val rep = withContext(Dispatchers.IO) {
                    LegacyMigration(repo, store.load()).executeLegado(pv, confirmEncoding = { _, _ -> false })
                }
                migReport = rep; updated++
                message = "迁移完成：书 ${rep.booksImported}（复用 ${rep.booksReused}）· 书签 ${rep.bookmarksImported} · 统计 ${rep.sessionsMerged} · 待确认 ${rep.pending.size}"
            } catch (e: Exception) {
                message = "迁移失败：${e.message}"
            } finally {
                migBusy = false
            }
        }
    }

    fun openBook(row: ShelfRow) {
        val t0 = System.nanoTime()
        if (busy) { message="正在处理，请稍后打开";return }
        if (refreshing) { message="正在刷新进度，请稍后再打开";return }
        if (row.path == null) { message = "缺少本机正文，请重新导入"; return }
        message = ""
        syncError = null
        runCatching {
            if (legacyDir != null) migrateLegacyJournal(repo, legacyDir, profile(), row.editionId)
            val snap = store.load(row.editionId)
            val key = snap.chapterKey()
            if (!repo.chapterIndexed(row.editionId, key)) {
                repo.rebuildChapters(row.editionId, snap)
                println("YueduDiag chapters rebuilt edition=${row.editionId.take(12)} n=${repo.chapters(row.editionId, key).size}")
            }
            val j = holder.open(profile(), row.editionId, row.units)
            currentJournal = j
            syncState = j.state
            current = row
            screen = "read"
            touch()
            println("YueduDiag open edition=${row.editionId.take(12)} ms=${(System.nanoTime() - t0) / 1_000_000} pos=${j.state.pos} units=${row.units}")
        }.onFailure { message = "进度读取失败：${it.message}" }
    }

    fun change(f: (State) -> State) {
        val j = currentJournal ?: return
        runCatching { syncState = j.change(f) }.onFailure { message = "保存失败：${it.message}" }
    }

    fun doSync() {
        val row = current ?: return
        if (refreshing) { message = "正在刷新进度，请稍后再同步"; return }
        if (url.isBlank()) { message = "未配置服务地址：offline 空间只保存本地"; return }
        if (token.isBlank()) { message = "请先在设置填写令牌"; return }
        busy = true; message = ""; syncError = null
        scope.launch {
            try {
                val j = holder.open(profile(), row.editionId, row.units)
                val endpoint=Endpoint(url,token,"personal")
                withContext(Dispatchers.IO) { holder.sync(j,endpoint) }
                syncState = j.state
            } catch (e: Exception) {
                syncState = holder.open(profile(), row.editionId, row.units).state
                syncError = e.message
                message = "同步失败：${e.message}"
            } finally {
                busy = false
            }
        }
    }

    fun verifyConnection() {
        busy = true; message = ""; syncError = null
        scope.launch {
            try {
                val ed = current?.editionId
                withContext(Dispatchers.IO) {
                    val ep = Endpoint(url, token, "personal")
                    if (ed != null) ep.call(ed) else ep.call("v1-" + "0".repeat(64))
                }
                message = "连接正常（未上传）"
            } catch (e: Exception) {
                message = "连接失败：${e.message}"
            } finally {
                busy = false
            }
        }
    }

    fun refreshProgress() {
        if (busy || refreshing) return
        if (url.isBlank()) { updated++; message = "未配置服务地址：已刷新本地书架"; return }
        if (token.isBlank()) { message = "请先在设置填写令牌"; return }
        refreshing = true; message = ""
        val t0 = System.nanoTime()
        scope.launch {
            var changed = 0
            var conflicts = 0
            var failed = 0
            var total = 0
            var firstError: String? = null
            try {
                val ep = Endpoint(url, token, "personal")
                val rows = withContext(Dispatchers.IO) { repo.shelf() }
                total = rows.size
                withContext(Dispatchers.IO) {
                    for (row in rows) {
                        if (row.units <= 0) continue
                        try {
                            val j = holder.open(profile(), row.editionId, row.units)
                            val before = j.state
                            Sync(j, ep, device).pull()
                            val after = j.state
                            if (after.conflict != null) conflicts++
                            else if (after.pos != before.pos || after.rev != before.rev) changed++
                        } catch (e: Exception) {
                            failed++
                            if (firstError == null) firstError = e.message ?: "网络错误"
                        }
                    }
                }
            } catch (e: Exception) {
                failed++; firstError = e.message
            } finally {
                refreshing = false
                updated++
            }
            println("YueduDiag refresh n=$total changed=$changed conflicts=$conflicts failed=$failed ms=${(System.nanoTime() - t0) / 1_000_000}")
            message = when {
                failed > 0 -> "刷新失败：${firstError ?: "未知错误"}" + if (changed > 0) "（$changed 本有更新）" else ""
                conflicts > 0 -> "已刷新：$conflicts 本冲突待处理"
                changed > 0 -> "已刷新进度：$changed 本有更新"
                else -> "已刷新：进度已是最新"
            }
        }
    }

    fun lanOpenSend() {
        runCatching { lanHost?.close() }
        lanRecv?.close(); lanRecv = null
        val h = LanHost(repo, if (platform == Platform.Desktop) "Windows 电脑" else "Android 手机", { scope.launch { lanRev++ } })
        lanHost = h
        h.start()
        lanMode = "send"
        println("YueduDiag lan host port=${h.port} fp=${h.fp.take(8)} items=${h.items.size} uri=${h.uri}")
    }

    fun lanOpenReceive() {
        runCatching { lanHost?.close() }; lanHost = null
        lanRecv?.close()
        val r = LanReceiver { scope.launch { lanRev++ } }
        lanRecv = r
        r.startDiscovery()
        lanMode = "receive"
    }

    fun lanClose() {
        runCatching { lanHost?.close() }; lanHost = null
        lanRecv?.close(); lanRecv = null
        lanMode = ""
    }

    fun lanPull(item: LanItem) {
        val r = lanRecv ?: return
        val rulesNow = store.load()
        r.pull(item, repo, rulesNow,
            onConfirm = { sample, enc ->
                val d = CompletableDeferred<Boolean>()
                scope.launch { lanConfirm = Triple(sample, enc, d) }
                runBlocking { d.await() }
            },
            onDone = { result ->
                scope.launch { updated++; message = result }
            })
    }

    val windowInfo=androidx.compose.ui.platform.LocalWindowInfo.current
    LaunchedEffect(screen, current?.editionId) {
        if (screen == "read" && current != null) {
            val id=current!!.bookId
            try {
                while (true) {
                    val now = System.currentTimeMillis()
                    val interacted = now - lastInteraction < 1500
                    statsRepo.tick(now, windowInfo.isWindowFocused, interacted, id)
                    delay(1000)
                }
            } finally {
                statsRepo.tick(System.currentTimeMillis(),false,false,id)
            }
        }
    }

    @Composable
    fun Body() {
        when (screen) {
            "shelf" -> ShelfScreen(
                prefs = prefs, onPrefs = { prefs = it; savePrefs(dir,it) },
                shelf = shelf,
                meta = meta,
                grid = prefs.grid,
                onGridChange = { prefs = prefs.copy(grid = it); savePrefs(dir, prefs) },
                busy = busy,
                message = message,
                onImport = { doPick() },
                onOpen = { openBook(it) },
                onRemoveCopy = { row ->
                    runCatching { repo.removeLocalCopy(row.editionId); updated++ }
                        .onFailure { message = "移除失败：${it.message}" }
                },
                onRemoveShelf = { row ->
                    runCatching { repo.removeFromShelf(row.bookId); updated++ }
                        .onFailure { message = "移除失败：${it.message}" }
                },
                refreshing = refreshing,
                onRefresh = { refreshProgress() },
                onLanSend = { lanOpenSend() },
                onLanReceive = { lanOpenReceive() }
            )
            "stats" -> StatsScreen(shelf, statsRepo, device)
            "rules" -> RulesScreen(
                store = store,
                editionId = current?.editionId,
                sample = bf?.let { it.linesAround((syncState?.pos ?: 0).coerceIn(0, it.index.units), 3000) }
                    ?: emptyList(),
                message = message,
                onMessage = { message = it },
                onCommit = { json, perBook ->
                    runCatching {
                        val target = if (perBook) current?.editionId else null
                        store.commit(json, target)
                        if (target != null) repo.rebuildChapters(target, store.load(target))
                        else repo.shelf().forEach { repo.rebuildChapters(it.editionId, store.load(it.editionId)) }
                        message = "规则已保存"; updated++
                    }.onFailure { message = "保存失败：${it.message}" }
                },
                onBack = { screen = "settings" }
            )
            else -> SettingsScreen(
                prefs = prefs,
                onPrefs = { prefs = it; savePrefs(dir, it) },
                url = url,
                onUrl = { value -> url = value; prefs = prefs.copy(url = value); savePrefs(dir, prefs) },
                token = token,
                onToken = { value -> token = value; prefs = prefs.copy(token = value); savePrefs(dir, prefs) },
                device = device,
                busy = busy,
                message = message,
                waiting = waiting,
                onVerify = { verifyConnection() },
                onSyncNow = { if (current == null) message = "先从书架打开一本书再同步" else doSync() },
                onOpenRules = { screen = "rules" },
                dir = dir,
                books = diags,
                version = version,
                mig = MigrationUi(
                    path = migPath,
                    onPath = { migPath = it },
                    busy = migBusy,
                    preview = migPreview,
                    report = migReport,
                    pick = pickLegacy?.let { launchPicker ->
                        { launchPicker { f -> migPath = f.absolutePath; migDoPreview(f.absolutePath) } }
                    },
                    onPreview = { migDoPreview(migPath) },
                    onExecute = { migDoExecute() }
                )
            )
        }
    }

    YTheme(platform, prefs.dark) {
        Column(Modifier.fillMaxSize().then(if(screen == "read") Modifier else Modifier.statusBarsPadding())) {
            if (screen == "read") {
                val row = current
                val bookFile = bf
                val st = syncState
                if (row == null || bookFile == null) {
                    Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("没有可读取的正文", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { screen = "shelf" }) { Text("返回书架") }
                    }
                } else {
                    Reader(
                        bookFile, rules, row.editionId, st?.pos ?: 0,
                        prefs, row.bookId,
                        chapters,
                        onMoved = { p -> touch(); change { it.moved(p) } },
                        onPrefs = { rp ->
                            prefs = rp
                            savePrefs(dir, prefs); touch()
                        },
                        onBookmark = { p ->
                            runCatching {
                                if(marks.none { it.first==p }) {
                                    repo.addBookmark(row.editionId,p,chapters.lastOrNull {it.start<=p}?.title ?: "位置 $p")
                                    updated++
                                }
                            }
                                .onFailure { message = "书签失败：${it.message}" }
                        },
                        bookmarks = marks,
                        bookTitle = row.title,
                        state = st,
                        offline = url.isBlank(),
                        busy = busy,
                        syncError = message.ifBlank { syncError.orEmpty() }.ifBlank { null },
                        onBack = { screen = "shelf" },
                        onSync = { doSync() },
                        onChoose = { keep -> st?.conflict?.let { c -> touch(); change { it.choose(c, keep) } } }
                    )
                }
            } else if (platform == Platform.Android) {
                BottomTabs(tab, onSelect = { screen = tabScreen(it) }) { Body() }
            } else {
                DesktopRail(tab, device, onSelect = { screen = tabScreen(it) }) { Body() }
            }
        }

        pendingConfirm?.let { (name, open, pair) ->
            val (sample, encoding) = pair
            AlertDialog(
                onDismissRequest = { pendingConfirm = null },
                title = { Text("请确认编码：$encoding") },
                text = {
                    Text(
                        "未检测到 BOM 且严格 UTF-8 解码失败，已按 $encoding 试读。" +
                            "若下方为乱码请取消并改用手动编码。\n\n${sample.take(120)}"
                    )
                },
                confirmButton = {
                    TextButton(onClick = { pendingConfirm = null; startImport(name, open, true) }) {
                        Text("内容正常，导入")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingConfirm = null; message = "已取消导入：编码未确认" }) { Text("取消") }
                }
            )
        }

        val host = lanHost
        if (host != null && lanMode == "send") {
            LanSendDialog(host, lanRev, onRestart = { lanOpenSend() }, onClose = { lanClose() })
        }
        val recv = lanRecv
        if (recv != null && lanMode == "receive") {
            LanReceiveDialog(recv, lanRev, onPull = { lanPull(it) }, onClose = { lanClose() })
        }
        lanConfirm?.let { (sample, enc, d) ->
            AlertDialog(
                onDismissRequest = { d.complete(false); lanConfirm = null },
                title = { Text("请确认编码：$enc") },
                text = {
                    Text(
                        "对方发来的文件未检测到 BOM 且严格 UTF-8 解码失败，已按 $enc 试读。" +
                            "若下方为乱码请取消。\n\n${sample.take(120)}"
                    )
                },
                confirmButton = {
                    TextButton(onClick = { d.complete(true); lanConfirm = null }) { Text("内容正常，接收") }
                },
                dismissButton = {
                    TextButton(onClick = { d.complete(false); lanConfirm = null }) { Text("取消接收") }
                }
            )
        }
    }
}

private fun tabScreen(t: Tab) = when (t) {
    Tab.Shelf -> "shelf"
    Tab.Stats -> "stats"
    Tab.Settings -> "settings"
}

@Composable
private fun BottomTabs(tab: Tab, onSelect: (Tab) -> Unit, content: @Composable () -> Unit) {
    val s = MaterialTheme.colorScheme
    val colors = NavigationBarItemDefaults.colors(
        selectedIconColor = s.onPrimaryContainer, selectedTextColor = s.onPrimaryContainer,
        indicatorColor = s.primaryContainer,
        unselectedIconColor = s.onSurfaceVariant, unselectedTextColor = s.onSurfaceVariant
    )
    Scaffold(
        contentWindowInsets = WindowInsets(0.dp, 0.dp, 0.dp, 0.dp),
        containerColor = s.background,
        bottomBar = {
            Column(Modifier.background(s.surface)) {
                HorizontalDivider(color = s.outlineVariant.copy(alpha = .7f))
                NavigationBar(containerColor = s.surface, tonalElevation = 0.dp) {
                    NavigationBarItem(
                        selected = tab == Tab.Shelf, onClick = { onSelect(Tab.Shelf) },
                        colors = colors,
                        icon = { Box(Modifier.semantics { contentDescription = "书架" }) {
                            YIcon(YGlyph.Shelf, if (tab == Tab.Shelf) s.onPrimaryContainer else s.onSurfaceVariant)
                        } },
                        label = { Text("书架") }
                    )
                    NavigationBarItem(
                        selected = tab == Tab.Stats, onClick = { onSelect(Tab.Stats) },
                        colors = colors,
                        icon = { Box(Modifier.semantics { contentDescription = "统计" }) {
                            YIcon(YGlyph.Stats, if (tab == Tab.Stats) s.onPrimaryContainer else s.onSurfaceVariant)
                        } },
                        label = { Text("统计") }
                    )
                    NavigationBarItem(
                        selected = tab == Tab.Settings, onClick = { onSelect(Tab.Settings) },
                        colors = colors,
                        icon = { Box(Modifier.semantics { contentDescription = "设置" }) {
                            YIcon(YGlyph.Settings, if (tab == Tab.Settings) s.onPrimaryContainer else s.onSurfaceVariant)
                        } },
                        label = { Text("设置") }
                    )
                }
            }
        }
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) { content() }
    }
}

@Composable
private fun DesktopRail(tab: Tab, device: String, onSelect: (Tab) -> Unit, content: @Composable () -> Unit) {
    val s = MaterialTheme.colorScheme
    val m = LocalMetrics.current
    Row(Modifier.fillMaxSize().background(s.background)) {
        Column(
            Modifier.width(m.railW).fillMaxHeight()
                .background(s.surface)
                .padding(horizontal = 14.dp, vertical = 18.dp)
        ) {
            Row(
                Modifier.padding(start = 6.dp, bottom = 22.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(s.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Text("阅", color = s.onPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("阅川", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = s.onSurface)
                    Text("TXT 本地阅读", fontSize = 10.sp, color = s.onSurfaceVariant)
                }
            }
            RailItem("我的书架", YGlyph.Shelf, tab == Tab.Shelf) { onSelect(Tab.Shelf) }
            Spacer(Modifier.height(2.dp))
            RailItem("阅读统计", YGlyph.Stats, tab == Tab.Stats) { onSelect(Tab.Stats) }
            Spacer(Modifier.weight(1f))
            RailItem("设置", YGlyph.Settings, tab == Tab.Settings) { onSelect(Tab.Settings) }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(s.outlineVariant))
        Column(Modifier.weight(1f).fillMaxHeight().background(s.background)) { content() }
    }
}

@Composable
private fun ColumnScope.RailItem(label: String, glyph: YGlyph, selected: Boolean, onClick: () -> Unit) {
    val s = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) s.primaryContainer else Color.Transparent)
            .semantics { contentDescription = label }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        YIcon(glyph, if (selected) s.onPrimaryContainer else s.onSurfaceVariant, size = 20.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) s.onPrimaryContainer else s.onSurface
        )
    }
}
