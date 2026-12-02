package dev.fieldnote

import androidx.compose.ui.draw.clip

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*

@Composable internal fun SetupFlow(phone:Boolean,health:Boolean,movement:Boolean,returnedSource:String,receipt:Int,unavailable:Boolean,
    access:(String,List<String>)->Unit,finish:(String)->Unit,exit:()->Unit){
    var stage by rememberSaveable { mutableStateOf("goal") }
    var goal by rememberSaveable { mutableStateOf("") }
    var custom by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf("Phone activity") }
    var seenReceipt by rememberSaveable {mutableIntStateOf(receipt)}
    var checked by rememberSaveable{mutableStateOf(listOf<String>())}
    LaunchedEffect(receipt){if(receipt>seenReceipt){seenReceipt=receipt;source=returnedSource;stage="return"}}
    val options=listOf("Make more room for focus","Understand my tired days","Find time to move","In my own words")
    val sources=mapOf("Phone activity" to phone,"Health" to health,"Movement" to movement)
    val benefits=mapOf("Phone activity" to "See when you pick up your phone and how long sessions last.","Health" to "See how sleep, movement and heart readings fit together.","Movement" to "Connect visits and journeys with the rest of your timeline.")
    fun back(){when(stage){"goal"->exit();"sources"->stage="goal";else->stage="sources"}}
    BackHandler{back()}
    Column(Modifier.fillMaxSize().padding(bottom=16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Row(Modifier.fillMaxWidth().height(56.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
            FieldBack(::back);Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){repeat(3){i->Spacer(Modifier.size(19.dp,4.dp).background(if(stage!="goal"||i<2)Lilac else FieldColors.Disabled,RoundedCornerShape(4.dp)))}}
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            val title=when(stage){"goal"->"What would you like to understand?";"sources"->"What can Fieldnote use?";else->source}
            Text(title,style=MaterialTheme.typography.headlineLarge)
            Text(when(stage){"goal"->"Choose a goal for Fieldnote to follow.";"sources"->"Start with one source. Add another when you want to see how they relate.";else->benefits.getValue(source)},color=Muted)
            Spacer(Modifier.height(12.dp))
            when(stage){
                "return"->EmptyNote(if(unavailable)"Source unavailable" else if(sources[source]==true)"$source is connected." else "Access is still off.",
                    if(sources[source]==true)"Add another source or continue to Home." else "You can try again or choose another source.")
                "records"->{Text("Choose which records to share.")
                    listOf("Heart rate","Sleep","Steps").zip(Health.permissions.toList()).forEach{(label,permission)->
                        FieldOption(label,permission in checked){checked=if(permission in checked)checked-permission else checked+permission}
                    }}
                "goal"->{options.forEach {FieldOption(it,it==goal){goal=it}};if(goal==options.last())FieldInput("Your goal",custom){custom=it}}
                "sources"->{sources.forEach { (label,on)->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp)).background(Panel,RoundedCornerShape(17.dp)).clickable {source=label;stage="reason"}.heightIn(min=64.dp).padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                        Box(Modifier.size(36.dp).background(when(label){"Health"->FieldColors.Heart;"Movement"->FieldColors.Move;else->Lilac},RoundedCornerShape(50)),contentAlignment=Alignment.Center){Text(when(label){"Health"->"♥";"Movement"->"↗";else->"▯"},color=Color.Black,fontSize=20.sp)}
                        Column(Modifier.weight(1f)){Text(label);Caption(if(on)"Connected" else "Optional")};Arrow()
                    }
                };Caption("You can disconnect a source at any time.")}
                else->{Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(22.dp)).padding(18.dp)){Heading("What’s included");Text(when(source){"Phone activity"->"App names, unlocks and session times.";"Health"->"Sleep, steps and heart rate from Health Connect.";else->"Location updates while monitoring is on."})}}
            }
        }
        when(stage){
            "goal"->{val enabled=goal.isNotBlank()&&(goal!=options.last()||custom.isNotBlank())
                FieldAction("Continue",{stage="sources"},enabled=enabled)
                FieldTextAction({goal="";stage="sources"},Modifier.fillMaxWidth()){Text("Choose later")}}
            "return"->{FieldAction(if(sources[source]==true)"Continue to Home" else "Choose another source",{if(sources[source]==true)finish(if(goal==options.last())custom else goal) else stage="sources"})
                FieldTextAction({stage=if(sources[source]==true)"sources" else "reason"},Modifier.fillMaxWidth()){Text(if(sources[source]==true)"Add another source" else "Try again")}}
            "records"->{FieldAction("Allow selected records",{access(source,checked)},enabled=checked.isNotEmpty());FieldTextAction({stage="sources"},Modifier.fillMaxWidth()){Text("Maybe later")}}
            "sources"->FieldAction(if(sources.values.any{it})"Continue to Home" else "Continue without sources",{finish(if(goal==options.last())custom else goal)})
            else->{
                FieldAction(if(sources[source]==true)"Back to sources" else "Review access",{if(sources[source]==true)stage="sources" else if(source=="Health")stage="records" else access(source,emptyList())})
                FieldTextAction({stage="sources"},Modifier.fillMaxWidth()){Text("Maybe later")}}
        }
    }
}
