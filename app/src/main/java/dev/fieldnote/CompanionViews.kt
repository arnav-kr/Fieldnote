package dev.fieldnote

import androidx.compose.ui.draw.clip

import android.content.SharedPreferences
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.semantics.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable internal fun Momo(modifier: Modifier = Modifier, greet:Boolean=false) {
    var taps by remember {mutableIntStateOf(0)}
    val tilt=remember {Animatable(0f)}
    LaunchedEffect(taps){if(taps>0){tilt.animateTo(-7f,tween(220));tilt.animateTo(3f,tween(220));tilt.animateTo(0f,tween(220))}}
    val scale by rememberInfiniteTransition(label="Momo breathing").animateFloat(
        1f,1.055f,infiniteRepeatable(tween(2200),RepeatMode.Reverse),label="Breath")
    val blink by rememberInfiniteTransition(label="Momo eyes").animateFloat(
        1f,1f,infiniteRepeatable(keyframes{durationMillis=4300;1f at 0;1f at 3700;.08f at 3785;1f at 3890}),label="Blink")
    Box(modifier.semantics{contentDescription=if(greet)"Say hello to Momo" else "Momo"}
        .then(if(greet)Modifier.clip(RoundedCornerShape(12.dp)).clickable(role=Role.Button){taps++} else Modifier)
        .graphicsLayer{transformOrigin=androidx.compose.ui.graphics.TransformOrigin(.5f,.9f);scaleY=scale;scaleX=1f-(scale-1f)*.45f;rotationZ=tilt.value+(scale-1f)*28f}){
        Image(painterResource(R.drawable.momo_body),null,Modifier.matchParentSize())
        Image(painterResource(R.drawable.momo_eyes),null,Modifier.matchParentSize().graphicsLayer{
            transformOrigin=androidx.compose.ui.graphics.TransformOrigin(.5f,.54f);scaleY=blink
        })
    }
}

@Composable internal fun MomoReplyInProgress(partial: String) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Momo(Modifier.size(36.dp))
        Row(
            Modifier.background(Panel, RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp)).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (partial.isEmpty()) {
                Text("Thinking", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = Ink)
                val pulse = rememberInfiniteTransition(label = "Thinking")
                repeat(3) { index ->
                    val opacity = pulse.animateFloat(
                        .45f, 1f,
                        infiniteRepeatable(tween(570), RepeatMode.Reverse, StartOffset(index * 160)),
                        label = "Thinking dot"
                    )
                    Spacer(Modifier.size(5.dp).graphicsLayer { alpha = opacity.value }
                        .background(Lilac, RoundedCornerShape(50)))
                }
            } else {
                Text(partial, color = Ink)
            }
        }
    }
}
@Composable internal fun FieldDock(tab:String, open:(String)->Unit) {
    // Route keys stay the same so every open(...) call keeps working; only the labels changed.
    val routes=listOf("Now","Twin","Patterns","Chat","You")
    val names=listOf("Today","Twin","Discover","Momo","You")
    val icons=listOf(R.drawable.nav_home to R.drawable.nav_home_fill,R.drawable.nav_patterns to R.drawable.nav_patterns_fill,
        R.drawable.nav_discover to R.drawable.nav_discover_fill,R.drawable.nav_ask to R.drawable.nav_ask_fill,R.drawable.nav_you to R.drawable.nav_you_fill)
    val pal=LocalFieldPalette.current
    Surface(color=pal.dock,shadowElevation=if(pal.light)8.dp else 0.dp) {
        Column { HorizontalDivider(); Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical=4.dp)) {
            routes.forEachIndexed { i,key ->
                val active=key==tab || key=="Now" && tab !in routes
                Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable{open(key)}.padding(vertical=6.dp).semantics{contentDescription=names[i]},horizontalAlignment=Alignment.CenterHorizontally) {
                    Icon(painterResource(if(active) icons[i].second else icons[i].first),null,Modifier.size(22.dp),tint=if(active)pal.ink else pal.faint)
                    Text(names[i],fontSize=11.sp,color=if(active)pal.ink else pal.faint,fontWeight=if(active)FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }}
    }
}

internal val metricNames=listOf("Pickups","Sleep","Steps")
private fun metricRows(metric:String,rows:List<Event>) = rows.filter { (metric!="Sleep" || it.end>it.start) && it.source==when(metric){"Sleep"->"sleep";"Steps"->"steps";else->"pickup"} }
private fun total(metric:String,rows:List<Event>):Int = if(metric=="Pickups") rows.size else if(metric=="Steps") rows.sumOf { it.value }.roundToInt() else (sleepMillis(rows)/MIN).toInt()
private fun formatted(metric:String,n:Int)=if(metric=="Steps"||metric=="Pickups") "%,d".format(n) else if(n<60) "${n}m" else "${n/60}h ${n%60}m"
private val shortDate=DateTimeFormatter.ofPattern("MMM d")

@Composable private fun Tile(title:String,subtitle:String,onClick:()->Unit) {
    Surface(onClick=onClick,shape=RoundedCornerShape(22.dp),color=MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) { Heading(title);Caption(subtitle) }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable internal fun OverviewPage(rows:List<Event>,prefs:SharedPreferences,demo:Boolean,week:Int,changeWeek:(Int)->Unit,open:(String)->Unit,settings:()->Unit) {
    val day=(if(demo && rows.isNotEmpty())date(rows.maxOf { it.end }) else LocalDate.now()).minusWeeks(week.toLong())
    val name=prefs.getString("profileName","").orEmpty().trim().substringBefore(' ')
    val context=androidx.compose.ui.platform.LocalContext.current
    val sync by JournalRefresh.state.collectAsState()
    androidx.compose.material3.pulltorefresh.PullToRefreshBox(isRefreshing=sync.running && !demo,onRefresh={if(!demo)JournalRefresh.request(context)}){
    Column(Modifier.verticalScroll(rememberScrollState()).padding(top=FieldSpace.xs),verticalArrangement=Arrangement.spacedBy(FieldSpace.xl)) {
        val goal=prefs.getString("goal","").orEmpty()
        val summary=rememberNormalSummary(rows,goal,demo)
        Column(verticalArrangement=Arrangement.spacedBy(FieldSpace.xs)){
            Text(day.plusWeeks(week.toLong()).format(DateTimeFormatter.ofPattern("EEEE, d MMMM")).uppercase(),style=FieldType.overline(),color=FieldColors.Faint)
            Text(if(name.isBlank())"Today" else "Hi, $name",style=FieldType.display(),color=FieldColors.Ink)
            Text(when(summary?.report?.state){
                DriftState.STEADY->"Your week looks like your usual."
                DriftState.WATCH->"A couple of things moved a little this week."
                DriftState.DRIFTING->"Some of your days have drifted from your usual."
                DriftState.LEARNING->"Fieldnote is still learning your usual."
                null->"Looking through your days…"
            },style=FieldType.body(),color=FieldColors.Muted)
        }
        // The goal, visible: it decides what Discover counts as a better day, what Momo suggests and which changes come first.
        if(goal.isNotBlank())Surface(onClick={open("Patterns")},shape=RoundedCornerShape(18.dp),color=Panel){
            Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){Text("YOUR GOAL",style=FieldType.overline(),color=FieldColors.Faint);Text(goal,fontWeight=FontWeight.SemiBold)}
                Text("What helps  →",color=Lilac,fontWeight=FontWeight.SemiBold)
            }
        }
        if(!demo)Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(FieldSpace.s)){
            FilterChip(selected=false,onClick={JournalRefresh.request(context)},enabled=!sync.running,label={Text(if(sync.running)"Syncing…" else "Sync now",style=FieldType.meta())},shape=FieldShapes.Pill,modifier=Modifier.heightIn(min=48.dp))
            if(sync.message.isNotBlank())Text(sync.message,style=FieldType.meta(),color=FieldColors.Faint)
        }
        if(summary!=null) WeekOverview(summary,open)
        ReplayHero(rows,replayDay(rows,demo)){open("Replay")}
        if(summary!=null) StatusCard(summary){open("Twin")}
        if(rows.isEmpty()) Tile("Connect a source","Your timeline starts with the first record.",settings)
        val reports=rememberHeartReports(rows,demo)
        val discovery=remember(summary,reports){discoveryOfTheDay(summary,reports)}
        if(prefs.getBoolean("showMomoNote",true)){
            val finding=remember(rows,goal){weeklyFinding(rows,goal)}
            Surface(onClick={open("Patterns")},shape=RoundedCornerShape(22.dp),color=LocalFieldPalette.current.feature,contentColor=LocalFieldPalette.current.onFeature){
                Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically){Momo(Modifier.size(36.dp),greet=true);Text("  Discovery of the day",fontWeight=FontWeight.SemiBold)}
                    Text(discovery?:finding?.title?:"I’ll look for connections as your history builds.",style=MaterialTheme.typography.titleLarge)
                    Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                        Text("See all discoveries  →")
                        Text("Ask Momo",Modifier.clip(RoundedCornerShape(12.dp)).clickable{open("Chat")}.padding(horizontal=8.dp),fontWeight=FontWeight.Bold)
                    }
                }
            }
        }
        Tile("Recent moments","Explore your recorded timeline"){open("Timeline")}
        Spacer(Modifier.height(12.dp))
    }}
}

@Composable internal fun MetricPage(metric:String,rows:List<Event>,demo:Boolean,week:Int,back:()->Unit) {
    val end=(if(demo && rows.isNotEmpty())date(rows.maxOf { it.end }) else LocalDate.now()).minusWeeks(week.toLong())
    var offset by rememberSaveable(metric){mutableIntStateOf(6)}
    val days=(0..6).map { end.minusDays((6-it).toLong()) }
    val records=metricRows(metric,rows).groupBy { date(it.end) }
    val values=days.map { records[it]?.let { events->total(metric,events) } }
    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(16.dp)){
        FieldBack(back);Text(metric,style=MaterialTheme.typography.headlineLarge);Caption("${days.first().format(shortDate)} – ${end.format(shortDate)}")
        Column(Modifier.background(Panel,RoundedCornerShape(22.dp)).padding(20.dp)){
            Caption("Daily average")
            val available=values.filterNotNull()
            Text(if(available.isEmpty())"—" else formatted(metric,available.average().roundToInt()),style=MaterialTheme.typography.displaySmall,color=Lilac)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.Bottom){
            days.forEachIndexed { i,d -> Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable { offset=i }.height(116.dp),verticalArrangement=Arrangement.Bottom,horizontalAlignment=Alignment.CenterHorizontally){
                val height=(values[i]?:0)*62f/(values.filterNotNull().maxOrNull()?:1).coerceAtLeast(1)
                Spacer(Modifier.width(16.dp).height(height.dp).background(if(offset==i)MaterialTheme.colorScheme.primary else FieldColors.Track,RoundedCornerShape(6.dp)))
                Caption(d.dayOfWeek.name.take(2));Text(d.dayOfMonth.toString())
            }}
        }
        }
        if(metric=="Sleep"){
            val night=records[days[offset]].orEmpty()
            val sorted=values.filterNotNull().sorted()
            if(sorted.size>=3){
                val median=(sorted[(sorted.size-1)/2]+sorted[sorted.size/2])/2
                Caption("Typical recorded night: "+formatted("Sleep",median)+" · "+sorted.size+" nights")
            }
            val pickups=rows.count { e-> e.source=="pickup" && night.any { e.start in it.start until it.end } }
            Caption(when {night.isEmpty()->"No sleep record. This night is excluded from the average."
                pickups>0->"$pickups phone unlocks during recorded sleep. The watch may have missed awake time."
                else->"No phone unlocks recorded during this sleep window."})
        }
        Heading("What else was happening?")
        val choices=(if(metric=="Steps") listOf("Travel time") else listOf("Arrival home"))+metricNames.filter{it!=metric}
        var other by rememberSaveable(metric){mutableStateOf(choices.first())}
        FieldChoice("Compare with",other,choices,{other=it})
        val dayRows=rows.filter {date(it.end)==days[offset]}
        val context=when(other){
            "Arrival home"->dayRows.firstOrNull{it.source in setOf("location","maps") && it.title in setOf("At Home","Home","Arrived home")}?.let{"Your recorded arrival home was at ${clock(it.start)}."}
            "Travel time"->dayRows.filter{it.source in setOf("location","maps") && it.end>it.start && it.title.contains("journey",true)}.takeIf{it.isNotEmpty()}?.let{"Recorded journeys lasted ${it.sumOf{e->e.end-e.start}/MIN} minutes."}
            else->metricRows(other,dayRows).takeIf{it.isNotEmpty()}?.let{"$other: ${formatted(other,total(other,it))}."}
        }
        Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(22.dp)).padding(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Caption(days[offset].format(shortDate))
            Text(listOfNotNull(values[offset]?.let{"$metric: ${formatted(metric,it)}."},context).joinToString(" ").ifEmpty{"No readings for this comparison."})
            if(context==null && values[offset]!=null)Caption("No ${other.lowercase()} reading for this day.")
        }
    }
}

@Composable internal fun PatternPage(rows:List<Event>,prefs:SharedPreferences,demo:Boolean,reportNested:(Boolean)->Unit,replay:()->Unit,open:(Long)->Unit){
    var goal by remember { mutableStateOf(prefs.getString("goal","").orEmpty()) }
    val finding=remember(rows,goal){weeklyFinding(rows,goal)}
    var detail by rememberSaveable(goal){mutableStateOf(false)}
    var saved by rememberSaveable(finding?.idea){mutableStateOf(prefs.getStringSet("savedIdeas",emptySet()).orEmpty().contains(finding?.idea))}
    SideEffect{reportNested(detail)}
    androidx.activity.compose.BackHandler(detail){detail=false}
    if(detail && finding!=null){
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(16.dp)){
            FieldBack{detail=false}
            Text(finding.title,style=MaterialTheme.typography.headlineLarge)
            Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(22.dp)).padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){Momo(Modifier.size(44.dp));Text("Why it matters")}
            Text(finding.comparison);Caption("Based on days with both sources. Weekly averages")
            }
            Heading("What Momo compared")
            var weekIndex by rememberSaveable(finding.title){mutableIntStateOf(finding.weeks.lastIndex)}
            val week=finding.weeks[weekIndex]
            FieldChoice("Evidence week",week.monday.format(shortDate),finding.weeks.map{it.monday.format(shortDate)},{v->weekIndex=finding.weeks.indexOfFirst{it.monday.format(shortDate)==v}})
            Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(22.dp)).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                val averages=listOf(week.high,week.low).map { group->group.map {it.second}.average() }
                averages.forEachIndexed { i,v->
                    Text((if(i==0)"Above usual" else "Other recorded days")+" · "+v.roundToInt()+" "+finding.unit)
                    Box(Modifier.fillMaxWidth((v/(averages.maxOrNull()?:1.0).coerceAtLeast(1.0)).toFloat().coerceIn(0f,1f)).height(6.dp).background(Lilac,RoundedCornerShape(4.dp)))
                }
                var records by rememberSaveable(weekIndex){mutableStateOf(false)}
                SettingRow("Daily records",if(records)"Hide" else "Show"){records=!records}
                if(records)(week.high+week.low).sortedBy{it.first.start}.forEach { (event,n)->SettingRow(date(event.end).format(shortDate),"${n.roundToInt()} ${finding.unit}"){open(event.id)} }
            }
            Text(finding.idea);FieldAction(if(saved)"Saved ✓" else "Save idea",{
                val ideas=prefs.getStringSet("savedIdeas",emptySet()).orEmpty().toMutableSet()
                if(saved)ideas.remove(finding.idea) else ideas.add(finding.idea)
                prefs.edit().putStringSet("savedIdeas",ideas).apply();saved=!saved
            },selected=saved)
        };return
    }
    val reports=rememberHeartReports(rows,demo)
    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        DiscoverBody(rows,prefs,demo,reports)
        Spacer(Modifier.height(12.dp))
    }
}

@Composable internal fun ProfilePage(prefs:SharedPreferences,reportNested:(Boolean)->Unit,settings:()->Unit){
    var section by rememberSaveable { mutableStateOf("You") }
    var name by rememberSaveable{mutableStateOf(prefs.getString("profileName","").orEmpty())}
    var goal by rememberSaveable{mutableStateOf(prefs.getString("goal","").orEmpty())}
    var ideas by remember { mutableStateOf(prefs.getStringSet("savedIdeas",emptySet()).orEmpty().toSet()) }
    SideEffect{reportNested(section!="You")}
    androidx.activity.compose.BackHandler(section!="You"){section="You"}
    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(16.dp)){
        if(section!="You") FieldBack{section="You"}
        Text(section,style=MaterialTheme.typography.headlineLarge)
        when(section){
            "You"->{
                Row(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(22.dp)).padding(12.dp),verticalAlignment=Alignment.CenterVertically){
                    Box(Modifier.size(52.dp).background(Lilac,RoundedCornerShape(18.dp)),contentAlignment=Alignment.Center){Text(name.take(1).uppercase().ifEmpty{"Y"},color=FieldColors.OnAccent,fontSize=22.sp)}
                    SettingRow(name.ifBlank{"Your profile"},"Edit"){section="Your profile"}
                }
                Column(Modifier.background(Panel,RoundedCornerShape(22.dp))){
                    SettingRow("Your goal",goal){section="Your goal"};HorizontalDivider()
                    SettingRow("Saved ideas",ideas.size.toString()){section="Saved ideas"};HorizontalDivider()
                    SettingRow("Theme",themeLabel()){section="Theme"};HorizontalDivider()
                    SettingRow("Settings",onClick=settings)
                }
            }
            "Your profile"->{
                var draft by rememberSaveable {mutableStateOf(name)}
                FieldInput("What should Momo call you?",draft){draft=it.take(40)}
                FieldAction("Save",{name=draft.trim();prefs.edit().putString("profileName",name).apply();section="You"})
            }
            "Your goal"->{
                Text("Choose what you’d like Momo to look for.",color=Muted)
                val options=listOf("Make more room for focus","Understand my tired days","Find time to move")
                var custom by rememberSaveable {mutableStateOf(false)}
                var draft by rememberSaveable {mutableStateOf(if(goal in options)"" else goal)}
                fun commit(value:String){goal=value;prefs.edit().putString("goal",value).apply();section="You"}
                Column(Modifier.background(Panel,RoundedCornerShape(22.dp))){
                    options.forEach {option->SettingRow(option,if(goal==option)"Selected" else ""){commit(option)};HorizontalDivider()}
                    SettingRow("In my own words"){custom=true}
                }
                if(custom){FieldInput("Your goal",draft){draft=it};FieldAction("Save goal",{commit(draft.trim())},enabled=draft.isNotBlank())}
                Caption("What your goal changes")
                Column(Modifier.background(Panel,RoundedCornerShape(22.dp)).padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    listOf("Today" to "Shows your goal at the top, with a link to what helps.",
                        "Discover" to "Decides what counts as a better day (fewer unlocks, more sleep or more steps) and builds your plan from it.",
                        "Momo" to "Talks about your goal first and aims its suggestions at it.",
                        "Twin" to "Lists the changes linked to your goal first. The drift alarm still watches everything.").forEach{(where,what)->
                        Row{Text(where,Modifier.width(76.dp),fontWeight=FontWeight.SemiBold);Text(what,color=Muted)}
                    }
                }
            }
            "Theme"->ThemePicker()
            else->{
                if(ideas.isEmpty())EmptyNote("A place for your ideas","Save a suggestion from Momo to find it here.")
                ideas.forEach { idea->Text(idea);FieldTextAction({ideas=ideas-idea;prefs.edit().putStringSet("savedIdeas",ideas).apply()}){Text("Remove")}}
            }
        }
    }
}

@Composable private fun HistoryCard(rows:List<Event>,end:LocalDate){
    var metric by rememberSaveable { mutableStateOf("Sleep") }
    var index by rememberSaveable(end.toString()) { mutableIntStateOf(6) }
    val days=(0..6).map { end.minusDays((6-it).toLong()) }
    val data=remember(metric,rows){metricRows(metric,rows).groupBy { date(it.end) }}
    val points=days.map { d->data[d]?.let { total(metric,it) } }
    val max=points.filterNotNull().maxOrNull()?.coerceAtLeast(1)?:1
    Surface(shape=RoundedCornerShape(22.dp),color=MaterialTheme.colorScheme.surfaceContainer){
        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                Heading("History")
                FieldChoice("",metric,metricNames,{metric=it},Modifier.width(140.dp))
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.Bottom){
                days.forEachIndexed { i,d->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable { index=i }.height(76.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Bottom){
                        val height=points[i]?.let { (it*40f/max).coerceAtLeast(2f) }?:1f
                        Spacer(Modifier.width(16.dp).height(height.dp).background(if(i==index)MaterialTheme.colorScheme.primary else FieldColors.Faint,RoundedCornerShape(5.dp)))
                        Caption(d.dayOfWeek.name.take(2))
                    }
                }
            }
            Text(days[index].format(shortDate)+" · "+(points[index]?.let { formatted(metric,it) }?:"No reading"))
            rows.lastOrNull { date(it.start)==days[index] && it.source in setOf("google","location") }?.let { e->
                Row(verticalAlignment=Alignment.CenterVertically){Momo(Modifier.size(32.dp));Caption(clock(e.start)+" · "+momentLabel(e))}
            }
        }
    }
}
