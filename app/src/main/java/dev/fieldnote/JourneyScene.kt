package dev.fieldnote

import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.*

@Composable internal fun JourneyScene(events:List<Event>,time:Long,playing:Boolean){
    val fixes=remember(events){events.filter { it.source=="location" }.mapNotNull { e ->
        val xy=e.detail.substringBefore(" ±").split(',')
        val lat=xy.getOrNull(0)?.trim()?.toDoubleOrNull()
        val lon=xy.getOrNull(1)?.trim()?.toDoubleOrNull()
        if(lat==null||lon==null)null else Triple(e.start,lat,lon)
    }.sortedBy { it.first }}
    val current=events.lastOrNull { it.source in setOf("app","google") && time in it.start..maxOf(it.end,it.start+60000) }
    val pal=LocalFieldPalette.current
    Surface(shape=RoundedCornerShape(22.dp),color=pal.panel,modifier=Modifier.fieldCard(RoundedCornerShape(22.dp))){
        Column(Modifier.fillMaxWidth().padding(16.dp)){
            if(fixes.isNotEmpty()) Canvas(Modifier.fillMaxWidth().height(140.dp)){
                val lat=fixes.map { it.second };val lon=fixes.map { it.third }
                val midX=(lon.min()+lon.max())/2;val midY=(lat.min()+lat.max())/2
                val ratio=cos(Math.toRadians(midY)).coerceAtLeast(.01)
                val scale=min(size.width*.82/(max(.0001,lon.max()-lon.min())*ratio),size.height*.8/max(.0001,lat.max()-lat.min()))
                fun pos(f:Triple<Long,Double,Double>)=Offset((center.x+(f.third-midX)*scale*ratio).toFloat(),(center.y-(f.second-midY)*scale).toFloat())
                fixes.zipWithNext().forEach { (a,b)->drawLine(if(b.first<=time)pal.accent else pal.track,pos(a),pos(b),4.dp.toPx(),StrokeCap.Round) }
                fixes.lastOrNull { it.first<=time }?.let { fix->
                    val foot=pos(fix)
                    val next=fixes.firstOrNull { it.first>time }?.takeIf { it.first-fix.first<=5*MIN }
                    val progress=if(next==null)0f else ((time-fix.first).toFloat()/(next.first-fix.first)).coerceIn(0f,1f)
                    val at=if(next==null)foot else foot+(pos(next)-foot)*progress
                    val head=at+Offset(0f,-18.dp.toPx())
                    drawCircle(Color(0xffdfb897),4.dp.toPx(),head)
                    drawLine(Color(0xffb9a9e5),at+Offset(0f,-13.dp.toPx()),at+Offset(0f,-6.dp.toPx()),7.dp.toPx(),StrokeCap.Round)
                    val step=if(next==null)0f else sin(progress*20f)*3.dp.toPx()
                    drawLine(pal.muted,at+Offset(0f,-6.dp.toPx()),at+Offset(-2.dp.toPx()-step,0f),2.dp.toPx(),StrokeCap.Round)
                    drawLine(pal.muted,at+Offset(0f,-6.dp.toPx()),at+Offset(2.dp.toPx()+step,0f),2.dp.toPx(),StrokeCap.Round)
                }
            }else Caption("No route recorded for this day")
            Caption("On the phone");Text(current?.let(::momentLabel)?:"No activity recorded at this time")
        }
    }
    val hr=events.lastOrNull { it.source=="heart"&&it.start<=time }
    val steps=events.filter { it.source=="steps"&&it.end<=time }
    Row(Modifier.fillMaxWidth().padding(vertical=12.dp),horizontalArrangement=Arrangement.SpaceBetween){
        Column {Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
            if(playing && hr!=null && hr.value>0){
                val scale by rememberInfiniteTransition(label="Pulse").animateFloat(1f,1.22f,infiniteRepeatable(tween((30000/hr.value).toInt().coerceIn(100,1500)),RepeatMode.Reverse),label="Recorded pulse")
                Text("♥",Modifier.graphicsLayer {scaleX=scale;scaleY=scale},color=pal.heart)
            }else Text("♥",color=pal.heart)
            Caption(" Heart rate")
        };Text(hr?.let { "${it.value.roundToInt()} bpm · ${clock(it.start)}" }?:"—")}
        Column {Caption("Steps so far");Text(if(steps.isEmpty())"—" else "%,d".format(steps.sumOf { it.value }.toInt()))}
    }
}
