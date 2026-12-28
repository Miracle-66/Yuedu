package yuedu.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp

@Composable
fun YTheme(platform: Platform, dark: Boolean, content: @Composable () -> Unit) {
    val scheme = when {
        platform == Platform.Desktop && !dark -> DesktopLight
        platform == Platform.Desktop -> DesktopDark
        !dark -> AndroidLight
        else -> AndroidDark
    }
    // Reference apps keep the platform system font stack, so only sizes/letter-spacing are tuned.
    val base = Typography()
    val type = base.copy(
        titleMedium = base.titleMedium.copy(fontSize = 16.sp, letterSpacing = 0.sp),
        titleSmall = base.titleSmall.copy(fontSize = 14.sp, letterSpacing = 0.sp),
        bodyMedium = base.bodyMedium.copy(fontSize = 14.sp, letterSpacing = 0.sp),
        bodySmall = base.bodySmall.copy(fontSize = 12.sp, letterSpacing = 0.sp),
        labelLarge = base.labelLarge.copy(letterSpacing = 0.sp),
        labelMedium = base.labelMedium.copy(letterSpacing = 0.sp),
        labelSmall = base.labelSmall.copy(letterSpacing = 0.sp)
    )
    CompositionLocalProvider(LocalPlatform provides platform, LocalMetrics provides metricsOf(platform)) {
        MaterialTheme(colorScheme = scheme, typography = type, content = content)
    }
}

private val WhiteScrim = Color(0.0f, 0.0f, 0.0f, 0.87f)
private val GrayText = Color(0.0f, 0.0f, 0.0f, 0.54f)

private val DesktopLight = lightColorScheme(
    primary = Color(0xFF0179CA), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEEFB), onPrimaryContainer = Color(0xFF0B3C61),
    secondary = Color(0xFF64748B), onSecondary = Color.White,
    secondaryContainer = Color(0xFFEEF1F4), onSecondaryContainer = Color(0xFF33404D),
    background = Color(0xFFFFFFFF), onBackground = Color(0xFF4B4B4B),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF333333),
    surfaceVariant = Color(0xFFF4F5F7), onSurfaceVariant = Color(0xFF6B7280),
    outline = Color(0xFFCBD2D9), outlineVariant = Color(0xFFE6E9ED),
    error = Color(0xFFD14343), onError = Color.White
)

private val DesktopDark = darkColorScheme(
    primary = Color(0xFF4FA8E8), onPrimary = Color(0xFF08243A),
    primaryContainer = Color(0xFF2A4456), onPrimaryContainer = Color(0xFFD7EAF8),
    secondary = Color(0xFF9AA6B2), onSecondary = Color(0xFF1B2024),
    secondaryContainer = Color(0xFF383E42), onSecondaryContainer = Color(0xFFE3E7EA),
    background = Color(0xFF2F3437), onBackground = Color(0xFFEBEBEB),
    surface = Color(0xFF2F3437), onSurface = Color(0xFFEBEBEB),
    surfaceVariant = Color(0xFF383E42), onSurfaceVariant = Color(0xFFBDC3C7),
    outline = Color(0xFF474C50), outlineVariant = Color(0xFF3B4145),
    error = Color(0xFFE97070), onError = Color(0xFF2B0B0B)
)

private val AndroidLight = lightColorScheme(
    primary = Color(0xFF039BE5), onPrimary = Color.White,
    primaryContainer = Color(0xFFE1F5FE), onPrimaryContainer = Color(0xFF01466B),
    secondary = Color(0xFFAD1457), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFBE9EF), onSecondaryContainer = Color(0xFF5D0A2D),
    background = Color(0xFFFAFAFA), onBackground = WhiteScrim,
    surface = Color(0xFFFFFFFF), onSurface = WhiteScrim,
    surfaceVariant = Color(0xFFF5F5F5), onSurfaceVariant = GrayText,
    outline = Color(0xFFE0E0E0), outlineVariant = Color(0xFFEEEEEE),
    error = Color(0xFFEB4333), onError = Color.White
)

private val AndroidDark = darkColorScheme(
    primary = Color(0xFF64B5F6), onPrimary = Color(0xFF00324A),
    primaryContainer = Color(0xFF3A515C), onPrimaryContainer = Color(0xFFD7EAF8),
    secondary = Color(0xFFD84315), onSecondary = Color.White,
    secondaryContainer = Color(0xFF4A2418), onSecondaryContainer = Color(0xFFFFDBCF),
    background = Color(0xFF212121), onBackground = Color.White,
    surface = Color(0xFF303030), onSurface = Color.White,
    surfaceVariant = Color(0xFF3A3A3A), onSurfaceVariant = Color(1f, 1f, 1f, 0.70f),
    outline = Color(0xFF5F5F5F), outlineVariant = Color(0xFF424242),
    error = Color(0xFFEB4333), onError = Color.White
)
