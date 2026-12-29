@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package yuedu.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import yuedu.BookMeta
import yuedu.ShelfRow
import yuedu.assets.*

@Composable
fun ShelfScreen(
    prefs: Prefs, onPrefs: (Prefs) -> Unit,
    shelf: List<ShelfRow>,
    meta: Map<String, BookMeta>,
    grid: Boolean,
    onGridChange: (Boolean) -> Unit,
    busy: Boolean,
    message: String,
    onImport: () -> Unit,
    onOpen: (ShelfRow) -> Unit,
    onRemoveCopy: (ShelfRow) -> Unit,
    onRemoveShelf: (ShelfRow) -> Unit,
    refreshing: Boolean = false,
    onRefresh: () -> Unit = {},
    onLanSend: () -> Unit = {},
    onLanReceive: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val m = LocalMetrics.current
    val s = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val desktop = isDesktop()
    var search by remember { mutableStateOf(false) }
    var favorites by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var lanPick by remember { mutableStateOf(false) }
    val sorts = listOf("阅读时间", "书名", "阅读进度")
    val shown = remember(shelf, q, meta, prefs, favorites) {
        val order = when (prefs.sort) {
            1 -> compareBy<ShelfRow> { it.title.lowercase() }
            2 -> compareByDescending<ShelfRow> { (meta[it.bookId]?.pos ?: 0).toDouble() / it.units.coerceAtLeast(1) }
            else -> compareByDescending<ShelfRow> { meta[it.bookId]?.lastReadMs ?: 0L }
        }.thenBy { it.title }
        shelf.filter { (!favorites || it.bookId in prefs.favorites) && it.title.contains(q, true) }
            .sortedWith(if (prefs.reverse) order.reversed() else order)
    }
    Column(modifier.fillMaxSize().padding(horizontal = if (desktop) m.screenPad else 16.dp)) {
        Row(Modifier.fillMaxWidth().height(if (desktop) 84.dp else 58.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (favorites) "我的收藏" else "我的书架",
                fontSize = if (desktop) 26.sp else 22.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f), maxLines = 1)
            if (desktop) ShelfSearch(query, { query = it }, Modifier.width(300.dp))
            else YIconButton(YGlyph.Search, "搜索", { search = !search; if (!search) query = "" },
                tint = if (search) s.primary else s.onSurfaceVariant)
            if (desktop) {
                ShelfAction(YGlyph.Sync, "刷新", onRefresh, !busy && !refreshing)
                ShelfAction(YGlyph.Upload, "发送", onLanSend, !busy)
                ShelfAction(YGlyph.Download, "接收", onLanReceive, !busy)
            } else {
                YIconButton(YGlyph.Upload, "局域网互传", { lanPick = true }, enabled = !busy)
            }
            YIconButton(YGlyph.Import, "导入 TXT", onImport, enabled = !busy)
        }
        if (search) {
            ShelfSearch(query, { query = it }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(4.dp))
        }
        HorizontalDivider(color = s.outlineVariant.copy(alpha = .75f))
        Row(Modifier.fillMaxWidth().height(if (desktop) 56.dp else 50.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("共 ${shown.size} 本", fontSize = 12.sp, color = s.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            YIconButton(YGlyph.Heart, "仅看收藏", { favorites = !favorites },
                tint = if (favorites) s.primary else s.onSurfaceVariant, size = 36.dp)
            Box {
                Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable { menu = true }
                    .padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    YIcon(if (prefs.reverse) YGlyph.Reverse else YGlyph.Sort, s.onSurfaceVariant, 16.dp)
                    Text(sorts[prefs.sort], fontSize = 13.sp, color = s.onSurface,
                        modifier = Modifier.padding(start = 4.dp))
                }
                DropdownMenu(menu, { menu = false }) {
                    sorts.forEachIndexed { i, name -> DropdownMenuItem({ Text(name) }, { onPrefs(prefs.copy(sort = i)); menu = false }) }
                    DropdownMenuItem({ Text(if (prefs.reverse) "默认顺序" else "反向排序") }, { onPrefs(prefs.copy(reverse = !prefs.reverse)); menu = false })
                }
            }
            Spacer(Modifier.width(6.dp))
            Row(Modifier.clip(RoundedCornerShape(9.dp)).background(s.surfaceVariant).padding(2.dp)) {
                listOf(true, false).forEach { mode ->
                    val active = grid == mode
                    Box(Modifier.size(30.dp).clip(RoundedCornerShape(7.dp))
                        .background(if (active) s.surface else Color.Transparent)
                        .semantics { contentDescription = if (mode) "网格" else "列表" }
                        .clickable { onGridChange(mode) }, contentAlignment = Alignment.Center) {
                        YIcon(if (mode) YGlyph.Grid else YGlyph.List, if (active) s.primary else s.onSurfaceVariant, 17.dp)
                    }
                }
            }
        }
        if (message.isNotEmpty()) {
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = if (message.startsWith("导入失败") || message.startsWith("预览失败") ||
                    message.startsWith("迁移失败")
                ) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        BusyBar(busy)
        if (shelf.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().padding(top = 88.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(Modifier.size(64.dp).clip(CircleShape).background(s.surfaceVariant), contentAlignment = Alignment.Center) {
                    YIcon(YGlyph.Shelf, s.onSurfaceVariant, 28.dp)
                }
                Spacer(Modifier.height(14.dp))
                Text("书架还是空的", style = MaterialTheme.typography.titleMedium, color = s.onSurface)
                Spacer(Modifier.height(4.dp))
                Text("导入一本 TXT 开始阅读", style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
                Spacer(Modifier.height(14.dp))
                Button(onClick = onImport, enabled = !busy) { Text("导入 TXT") }
            }
        } else {
            if (shown.isEmpty()) {
                Text(if (favorites) "暂无匹配的收藏" else "没有匹配的书籍",
                    style = MaterialTheme.typography.bodyMedium, color = s.onSurfaceVariant,
                    modifier = Modifier.padding(top = 24.dp))
            }
            val books: @Composable () -> Unit = {
                if (grid) {
                    LazyVerticalGrid(
                        columns = if (desktop) GridCells.Adaptive(m.cellW) else GridCells.Fixed(3),
                        horizontalArrangement = Arrangement.spacedBy(if (desktop) 28.dp else 14.dp),
                        verticalArrangement = Arrangement.spacedBy(if (desktop) 26.dp else 20.dp),
                        modifier = Modifier.fillMaxSize().padding(bottom = m.gap)
                    ) {
                        items(shown, key = { it.bookId + "|" + it.editionId }) { row ->
                            BookCard(row, meta[row.bookId], grid = true, onOpen = { onOpen(row) },
                                onRemoveCopy = { onRemoveCopy(row) }, onRemoveShelf = { onRemoveShelf(row) })
                        }
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(if (desktop) 10.dp else 8.dp),
                        modifier = Modifier.fillMaxSize().padding(bottom = m.gap)
                    ) {
                        items(shown, key = { it.bookId + "|" + it.editionId }) { row ->
                            BookCard(row, meta[row.bookId], grid = false, onOpen = { onOpen(row) },
                                onRemoveCopy = { onRemoveCopy(row) }, onRemoveShelf = { onRemoveShelf(row) })
                        }
                    }
                }
            }
            if (desktop) books()
            else PullToRefreshBox(isRefreshing = refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) { books() }
        }
    }
    if (lanPick) AlertDialog(
        onDismissRequest = { lanPick = false },
        title = { Text("局域网互传") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("同一 Wi-Fi 下在两台设备间直接传书，不经过服务器。", style = MaterialTheme.typography.bodySmall,
                    color = s.onSurfaceVariant)
                Button(onClick = { lanPick = false; onLanSend() }, modifier = Modifier.fillMaxWidth()) {
                    YIcon(YGlyph.Upload, s.onPrimary, 16.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("发送书籍（显示配对码）")
                }
                OutlinedButton(onClick = { lanPick = false; onLanReceive() }, modifier = Modifier.fillMaxWidth()) {
                    YIcon(YGlyph.Download, s.onSurface, 16.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("接收书籍（扫码或选择附近设备）")
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { lanPick = false }) { Text("取消") } }
    )
}

@Composable
private fun ShelfAction(glyph: YGlyph, label: String, onClick: () -> Unit, enabled: Boolean) {
    val s = MaterialTheme.colorScheme
    TextButton(onClick = onClick, enabled = enabled, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
        YIcon(glyph, if (enabled) s.onSurfaceVariant else s.onSurfaceVariant.copy(alpha = .38f), 16.dp)
        Spacer(Modifier.width(3.dp))
        Text(label, fontSize = 13.sp)
    }
}

@Composable
private fun BookCard(
    row: ShelfRow,
    m: BookMeta?,
    grid: Boolean,
    onOpen: () -> Unit,
    onRemoveCopy: () -> Unit,
    onRemoveShelf: () -> Unit
) {
    val met = LocalMetrics.current
    val s = MaterialTheme.colorScheme
    val missing = row.path == null
    val pos = m?.pos ?: 0
    val size = m?.size ?: row.units
    val frac = if (size > 0) pos.toFloat() / size else 0f
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(met.radiusCard)

    if (grid) {
        Column(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
            Box(Modifier.semantics { contentDescription = "打开：${row.title}" }) {
                BookCover(row.title, Modifier.fillMaxWidth().aspectRatio(.71f))
                if (missing) BadgeOverlay("缺少正文", BadgeTone.Error, Modifier.align(Alignment.TopEnd))
                else if (m?.conflict == true) BadgeOverlay("冲突", BadgeTone.Error, Modifier.align(Alignment.TopEnd))
                else if (m?.pending == true || m?.dirty == true) BadgeOverlay("本机待传", BadgeTone.Warn, Modifier.align(Alignment.TopEnd))
            }
            Spacer(Modifier.height(7.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(row.title, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = s.onSurface)
                Box {
                    YIconButton(YGlyph.More, "更多", { menu = true }, size = 26.dp)
                    BookMenu(menu, { menu = false }, row.title, onOpen, onRemoveCopy, onRemoveShelf)
                }
            }
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { ProgressBar(frac, height = 3.dp) }
                Spacer(Modifier.width(8.dp))
                Text(if (pos <= 0) "未读" else pct(pos, size), fontSize = 11.sp,
                    color = if (pos <= 0) s.onSurfaceVariant else s.primary,
                    fontWeight = if (pos <= 0) FontWeight.Normal else FontWeight.Medium)
            }
        }
    } else {
        Row(
            Modifier.fillMaxWidth().clip(shape)
                .background(s.surface)
                .border(0.8.dp, s.outlineVariant, shape)
                .clickable(onClick = onOpen)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BookCover(row.title, Modifier.size(met.listCoverW, met.listCoverH))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(row.title, fontSize = met.titleSp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = s.onSurface)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        pct(pos, size),
                        fontSize = met.subSp,
                        color = if (pos > 0) s.primary else s.onSurfaceVariant,
                        fontWeight = if (pos > 0) FontWeight.Medium else FontWeight.Normal
                    )
                    val last = ago(System.currentTimeMillis(), m?.lastReadMs)
                    if (last.isNotEmpty()) Text(last, fontSize = met.subSp, color = s.onSurfaceVariant)
                    if (missing) StatusBadge("缺少正文", BadgeTone.Error)
                    else if (m?.conflict == true) StatusBadge("冲突", BadgeTone.Error)
                    else if (m?.pending == true || m?.dirty == true) StatusBadge("本机待传", BadgeTone.Warn)
                    else if (pos <= 0) StatusBadge("未读", BadgeTone.Muted)
                }
                Spacer(Modifier.height(7.dp))
                ProgressBar(frac, height = 3.dp)
            }
            Spacer(Modifier.width(4.dp))
            Box {
                YIconButton(YGlyph.More, "更多：${row.title}", { menu = true }, size = 36.dp)
                BookMenu(menu, { menu = false }, row.title, onOpen, onRemoveCopy, onRemoveShelf)
            }
        }
    }
}

@Composable
private fun BadgeOverlay(text: String, tone: BadgeTone, modifier: Modifier = Modifier) {
    Box(modifier.padding(5.dp)) { StatusBadge(text, tone) }
}

@Composable
private fun ShelfSearch(query: String, change: (String) -> Unit, modifier: Modifier) {
    val s = MaterialTheme.colorScheme
    Row(
        modifier.height(38.dp).clip(RoundedCornerShape(10.dp)).background(s.surfaceVariant)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        YIcon(YGlyph.Search, s.onSurfaceVariant, 16.dp)
        Spacer(Modifier.width(8.dp))
        androidx.compose.foundation.text.BasicTextField(
            query, change, Modifier.weight(1f), singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = s.onSurface),
            decorationBox = { field ->
                Box {
                    if (query.isEmpty()) Text("搜索书名", fontSize = 13.sp, color = s.onSurfaceVariant)
                    field()
                }
            }
        )
        if (query.isNotEmpty()) YIconButton(YGlyph.Close, "清空", { change("") }, size = 22.dp)
    }
}

@Composable
private fun BookCover(title: String, modifier: Modifier) {
    val images = listOf(Res.drawable.yup0, Res.drawable.yup2, Res.drawable.yup3, Res.drawable.yup4,
        Res.drawable.yup6, Res.drawable.yup7, Res.drawable.yup8, Res.drawable.yup9, Res.drawable.yup11,
        Res.drawable.yup12, Res.drawable.yup14, Res.drawable.yup15, Res.drawable.yup16)
    val id = title.hashCode() and Int.MAX_VALUE
    val shape = RoundedCornerShape(LocalMetrics.current.radiusCover)
    BoxWithConstraints(modifier.shadow(4.dp, shape, clip = false).clip(shape).background(Color(0xff233f39))) {
        val layout = ((id ushr 2) xor (id ushr 7)) % 3
        val band = layout == 1 && title.length <= 10
        val vertical = layout == 0 && title.length in 2..6 && title.all { it.code in 0x3400..0x9fff }
        val fs = (maxWidth.value * (if (title.length > 9) .125f else .17f)).coerceIn(7f, 28f)
        Image(painterResource(images[id % images.size]), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Black.copy(.43f), Color.Transparent, Color.Black.copy(.20f)))))
        if (band) Box(Modifier.fillMaxWidth().fillMaxHeight(.44f).background(if (id % 2 == 0) Color(0xfff5ebd6) else Color(0xffdfe9dd)))
        Text(
            if (vertical) title.toList().joinToString("\n") else title,
            Modifier.align(if (vertical) Alignment.TopEnd else Alignment.TopCenter)
                .padding(top = maxHeight * .105f, start = 4.dp, end = if (vertical) maxWidth * .16f else 4.dp),
            color = if (band) Color(0xff22362d) else Color.White, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
            fontSize = fs.sp, lineHeight = (fs * 1.13f).sp, maxLines = if (band) 3 else 6, overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Box(Modifier.fillMaxHeight().width(maxWidth * .065f).background(Brush.horizontalGradient(listOf(Color.Black.copy(.24f), Color.White.copy(.16f), Color.Black.copy(.08f), Color.Transparent))))
    }
}

@Composable
private fun BookMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    title: String,
    onOpen: () -> Unit,
    onRemoveCopy: () -> Unit,
    onRemoveShelf: () -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(text = { Text("阅读") }, onClick = { onDismiss(); onOpen() })
        DropdownMenuItem(
            text = { Text("移除本机文件") },
            onClick = { onDismiss(); onRemoveCopy() }
        )
        DropdownMenuItem(
            text = { Text("从书架移除") },
            onClick = { onDismiss(); onRemoveShelf() }
        )
    }
}
