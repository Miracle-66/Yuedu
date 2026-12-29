package yuedu.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class Platform { Desktop, Android }

// Platform geometry only; colors live in Theme.kt. Sizes mirror the reference apps
// (desktop: rail 208 / cell 150 / cover 2:3 / drawer 312; android: 3-column grid, drawer sheets).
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
    railW = 208.dp, navH = 0.dp, cellW = 150.dp, coverW = 150.dp, coverH = 225.dp,
    listCoverW = 46.dp, listCoverH = 66.dp, drawerW = 312.dp, radiusCover = 5.dp,
    radiusCard = 12.dp, radiusPill = 9.dp, gap = 16.dp, pad = 20.dp, screenPad = 28.dp,
    barH = 68.dp, titleSp = 15.sp, subSp = 12.sp, bodySp = 14.sp
)

private val AndroidMetrics = UiMetrics(
    railW = 0.dp, navH = 66.dp, cellW = 112.dp, coverW = 72.dp, coverH = 96.dp,
    listCoverW = 52.dp, listCoverH = 74.dp, drawerW = 0.dp, radiusCover = 4.dp,
    radiusCard = 14.dp, radiusPill = 9.dp, gap = 10.dp, pad = 14.dp, screenPad = 16.dp,
    barH = 58.dp, titleSp = 15.sp, subSp = 12.sp, bodySp = 14.sp
)

fun metricsOf(p: Platform): UiMetrics = if (p == Platform.Desktop) DesktopMetrics else AndroidMetrics

val LocalPlatform = compositionLocalOf { Platform.Desktop }
val LocalMetrics = compositionLocalOf { DesktopMetrics }

@Composable
fun isDesktop(): Boolean = LocalPlatform.current == Platform.Desktop
