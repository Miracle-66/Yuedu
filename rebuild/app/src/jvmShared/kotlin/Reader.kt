package yuedu.app

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import yuedu.BookFile
import yuedu.ChapterRow
import yuedu.Rules
import yuedu.RawLine
import yuedu.SearchHit
import yuedu.State
import yuedu.searchBook

data class ReaderPrefs(
    val fontSize: Int = 18,
    val lineSpacing: Float = 1.5f,
    val columns: Int = 2,
    val marginDp: Int = 24,
    val scroll: Boolean = false,
    val dark: Boolean = false,
    val indent: Boolean = true,
    val theme: String = "Paper"
)

data class RenderedLine(val display: String, val raw: RawLine)

class Page(val columns: List<List<RenderedLine>>) {
    val first: Int get() = columns.first().first().raw.start
}

fun paginate(
    lines: List<RenderedLine>,
    measurer: androidx.compose.ui.text.TextMeasurer,
    style: TextStyle,
    colWidthPx: Int,
    colHeightPx: Int,
    columns: Int
): List<Page> {
    val pages = ArrayList<Page>()
    var pageCols = ArrayList<List<RenderedLine>>()
    var col = ArrayList<RenderedLine>()
    var used = 0
    fun endColumn() {
        if (col.isEmpty()) return
        pageCols.add(col); col = ArrayList(); used = 0
        if (pageCols.size >= columns) { pages.add(Page(pageCols)); pageCols = ArrayList() }
    }
    for (l in lines) {
        val text = if (l.display.isEmpty()) " " else l.display
        val h = measurer.measure(
            AnnotatedString(text), style,
            constraints = Constraints(maxWidth = colWidthPx),
            overflow = TextOverflow.Clip, softWrap = true, maxLines = Int.MAX_VALUE
        ).size.height
        if (used + h > colHeightPx && col.isNotEmpty()) endColumn()
        col.add(l); used += h
    }
    endColumn()
    if (pageCols.isNotEmpty()) pages.add(Page(pageCols))
    return pages
}

private const val CHROME_TOP = 56f
private const val CHROME_BOTTOM = 92f

@Composable
fun Reader(
    bf: BookFile,
    rules: Rules,
    edition: String,
    initialPos: Int,
    prefs: ReaderPrefs,
    chapters: List<ChapterRow>,
    onMoved: (Int) -> Unit,
    onPrefs: (ReaderPrefs) -> Unit,
    onBookmark: (Int) -> Unit,
    bookmarks: List<Pair<Int, String>>,
    onJumpBookmark: (Int) -> Unit,
    bookTitle: String,
    state: State?,
    offline: Boolean,
    busy: Boolean,
    syncError: String?,
    onBack: () -> Unit,
    onSync: () -> Unit,
    onChoose: (Boolean) -> Unit
) {
    val met = LocalMetrics.current
    val theme = ReadTheme.of(prefs.theme)
    val accent = if (theme.night) Color(0xFF64B5F6) else Color(0xFF0179CA)
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    var pos by remember(edition) { mutableStateOf(initialPos.coerceIn(0, bf.index.units)) }
    var window by remember(edition) { mutableStateOf(bf.window(pos, 6000, 12000)) }
    var panel by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var chrome by remember(edition) { mutableStateOf(true) }
    var scrub by remember(edition) { mutableStateOf<Float?>(null) }

    val rendered = remember(window, rules, edition) {
        window.map { raw -> RenderedLine(rules.render(raw.text, raw.start, edition).text, raw) }
    }
    val style = TextStyle(fontSize = prefs.fontSize.sp, lineHeight = (prefs.fontSize * prefs.lineSpacing).sp)

    fun jump(to: Int) {
        val target = to.coerceIn(0, bf.index.units)
        pos = target
        if (window.isEmpty() || target < window.first().start + 1000 || target > window.last().end - 4000)
            window = bf.window(target, 6000, 12000)
        onMoved(target)
    }

    val desktop = isDesktop()
    LaunchedEffect(chrome, pos) {
        if (chrome && desktop) {
            kotlinx.coroutines.delay(4000)
            chrome = false
        }
    }

    val scheme = (if (theme.night) darkColorScheme() else lightColorScheme()).let { base ->
        base.copy(
            primary = accent, onPrimary = Color.White,
            background = theme.bg, onBackground = theme.fg,
            surface = theme.bg, onSurface = theme.fg,
            surfaceVariant = theme.fg.copy(alpha = 0.08f),
            onSurfaceVariant = theme.fg.copy(alpha = 0.65f),
            outline = theme.fg.copy(alpha = 0.25f)
        )
    }

    MaterialTheme(colorScheme = scheme) {
        val topInset = CHROME_TOP.dp
        val bottomInset = CHROME_BOTTOM.dp
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(theme.bg)
        ) {
            with(density) {
                val marginPx = prefs.marginDp.dp.toPx()
                val usableH = (maxHeight.toPx() - marginPx * 2 - topInset.toPx() - bottomInset.toPx())
                    .toInt().coerceAtLeast(1)
                val colWidthPx = ((maxWidth.toPx() - marginPx * 2 -
                    (if (prefs.columns > 1 && !prefs.scroll) marginPx else 0f)) /
                    (if (prefs.scroll) 1 else prefs.columns)).toInt().coerceAtLeast(1)
                // Theme colour is presentation only, so it stays out of the layout cache key.
                val layoutKey = "$edition|${rules.displayKey()}|${prefs.fontSize}|${prefs.lineSpacing}|" +
                    "${prefs.columns}|${prefs.marginDp}|${maxWidth.value}x${maxHeight.value}|${density.density}"
                val pages = remember(rendered, layoutKey) {
                    paginate(rendered, measurer, style, colWidthPx, usableH, if (prefs.scroll) 1 else prefs.columns)
                }
                var pageIndex by remember(edition) { mutableStateOf(0) }
                LaunchedEffect(pages, pos) {
                    val i = pages.indexOfFirst { p -> p.columns.flatten().any { it.raw.start <= pos && it.raw.end > pos } }
                    pageIndex = if (i >= 0) i else 0
                }
                val chapter = chapters.lastOrNull { it.start <= pos }?.title ?: "开头"
                val last = (pages.size - 1).coerceAtLeast(1)

                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(prefs.scroll, pages.size) {
                            detectTapGestures { off ->
                                if (prefs.scroll) chrome = !chrome
                                else when {
                                    off.x < 56f * density.density ->
                                        if (pageIndex > 0) jump(pages[pageIndex - 1].first)
                                    off.x > size.width - 56f * density.density ->
                                        if (pageIndex < pages.lastIndex) jump(pages[pageIndex + 1].first)
                                    else -> chrome = !chrome
                                }
                            }
                        }
                ) {
                    if (prefs.scroll) {
                        val listState = rememberLazyListState()
                        LaunchedEffect(pos) {
                            val i = window.indexOfFirst { it.end > pos }
                            if (i >= 0) listState.scrollToItem(i)
                        }
                        LaunchedEffect(listState.firstVisibleItemIndex) {
                            val i = listState.firstVisibleItemIndex
                            if (i in window.indices) {
                                val p = window[i].start
                                if (p != pos) { pos = p; onMoved(p) }
                            }
                        }
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().padding(
                                start = prefs.marginDp.dp, end = prefs.marginDp.dp,
                                top = topInset, bottom = bottomInset
                            )
                        ) {
                            itemsIndexed(rendered) { _, l ->
                                Text(
                                    if (l.display.isEmpty()) " " else l.display,
                                    style = style,
                                    color = theme.fg,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    } else {
                        val page = pages.getOrNull(pageIndex)
                        Row(
                            Modifier.fillMaxSize().padding(
                                start = prefs.marginDp.dp, end = prefs.marginDp.dp,
                                top = topInset, bottom = bottomInset
                            )
                        ) {
                            page?.columns?.forEachIndexed { ci, col ->
                                if (ci > 0) Spacer(Modifier.width(prefs.marginDp.dp))
                                Column(Modifier.weight(1f)) {
                                    col.forEach { l ->
                                        Text(
                                            if (l.display.isEmpty()) " " else l.display,
                                            style = style,
                                            color = theme.fg,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (!chrome) {
                        Text(
                            chapter,
                            color = theme.fg.copy(alpha = 0.45f),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.align(Alignment.BottomStart)
                                .padding(start = prefs.marginDp.dp, bottom = 2.dp)
                        )
                        Text(
                            pct(pos, bf.index.units),
                            color = theme.fg.copy(alpha = 0.45f),
                            fontSize = 11.sp,
                            modifier = Modifier.align(Alignment.BottomEnd)
                                .padding(end = prefs.marginDp.dp, bottom = 2.dp)
                        )
                    }
                if (chrome) {
                    Row(
                        Modifier.align(Alignment.TopCenter).fillMaxWidth().height(topInset)
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ReaderIconButton(YGlyph.Back, "返回", chrome, onClick = onBack)
                        Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                            Text(
                                bookTitle,
                                color = theme.fg,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                chapter,
                                color = theme.fg.copy(alpha = 0.65f),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        SyncChip(state, offline, busy, syncError)
                        ReaderIconButton(YGlyph.Sync, "立即同步", chrome, enabled = !offline, onClick = onSync)
                    }
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(bottomInset)
                            .padding(horizontal = 8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ReaderIconButton(YGlyph.Prev, "上一页", chrome,
                                enabled = pageIndex > 0,
                                onClick = { jump(pages[pageIndex - 1].first) })
                            val value = (scrub ?: pageIndex.toFloat()).coerceIn(0f, last.toFloat())
                            Slider(
                                value = value,
                                onValueChange = { scrub = it },
                                valueRange = 0f..last.toFloat(),
                                onValueChangeFinished = {
                                    val i = (scrub ?: pageIndex.toFloat()).toInt().coerceIn(0, last)
                                    scrub = null
                                    if (i != pageIndex) jump(pages[i].first)
                                },
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                "${pageIndex + 1}/${pages.size}",
                                color = theme.fg.copy(alpha = 0.65f),
                                fontSize = 12.sp,
                                modifier = Modifier.width(56.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            ReaderIconButton(YGlyph.Next, "下一页", chrome,
                                enabled = pageIndex < pages.lastIndex,
                                onClick = { jump(pages[pageIndex + 1].first) })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            ReaderChip("目录", panel == "toc") {
                                tab = 0; panel = if (panel == "toc") null else "toc"
                            }
                            ReaderChip("书签", panel == "marks") {
                                tab = 1; panel = if (panel == "marks") null else "marks"
                            }
                            ReaderChip("查找", panel == "find") {
                                tab = 2; panel = if (panel == "find") null else "find"
                            }
                            ReaderChip("排版", panel == "type") {
                                panel = if (panel == "type") null else "type"
                            }
                            Spacer(Modifier.weight(1f))
                            ReaderChip("加书签", false) { onBookmark(pos) }
                        }
                    }
                }

                val conflict = state?.conflict
                if (conflict != null) {
                    Row(
                        Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(top = topInset)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.14f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "进度冲突 · 本机 ${state?.pos} · 远端 ${conflict.pos}",
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { onChoose(true) }) { Text("保留本机 ${state?.pos}") }
                        TextButton(onClick = { onChoose(false) }) { Text("采用远端 ${conflict.pos}") }
                    }
                }
                }
            }

            PanelSheet(
                open = panel == "toc" || panel == "marks" || panel == "find",
                title = bookTitle,
                onClose = { panel = null },
                startSide = true,
                tabs = listOf("目录", "书签", "查找"),
                selectedTab = tab,
                onTabSelected = { tab = it }
            ) {
                when (tab) {
                    0 -> {
                        if (chapters.isEmpty()) InlineHelp("当前规则未识别到章节")
                        Column(Modifier.padding(horizontal = 8.dp)) {
                            chapters.forEach { c ->
                                val current = c.start <= pos &&
                                    (chapters.indexOf(c) == chapters.lastIndex ||
                                        chapters[chapters.indexOf(c) + 1].start > pos)
                                Box(
                                    Modifier.fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { jump(c.start); panel = null }
                                        .padding(horizontal = 10.dp, vertical = 9.dp)
                                ) {
                                    Text(
                                        c.title,
                                        fontSize = 14.sp,
                                        color = if (current) accent else theme.fg,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    1 -> {
                        if (bookmarks.isEmpty()) InlineHelp("暂无书签")
                        Column(Modifier.padding(horizontal = 8.dp)) {
                            bookmarks.forEach { (p, label) ->
                                Box(
                                    Modifier.fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { onJumpBookmark(p); panel = null }
                                        .padding(horizontal = 10.dp, vertical = 9.dp)
                                ) {
                                    Text("$p · $label", fontSize = 14.sp, color = theme.fg, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    else -> {
                        Column(Modifier.padding(horizontal = 12.dp)) {
                            androidx.compose.material3.OutlinedTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                label = { Text("关键词") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            androidx.compose.material3.Button(onClick = { hits = searchBook(bf, query, 200) }) {
                                Text("搜索")
                            }
                            Spacer(Modifier.height(8.dp))
                            hits.forEach { h ->
                                Box(
                                    Modifier.fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { jump(h.pos); panel = null }
                                        .padding(horizontal = 6.dp, vertical = 8.dp)
                                ) {
                                    Text("${h.pos} · ${h.line.take(40)}", fontSize = 13.sp, color = theme.fg,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }

            PanelSheet(
                open = panel == "type",
                title = "排版",
                onClose = { panel = null },
                startSide = false
            ) {
                Column(Modifier.padding(horizontal = 14.dp)) {
                    Text("正文主题", fontSize = 13.sp, color = theme.fg.copy(alpha = 0.7f))
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReadTheme.values().forEach { t ->
                            val sel = t == theme
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))
                                        .background(t.bg)
                                        .border(if (sel) 2.dp else 0.7.dp, if (sel) accent else theme.fg.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                                        .clickable { onPrefs(prefs.copy(theme = t.name, dark = t.night)) },
                                    contentAlignment = Alignment.Center
                                ) { Text("文", color = t.fg, fontSize = 16.sp) }
                                Text(t.label, fontSize = 10.sp, color = theme.fg.copy(alpha = 0.65f))
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    SliderRow(
                        "字号", prefs.fontSize.toFloat(), 12f..32f, valueText = "${prefs.fontSize}",
                        onValueChange = { onPrefs(prefs.copy(fontSize = it.toInt())) }
                    )
                    SliderRow(
                        "行距", prefs.lineSpacing, 1.1f..2.4f,
                        valueText = String.format(java.util.Locale.ROOT, "%.2f", prefs.lineSpacing),
                        onValueChange = { onPrefs(prefs.copy(lineSpacing = it)) }
                    )
                    SliderRow(
                        "边距", prefs.marginDp.toFloat(), 8f..48f, valueText = "${prefs.marginDp} dp",
                        onValueChange = { onPrefs(prefs.copy(marginDp = it.toInt())) }
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ReaderChip(if (prefs.columns == 1) "单列" else "双列", prefs.columns == 2, dark = theme.night) {
                            onPrefs(prefs.copy(columns = if (prefs.columns == 1) 2 else 1))
                        }
                        ReaderChip(if (prefs.scroll) "滚动中" else "翻页中", prefs.scroll, dark = theme.night) {
                            onPrefs(prefs.copy(scroll = !prefs.scroll))
                        }
                        ReaderChip("缩进", prefs.indent, dark = theme.night) {
                            onPrefs(prefs.copy(indent = !prefs.indent))
                        }
                    }
                    InlineHelp("排版只影响本机显示，不改变文本身份与位置。")
                }
            }
        }
    }
}

@Composable
private fun ReaderIconButton(
    glyph: YGlyph,
    label: String,
    dark: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val tint = MaterialTheme.colorScheme.onSurface
    Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(10.dp))
            .semanticsLabel(label)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        YIcon(glyph, if (enabled) tint.copy(alpha = if (dark) 0.85f else 0.75f) else tint.copy(alpha = 0.3f), size = 22.dp)
    }
}

@Composable
private fun ReaderChip(
    label: String,
    selected: Boolean,
    dark: Boolean = false,
    onClick: () -> Unit
) {
    val fg = MaterialTheme.colorScheme.onSurface
    Box(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else Color.Transparent)
            .semanticsLabel(label)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            label,
            fontSize = 13.sp,
            color = if (selected) MaterialTheme.colorScheme.primary else fg.copy(alpha = if (dark) 0.8f else 0.7f)
        )
    }
}

private fun Modifier.semanticsLabel(text: String): Modifier = this.then(
    Modifier.semantics { contentDescription = text }
)
