package yuedu.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import yuedu.State

enum class BadgeTone { Neutral, Accent, Warn, Error, Muted }

@Composable
fun badgeColors(tone: BadgeTone): Pair<Color, Color> {
    val s = MaterialTheme.colorScheme
    return when (tone) {
        BadgeTone.Neutral -> s.surfaceVariant to s.onSurfaceVariant
        BadgeTone.Accent -> s.primaryContainer to s.onPrimaryContainer
        BadgeTone.Warn -> s.secondaryContainer to s.onSecondaryContainer
        BadgeTone.Error -> s.error.copy(alpha = 0.13f) to s.error
        BadgeTone.Muted -> s.surfaceVariant to s.onSurfaceVariant
    }
}

@Composable
fun StatusBadge(text: String, tone: BadgeTone = BadgeTone.Neutral, modifier: Modifier = Modifier) {
    val (bg, fg) = badgeColors(tone)
    Box(
        modifier = modifier
            .background(bg, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(text, color = fg, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
fun SectionCard(
    title: String? = null,
    action: (@Composable RowScope.() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val clickableModifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Card(
        shape = RoundedCornerShape(LocalMetrics.current.radiusCard),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isDesktop()) 1.dp else 2.dp),
        modifier = modifier.fillMaxWidth().then(clickableModifier)
    ) {
        if (title != null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                action?.invoke(this)
            }
            HorizontalDivider(thickness = 0.6.dp, color = MaterialTheme.colorScheme.outlineVariant)
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = if (title == null) 12.dp else 10.dp)) {
            content()
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(top = 18.dp, bottom = 8.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.5.sp
    )
}

@Composable
fun InlineHelp(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(top = 4.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
fun BodyText(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.bodyMedium)
}

@Composable
fun ChipToggle(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val s = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(LocalMetrics.current.radiusPill))
            .background(if (selected) s.primaryContainer else s.surfaceVariant)
            .border(
                if (selected) 1.dp else 0.dp,
                if (selected) s.primary.copy(alpha = 0.45f) else Color.Transparent,
                RoundedCornerShape(LocalMetrics.current.radiusPill)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            label,
            fontSize = 13.sp,
            color = if (selected) s.onPrimaryContainer else s.onSurfaceVariant,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

private val CoverPalette = listOf(
    0xFF0179CA, 0xFF008F91, 0xFF6867D1, 0xFFB4690E, 0xFFAD1457, 0xFF4F6B7A, 0xFF2E7D32, 0xFF5C6BC0
)

// Deterministic two-letter cover: no image loading, no network, no new dependency.
@Composable
fun CoverPlaceholder(title: String, w: Dp, h: Dp, radius: Dp = 3.dp, textSizeSp: Int = 18) {
    val n = ((title.hashCode() % CoverPalette.size) + CoverPalette.size) % CoverPalette.size
    val tone = Color(CoverPalette[n])
    Box(
        Modifier.size(w, h).clip(RoundedCornerShape(radius))
            .background(tone.copy(alpha = 0.15f))
            .border(0.7.dp, tone.copy(alpha = 0.20f), RoundedCornerShape(radius)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            title.filterNot { it.isWhitespace() }.take(2).ifEmpty { "书" },
            color = tone,
            fontSize = textSizeSp.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun ProgressBar(fraction: Float, modifier: Modifier = Modifier, height: Dp = 4.dp) {
    val s = MaterialTheme.colorScheme
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(s.surfaceVariant)
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(height)
                .clip(CircleShape)
                .background(s.primary)
        )
    }
}

@Composable
fun TopBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    modifier: Modifier = Modifier
) {
    val m = LocalMetrics.current
    Row(
        modifier
            .fillMaxWidth()
            .height(m.barH)
            .padding(horizontal = if (onBack == null) m.pad else 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null)
            YIconButton(YGlyph.Back, "返回", onBack, tint = MaterialTheme.colorScheme.onSurface)
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.SemiBold
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        actions()
    }
}

@Composable
fun PanelSheet(
    open: Boolean,
    title: String,
    onClose: () -> Unit,
    startSide: Boolean = true,
    tabs: List<String> = emptyList(),
    selectedTab: Int = 0,
    onTabSelected: (Int) -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    if (!open) return
    val s = MaterialTheme.colorScheme
    val m = LocalMetrics.current
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.30f)).clickable(onClick = onClose))
        if (isDesktop()) {
            Column(
                Modifier
                    .align(if (startSide) Alignment.CenterStart else Alignment.CenterEnd)
                    .fillMaxHeight().width(m.drawerW).background(s.surface)
            ) {
                PanelHeader(title, tabs, selectedTab, onTabSelected, onClose)
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
                    content = content
                )
            }
        } else {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                    .background(s.surface)
            ) {
                PanelHeader(title, tabs, selectedTab, onTabSelected, onClose)
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
                    content = content
                )
            }
        }
    }
}

@Composable
private fun PanelHeader(
    title: String,
    tabs: List<String>,
    selectedTab: Int,
    onTabSelected: (Int) -> Unit,
    onClose: () -> Unit
) {
    Column {
        Row(
            Modifier.fillMaxWidth().height(52.dp).padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            YIconButton(YGlyph.Close, "关闭", onClose)
        }
        if (tabs.isNotEmpty()) {
            Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                tabs.forEachIndexed { i, t ->
                    ChipToggle(t, selected = i == selectedTab, onClick = { onTabSelected(i) })
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
fun SliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    valueText: String,
    onValueChange: (Float) -> Unit,
    onDone: ((Float) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(64.dp))
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            onValueChangeFinished = { onDone?.invoke(value) },
            modifier = Modifier.weight(1f)
        )
        Text(
            valueText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(60.dp),
            textAlign = TextAlign.End
        )
    }
}

@Composable
fun BusyBar(busy: Boolean, modifier: Modifier = Modifier) {
    if (busy) LinearProgressIndicator(modifier.fillMaxWidth())
}

// GUIDE section 4: the six sync states are named in one place only.
@Composable
fun SyncChip(
    state: State?,
    offline: Boolean,
    busy: Boolean,
    failed: String?,
    modifier: Modifier = Modifier
) {
    val conflict = state?.conflict != null
    val pending = state?.pending != null
    val dirty = state?.dirty == true
    val (text, tone) = when {
        failed != null -> "同步失败" to BadgeTone.Error
        conflict -> "冲突" to BadgeTone.Error
        busy -> "同步中" to BadgeTone.Accent
        pending -> "等待上传" to BadgeTone.Warn
        dirty -> "本机已保存" to BadgeTone.Neutral
        offline -> "本机已保存" to BadgeTone.Muted
        else -> "已确认" to BadgeTone.Accent
    }
    StatusBadge(text, tone, modifier)
}
