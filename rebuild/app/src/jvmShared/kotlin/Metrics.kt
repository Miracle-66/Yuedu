package yuedu.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class Platform { Desktop, Android }

// Platform geometry only; colors live in Theme.kt. Sizes mirror the reference apps
// (desktop: rail 190 / cell 133 / cover 105x150 / drawer 299; android: cover 66x90, 3:4 grid).
data class UiMetrics(
    val railW: Dp,
    val navH: Dp,
    val cellW: Dp,
    val coverW: Dp,
    val coverH: Dp,
    val listCoverW: Dp,
    val listCoverH: Dp,
    val drawerW: Dp,
    val radiusCover: Dp,
    val radiusCard: Dp,
    val radiusPill: Dp,
    val gap: Dp,
    val pad: Dp,
    val screenPad: Dp,
    val barH: Dp,
    val titleSp: TextUnit,
    val subSp: TextUnit,
    val bodySp: TextUnit
)

private val DesktopMetrics = UiMetrics(
    railW = 190.dp, navH = 0.dp, cellW = 133.dp, coverW = 105.dp, coverH = 150.dp,
    listCoverW = 43.dp, listCoverH = 65.dp, drawerW = 299.dp, radiusCover = 2.dp,
    radiusCard = 10.dp, radiusPill = 22.dp, gap = 12.dp, pad = 16.dp, screenPad = 22.dp,
    barH = 56.dp, titleSp = 13.sp, subSp = 12.sp, bodySp = 14.sp
)

private val AndroidMetrics = UiMetrics(
    railW = 0.dp, navH = 66.dp, cellW = 112.dp, coverW = 72.dp, coverH = 96.dp,
    listCoverW = 66.dp, listCoverH = 90.dp, drawerW = 0.dp, radiusCover = 3.dp,
    radiusCard = 12.dp, radiusPill = 10.dp, gap = 8.dp, pad = 16.dp, screenPad = 16.dp,
    barH = 56.dp, titleSp = 16.sp, subSp = 13.sp, bodySp = 14.sp
)

fun metricsOf(p: Platform): UiMetrics = if (p == Platform.Desktop) DesktopMetrics else AndroidMetrics

val LocalPlatform = compositionLocalOf { Platform.Desktop }
val LocalMetrics = compositionLocalOf { DesktopMetrics }

@Composable
fun isDesktop(): Boolean = LocalPlatform.current == Platform.Desktop
