package yuedu.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Material icons are not on this build's classpath (material3 1.8.2 ships no icons-core artifact),
// so the handful of glyphs this app needs are drawn here instead of adding a dependency.
enum class YGlyph {
    Shelf, List, Stats, Settings, Search, Toc, Bookmark, Back, More, Close,
    Sync, Prev, Next, Add, Palette, Check, Trash, Download
}

@Composable
fun YIcon(glyph: YGlyph, tint: Color, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val k = size.toPx() / 24f
        val w = 1.9f * k
        fun seg(x1: Float, y1: Float, x2: Float, y2: Float, width: Float = w) =
            drawLine(tint, Offset(x1 * k, y1 * k), Offset(x2 * k, y2 * k), width, StrokeCap.Round)

        fun box(x: Float, y: Float, bw: Float, bh: Float, r: Float = 1.6f, filled: Boolean = true) {
            val left = x * k; val top = y * k; val sx = bw * k; val sy = bh * k
            val radius = CornerRadius(r * k)
            if (filled) drawRoundRect(tint, Offset(left, top), Size(sx, sy), radius)
            else drawRoundRect(
                tint, Offset(left, top), Size(sx, sy), radius,
                Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        fun dot(cx: Float, cy: Float, rad: Float) =
            drawCircle(tint, rad * k, Offset(cx * k, cy * k))

        fun poly(points: List<Pair<Float, Float>>, closeIt: Boolean = false, fill: Boolean = false) {
            val p = Path()
            points.forEachIndexed { i, (x, y) ->
                if (i == 0) p.moveTo(x * k, y * k) else p.lineTo(x * k, y * k)
            }
            if (closeIt) p.close()
            if (fill) drawPath(p, tint) else drawPath(
                p, tint, style = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        when (glyph) {
            YGlyph.Shelf -> {
                box(3.5f, 3.5f, 7f, 7f, 1.4f); box(13.5f, 3.5f, 7f, 7f, 1.4f)
                box(3.5f, 13.5f, 7f, 7f, 1.4f); box(13.5f, 13.5f, 7f, 7f, 1.4f)
            }
            YGlyph.List -> {
                seg(4f, 6.5f, 20f, 6.5f); seg(4f, 12f, 20f, 12f); seg(4f, 17.5f, 20f, 17.5f)
            }
            YGlyph.Stats -> {
                box(4f, 13f, 4f, 7f, 1.2f); box(10f, 8f, 4f, 12f, 1.2f); box(16f, 4f, 4f, 16f, 1.2f)
            }
            YGlyph.Settings -> {
                seg(3.5f, 7f, 20.5f, 7f); dot(9f, 7f, 2.4f)
                seg(3.5f, 12.5f, 20.5f, 12.5f); dot(15f, 12.5f, 2.4f)
                seg(3.5f, 18f, 20.5f, 18f); dot(7f, 18f, 2.4f)
            }
            YGlyph.Search -> {
                drawCircle(tint, 6.2f * k, Offset(10.5f * k, 10.5f * k), style = Stroke(width = w))
                seg(15.2f, 15.2f, 20f, 20f)
            }
            YGlyph.Toc -> {
                dot(4.5f, 6.5f, 1.5f); dot(4.5f, 12f, 1.5f); dot(4.5f, 17.5f, 1.5f)
                seg(8.5f, 6.5f, 20f, 6.5f); seg(8.5f, 12f, 20f, 12f); seg(8.5f, 17.5f, 20f, 17.5f)
            }
            YGlyph.Bookmark -> poly(
                listOf(7f to 3.5f, 17f to 3.5f, 17f to 20.5f, 12f to 16.5f, 7f to 20.5f),
                closeIt = true, fill = true
            )
            YGlyph.Back -> poly(listOf(15f to 5f, 8f to 12f, 15f to 19f))
            YGlyph.Prev -> poly(listOf(15f to 5f, 8f to 12f, 15f to 19f))
            YGlyph.Next -> poly(listOf(9f to 5f, 16f to 12f, 9f to 19f))
            YGlyph.More -> {
                dot(5f, 12f, 1.8f); dot(12f, 12f, 1.8f); dot(19f, 12f, 1.8f)
            }
            YGlyph.Close -> {
                seg(6.5f, 6.5f, 17.5f, 17.5f); seg(17.5f, 6.5f, 6.5f, 17.5f)
            }
            YGlyph.Sync -> {
                drawArc(
                    tint, 300f, 170f, false,
                    Offset(4f * k, 4f * k), Size(16f * k, 16f * k), style = Stroke(width = w, cap = StrokeCap.Round)
                )
                poly(listOf(20f to 3f, 20.5f to 9f, 15f to 6.5f), closeIt = true, fill = true)
                drawArc(
                    tint, 120f, 170f, false,
                    Offset(4f * k, 4f * k), Size(16f * k, 16f * k), style = Stroke(width = w, cap = StrokeCap.Round)
                )
                poly(listOf(4f to 21f, 3.5f to 15f, 9f to 17.5f), closeIt = true, fill = true)
            }
            YGlyph.Add -> {
                seg(12f, 5f, 12f, 19f); seg(5f, 12f, 19f, 12f)
            }
            YGlyph.Palette -> {
                drawCircle(tint, 8.5f * k, Offset(12f * k, 12f * k), style = Stroke(width = w))
                dot(9f, 9f, 1.5f); dot(15f, 9.5f, 1.5f); dot(11.5f, 15.5f, 1.5f)
            }
            YGlyph.Check -> poly(listOf(5f to 12.5f, 10f to 17.5f, 19f to 6.5f))
            YGlyph.Trash -> {
                box(6f, 7f, 12f, 13f, 1.4f, filled = false)
                seg(4f, 7f, 20f, 7f); seg(10f, 4f, 14f, 4f)
            }
            YGlyph.Download -> {
                seg(12f, 4f, 12f, 15f); poly(listOf(8f to 11f, 12f to 15.5f, 16f to 11f))
                seg(5f, 19.5f, 19f, 19.5f)
            }
        }
    }
}

@Composable
fun YIconButton(
    glyph: YGlyph,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    size: Dp = 40.dp
) {
    Box(
        modifier = modifier.size(size).clip(CircleShape)
            .semantics { contentDescription = label }
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = androidx.compose.ui.Alignment.Center
    ) {
        YIcon(glyph, if (enabled) tint else tint.copy(alpha = 0.38f), size = size * 0.56f)
    }
}
