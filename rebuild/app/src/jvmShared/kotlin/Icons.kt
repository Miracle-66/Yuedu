package yuedu.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import org.jetbrains.compose.resources.painterResource
import yuedu.assets.*

enum class YGlyph { Shelf, List, Stats, Settings, Search, Toc, Bookmark, Back, More, Close, Sync, Prev, Next, Add, Palette, Check, Trash, Download, Upload, Import, Full, ExitFull, Moon, Sun, Type, Sort, Heart, Play, Pause, SkipBack, SkipForward, Adjust, Grid, Minus, Reverse }

@Composable
fun YIcon(glyph: YGlyph, tint: Color, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    val drawable = when (glyph) {
        YGlyph.Shelf -> Res.drawable.ic_shelf
        YGlyph.List -> Res.drawable.ic_list
        YGlyph.Stats -> Res.drawable.ic_stats
        YGlyph.Settings -> Res.drawable.ic_settings
        YGlyph.Search -> Res.drawable.ic_search
        YGlyph.Toc -> Res.drawable.ic_toc
        YGlyph.Bookmark -> Res.drawable.ic_bookmark
        YGlyph.Back -> Res.drawable.ic_back
        YGlyph.More -> Res.drawable.ic_more
        YGlyph.Close -> Res.drawable.ic_close
        YGlyph.Sync -> Res.drawable.ic_sync
        YGlyph.Prev -> Res.drawable.ic_prev
        YGlyph.Next -> Res.drawable.ic_next
        YGlyph.Add -> Res.drawable.ic_add
        YGlyph.Palette -> Res.drawable.ic_palette
        YGlyph.Check -> Res.drawable.ic_check
        YGlyph.Trash -> Res.drawable.ic_trash
        YGlyph.Download -> Res.drawable.ic_download
        YGlyph.Upload -> Res.drawable.ic_upload
        YGlyph.Import -> Res.drawable.ic_import
        YGlyph.Full -> Res.drawable.ic_full
        YGlyph.ExitFull -> Res.drawable.ic_exitfull
        YGlyph.Moon -> Res.drawable.ic_moon
        YGlyph.Sun -> Res.drawable.ic_sun
        YGlyph.Type -> Res.drawable.ic_type
        YGlyph.Sort -> Res.drawable.ic_sort
        YGlyph.Heart -> Res.drawable.ic_heart
        YGlyph.Play -> Res.drawable.ic_play
        YGlyph.Pause -> Res.drawable.ic_pause
        YGlyph.SkipBack -> Res.drawable.ic_skipback
        YGlyph.SkipForward -> Res.drawable.ic_skipforward
        YGlyph.Adjust -> Res.drawable.ic_adjust
        YGlyph.Grid -> Res.drawable.ic_grid
        YGlyph.Minus -> Res.drawable.ic_minus
        YGlyph.Reverse -> Res.drawable.ic_reverse
    }
    Icon(painterResource(drawable), null, modifier.size(size), tint)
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
