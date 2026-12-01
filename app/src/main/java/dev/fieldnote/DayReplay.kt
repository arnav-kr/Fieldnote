package dev.fieldnote

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToLong

internal data class DayWindow(val start: Long, val end: Long)

internal fun dayWindow(day: LocalDate, zone: ZoneId, now: Long): DayWindow {
    val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
    val tomorrow = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    return DayWindow(start, minOf(now, tomorrow - 1).coerceAtLeast(start))
}

private val lanes = listOf("Phone" to setOf("app","google"), "Places" to setOf("location","maps"),
    "Body" to setOf("heart","sleep","steps"))

internal fun readablePackage(pkg:String):String {
    val tail=pkg.split('.').lastOrNull {it.isNotBlank() && it.lowercase() !in setOf("android","app","mobile","client","release")} ?: return "Phone activity"
    if(tail in setOf("com","org","net"))return "Phone activity"
    return tail.replace('_',' ').replaceFirstChar {it.uppercase()}
}

internal fun momentLabel(event: Event): String = when {
    event.source=="app" && event.title=="An app" -> readablePackage(event.detail)
    event.source == "app" && event.title.matches(Regex("[a-z][a-z0-9_]*(\\.[a-zA-Z0-9_]+)+")) -> readablePackage(event.title)
    event.source == "location" && event.title == "Location fix" -> "Phone location"
    else -> event.title
}

internal fun observationSource(source: String) = when (source) {
    "heart", "sleep", "steps" -> "Health Connect"
    "app" -> "Phone activity"
    "location" -> "Phone location"
    "maps" -> "Google Maps history"
    "google" -> "Google My Activity"
    "note" -> "Your note"
    "decision" -> "Fieldnote check-in"
    "pattern" -> "Fieldnote finding"
    else -> "Your timeline"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DayReplay(rows: List<Event>, day: LocalDate, open: (Event) -> Unit, ask: (Event) -> Unit) {
    val window = dayWindow(day, ZoneId.systemDefault(), System.currentTimeMillis())
    val events = remember(rows, day) { rows.filter { it.end >= window.start && it.start <= window.end &&
        lanes.any { lane -> it.source in lane.second } }.sortedBy { it.start } }
    if (events.isEmpty()) { Caption("No moments recorded on this day."); return }
    var position by rememberSaveable(day.toString()) { mutableFloatStateOf(-1f) }
    val span = (window.end-window.start).coerceAtLeast(1)
    val fraction = if (position < 0) ((events.last().start-window.start).toFloat()/span).coerceIn(0f,1f) else position
    val time = window.start + (fraction.toDouble()*span).roundToLong()
    val colors = listOf(MaterialTheme.colorScheme.primary,MaterialTheme.colorScheme.tertiary,MaterialTheme.colorScheme.secondary)
    val rail = MaterialTheme.colorScheme.outlineVariant
    val cursor = MaterialTheme.colorScheme.onSurface
    val anchors = remember(events, day) { events.map { it.start.coerceAtLeast(window.start) }.distinct() }
    var playing by remember { mutableStateOf(false) }
    LaunchedEffect(playing) {
        if (playing) {
            if (position < 0 || position >= 1f) position = 0f
            while (position < 1f) {
                kotlinx.coroutines.delay(70)
                position = (position + .0015f).coerceAtMost(1f)
            }
            playing = false
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        JourneyScene(events,time,playing)

        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
            Text(clock(time),style=MaterialTheme.typography.headlineLarge)
            FilledIconButton({playing=!playing},Modifier.size(48.dp).semantics {contentDescription=if(playing)"Pause replay" else "Play replay"},shape=CircleShape){
                Text(if(playing)"Ⅱ" else "▶")
            }
        }
        lanes.forEachIndexed { index, (label, sources) ->
            val track = remember(events, sources) { events.filter { it.source in sources } }
            val current = track.lastOrNull { time in it.start-1000..it.end+1000 }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.width(62.dp))
                Canvas(Modifier.weight(1f).height(20.dp).semantics {
                    contentDescription = "$label: " + (current?.let(::momentLabel) ?: "No reading at this time")
                }) {
                    fun x(value: Long) = ((value-window.start).toDouble()/span).coerceIn(0.0,1.0).toFloat()*size.width
                    drawLine(rail,Offset(0f,center.y),Offset(size.width,center.y),1.dp.toPx())
                    track.forEach { e ->
                        drawLine(colors[index],Offset(x(e.start),center.y),Offset(x(e.end),center.y),5.dp.toPx())
                        drawCircle(colors[index],2.dp.toPx(),Offset(x(e.start),center.y))
                    }
                    drawLine(cursor,Offset(size.width*fraction,0f),Offset(size.width*fraction,size.height),2.dp.toPx())
                }
            }
            if (current != null) FieldTextAction(onClick = { open(current) }) {
                Text(if (current.source == "heart" || current.source == "steps") current.describe() else momentLabel(current))
            }
        }
        val anchorTick=FieldColors.Faint
        val sliderState=remember { SliderState(fraction) }
        SideEffect { sliderState.value=fraction }
        Slider(state = sliderState, onValueChange = { position = it },
            thumb={Box(Modifier.size(18.dp,30.dp).background(cursor,RoundedCornerShape(10.dp)))},
            track={Canvas(Modifier.fillMaxWidth().height(10.dp)){
                val radius=CornerRadius(5.dp.toPx())
                drawRoundRect(rail,cornerRadius=radius)
                drawRoundRect(colors.first(),size=Size(size.width*fraction,size.height),cornerRadius=radius)
                anchors.forEach { a->val x=(a-window.start).toFloat()/span*size.width
                    drawLine(anchorTick,Offset(x,0f),Offset(x,size.height),1.dp.toPx())
                }
            }},
            modifier = Modifier.semantics { contentDescription = "Time in your day" })
        Caption("Chapters")
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            events.filter { it.source in setOf("app","google","maps","location") }.distinctBy { it.start / (30 * MIN) }.forEach { e ->
                FieldTextAction({ position=((e.start-window.start).toFloat()/span).coerceIn(0f,1f) }) { Text(clock(e.start)+" · "+momentLabel(e)) }
            }
        }
        val previous = anchors.lastOrNull { it < time-1000 }
        val next = anchors.firstOrNull { it > time+1000 }
        Row {
            FieldTextAction(enabled = previous != null, onClick = { previous?.let { position = (it-window.start).toFloat()/span } }) { Text("Earlier") }
            FieldTextAction(enabled = next != null, onClick = { next?.let { position = (it-window.start).toFloat()/span } }) { Text("Later") }
        }
        val focus = events.lastOrNull { time in it.start-1000..it.end+1000 }
        if (focus != null) FieldTextAction(onClick = { ask(focus) }) { Text("Ask about this time") }
        else Caption("No reading at this time")
    }
}
