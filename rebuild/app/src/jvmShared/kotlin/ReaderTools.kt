package yuedu.app

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import yuedu.*
import kotlin.math.roundToInt

@Composable
internal fun RoundTool(icon:YGlyph,label:String,click:()->Unit) {
    YIconButton(icon,label,click,Modifier.background(MaterialTheme.colorScheme.surfaceVariant,CircleShape),size=44.dp,
        tint=MaterialTheme.colorScheme.onSurface.copy(.85f))
}

@Composable
internal fun RowScope.Seek(pos:Int,start:Int,end:Int,jump:(Int)->Unit,percent:Boolean=true) {
    var drag by remember(start,end){mutableStateOf<Float?>(null)}
    val fraction=drag ?: ((pos-start).toFloat()/(end-start).coerceAtLeast(1)).coerceIn(0f,1f)
    SlimSlider(fraction,{drag=it},Modifier.weight(1f),enabled=end>start,
        finish={ drag?.let { jump(seekPosition(it,start,end)) };drag=null })
    if(percent) Text("${(fraction*100).roundToInt()}%",fontSize=12.sp,modifier=Modifier.width(42.dp))
}

@Composable
internal fun BoxScope.ReaderPanel(name:String,title:String,close:()->Unit,hover:(Boolean)->Unit,
    show:(String)->Unit,bf:BookFile,chapters:List<ChapterRow>,chapter:Int,marks:List<Pair<Int,String>>,
    jump:(Int)->Unit,prefs:Prefs,change:(Prefs)->Unit,pos:Int,toggleMark:(Int)->Unit,chaptersLoading:Boolean=false,sync:@Composable ()->Unit) {
    val desktop=isDesktop()
    val m=LocalMetrics.current
    val s=MaterialTheme.colorScheme
    val tabs=listOf("目录","书签","全文搜索")
    val nav=desktop && name in tabs
    Box(Modifier.matchParentSize().clickable(remember {MutableInteractionSource()},null){close()})
    val shape=if(desktop) RoundedCornerShape(14.dp) else RoundedCornerShape(topStart=20.dp,topEnd=20.dp)
    val size=if(desktop) Modifier.align(if(nav) Alignment.CenterStart else Alignment.CenterEnd)
        .padding(vertical=10.dp).width(m.drawerW).fillMaxHeight()
        else Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(when(name){
            "同步" -> .34f
            "排版" -> .74f
            else -> .82f
        })
    Surface(size.imePadding().watchHover(hover),shape=shape,shadowElevation=if(desktop) 14.dp else 0.dp,color=s.surface) {
        Column(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
            Row(Modifier.fillMaxWidth().height(50.dp),verticalAlignment=Alignment.CenterVertically) {
                Text(if(nav) title else name,Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis,
                    style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
                YIconButton(YGlyph.Close,"关闭",close)
            }
            if(nav) Row(Modifier.fillMaxWidth().padding(bottom=2.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                tabs.forEach { t -> ChipToggle(t,t==name,{show(t)}) }
            }
            when(name) {
                "目录" -> {
                    if(chapters.isEmpty()) InlineHelp(if(chaptersLoading) "正在准备目录…" else "当前规则未识别到章节")
                    LazyColumn(state=rememberLazyListState(chapter.coerceAtLeast(0))) {
                        itemsIndexed(chapters) { i,c -> Text(c.title,Modifier.fillMaxWidth().clickable {jump(c.start)}.padding(vertical=12.dp),
                            color=if(i==chapter) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,fontSize=15.sp) }
                    }
                }
                "书签" -> {
                    TextButton({toggleMark(pos)}) { Text(if(marks.any { it.first==pos }) "移除当前位置书签" else "添加当前位置书签") }
                    if(marks.isEmpty()) InlineHelp("暂无书签")
                    LazyColumn { items(marks) { (p,label)->Text("${pct(p,bf.index.units)}   $label",Modifier.fillMaxWidth().clickable {jump(p)}.padding(vertical=12.dp)) } }
                }
                "全文搜索" -> SearchText(bf,jump)
                else -> Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=18.dp)) {
                    when(name){
                        "同步" -> sync()
                        else -> { TypeControls(prefs,change); ReadingOptions(prefs,change) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AndroidTocOverlay(bookTitle:String,chapters:List<ChapterRow>,chapter:Int,
                               close:()->Unit,jump:(Int)->Unit,loading:Boolean=false) {
    val s=MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    val q=query.trim()
    val list=remember(chapters,q){
        val all=chapters.mapIndexed { i,c -> i to c }
        val number=q.toIntOrNull()
        if(q.isEmpty()) all else all.filter { it.first+1==number || it.second.title.contains(q,ignoreCase=true) }
    }
    val listState=rememberLazyListState()
    LaunchedEffect(q,chapters) {
        val target=if(q.isEmpty()) chapter.coerceAtLeast(0) else 0
        runCatching { listState.scrollToItem(target) }
    }
    Surface(Modifier.fillMaxSize(),color=s.background) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start=4.dp,end=8.dp),verticalAlignment=Alignment.CenterVertically) {
                YIconButton(YGlyph.Back,"返回正文",close)
                Column(Modifier.weight(1f)) {
                    Text(bookTitle,maxLines=1,overflow=TextOverflow.Ellipsis,
                        style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
                    Text(if(loading && chapters.isEmpty()) "正在准备目录…" else "${chapters.size} 章",
                        fontSize=11.sp,color=s.onSurfaceVariant)
                }
            }
            OutlinedTextField(query,{query=it},Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=6.dp),
                singleLine=true,placeholder={Text("搜索章节")},
                leadingIcon={YIcon(YGlyph.Search,s.onSurfaceVariant,18.dp)},
                trailingIcon={ if(query.isNotEmpty()) { YIconButton(YGlyph.Close,"清空",{query=""},size=32.dp) } })
            Box(Modifier.fillMaxWidth().height(1.dp).background(s.onSurface.copy(.08f)))
            when {
                chapters.isEmpty() && loading -> Box(Modifier.padding(16.dp)) { InlineHelp("正在准备目录…") }
                chapters.isEmpty() -> Box(Modifier.padding(16.dp)) { InlineHelp("当前规则未识别到章节") }
                list.isEmpty() -> Box(Modifier.padding(16.dp)) { InlineHelp("没有匹配的章节") }
                else -> LazyColumn(state=listState,modifier=Modifier.fillMaxSize()) {
                    items(list.size) { idx ->
                        val (i,c)=list[idx]
                        val cur=i==chapter
                        Row(Modifier.fillMaxWidth().clickable { jump(c.start) }
                            .padding(horizontal=16.dp,vertical=13.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text("${i+1}",Modifier.width(34.dp),fontSize=12.sp,
                                color=if(cur) s.primary else s.onSurfaceVariant,maxLines=1)
                            Text(c.title,Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis,
                                color=if(cur) s.primary else s.onSurface,fontSize=14.sp,
                                fontWeight=if(cur) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchText(bf:BookFile,jump:(Int)->Unit) {
    var query by remember {mutableStateOf("")}
    var hits by remember {mutableStateOf(emptyList<SearchHit>())}
    var status by remember {mutableStateOf("")}
    LaunchedEffect(query,bf) {
        hits=emptyList();status=""
        val q=query.trim()
        if(q.isEmpty()) return@LaunchedEffect
        delay(300);status="搜索中"
        try {
            hits=withContext(Dispatchers.IO) { searchBook(bf,q) }
            status=if(hits.size==100) "前 100 条结果" else "${hits.size} 条结果"
        } catch(e:CancellationException){throw e} catch(e:Exception){status="搜索失败：${e.message}"}
    }
    OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,placeholder={Text("搜索原文")})
    Text(status,fontSize=12.sp)
    LazyColumn { items(hits) { h ->
        val from=(h.pos-h.lineStart-12).coerceIn(0,h.line.length)
        Text(h.line.substring(from).take(70),Modifier.fillMaxWidth().clickable {jump(h.pos)}.padding(vertical=10.dp),fontSize=14.sp)
    } }
}

@Composable
private fun Adjust(label:String,n:Int,min:Int,max:Int,display:String=n.toString(),set:(Int)->Unit) {
    var draft by remember(n){mutableStateOf<Int?>(null)}
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(label,fontSize=13.sp,modifier=Modifier.width(44.dp))
        YIconButton(YGlyph.Minus,"减少$label",{set(n-1)},enabled=n>min,size=30.dp)
        SlimSlider((draft ?: n).toFloat().coerceIn(min.toFloat(),max.toFloat()),{draft=it.roundToInt()},Modifier.weight(1f),
            valueRange=min.toFloat()..max.toFloat(),finish={draft?.let(set);draft=null})
        YIconButton(YGlyph.Add,"增加$label",{set(n+1)},enabled=n<max,size=30.dp)
        Text(display,fontSize=12.sp,modifier=Modifier.width(40.dp),maxLines=1)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SlimSlider(value:Float,change:(Float)->Unit,modifier:Modifier,enabled:Boolean=true,
                       valueRange:ClosedFloatingPointRange<Float> = 0f..1f,finish:()->Unit) {
    val s=MaterialTheme.colorScheme
    Slider(value,change,modifier.padding(horizontal=4.dp),enabled=enabled,valueRange=valueRange,
        onValueChangeFinished=finish,
        thumb={ Box(Modifier.size(14.dp).background(s.primary,CircleShape)) },
        track={ slider ->
            val fraction=(slider.value-valueRange.start)/(valueRange.endInclusive-valueRange.start)
            Box(Modifier.fillMaxWidth().height(3.dp).background(s.onSurface.copy(.14f),CircleShape)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f,1f)).background(s.primary,CircleShape))
            }
        })
}

@Composable
private fun Themes(p:Prefs,set:(Prefs)->Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical=10.dp),horizontalArrangement=Arrangement.SpaceEvenly) {
        ReadTheme.values().forEach { t -> Column(horizontalAlignment=Alignment.CenterHorizontally) {
            val on=t.name==p.theme
            Box(Modifier.size(34.dp).clip(CircleShape).background(t.bg)
                .border(if(on) 2.dp else 1.dp, if(on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(.2f),CircleShape)
                .clickable {set(p.copy(theme=t.name,dayTheme=if(t.night) p.dayTheme else t.name))},contentAlignment=Alignment.Center) {
                if(on) YIcon(YGlyph.Check,t.fg,18.dp)
            }
            Text(t.label,fontSize=11.sp)
        } }
    }
}

@Composable
internal fun TypeControls(p:Prefs,set:(Prefs)->Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        listOf("衬线","黑体","系统").forEachIndexed { i,t->ChipToggle(t,p.typeface==i,{set(p.copy(typeface=i))}) }
        ChipToggle("粗体",p.bold,{set(p.copy(bold=!p.bold))})
    }
    Adjust("字号",p.fontSize,12,36){set(p.copy(fontSize=it))}
    Adjust("字距",(p.tracking*10).roundToInt(),0,40,p.tracking.toString()){set(p.copy(tracking=it/10f))}
    Adjust("行距",(p.lineSpacing*100).roundToInt(),110,250,"%.2f".format(p.lineSpacing)){set(p.copy(lineSpacing=it/100f))}
    Adjust("段距",p.paragraph,0,36){set(p.copy(paragraph=it))}
    Adjust("边距",p.marginDp,4,64){set(p.copy(marginDp=it))}
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        Text("缩进",fontSize=13.sp)
        (0..2).forEach { i -> ChipToggle("${i}字",(if(p.indent) p.indentSize else 0)==i,{set(p.copy(indent=i>0,indentSize=i))}) }
    }
    Themes(p,set)
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        if(isDesktop()) ChipToggle("双列",p.columns==2 && !p.scroll,{set(p.copy(scroll=false,columns=if(p.columns==2 && !p.scroll) 1 else 2))})
        ChipToggle("滚动",p.scroll,{set(p.copy(scroll=!p.scroll))})
        ChipToggle("两端对齐",p.justify,{set(p.copy(justify=!p.justify))})
    }
}

@Composable
private fun ReadingOptions(p:Prefs,set:(Prefs)->Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        ChipToggle("点击翻页",p.tapPages,{set(p.copy(tapPages=!p.tapPages))})
        if(!isDesktop()) ChipToggle(if(p.chapterSeek) "章内进度" else "全书进度",p.chapterSeek,{set(p.copy(chapterSeek=!p.chapterSeek))})
    }
    if(!isDesktop()) Adjust("自动",p.autoSeconds,5,120,"${p.autoSeconds}s"){set(p.copy(autoSeconds=it))}
    if(!isDesktop()) Row(Modifier.horizontalScroll(rememberScrollState())) {
        ChipToggle("音量键翻页",p.volumeKeys,{set(p.copy(volumeKeys=!p.volumeKeys))})
    }
}
