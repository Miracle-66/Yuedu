@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package yuedu.app

import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import java.io.File
import kotlin.test.*
import yuedu.*

class ReviewReader12 {
    private fun scene(mobile:Boolean, action:(ImageComposeScene,MutableState<Int>,MutableState<Prefs>)->Unit) {
        val file=File.createTempFile("audit12",".txt")
        val text=(1..800).joinToString("\n"){"第${it}行。"+"这一段是测试正文。".repeat(6)}
        file.writeText(text)
        val book=BookFile(file,BookIndex(listOf(Block(0,0)),text.length,file.length()))
        val r=Rules.load("""{"version":1,"rules":[]}""")
        val pos=mutableStateOf(0); val prefs=mutableStateOf(defaultPrefs(!mobile))
        val scene=ImageComposeScene(if(mobile)390 else 1280,if(mobile)844 else 800){
            YTheme(if(mobile)Platform.Android else Platform.Desktop,false){
                Reader(book,r,"test",pos.value,prefs.value,"id",emptyList(),{pos.value=it},{prefs.value=it},{},emptyList(),"长篇测试",null,true,false,null,{},{},{})
            }
        }
        try { scene.settle(); action(scene,pos,prefs) }finally {scene.close();file.delete()}
    }
    private fun ImageComposeScene.settle(){repeat(7){render().close();Thread.sleep(35)}}
    private fun ImageComposeScene.click(x:Int,y:Int){
        val p=Offset(x.toFloat(),y.toFloat());sendPointerEvent(PointerEventType.Press,p);sendPointerEvent(PointerEventType.Release,p);settle()
    }
    private fun ImageComposeScene.capture(name:String){
        val f=File("build/review12/$name.png");f.parentFile.mkdirs()
        render().use {img->img.encodeToData()!!.use{f.writeBytes(it.bytes)}}
    }
    @Test fun mobileScreens()=scene(true){s,_,_->
        s.capture("long-book");s.click(195,420);s.click(158,806);s.capture("bookmarks")
        s.click(200,70);s.click(195,420);s.click(102,806);s.capture("actual-type")
    }
    @Test fun changeModeWheel()=scene(false){s,pos,prefs->
        prefs.value=prefs.value.copy(scroll=true);s.settle();prefs.value=prefs.value.copy(scroll=false);s.settle()
        s.sendPointerEvent(PointerEventType.Scroll,Offset(640f,400f),scrollDelta=Offset(0f,1f));s.settle()
        println("paged -> scroll -> paged, pos=${pos.value}");assertTrue(pos.value>0)
    }
    @Test fun movingWindow()=scene(false){s,pos,_->
        val route=mutableListOf(0)
        repeat(12){s.click(1100,400);route.add(pos.value)}
        val back=mutableListOf<Int>();repeat(12){s.click(100,400);back.add(pos.value)}
        println("forward=$route back=$back")
        assertEquals(route.dropLast(1).reversed(),back)
    }
}
