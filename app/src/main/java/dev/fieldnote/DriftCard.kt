package dev.fieldnote

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything the "Your normal" card needs, worked out away from the UI thread. */
internal data class NormalSummary(val report: DriftReport, val contrast: GoalContrast?, val daysWithData: Int)

internal fun normalSummary(events: List<Event>, goal: String, today: LocalDate, zone: ZoneId, read: Pair<Signal, Set<Signal>>? = null): NormalSummary {
    val days = dailySignals(events, dayRange(today.minusDays(27), today), zone)
    val (outcome, watch) = read ?: (outcomeFor(goal) to goalSignals(goal))
    return NormalSummary(evaluateDrift(days, goal, watch), goalContrast(days, goal, outcome = outcome), days.count { it.values.isNotEmpty() })
}

private val Steady = Color(0xff88dcba)
private val Watch = Color(0xffffcd90)
private val Drifting = Color(0xffffa2cd)
private val Line = Color(0xff2c2c30)
private val dayMonth = DateTimeFormatter.ofPattern("MMM d")

/** A value in the person's own terms: hours, clock time, steps, minutes or bpm. */
internal fun showSignal(signal: Signal, v: Double): String =
    when (signal) {
        Signal.SLEEP -> "%.1f h".format(v)
        Signal.BEDTIME -> {
            val minutes = (18 * 60 + v.toInt()) % (24 * 60)
            val h = minutes / 60
            "%d:%02d %s".format(if (h % 12 == 0) 12 else h % 12, minutes % 60, if (h < 12) "am" else "pm")
        }
        Signal.STEPS -> "%,d".format(v.toInt())
        Signal.PICKUPS -> "${v.toInt()}"
        Signal.RESTING_HR -> "${v.toInt()} bpm"
        else -> "${v.toInt()} min"
    }

/** Stage data: an earlier answer, so the "last time" memory can be shown. Never written to the journal. */
private fun demoMemory(today: LocalDate, zone: ZoneId): Event {
    val w = dayWindow(today.minusDays(24), zone)
    return contextEvent(w.first, w.last, LifeTag.EXAMS_OR_WORK, "mid-sem exams, studying till 2", listOf(Signal.SLEEP, Signal.LATE_PHONE))
}

/** Home card: Learning / Steady / Watch this / Drifting, what moved, what the numbers suggest, and Momo's question. */
@Composable
internal fun YourNormalCard(rows: List<Event>, goal: String, demo: Boolean, rewind: () -> Unit) {
    val c = LocalContext.current
    val zone = ZoneId.systemDefault()
    val scope = rememberCoroutineScope()
    val today = if (demo) LocalDate.now().minusDays(1) else LocalDate.now()
    val summary by produceState<NormalSummary?>(null, rows, goal, demo) {
        value = withContext(Dispatchers.Default) {
            val read = runCatching { withContext(Dispatchers.IO) { readGoal(c, goal) } }.getOrNull()
            if (demo) normalSummary(driftSampleEvents(today, zone), goal, today, zone, read)
            else normalSummary(rows, goal, today, zone, read)
        }
    }
    val s = summary ?: return
    val report = s.report
    val (accent, label) =
        when (report.state) {
            DriftState.LEARNING -> Muted to "Learning your normal"
            DriftState.STEADY -> Steady to "Steady"
            DriftState.WATCH -> Watch to "Watch this"
            DriftState.DRIFTING -> Drifting to "Drifting · ${report.daysInARow} days"
        }
    val moved = report.moved.map { it.signal }
    val driftStart = dayWindow(report.day.minusDays((report.daysInARow - 1).coerceAtLeast(0).toLong()), zone).first
    val driftEnd = dayWindow(report.day, zone).last
    var answered by remember(report.day, report.state) { mutableStateOf<TaggedReply?>(null) }
    var thinking by remember { mutableStateOf(false) }
    var reply by remember { mutableStateOf("") }
    val pastAnswers = if (demo) listOf(demoMemory(today, zone)) else rows.filter { it.source == "context" }
    val alreadyAnswered = !demo && pastAnswers.any { it.end >= driftStart && it.start <= driftEnd }
    val memory = rememberedContext(pastAnswers, moved, driftStart)

    fun send(text: String) {
        if (text.isBlank() || thinking) return
        thinking = true
        scope.launch {
            val tagged = withContext(Dispatchers.IO) { tagReply(c, text, moved) }
            if (!demo) withContext(Dispatchers.IO) { Journal.get(c).add(contextEvent(driftStart, driftEnd, tagged.tag, text, moved)) }
            answered = tagged
            thinking = false
        }
    }

    Surface(shape = RoundedCornerShape(22.dp), color = Panel, modifier = Modifier.semantics { contentDescription = "Your normal: $label" }) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Heading("Your normal")
                Text(label, Modifier.background(accent, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
                    color = Color(0xff161619), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
            when (report.state) {
                DriftState.LEARNING ->
                    Text("Fieldnote is learning what a usual day looks like for you. ${s.daysWithData} of $MIN_BASELINE_DAYS days so far.", color = Muted)
                DriftState.STEADY -> Text("Your recent days look like your usual. Nothing has drifted.", color = Muted)
                else -> {
                    Row(Modifier.fillMaxWidth()) { Caption("What moved"); Spacer(Modifier.weight(1f)); Caption("Now  ·  Usual") }
                    report.moved.take(3).forEach { d ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(d.signal.label, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                            Text(showSignal(d.signal, d.value), color = accent)
                            Text("  ·  " + showSignal(d.signal, d.normal.mean), color = Muted)
                        }
                    }
                    Text(codeVerdict(report).text, color = Muted, style = MaterialTheme.typography.bodySmall)
                    FieldTextAction(rewind) { Text("Rewind those days") }

                    HorizontalDivider(color = Line)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Momo(Modifier.size(28.dp)); Text("Momo", fontWeight = FontWeight.SemiBold, color = Lilac)
                    }
                    if (memory != null)
                        Text("Last time this happened (${java.time.Instant.ofEpochMilli(memory.when_).atZone(zone).toLocalDate().format(dayMonth)}), you said: “${memory.reply}”. Is it ${memory.tag.label.lowercase()} again?")
                    val done = answered
                    when {
                        done != null ->
                            Text("Got it: ${done.tag.label}. I’ll remember this for next time." + if (!done.byAi) " (understood without AI)" else "", color = Lilac)
                        alreadyAnswered -> Text("You already told me about these days. Thanks.", color = Muted)
                        thinking -> Text("Reading your answer…", color = Muted)
                        else -> {
                            Text("Anything going on these days? Tell me in your own words, in any language.")
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("Exams", "Unwell", "Travel", "Nothing").forEach { quick ->
                                    AssistChip(onClick = { send(quick) }, label = { Text(quick) })
                                }
                            }
                            OutlinedTextField(reply, { reply = it }, Modifier.fillMaxWidth(), placeholder = { Text("e.g. exams ho rahe hain") }, singleLine = true)
                            FieldTextAction({ send(reply) }, enabled = reply.isNotBlank()) { Text("Tell Momo") }
                        }
                    }
                }
            }
            val tip = s.contrast?.differences?.firstOrNull()
            if (tip != null) {
                HorizontalDivider(color = Line)
                Caption("For your goal: your best vs worst days")
                Text("${tip.signal.label}: ${showSignal(tip.signal, tip.bestDays)} on your best days, ${showSignal(tip.signal, tip.worstDays)} on your worst.")
            }
        }
    }
}
