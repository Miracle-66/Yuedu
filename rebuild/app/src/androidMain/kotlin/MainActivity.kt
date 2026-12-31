package yuedu.app

import android.os.Bundle
import android.provider.OpenableColumns
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import java.io.File
import java.io.InputStream
import yuedu.LibraryRepository
import yuedu.libraryDriver

class MainActivity:ComponentActivity(){
    private var selected:((String,()->InputStream)->Unit)?=null
    private var selectedLegacy:((File)->Unit)?=null
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val handler = VolumeKeys.handler
        if (handler != null && (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                handler(if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP) -1 else 1)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val version=runCatching{
            packageManager.getPackageInfo(packageName,0).versionName
        }.getOrNull()?:"0.8"
        val repo=LibraryRepository(libraryDriver(this),filesDir)
        setContent {
            val chooser=rememberLauncherForActivityResult(OpenDocument()){ uri ->
                if(uri!=null){
                    val name=contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{c->if(c.moveToFirst()) c.getString(0) else null}
                        ?: uri.lastPathSegment ?: "book.txt"
                    selected?.invoke(name){ contentResolver.openInputStream(uri)!! }
                }
            }
            val legacyChooser=rememberLauncherForActivityResult(OpenDocument()){ uri ->
                if(uri!=null){
                    val copy=File(filesDir,"legacy-copy.db")
                    contentResolver.openInputStream(uri)!!.use{ input -> copy.outputStream().use{ input.copyTo(it) } }
                    selectedLegacy?.invoke(copy)
                }
            }
            App(repo,filesDir,"android",filesDir,version=version,pick={ onPicked -> selected=onPicked; chooser.launch(arrayOf("*/*")) },
                pickLegacy={ onPicked -> selectedLegacy=onPicked; legacyChooser.launch(arrayOf("*/*")) })
        }
    }
}
