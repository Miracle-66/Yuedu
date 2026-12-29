package yuedu.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import yuedu.*
import kotlin.math.ceil

internal data class VisualRow(val source:Int, val layout:TextLayoutResult, val top:Float, val height:Int, val gap:Int, val chapter:Boolean=false)

internal fun layoutRows(lines:List<Pair<RawLine,Line>>, prefs:Prefs, measurer:TextMeasurer,
                        width:Int, paragraph:Int, end:Int=-1):List<VisualRow> = buildList {
    val style=TextStyle(fontSize=prefs.fontSize.sp,lineHeight=(prefs.fontSize*prefs.lineSpacing).sp,
        fontFamily=when(prefs.typeface){0->FontFamily.Serif;1->FontFamily.SansSerif;else->FontFamily.Default},
        fontWeight=if(prefs.bold) FontWeight.Bold else FontWeight.Normal, letterSpacing=prefs.tracking.sp,
        textAlign=if(prefs.justify) TextAlign.Justify else TextAlign.Start,
        textIndent=TextIndent(if(prefs.indent) (prefs.fontSize*prefs.indentSize).sp else 0.sp))
    val heading=style.copy(fontWeight=FontWeight.Bold,fontSize=(prefs.fontSize*1.3f).sp,
        textIndent=TextIndent.None,textAlign=TextAlign.Center)
    for((raw,line) in lines) {
        if(line.text.isBlank()) continue
        val text=if(prefs.indent) line.text.trimStart() else line.text
        val trim=line.text.length-text.length
        if(line.chapter!=null && isNotEmpty()) {
            val last=last()
            this[lastIndex]=last.copy(gap=last.gap+paragraph)
        }
        val result=measurer.measure(AnnotatedString(text.ifEmpty { " " }),if(line.chapter!=null) heading else style,
            constraints=if(line.chapter!=null) Constraints(minWidth=width,maxWidth=width) else Constraints(maxWidth=width))
        for(i in 0 until result.lineCount) {
            val top=result.getLineTop(i)
            val offset=if(i==0) raw.start else line.source[(trim+result.getLineStart(i)).coerceAtMost(line.source.lastIndex)]
            add(VisualRow(offset,result,top,ceil(result.getLineBottom(i)-top).toInt().coerceAtLeast(1),
                if(i==result.lineCount-1) paragraph + if(line.chapter!=null) paragraph*2 else 0 else 0,
                chapter = i==0 && line.chapter!=null))
        }
    }
    if(end>=0) {
        if(isNotEmpty()) { val last=last(); this[lastIndex]=last.copy(gap=last.gap+paragraph*2) }
        val marker=TextStyle(fontSize=(prefs.fontSize*0.9f).sp,letterSpacing=prefs.tracking.sp,
            textAlign=TextAlign.Center,textIndent=TextIndent.None)
        val result=measurer.measure(AnnotatedString("— 全书完 —"),marker,constraints=Constraints(minWidth=width,maxWidth=width))
        add(VisualRow(end,result,0f,result.size.height.coerceAtLeast(1),0))
    }
}

@Composable
internal fun VisualText(row:VisualRow, ink:Color) {
    val density=LocalDensity.current
    Canvas(Modifier.fillMaxWidth().height(with(density){ (row.height+row.gap).toDp() })) {
        clipRect(bottom=row.height.toFloat()) { drawText(row.layout,ink,Offset(0f,-row.top)) }
    }
}
