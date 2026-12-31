package yuedu.app

import android.app.Activity
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

// Volume keys reach the reader only while it explicitly enables them (reading body, no panel,
// foreground). MainActivity.dispatchKeyEvent asks this router before the system gets the key.
internal object VolumeKeys {
    @Volatile var handler: ((Int) -> Unit)? = null
}

// Padding that keeps the bar sizes even while the bars are hidden for immersive reading, so
// opening the menu (bars shown again) never reflows the page.
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun stableBarsPadding(): Modifier =
    Modifier.windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
        .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)

// Immersive reading: system bars hide while the reading body is shown and come back with the
// menu. Leaving the reader restores the bars, behaviour and icon appearance the app started with.
@Composable
fun ReaderWindow(full: Boolean, night: Boolean, reading: Boolean, volumeTurn: Boolean, onTurn: (Int) -> Unit, back: () -> Unit) {
    BackHandler(onBack = back)
    val view = LocalView.current
    val window = remember(view) {
        generateSequence(view.context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>().firstOrNull()?.window
    } ?: return
    val controller = remember(window, view) { WindowCompat.getInsetsController(window, view) }
    val initial = remember(window, view) {
        Triple(controller.systemBarsBehavior, controller.isAppearanceLightStatusBars,
            controller.isAppearanceLightNavigationBars)
    }
    DisposableEffect(window, reading) {
        controller.systemBarsBehavior = if (reading) WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            else WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
        if (reading) controller.hide(WindowInsetsCompat.Type.systemBars())
        else controller.show(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller.systemBarsBehavior = initial.first
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    DisposableEffect(window, night) {
        controller.isAppearanceLightStatusBars = !night
        controller.isAppearanceLightNavigationBars = !night
        onDispose {
            controller.isAppearanceLightStatusBars = initial.second
            controller.isAppearanceLightNavigationBars = initial.third
        }
    }
    val focused = LocalWindowInfo.current.isWindowFocused
    val turn by rememberUpdatedState(onTurn)
    DisposableEffect(volumeTurn, reading, focused) {
        if (volumeTurn && reading && focused) VolumeKeys.handler = { dir -> turn(dir) }
        onDispose { VolumeKeys.handler = null }
    }
}
