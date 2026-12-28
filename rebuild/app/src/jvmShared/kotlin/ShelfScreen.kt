package yuedu.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import yuedu.BookMeta
import yuedu.ShelfRow

@Composable
fun ShelfScreen(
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
    modifier: Modifier = Modifier
) {
    val m = LocalMetrics.current
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val shown = remember(shelf, query, meta) {
        shelf.filter { q.isEmpty() || it.title.contains(q, ignoreCase = true) }
            .sortedWith(compareByDescending<ShelfRow> { meta[it.bookId]?.lastReadMs ?: 0L }
                .thenBy { it.title })
    }
    val next = shown.firstOrNull { (meta[it.bookId]?.lastReadMs ?: 0L) > 0 }

    Column(modifier.fillMaxSize().padding(horizontal = m.screenPad)) {
        TopBar(
            title = "书架",
            subtitle = "${shelf.size} 本 · ${if (grid) "网格" else "列表"}",
            actions = {
                YIconButton(
                    if (grid) YGlyph.List else YGlyph.Shelf,
                    if (grid) "切换为列表" else "切换为网格",
                    { onGridChange(!grid) })
                Button(onClick = onImport, enabled = !busy) { Text("导入 TXT") }
            }
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            label = { Text("按书名筛选") },
            shape = RoundedCornerShape(m.radiusPill),
            modifier = Modifier.fillMaxWidth()
        )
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
                Modifier.fillMaxWidth().padding(top = 64.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "书架还是空的",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                InlineHelp("点击“导入 TXT”选择本地文本，一本一份身份。")
                Spacer(Modifier.height(12.dp))
                Button(onClick = onImport, enabled = !busy) { Text("导入 TXT") }
            }
        } else {
            if (next != null && q.isEmpty()) {
                SectionTitle("最近阅读")
                ContinueCard(next, meta[next.bookId], onOpen = { onOpen(next) })
            }
            SectionTitle(if (q.isEmpty()) "全部" else "筛选结果 ${shown.size}")
            if (grid) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(m.cellW),
                    horizontalArrangement = Arrangement.spacedBy(m.gap),
                    verticalArrangement = Arrangement.spacedBy(m.gap),
                    modifier = Modifier.fillMaxSize().padding(bottom = m.gap)
                ) {
                    items(shown, key = { it.bookId + "|" + it.editionId }) { row ->
                        BookCard(row, meta[row.bookId], grid = true, onOpen = { onOpen(row) },
                            onRemoveCopy = { onRemoveCopy(row) }, onRemoveShelf = { onRemoveShelf(row) })
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(m.gap),
                    modifier = Modifier.fillMaxSize().padding(bottom = m.gap)
                ) {
                    items(shown, key = { it.bookId + "|" + it.editionId }) { row ->
                        BookCard(row, meta[row.bookId], grid = false, onOpen = { onOpen(row) },
                            onRemoveCopy = { onRemoveCopy(row) }, onRemoveShelf = { onRemoveShelf(row) })
                    }
                }
            }
        }
    }
}

@Composable
private fun ContinueCard(row: ShelfRow, m: BookMeta?, onOpen: () -> Unit) {
    SectionCard(onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CoverPlaceholder(row.title, 40.dp, 54.dp, 3.dp, 14)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(row.title, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                Text(
                    "上次读到 " + pct(m?.pos ?: 0, m?.size ?: 0) +
                        if (m?.lastReadMs != null) " · " + ago(System.currentTimeMillis(), m.lastReadMs) else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = onOpen) { Text("继续读") }
        }
        Spacer(Modifier.height(8.dp))
        ProgressBar(fraction = ((m?.pos ?: 0).toFloat()) / (m?.size?.takeIf { it > 0 } ?: 1))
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
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(met.radiusCard)

    if (grid) {
        Column(
            Modifier.width(met.cellW).clip(shape).clickable(onClick = onOpen).padding(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.semantics { contentDescription = "打开：${row.title}" }) {
                CoverPlaceholder(row.title, met.coverW, met.coverH, met.radiusCover, 20)
                if (missing) BadgeOverlay("缺少正文", BadgeTone.Error, Modifier.align(Alignment.TopEnd))
                else if (m?.conflict == true) BadgeOverlay("冲突", BadgeTone.Error, Modifier.align(Alignment.TopEnd))
                else if (m?.pending == true || m?.dirty == true) BadgeOverlay("本机待传", BadgeTone.Warn, Modifier.align(Alignment.TopEnd))
                else if (pos <= 0) BadgeOverlay("未读", BadgeTone.Muted, Modifier.align(Alignment.TopEnd))
            }
            Spacer(Modifier.height(6.dp))
            Text(
                row.title,
                fontSize = met.titleSp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = s.onSurface
            )
            Text(
                pct(pos, size),
                fontSize = met.subSp,
                color = s.onSurfaceVariant
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                Box {
                    YIconButton(YGlyph.More, "更多：${row.title}", { menu = true }, size = 26.dp)
                    BookMenu(menu, { menu = false }, row.title, onOpen, onRemoveCopy, onRemoveShelf)
                }
            }
        }
    } else {
        Row(
            Modifier.fillMaxWidth().clip(shape)
                .background(s.surface)
                .border(0.7.dp, s.outlineVariant, shape)
                .clickable(onClick = onOpen)
                .padding(met.gap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CoverPlaceholder(row.title, met.listCoverW, met.listCoverH, met.radiusCover, 16)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(row.title, fontSize = met.titleSp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = s.onSurface)
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        pct(pos, size),
                        fontSize = met.subSp,
                        color = s.onSurfaceVariant
                    )
                    val last = ago(System.currentTimeMillis(), m?.lastReadMs)
                    if (last.isNotEmpty()) Text(last, fontSize = met.subSp, color = s.onSurfaceVariant)
                    if (missing) StatusBadge("缺少正文", BadgeTone.Error)
                    else if (m?.conflict == true) StatusBadge("冲突", BadgeTone.Error)
                    else if (m?.pending == true || m?.dirty == true) StatusBadge("本机待传", BadgeTone.Warn)
                    else if (pos <= 0) StatusBadge("未读", BadgeTone.Muted)
                }
            }
            Box {
                YIconButton(YGlyph.More, "更多：${row.title}", { menu = true })
                BookMenu(menu, { menu = false }, row.title, onOpen, onRemoveCopy, onRemoveShelf)
            }
        }
    }
}

@Composable
private fun BadgeOverlay(text: String, tone: BadgeTone, modifier: Modifier = Modifier) {
    Box(modifier.padding(3.dp)) { StatusBadge(text, tone) }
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
