@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package yuedu.app
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import java.io.File
import kotlin.test.*
import yuedu.*
class AuditUi {
 private fun run(text:String, action:(ImageComposeScene,()->Int)->Unit){
  val file=File.createTempFile("audit",".txt");file.writeText(text)
  val b=BookFile(file,BookIndex(listOf(Block(0,0)),text.length,file.length()))
  val r=Rules.load("""{"version":1,"rules":[]}""")
  var pos by mutableStateOf(0)
  val scene=ImageComposeScene(1280,800){YTheme(Platform.Desktop,false){Reader(b,r,"test",pos,defaultPrefs(true),"id",emptyList(),{pos=it},{},{},emptyList(),"sample",null,true,false,null,{},{},{})}}
  try {repeat(10){scene.render().close();Thread.sleep(50)};action(scene){pos}}finally{scene.close();file.delete()}
 }
 @Test fun noFalseFinish()=run("一篇还没读的文章。".repeat(12)){_,p->println("open without input pos=${p()}");assertEquals(0,p())}
 @Test fun wheelZones()=run("正文内容很长很长。".repeat(1500)){s,p->
  for(x in listOf(10f,640f,1270f)){
   val before=p();val pt=Offset(x,400f);s.sendPointerEvent(PointerEventType.Move,pt);s.render().close()
   s.sendPointerEvent(PointerEventType.Scroll,pt,scrollDelta=Offset(0f,1f));repeat(3){s.render().close();Thread.sleep(55)}
   println("wheel x=$x before=$before after=${p()}")
  }
 }
}
