package yuedu.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Reading page palettes: Koodo's four reader themes plus the paper tone already in use.
// Colour only - never part of the layout cache key and never part of edition identity.
@Immutable
enum class ReadTheme(val label: String, val bg: Color, val fg: Color, val night: Boolean) {
    Paper("纸白", Color(0xFFFBFAF6), Color(0xFF292924), false),
    Mist("雾蓝", Color(0xFFE4EEF3), Color(0xFF293B44), false),
    White("纯白", Color(0xFFFFFFFF), Color(0xFF000000), false),
    Sepia("米黄", Color(0xFFE9D8BC), Color(0xFF594429), false),
    Green("护眼", Color(0xFFC5E7CF), Color(0xFF364E3E), false),
    Night("夜间", Color(0xFF2C2F31), Color(0xFFFFFFFF), true);

    companion object {
        fun of(name: String?): ReadTheme = values().firstOrNull { it.name == name } ?: Paper
    }
}
