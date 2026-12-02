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
internal data class NormalSummary(
    val report: DriftReport,
    val contrast: GoalContrast?,
    val daysWithData: Int,
    val trends: List<LongTrend>? = null,
    /** Signals with some data but not enough days for a normal yet, with how many days they have. */
    val learning: List<Pair<Signal, Int>> = emptyList(),
    /** The 28 days behind this summary, oldest first, for charts. */
    val days: List<DaySignals> = emptyList(),
) {
    val checked get() = report.signals.map { it.signal }
}

internal fun normalSummary(events: List<Event>, goal: String, today: LocalDate, zone: ZoneId, read: Pair<Signal, Set<Signal>>? = null): NormalSummary {
    val days = dailySignals(events, dayRange(today.minusDays(27), today), zone)
    val (outcome, watch) = read ?: (outcomeFor(goal) to goalSignals(goal))
    val report = evaluateDrift(days, goal, watch)
    val ready = report.signals.map { it.signal }.toSet()
    val learning = Signal.entries.filter { it !in ready }.map { sig -> sig to days.count { it.values[sig] != null } }.filter { it.second > 0 }
    return NormalSummary(report, goalContrast(days, goal, outcome = outcome), days.count { it.values.isNotEmpty() }, learning = learning, days = days)
}

private val Steady: Color @Composable get() = LocalFieldPalette.current.steady
private val Watch: Color @Composable get() = LocalFieldPalette.current.watch
private val Drifting: Color @Composable get() = LocalFieldPalette.current.drift
private val Line: Color @Composable get() = LocalFieldPalette.current.track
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

/** One summary shared by Today, Twin and Discover, so switching tabs doesn't redo the maths. */
private object SummaryCache {
    private var key: Key? = null
    private var value: NormalSummary? = null
    @Synchronized fun get(k: Key): NormalSummary? = if (k == key) value else null
    @Synchronized fun put(k: Key, v: NormalSummary) { key = k; value = v }

    /**
     * The same rows list (by reference, not an identity hash that a new list can reuse), goal, mode and day. The day
     * matters: at 4 am a new day is complete and the summary must move on even if no new rows arrived.
     */
    class Key(val rows: List<Event>, val goal: String, val demo: Boolean, val day: LocalDate) {
        override fun equals(other: Any?) = other is Key && other.rows === rows && other.goal == goal && other.demo == demo && other.day == day
        override fun hashCode() = System.identityHashCode(rows) * 31 + goal.hashCode() + day.hashCode() + if (demo) 1 else 0
    }
}

/** Works out "Your normal" off the UI thread. Sample mode uses the stage data. */
@Composable
internal fun rememberNormalSummary(rows: List<Event>, goal: String, demo: Boolean): NormalSummary? {
    val c = LocalContext.current
    val zone = ZoneId.systemDefault()
    val today = if (demo) LocalDate.now().minusDays(1) else lastCompleteDay(System.currentTimeMillis(), zone)
    val key = SummaryCache.Key(rows, goal, demo, today)
    val summary by produceState(SummaryCache.get(key), rows, goal, demo, today) {
        fun build(read: Pair<Signal, Set<Signal>>?) =
            if (demo) {
                val long = dailySignals(longSampleEvents(today, zone), dayRange(today.minusDays(TREND_PAST_TO - 1L), today), zone)
                // The same sample days every other screen shows (SampleHistory.kt), so Today, Twin, Replay and the report agree.
                normalSummary(rows.ifEmpty { driftSampleEvents(today, zone) }, goal, today, zone, read).copy(trends = longTrends(long))
            } else normalSummary(rows, goal, today, zone, read) // the app loads 30 days: too short for the long check
        // Show the card straight away with the word-based goal reading; never wait on the AI for it.
        value = SummaryCache.get(key) ?: withContext(Dispatchers.Default) { build(null) }.also { SummaryCache.put(key, it) }
        // Then let the AI read the goal in the background (asked once per goal) and refresh if it changes anything.
        val read = withContext(Dispatchers.IO) { runCatching { readGoal(c, goal) }.getOrNull() }
        if (read != null && read != (outcomeFor(goal) to (goalSignals(goal) + outcomeFor(goal))))
            value = withContext(Dispatchers.Default) { build(read) }.also { SummaryCache.put(key, it) }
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
            DriftState.STEADY -> Triple(Steady, "Steady", if (s.learning.isEmpty()) "Your recent days look like your usual." else "So far, based on " + s.checked.joinToString { it.label.lowercase() } + ". Still learning the rest.")
            DriftState.WATCH -> Triple(Watch, "Watch this", r.moved.take(2).joinToString(" and ") { it.signal.label.lowercase() }.replaceFirstChar { it.uppercase() } + " moved a little.")
            DriftState.DRIFTING -> Triple(Drifting, "Drifting · ${r.daysInARow} days", r.moved.take(2).joinToString(" and ") { it.signal.label.lowercase() }.replaceFirstChar { it.uppercase() } + " moved away from your usual.")
        }
    Surface(onClick = open, shape = RoundedCornerShape(22.dp), color = Panel, modifier = Modifier.semantics { contentDescription = "Your normal: $label. Open Patterns" }) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Heading("Your normal")
                Text(label, Modifier.background(accent, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
                    color = FieldColors.OnStatus, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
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
                Heading("What moved")
                Text(label, Modifier.background(accent, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
                    color = FieldColors.OnStatus, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
            when (report.state) {
                DriftState.LEARNING ->
                    Text("Fieldnote is learning what a usual day looks like for you. ${s.daysWithData} of $MIN_BASELINE_DAYS days so far.", color = Muted)
                DriftState.STEADY -> Text("Your recent days look like your usual. Nothing has drifted.", color = Muted)
                else -> Unit
            }
            if (report.state != DriftState.LEARNING && s.learning.isNotEmpty()) {
                Caption("Checked: " + s.checked.joinToString { it.label.lowercase() })
                Caption("Still learning: " + s.learning.joinToString { (sig, n) -> "${sig.label.lowercase()} ($n of $MIN_BASELINE_DAYS days)" })
            }
            when (report.state) {
                DriftState.LEARNING, DriftState.STEADY -> Unit
                else -> {
                    Row(Modifier.fillMaxWidth()) { Spacer(Modifier.weight(1f)); Caption("Now  ·  Usual") }
                    report.moved.take(3).forEach { d ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(d.signal.label, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                            Text(showSignal(d.signal, d.value), color = accent)
                            Text("  ·  " + showSignal(d.signal, d.normal.mean), color = Muted)
                        }
                    }
                    Text(codeVerdict(report).text, color = Muted, style = MaterialTheme.typography.bodySmall)

                    HorizontalDivider(color = Line)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Momo(Modifier.size(28.dp)); Text("Momo", fontWeight = FontWeight.SemiBold, color = Lilac)
                    }
                    if (memory != null)
                        Text("Last time this happened (${java.time.Instant.ofEpochMilli(memory.when_).atZone(zone).toLocalDate().format(dayMonth)}), you said: “${memory.reply}”. Is it ${memory.tag.label.lowercase()} again?")
                    val done = answered
                    when {
                        done != null ->
                        {
                            Text("Got it: ${done.tag.label}. I’ll remember this for next time." + if (!done.byAi) " (understood without AI)" else "", color = Lilac)
                            if (done.sent.isNotBlank()) SentDetails(done.sent)
                        }
                        alreadyAnswered -> Text("You already told me about these days. Thanks.", color = Muted)
                        thinking -> Text("Reading your answer…", color = Muted)
                        else -> {
                            Text("Anything going on these days? Tell me in your own words, in any language.")
                            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("Exams", "Unwell", "Travel", "Nothing").forEach { quick ->
                                    AssistChip(onClick = { send(quick) }, label = { Text(quick, maxLines = 1, softWrap = false) })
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
        }
    }
}

/**
 * Momo's on-phone AI: shows nothing when an AI is already set up. Otherwise offers the download (Momo Lite),
 * shows progress, and lets a dropped download continue from where it stopped.
 * Used on the Patterns card and at the top of Ask Momo, so it can be found without sample mode.
 */
@Composable
internal fun MomoAiSetup(compact: Boolean = false) {
    val c = LocalContext.current
    val lite = ModelDownload.catalogue.first()
    var aiOn by remember { mutableStateOf(c.provider() != Provider.SUMMARY) }
    var state by remember { mutableStateOf("") }
    var percent by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            val p = c.prefs()
            val mine = p.getString("transferModel", "") == lite.sha
            state = if (mine) p.getString("transferState", "").orEmpty() else ""
            percent = if (mine) p.getInt("transferPercent", 0) else 0
            // Switch Momo to the phone model only after a download started here, never over a choice made in Settings.
            if (c.provider() == Provider.SUMMARY && p.getBoolean("momoAutoSwitch", false) && localModelFile(c).isFile && p.getString("installedModelName", "") == lite.name) {
                p.edit().putString("provider", Provider.DEVICE.name).putString("model", "").putBoolean("momoAutoSwitch", false).apply()
            }
            aiOn = c.provider() != Provider.SUMMARY
            kotlinx.coroutines.delay(1000)
        }
    }
    if (aiOn) return
    fun start() {
        c.prefs().edit().putBoolean("momoAutoSwitch", true).apply()
        ModelTransferService.command(c, lite.sha)
    }
    val body: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!compact) Heading("Turn on Momo's on-phone AI")
            Caption("Momo is matching words right now, not understanding them. Momo's on-phone AI (${lite.size / 1_000_000} MB) runs offline, and nothing leaves your phone. Use home Wi-Fi or mobile data.")
            when {
                state == "Downloading" -> Caption("Downloading · $percent%")
                state == "Ready" -> Caption("Ready. Switching Momo on…")
                state.isNotBlank() -> {
                    Caption("Paused at $percent%. It will continue from there.")
                    FieldTextAction({ start() }) { Text("Continue download") }
                }
                else -> FieldTextAction({ start() }) { Text("Download Momo's on-phone AI") }
            }
        }
    }
    if (compact) body() else Surface(shape = RoundedCornerShape(22.dp), color = Panel) { Box(Modifier.fillMaxWidth().padding(18.dp)) { body() } }
}

/** "See what was sent": the exact text an AI received, shown on demand. */
@Composable
internal fun SentDetails(sent: String) {
    var open by remember { mutableStateOf(false) }
    FieldTextAction({ open = !open }) { Text(if (open) "Hide what was sent" else "See what was sent") }
    if (open) Text(sent, style = MaterialTheme.typography.bodySmall, color = Muted, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
}
