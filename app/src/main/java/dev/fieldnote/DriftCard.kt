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
internal data class NormalSummary(val report: DriftReport, val contrast: GoalContrast?, val daysWithData: Int, val trends: List<LongTrend>? = null)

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

/** Works out "Your normal" off the UI thread. Sample mode uses the stage data. */
@Composable
internal fun rememberNormalSummary(rows: List<Event>, goal: String, demo: Boolean): NormalSummary? {
    val c = LocalContext.current
    val zone = ZoneId.systemDefault()
    val today = if (demo) LocalDate.now().minusDays(1) else lastCompleteDay(System.currentTimeMillis(), zone)
    val summary by produceState<NormalSummary?>(null, rows, goal, demo) {
        value = withContext(Dispatchers.Default) {
            val read = runCatching { withContext(Dispatchers.IO) { readGoal(c, goal) } }.getOrNull()
            if (demo) {
                val long = dailySignals(longSampleEvents(today, zone), dayRange(today.minusDays(TREND_PAST_TO - 1L), today), zone)
                normalSummary(driftSampleEvents(today, zone), goal, today, zone, read).copy(trends = longTrends(long))
            } else normalSummary(rows, goal, today, zone, read) // the app loads 30 days: too short for the long check
        }
    }
    return summary
}

/** Home: one short insight line. The full card lives on the Patterns tab. */
@Composable
internal fun NormalInsight(rows: List<Event>, goal: String, demo: Boolean, open: () -> Unit) {
    val s = rememberNormalSummary(rows, goal, demo) ?: return
    val r = s.report
    val (accent, label, line) =
        when (r.state) {
            DriftState.LEARNING -> Triple(Muted, "Learning your normal", "${s.daysWithData} of $MIN_BASELINE_DAYS days so far.")
            DriftState.STEADY -> Triple(Steady, "Steady", "Your recent days look like your usual.")
            DriftState.WATCH -> Triple(Watch, "Watch this", r.moved.take(2).joinToString(" and ") { it.signal.label.lowercase() }.replaceFirstChar { it.uppercase() } + " moved a little.")
            DriftState.DRIFTING -> Triple(Drifting, "Drifting · ${r.daysInARow} days", r.moved.take(2).joinToString(" and ") { it.signal.label.lowercase() }.replaceFirstChar { it.uppercase() } + " moved away from your usual.")
        }
    Surface(onClick = open, shape = RoundedCornerShape(22.dp), color = Panel, modifier = Modifier.semantics { contentDescription = "Your normal: $label. Open Patterns" }) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Heading("Your normal")
                Text(label, Modifier.background(accent, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
                    color = Color(0xff161619), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
            Text(line, color = Muted)
            Text("See why  →", color = Lilac)
        }
    }
}

/** Patterns tab: Learning / Steady / Watch this / Drifting, what moved, what the numbers suggest, and Momo's question. */
@Composable
internal fun YourNormalCard(rows: List<Event>, goal: String, demo: Boolean, rewind: () -> Unit) {
    val c = LocalContext.current
    val zone = ZoneId.systemDefault()
    val scope = rememberCoroutineScope()
    val today = if (demo) LocalDate.now().minusDays(1) else LocalDate.now()
    val s = rememberNormalSummary(rows, goal, demo) ?: return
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
    // On-phone AI status: Momo understands words with a model on this phone, or falls back to word matching.
    var aiOn by remember { mutableStateOf(c.provider() != Provider.SUMMARY) }
    var transfer by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            val p = c.prefs()
            val lite = ModelDownload.catalogue.first()
            val state = p.getString("transferState", "").orEmpty()
            transfer = if (p.getString("transferModel", "") == lite.sha && state.isNotBlank() && state != "Ready") "$state · ${p.getInt("transferPercent", 0)}%" else ""
            // Switch Momo to the phone model only after a download started from this card, never over a choice made in Settings.
            if (!aiOn && p.getBoolean("momoAutoSwitch", false) && localModelFile(c).isFile && p.getString("installedModelName", "") == lite.name) {
                p.edit().putString("provider", Provider.DEVICE.name).putString("model", "").putBoolean("momoAutoSwitch", false).apply()
            }
            aiOn = c.provider() != Provider.SUMMARY
            kotlinx.coroutines.delay(1000)
        }
    }
    val pastAnswers = if (demo) listOf(demoMemory(today, zone)) else rows.filter { it.source == "context" }
    val alreadyAnswered = !demo && pastAnswers.any { it.end >= driftStart && it.start <= driftEnd }
    val memory = rememberedContext(pastAnswers, moved, driftStart)

    fun send(text: String) {
        if (text.isBlank() || thinking) return
        thinking = true
        scope.launch {
            try {
                val tagged = withContext(Dispatchers.IO) { tagReply(c, text, moved) }
                if (!demo) withContext(Dispatchers.IO) { runCatching { Journal.get(c).add(contextEvent(driftStart, driftEnd, tagged.tag, text, moved)) } }
                answered = tagged
            } finally {
                thinking = false
            }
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
                    if (!aiOn) {
                        Caption("Momo is matching words right now, not understanding them. Get Momo's on-phone AI (${ModelDownload.catalogue.first().size / 1_000_000} MB, use Wi-Fi). It runs offline and nothing leaves your phone.")
                        if (transfer.isNotBlank()) Caption(transfer)
                        else FieldTextAction({ c.prefs().edit().putBoolean("momoAutoSwitch", true).apply(); ModelTransferService.command(c, ModelDownload.catalogue.first().sha) }) { Text("Download Momo's on-phone AI") }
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
            HorizontalDivider(color = Line)
            Caption("Long-term check · monthly")
            when {
                s.trends == null -> Text("Starts after about 6 months of data. It compares this month with you 4 to 6 months ago, so slow changes the daily check absorbs still get noticed.", color = Muted, style = MaterialTheme.typography.bodySmall)
                s.trends.isEmpty() -> Text("No slow changes compared with 4 to 6 months ago.", color = Muted)
                else -> s.trends.forEach { Text(trendText(it), color = Watch) }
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
