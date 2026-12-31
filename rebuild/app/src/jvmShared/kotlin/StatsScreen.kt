package yuedu.app

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import yuedu.ShelfRow
import yuedu.StatsRepository


@Composable
fun StatsScreen(shelf: List<ShelfRow>, stats: StatsRepository, device: String, modifier: Modifier = Modifier) {
    val m = LocalMetrics.current
    val s = MaterialTheme.colorScheme
    val now = System.currentTimeMillis()
    val zone=java.time.ZoneId.systemDefault()
    val date=java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    fun start(back:Int)=date.minusDays(back.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
    val dayStart=start(0)
    val sessions = remember(shelf) { stats.sessions() }
    val today = stats.sinceMs(dayStart)
    val week = stats.sinceMs(start(6))
    val total = stats.totalMs()
    val titles = remember(shelf) { shelf.associate { it.bookId to it.title } }
    val byBook = remember(sessions) {
        sessions.filter { it.book != null }.groupBy { it.book!! }
            .map { (book, list) -> Triple(book, list.sumOf { it.activeMs }, list.size) }
            .sortedByDescending { it.second }
    }
    val days = remember(sessions,date,zone) {
        (6 downTo 0).map { back ->
            val from = start(back)
            val until=start(back-1)
            val ms = sessions.filter { it.startedMs >= from && it.startedMs < until }.sumOf { it.activeMs }
            from to ms
        }
    }
    val peak = days.maxOf { it.second }.coerceAtLeast(1L)

    Column(
        modifier.fillMaxSize().padding(horizontal = m.screenPad)
            .verticalScroll(rememberScrollState())
            .padding(bottom = m.pad)
    ) {
        TopBar(title = "统计", subtitle = "本机设备：$device")
        InlineHelp("先按本机统计；跨端聚合按会话 ID 合并，等有足够数据再展示。")
        Spacer(Modifier.height(m.gap))
        Row(horizontalArrangement = Arrangement.spacedBy(if (isDesktop()) m.gap else 8.dp)) {
            StatCell("今日", duration(today), Modifier.weight(1f))
            StatCell("近七天", duration(week), Modifier.weight(1f))
            StatCell("总计", duration(total), Modifier.weight(1f))
        }
        Spacer(Modifier.height(m.gap))
        SectionCard(title = "近七天") {
            Row(
                Modifier.fillMaxWidth().height(100.dp).padding(top = 6.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                days.forEachIndexed { idx, (from, ms) ->
                    val isToday = idx == days.lastIndex
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height((82f * ms / peak).dp.coerceAtLeast(3.dp))
                                .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
                                .background(
                                    when {
                                        ms <= 0 -> s.outlineVariant.copy(alpha = .7f)
                                        isToday -> s.primary
                                        else -> s.primary.copy(alpha = .32f)
                                    }
                                )
                        ) {}
                        Spacer(Modifier.height(5.dp))
                        Text(
                            dateText(from).takeLast(5),
                            fontSize = 10.sp,
                            color = if (isToday) s.onSurface else s.onSurfaceVariant,
                            fontWeight = if (isToday) FontWeight.Medium else FontWeight.Normal
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(m.gap))
        SectionCard(title = "按书") {
            if (byBook.isEmpty()) InlineHelp("还没有阅读记录，翻开一本书即开始计时。")
            byBook.forEachIndexed { idx, (book, ms, count) ->
                if (idx > 0) HorizontalDivider(color = s.outlineVariant.copy(alpha = .6f))
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        titles[book] ?: "已移除的书籍",
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        duration(ms),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = s.primary
                    )
                    Text(
                        " · $count 段",
                        style = MaterialTheme.typography.bodySmall,
                        color = s.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun StatCell(label: String, value: String, modifier: Modifier = Modifier) {
    SectionCard(modifier = modifier) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(4.dp))
        Text(
            value,
            fontSize = if (isDesktop()) 20.sp else 16.sp,
            lineHeight = if (isDesktop()) 26.sp else 21.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}
