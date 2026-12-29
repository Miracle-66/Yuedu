package yuedu.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Composable
fun YTheme(platform: Platform, dark: Boolean, content: @Composable () -> Unit) {
    val scheme = when (platform) {
        Platform.Desktop -> if (dark) DesktopDark else DesktopLight
        Platform.Android -> if (dark) AndroidDark else AndroidLight
    }
    // Reference apps keep the platform system font stack, so only sizes/weights/spacing are tuned.
    val base = Typography()
    val type = base.copy(
        headlineSmall = base.headlineSmall.copy(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        titleLarge = base.titleLarge.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        titleMedium = base.titleMedium.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        titleSmall = base.titleSmall.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        bodyLarge = base.bodyLarge.copy(fontSize = 15.sp, lineHeight = 22.sp, letterSpacing = 0.sp),
        bodyMedium = base.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
        bodySmall = base.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = 0.sp),
        labelLarge = base.labelLarge.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
        labelMedium = base.labelMedium.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
        labelSmall = base.labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.sp)
    )
    CompositionLocalProvider(LocalPlatform provides platform, LocalMetrics provides metricsOf(platform)) {
        MaterialTheme(colorScheme = scheme, typography = type, content = content)
    }
}

// Desktop follows Koodo: warm paper background, white cards, ink-green accent.
private val DesktopLight = lightColorScheme(
    primary = Color(0xFF1F6C59), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEDE5), onPrimaryContainer = Color(0xFF154D3F),
    inversePrimary = Color(0xFF8FD0BC),
    secondary = Color(0xFF8A6A45), onSecondary = Color.White,
    secondaryContainer = Color(0xFFF2E6D2), onSecondaryContainer = Color(0xFF5B4120),
    tertiary = Color(0xFF4E6A80), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE0EAF2), onTertiaryContainer = Color(0xFF31485B),
    background = Color(0xFFF6F3ED), onBackground = Color(0xFF2B2A27),
    surface = Color(0xFFFFFDF9), onSurface = Color(0xFF2B2A27),
    surfaceVariant = Color(0xFFEFEBE2), onSurfaceVariant = Color(0xFF7A756D),
    surfaceTint = Color(0xFF1F6C59),
    surfaceBright = Color(0xFFFFFDF9), surfaceDim = Color(0xFFEDE9E1),
    surfaceContainer = Color(0xFFF1EDE5), surfaceContainerHigh = Color(0xFFECE8DF),
    surfaceContainerHighest = Color(0xFFE6E2D8), surfaceContainerLow = Color(0xFFF8F5EF),
    surfaceContainerLowest = Color(0xFFFFFDF9),
    inverseSurface = Color(0xFF33312D), inverseOnSurface = Color(0xFFF4F1EA),
    outline = Color(0xFFD6D0C4), outlineVariant = Color(0xFFE7E2D8),
    error = Color(0xFFC2413B), onError = Color.White,
    errorContainer = Color(0xFFF7DDDB), onErrorContainer = Color(0xFF7A1F1B),
    scrim = Color.Black
)

private val DesktopDark = darkColorScheme(
    primary = Color(0xFF7CC3AC), onPrimary = Color(0xFF0B2B22),
    primaryContainer = Color(0xFF2C4A41), onPrimaryContainer = Color(0xFFD3EFE4),
    inversePrimary = Color(0xFF1F6C59),
    secondary = Color(0xFFD3B384), onSecondary = Color(0xFF3A2C17),
    secondaryContainer = Color(0xFF3E362A), onSecondaryContainer = Color(0xFFF3E2C8),
    tertiary = Color(0xFFA9C4DA), onTertiary = Color(0xFF1F3344),
    tertiaryContainer = Color(0xFF31485B), onTertiaryContainer = Color(0xFFD8E7F4),
    background = Color(0xFF1E2224), onBackground = Color(0xFFE8E6E1),
    surface = Color(0xFF272C2E), onSurface = Color(0xFFE8E6E1),
    surfaceVariant = Color(0xFF31373A), onSurfaceVariant = Color(0xFF9AA3A0),
    surfaceTint = Color(0xFF7CC3AC),
    surfaceBright = Color(0xFF32383B), surfaceDim = Color(0xFF1A1D1F),
    surfaceContainer = Color(0xFF232729), surfaceContainerHigh = Color(0xFF2B3033),
    surfaceContainerHighest = Color(0xFF353B3E), surfaceContainerLow = Color(0xFF262B2D),
    surfaceContainerLowest = Color(0xFF191C1E),
    inverseSurface = Color(0xFFE8E6E1), inverseOnSurface = Color(0xFF2B2F31),
    outline = Color(0xFF444B4E), outlineVariant = Color(0xFF363C3F),
    error = Color(0xFFE97070), onError = Color(0xFF2B0B0B),
    errorContainer = Color(0xFF5C2320), onErrorContainer = Color(0xFFFFDAD7),
    scrim = Color.Black
)

// Android follows Legado: Material 3 blue, light gray canvas, white cards.
private val AndroidLight = lightColorScheme(
    primary = Color(0xFF039BE5), onPrimary = Color.White,
    primaryContainer = Color(0xFFE1F5FE), onPrimaryContainer = Color(0xFF01466B),
    inversePrimary = Color(0xFF8FD3F7),
    secondary = Color(0xFFAD1457), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFBE9EF), onSecondaryContainer = Color(0xFF5D0A2D),
    tertiary = Color(0xFF5D6C7B), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE3EBF2), onTertiaryContainer = Color(0xFF3B4A58),
    background = Color(0xFFF4F5F7), onBackground = Color(0xFF1B1F24),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF1B1F24),
    surfaceVariant = Color(0xFFF0F2F5), onSurfaceVariant = Color(0xFF6B7480),
    surfaceTint = Color(0xFF039BE5),
    surfaceBright = Color(0xFFFFFFFF), surfaceDim = Color(0xFFE9ECEF),
    surfaceContainer = Color(0xFFF4F5F7), surfaceContainerHigh = Color(0xFFEDEFF2),
    surfaceContainerHighest = Color(0xFFE6E9ED), surfaceContainerLow = Color(0xFFF7F8FA),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    inverseSurface = Color(0xFF2E3238), inverseOnSurface = Color(0xFFF1F2F4),
    outline = Color(0xFFD8DDE3), outlineVariant = Color(0xFFE7EAEE),
    error = Color(0xFFEB4333), onError = Color.White,
    errorContainer = Color(0xFFFCE4E1), onErrorContainer = Color(0xFF8A1F14),
    scrim = Color.Black
)

private val AndroidDark = darkColorScheme(
    primary = Color(0xFF64B5F6), onPrimary = Color(0xFF00324A),
    primaryContainer = Color(0xFF23404F), onPrimaryContainer = Color(0xFFD7EAF8),
    inversePrimary = Color(0xFF039BE5),
    secondary = Color(0xFFE48DAE), onSecondary = Color(0xFF4A0C25),
    secondaryContainer = Color(0xFF4A2418), onSecondaryContainer = Color(0xFFFFDBCF),
    tertiary = Color(0xFFA9BACB), onTertiary = Color(0xFF213240),
    tertiaryContainer = Color(0xFF344654), onTertiaryContainer = Color(0xFFD6E4F0),
    background = Color(0xFF121315), onBackground = Color(0xFFECECEC),
    surface = Color(0xFF1B1D20), onSurface = Color(0xFFECECEC),
    surfaceVariant = Color(0xFF26292D), onSurfaceVariant = Color(0xFFA9B0B8),
    surfaceTint = Color(0xFF64B5F6),
    surfaceBright = Color(0xFF33373C), surfaceDim = Color(0xFF0E0F11),
    surfaceContainer = Color(0xFF1A1C1F), surfaceContainerHigh = Color(0xFF222528),
    surfaceContainerHighest = Color(0xFF2B2F33), surfaceContainerLow = Color(0xFF1D2023),
    surfaceContainerLowest = Color(0xFF0D0E10),
    inverseSurface = Color(0xFFECECEC), inverseOnSurface = Color(0xFF1B1D20),
    outline = Color(0xFF4A5056), outlineVariant = Color(0xFF34383C),
    error = Color(0xFFEB4333), onError = Color.White,
    errorContainer = Color(0xFF5C231C), onErrorContainer = Color(0xFFFFDAD5),
    scrim = Color.Black
)
