package yuedu.app

import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import java.awt.FileDialog
import java.io.File
import yuedu.LibraryRepository
import yuedu.libraryDriver

fun main()=application {
    val home=File(System.getProperty("user.home"))
    val dir=File(home,".yuedu").apply{mkdirs()}
    val repo=LibraryRepository(libraryDriver(File(dir,"library.db")),dir)
    val state=rememberWindowState(
        size=DpSize(1080.dp,700.dp),
        position=WindowPosition(alignment=Alignment.Center)
    )
    Window(onCloseRequest=::exitApplication,title="阅读",state=state) {
        App(repo,dir,"desktop",File(home,".yuedu-lab"),version="0.3",pick={ onPicked ->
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
