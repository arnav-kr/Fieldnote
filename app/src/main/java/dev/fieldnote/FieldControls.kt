package dev.fieldnote

import androidx.compose.foundation.border

import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip

import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

// Legacy names, now read from the active palette (FieldTokens.kt) so every screen follows Light / Dark.
internal val Ink: Color @Composable get() = LocalFieldPalette.current.ink
internal val Lilac: Color @Composable get() = LocalFieldPalette.current.accent
internal val Panel: Color @Composable get() = LocalFieldPalette.current.panel
internal val Muted: Color @Composable get() = LocalFieldPalette.current.muted

@Composable internal fun Arrow(back:Boolean=false,down:Boolean=false){
    val pal = LocalFieldPalette.current
    Canvas(Modifier.size(20.dp)){
        fun pt(x:Float,y:Float)=Offset(size.width*x,size.height*y)
        val points=when {down->listOf(pt(.21f,.36f),pt(.5f,.65f),pt(.79f,.36f))
            back->listOf(pt(.66f,.17f),pt(.33f,.5f),pt(.66f,.83f))
            else->listOf(pt(.36f,.22f),pt(.64f,.5f),pt(.36f,.78f))}
        points.zipWithNext().forEach { (a,b)->drawLine(pal.ink,a,b,2.dp.toPx(),StrokeCap.Round) }
    }
}
@Composable internal fun FieldBack(onClick:()->Unit){
    Box(Modifier.size(48.dp).clip(RoundedCornerShape(50)).background(Panel,RoundedCornerShape(50)).clickable(role=Role.Button,onClick=onClick)
        .semantics {contentDescription="Back"},contentAlignment=Alignment.Center){Arrow(back=true)}
}
@Composable internal fun FieldAction(label:String,onClick:()->Unit,modifier:Modifier=Modifier,selected:Boolean=false,enabled:Boolean=true){
    val bg=if(!enabled)FieldColors.Disabled else if(selected)Lilac else Ink
    Box(modifier.fillMaxWidth().heightIn(min=48.dp).clip(RoundedCornerShape(17.dp)).background(bg,RoundedCornerShape(17.dp)).clickable(enabled=enabled,role=Role.Button,onClick=onClick).padding(horizontal=16.dp,vertical=12.dp),contentAlignment=Alignment.Center){
        Text(label,color=if(!enabled)Muted else if(selected)FieldColors.OnAccent else FieldColors.Canvas,fontWeight=FontWeight.SemiBold)
    }
}
@Composable internal fun FieldChoice(label:String,value:String,options:List<String>,choose:(String)->Unit,modifier:Modifier=Modifier){
    var expanded by rememberSaveable {mutableStateOf(false)}
    Column(modifier){
        if(label.isNotEmpty()){Caption(label);Spacer(Modifier.height(4.dp))}
        var anchorWidth by remember { mutableIntStateOf(0) }
        Box {
        Row(Modifier.onSizeChanged { anchorWidth=it.width }.clip(RoundedCornerShape(15.dp)).background(Panel,RoundedCornerShape(15.dp)).clickable(role=Role.Button){expanded=!expanded}
            .heightIn(min=48.dp).padding(horizontal=18.dp),verticalAlignment=Alignment.CenterVertically){
            Text(value,Modifier.weight(1f),fontWeight=FontWeight.Medium);Arrow(down=true)
        }
        DropdownMenu(offset=DpOffset(0.dp, 8.dp),expanded=expanded,onDismissRequest={expanded=false},modifier=Modifier.width(with(LocalDensity.current){anchorWidth.toDp()}).heightIn(max=320.dp).padding(horizontal=8.dp),shape=RoundedCornerShape(17.dp),containerColor=Panel){
            options.forEach { option->FieldOption(option,option==value){choose(option);expanded=false} }
        }
        }
    }
}
@Composable internal fun FieldOption(label:String,active:Boolean,choose:()->Unit){
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp)).background(if(active)Lilac else Panel,RoundedCornerShape(17.dp)).clickable(role=Role.RadioButton,onClick=choose).semantics {selected=active}
        .heightIn(min=56.dp).padding(horizontal=16.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically){
        Text(label,Modifier.weight(1f),color=if(active)FieldColors.OnAccent else Ink,fontWeight=FontWeight.SemiBold)
        Box(Modifier.size(22.dp).background(if(active)FieldColors.OnAccent.copy(alpha=.22f) else FieldColors.Disabled,RoundedCornerShape(50)),contentAlignment=Alignment.Center){if(active)Text("✓",color=FieldColors.OnAccent,fontSize=14.sp)}
    }
}
@Composable internal fun FieldInput(label:String,value:String,update:(String)->Unit){
    Column {Caption(label);Spacer(Modifier.height(8.dp))
        BasicTextField(value,update,Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(15.dp)).border(1.dp,FieldColors.Hairline,RoundedCornerShape(15.dp)).heightIn(min=52.dp).semantics {contentDescription=label},
            singleLine=true,textStyle=MaterialTheme.typography.bodyLarge.copy(color=Ink),cursorBrush=SolidColor(Lilac),
            decorationBox={inner->Box(Modifier.padding(horizontal=16.dp),contentAlignment=Alignment.CenterStart){inner()}})
    }
}
@Composable internal fun SettingRow(label:String,value:String="",icon:Int?=null,onClick:()->Unit){
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role=Role.Button,onClick=onClick).heightIn(min=58.dp).padding(horizontal=16.dp,vertical=10.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        if(icon!=null) Icon(androidx.compose.ui.res.painterResource(icon),null,Modifier.size(22.dp),tint=Lilac)
        Text(label,Modifier.weight(1f),fontWeight=FontWeight.SemiBold);if(value.isNotBlank())Text(value,Modifier.widthIn(max=150.dp),color=Muted,fontSize=14.sp);Arrow()
    }
}
@Composable internal fun EmptyNote(title:String,body:String){
    Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(22.dp)).padding(20.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Momo(Modifier.size(48.dp));Heading(title);Text(body,color=Muted)
    }
}
@Composable internal fun FormAction(onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,content:@Composable ()->Unit){
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp)).background(if(enabled)Panel else FieldColors.SurfaceHigh,RoundedCornerShape(17.dp))
        .heightIn(min=48.dp).clickable(enabled=enabled,role=Role.Button,onClick=onClick).padding(horizontal=16.dp,vertical=12.dp),contentAlignment=Alignment.Center){
        CompositionLocalProvider(LocalContentColor provides if(enabled)Ink else Muted){content()}
    }
}
@Composable internal fun FormField(value:String,onValueChange:(String)->Unit,modifier:Modifier=Modifier,label:@Composable ()->Unit,
    singleLine:Boolean=false,visualTransformation:androidx.compose.ui.text.input.VisualTransformation=androidx.compose.ui.text.input.VisualTransformation.None){
    Column(modifier.fillMaxWidth()){
        CompositionLocalProvider(LocalContentColor provides Muted){label()}
        Spacer(Modifier.height(8.dp))
        BasicTextField(value,onValueChange,Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(15.dp)).border(1.dp,FieldColors.Hairline,RoundedCornerShape(15.dp)).heightIn(min=52.dp),
            singleLine=singleLine,visualTransformation=visualTransformation,textStyle=MaterialTheme.typography.bodyLarge.copy(color=Ink),
            cursorBrush=SolidColor(Lilac),decorationBox={inner->Box(Modifier.padding(horizontal=16.dp,vertical=12.dp),contentAlignment=Alignment.CenterStart){inner()}})
    }
}

@Composable internal fun FieldTextAction(onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,content:@Composable ()->Unit){
    Box(modifier.clip(RoundedCornerShape(15.dp)).clickable(enabled=enabled,role=Role.Button,onClick=onClick)
        .heightIn(min=48.dp).padding(horizontal=12.dp),contentAlignment=Alignment.Center){
        CompositionLocalProvider(LocalContentColor provides if(enabled)LocalFieldPalette.current.accent else LocalFieldPalette.current.muted){content()}
    }
}
@Composable internal fun FieldSwitch(checked:Boolean,change:(Boolean)->Unit){
    Box(Modifier.size(54.dp,48.dp).clip(RoundedCornerShape(24.dp)).toggleable(checked,role=Role.Switch,onValueChange=change),contentAlignment=Alignment.Center){
        Box(Modifier.size(46.dp,28.dp).background(if(checked)Lilac else FieldColors.Disabled,RoundedCornerShape(20.dp)).padding(4.dp),contentAlignment=if(checked)Alignment.CenterEnd else Alignment.CenterStart){
            Spacer(Modifier.size(20.dp).background(if(checked)FieldColors.OnAccent else Muted,RoundedCornerShape(50)))
        }
    }
}
@Composable internal fun FieldCheck(checked:Boolean,change:(Boolean)->Unit){
    Box(Modifier.size(48.dp).clip(RoundedCornerShape(15.dp)).toggleable(checked,role=Role.Checkbox,onValueChange=change),contentAlignment=Alignment.Center){
        Box(Modifier.size(24.dp).background(if(checked)Lilac else Panel,RoundedCornerShape(8.dp)).border(1.dp,if(checked)Lilac else FieldColors.Faint,RoundedCornerShape(8.dp)),contentAlignment=Alignment.Center){if(checked)Text("✓",color=FieldColors.OnAccent)}
    }
}

@Composable internal fun SourceDisclosure(expanded:Boolean,label:String,status:String,open:()->Unit){
    val angle by androidx.compose.animation.core.animateFloatAsState(if(expanded)90f else 0f,label="Source disclosure")
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel)
        .clickable(role=Role.Button,onClick=open).semantics{stateDescription=if(expanded)"Expanded" else "Collapsed"}
        .heightIn(min=56.dp).padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        Text(label,Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
        Caption(status)
        Box(Modifier.rotate(angle)){Arrow()}
    }
}

/** The saved theme choice's label, for a settings row. */
@Composable internal fun themeLabel():String{
    val c=androidx.compose.ui.platform.LocalContext.current
    val mode=FieldAppearance.mode?:FieldAppearance.saved(c)
    return FieldAppearance.choices.firstOrNull{it.first==mode}?.second?.substringBefore(" (")?:"System"
}

/** Light, Dark or System. Saved as "uiTheme" and applied at once, status and navigation bar icons included. */
@Composable internal fun ThemePicker(){
    val c=androidx.compose.ui.platform.LocalContext.current
    val mode=FieldAppearance.mode?:FieldAppearance.saved(c)
    Column(Modifier.fillMaxWidth().semantics{contentDescription="Theme"},verticalArrangement=Arrangement.spacedBy(8.dp)){
        Caption("Theme")
        FieldAppearance.choices.forEach{(value,label)->FieldOption(label,mode==value){FieldAppearance.set(c,value)}}
        Text("System follows your phone’s light or dark setting.",color=Muted,fontSize=14.sp)
    }
}
