package yuedu.app

import androidx.compose.ui.Alignment
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import java.awt.FileDialog
import java.io.File
import yuedu.LibraryRepository
import yuedu.libraryDriver

private val LocalWindow=staticCompositionLocalOf<WindowState?> { null }

@Composable
fun stableBarsPadding(): Modifier = Modifier

@Composable
fun ReaderWindow(full:Boolean, night:Boolean, reading:Boolean, volumeTurn:Boolean, onTurn:(Int)->Unit, back:()->Unit) {
    val state=LocalWindow.current ?: return
    DisposableEffect(state,full) {
        val old=state.placement
        if(full) state.placement=WindowPlacement.Fullscreen
        onDispose { if(full) state.placement=old }
    }
}

fun main()=application {
    val home=File(System.getProperty("user.home"))
    val dir=File(home,".yuedu").apply{mkdirs()}
    val repo=LibraryRepository(libraryDriver(File(dir,"library.db")),dir)
    val state=rememberWindowState(
        size=DpSize(1080.dp,700.dp),
        position=WindowPosition(alignment=Alignment.Center)
    )
    Window(onCloseRequest=::exitApplication,title="阅川",state=state) {
        CompositionLocalProvider(LocalWindow provides state) {
        App(repo,dir,"desktop",File(home,".yuedu-lab"),version="0.13",pick={ onPicked ->
            val dialog=FileDialog(window,"TXT",FileDialog.LOAD)
            dialog.isVisible=true
            dialog.files.firstOrNull()?.let{f-> onPicked(f.name){f.inputStream()} }
            dialog.dispose()
        },pickLegacy={ onPicked ->
            val dialog=FileDialog(window,"legado.db",FileDialog.LOAD)
            dialog.isVisible=true
            dialog.files.firstOrNull()?.let{f-> onPicked(f)}
            dialog.dispose()
        })
        }
    }
}
