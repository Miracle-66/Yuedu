package yuedu.app

import android.app.Activity
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalView
import androidx.core.view.*

@Composable
fun ReaderWindow(full:Boolean, brightness:Float, back:()->Unit) {
    BackHandler(onBack=back)
    val view=LocalView.current
    val window=remember(view) { generateSequence(view.context) { (it as? ContextWrapper)?.baseContext }
        .filterIsInstance<Activity>().firstOrNull()?.window } ?: return
    DisposableEffect(window) {
        val controller=WindowCompat.getInsetsController(window,view)
        val previous=controller.systemBarsBehavior
        val original=window.attributes.screenBrightness
        controller.systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller.systemBarsBehavior=previous
            controller.show(WindowInsetsCompat.Type.systemBars())
            window.attributes=window.attributes.apply { screenBrightness=original }
        }
    }
    LaunchedEffect(window,brightness) {
        if(brightness>=0) window.attributes=window.attributes.apply { screenBrightness=brightness.coerceIn(.02f,1f) }
    }
}
