package dev.fieldnote

import androidx.compose.ui.draw.clip

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*

@Composable internal fun Composer(value:String,change:(String)->Unit,canSend:Boolean,busy:Boolean,attach:()->Unit,send:()->Unit){
    val pal=LocalFieldPalette.current
    Row(Modifier.fillMaxWidth().padding(vertical=8.dp).then(if(pal.light)Modifier.fieldCard(RoundedCornerShape(20.dp)) else Modifier).background(pal.panel,RoundedCornerShape(20.dp)).padding(6.dp),
        verticalAlignment=Alignment.CenterVertically){
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(50)).clickable(role=Role.Button,onClick=attach).semantics {contentDescription="Attach a file or image"},contentAlignment=Alignment.Center){
            Canvas(Modifier.size(22.dp)){
                val s=size.width/24
                val path=Path().apply{moveTo(9*s,13*s);lineTo(15*s,7*s);cubicTo(18*s,4*s,21*s,8*s,18*s,11*s);lineTo(10*s,19*s);cubicTo(5*s,24*s,0f,16*s,5*s,12*s);lineTo(14*s,3*s)}
                drawPath(path,pal.ink,style=Stroke(1.8f*s,cap=StrokeCap.Round))
            }
        }
        BasicTextField(value,change,Modifier.weight(1f).semantics{contentDescription="Message Momo"},maxLines=4,
            textStyle=MaterialTheme.typography.bodyLarge.copy(color=Ink),cursorBrush=SolidColor(Lilac),
            decorationBox={inner->Box{if(value.isEmpty())Text("Message Momo",color=Muted);inner()}})
        Box(Modifier.size(48.dp).clip(CircleShape).background(if(canSend||busy)pal.accent else pal.disabled,CircleShape)
            .clickable(enabled=canSend||busy,role=Role.Button,onClick=send).semantics {contentDescription=if(busy)"Stop reply" else "Send message"},contentAlignment=Alignment.Center){
            Canvas(Modifier.size(22.dp)){val s=size.width/22;val color=if(canSend||busy)pal.onAccent else pal.muted
                if(busy)drawRect(color,Offset(6*s,6*s),androidx.compose.ui.geometry.Size(10*s,10*s))
                else{val tip=Offset(11*s,4*s);for(end in listOf(Offset(11*s,19*s),Offset(4*s,11*s),Offset(18*s,11*s)))drawLine(color,tip,end,1.8f*s,StrokeCap.Round)}
            }
        }
    }
}
