package dev.fieldnote

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Everything the "Your normal" card needs, worked out away from the UI thread. */
internal data class NormalSummary(val report: DriftReport, val contrast: GoalContrast?, val daysWithData: Int)

internal fun normalSummary(events: List<Event>, goal: String, today: LocalDate, zone: ZoneId): NormalSummary {
    val days = dailySignals(events, dayRange(today.minusDays(27), today), zone)
    return NormalSummary(evaluateDrift(days, goal), goalContrast(days, goal), days.count { it.values.isNotEmpty() })
}

private val Steady = Color(0xff88dcba)
private val Watch = Color(0xffffcd90)
private val Drifting = Color(0xffffa2cd)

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

/** Home card: Learning / Steady / Watch this / Drifting, what moved, and the goal tip. */
@Composable
internal fun YourNormalCard(rows: List<Event>, goal: String, demo: Boolean, rewind: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val summary by produceState<NormalSummary?>(null, rows, goal, demo) {
        value = withContext(Dispatchers.Default) {
            if (demo) {
                // Stage data: three ordinary weeks, then an exam-week drift ending yesterday.
                val yesterday = LocalDate.now().minusDays(1)
                normalSummary(driftSampleEvents(yesterday, zone), goal, yesterday, zone)
            } else normalSummary(rows, goal, LocalDate.now(), zone)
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
                    Row(Modifier.fillMaxWidth()) {
                        Caption("What moved"); Spacer(Modifier.weight(1f)); Caption("Now  ·  Usual")
                    }
                    report.moved.take(3).forEach { d ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(d.signal.label, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                            Text(showSignal(d.signal, d.value), color = accent)
                            Text("  ·  " + showSignal(d.signal, d.normal.mean), color = Muted)
                        }
                    }
                    Text(driftTemplate(report), color = Muted, style = MaterialTheme.typography.bodySmall)
                    FieldTextAction(rewind) { Text("Rewind those days") }
                }
            }
            val tip = s.contrast?.differences?.firstOrNull()
            if (tip != null) {
                HorizontalDivider(color = Color(0xff2c2c30))
                Caption("For your goal: your best vs worst days")
                Text("${tip.signal.label}: ${showSignal(tip.signal, tip.bestDays)} on your best days, ${showSignal(tip.signal, tip.worstDays)} on your worst.")
            }
        }
    }
}
