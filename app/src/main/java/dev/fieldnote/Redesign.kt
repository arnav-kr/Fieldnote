package dev.fieldnote

import android.content.SharedPreferences
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/* One colour per kind of data. Status always gets a word and a symbol too, never colour alone. */
internal val SleepColor: Color @Composable get() = LocalFieldPalette.current.sleep
internal val MoveColor: Color @Composable get() = LocalFieldPalette.current.move
internal val PhoneColor: Color @Composable get() = LocalFieldPalette.current.phone
internal val HeartColor: Color @Composable get() = LocalFieldPalette.current.heart
private val SteadyC: Color @Composable get() = LocalFieldPalette.current.steady
private val WatchC: Color @Composable get() = LocalFieldPalette.current.watch
private val DriftC: Color @Composable get() = LocalFieldPalette.current.drift
private val Hairline: Color @Composable get() = LocalFieldPalette.current.track

/** The metric's colour in the current palette (bold and saturated in light mode). */
@Composable
internal fun metricColor(s: Signal): Color = when (s) {
    Signal.SLEEP, Signal.BEDTIME -> FieldColors.Sleep
    Signal.STEPS, Signal.LONGEST_SIT -> FieldColors.Move
    Signal.RESTING_HR -> FieldColors.Heart
    else -> FieldColors.Phone
}

@Composable internal fun colorFor(s: Signal) = when (s) {
    Signal.SLEEP, Signal.BEDTIME -> SleepColor
    Signal.STEPS, Signal.LONGEST_SIT -> MoveColor
    Signal.RESTING_HR -> HeartColor
    else -> PhoneColor
}

/** Lower-case name used inside sentences. */
internal fun spoken(s: Signal) = when (s) {
    Signal.SLEEP -> "sleep"; Signal.BEDTIME -> "bedtime"; Signal.STEPS -> "steps"; Signal.PHONE -> "phone time"
    Signal.PICKUPS -> "phone pickups"; Signal.LATE_PHONE -> "late-night phone"; Signal.LONGEST_SIT -> "sitting"
    Signal.RESTING_HR -> "resting heart rate"
}

/** Days in a row, ending on the last day with data, that this signal was off its normal. */
internal fun daysOff(days: List<DaySignals>, signal: Signal): Int {
    val last = days.indexOfLast { it.values.isNotEmpty() }
    var n = 0
    for (i in last downTo 0) { if ((deviation(days, i, signal) ?: 0.0) >= 1.0) n++ else break }
    return n
}

private fun joinSpoken(list: List<Signal>) = when (list.size) {
    0 -> ""; 1 -> spoken(list[0]); else -> list.dropLast(1).joinToString(", ") { spoken(it) } + " and " + spoken(list.last())
}

/* ---------------------------------------------------------------- shared pieces */

/** A 7-14 day line over a shaded "your normal" band. No legend: the band says what it is. */
@Composable
internal fun BandSparkline(values: List<Double?>, normal: Normal?, color: Color, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    Canvas(modifier) {
        val pts = values.withIndex().filter { it.value != null }
        if (pts.isEmpty()) return@Canvas
        val vals = pts.map { it.value!! } + listOfNotNull(normal?.let { it.mean - it.spread }, normal?.let { it.mean + it.spread })
        val pad = ((vals.max() - vals.min()).coerceAtLeast(1e-6)) * 0.2
        val lo = vals.min() - pad; val hi = vals.max() + pad
        fun y(v: Double) = (size.height * (1 - (v - lo) / (hi - lo))).toFloat()
        fun x(i: Int) = if (values.size <= 1) size.width / 2 else size.width * i / (values.size - 1f)
        normal?.let {
            val top = y(it.mean + it.spread); val bottom = y(it.mean - it.spread)
            drawRoundRect(color.copy(alpha = .18f), Offset(0f, top), Size(size.width, bottom - top), CornerRadius(6.dp.toPx()))
            val label = measurer.measure("your normal", TextStyle(color = color.copy(alpha = .75f), fontSize = 9.sp))
            drawText(label, topLeft = Offset(4.dp.toPx(), (bottom - label.size.height - 1.dp.toPx()).coerceIn(0f, size.height - label.size.height)))
        }
        val path = Path()
        pts.forEachIndexed { k, p -> if (k == 0) path.moveTo(x(p.index), y(p.value!!)) else path.lineTo(x(p.index), y(p.value!!)) }
        drawPath(path, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val last = pts.last()
        drawCircle(color, 4.5.dp.toPx(), Offset(x(last.index), y(last.value!!)))
    }
}

/** "The science · Sleep Regularity Index": opens four short sections. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScienceChip(sc: Science, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val name = sc.model.substringBefore(',').replaceFirstChar { it.uppercase() }
    Text("The science · $name", modifier.clip(RoundedCornerShape(50)).border(1.dp, Hairline, RoundedCornerShape(50))
        .clickable { open = true }.padding(horizontal = 12.dp, vertical = 6.dp).semantics { contentDescription = "The science behind this: $name" },
        style = MaterialTheme.typography.labelMedium, color = Muted)
    if (open) ModalBottomSheet(onDismissRequest = { open = false }, containerColor = FieldColors.Sheet) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(sc.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Caption(sc.model.replaceFirstChar { it.uppercase() })
            listOf("In plain words" to sc.plain, "What we measured" to sc.measured, "What studies found" to sc.found, "What this can't tell you" to sc.limits).forEach { (h, b) ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { Text(h, color = Lilac, style = MaterialTheme.typography.labelLarge); Text(b) }
            }
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${sc.evidence.label} evidence", Modifier.border(1.dp, Hairline, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
                Text("Not medical advice", Modifier.border(1.dp, Hairline, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium, color = Muted)
            }
        }
    }
}

@Composable
private fun InsightCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Surface(shape = RoundedCornerShape(22.dp), color = Panel, modifier = modifier) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }

/* ---------------------------------------------------------------- Today */

/** Big status word, the reason, and 14 dots where filled = a day off your normal. */
@Composable
internal fun StatusCard(s: NormalSummary, open: () -> Unit) {
    val r = s.report
    val moved = r.moved.map { it.signal }.take(2)
    val n = moved.maxOfOrNull { daysOff(s.days, it) }?.coerceAtLeast(1) ?: r.daysInARow
    val (word, symbol, color, reason) = when (r.state) {
        DriftState.LEARNING -> Quad("Learning", "…", Muted, "Getting to know you: day ${s.daysWithData.coerceAtMost(TWIN_READY_DAYS - 1)} of $TWIN_READY_DAYS.")
        DriftState.STEADY -> Quad("Steady", "✓", SteadyC, "You're right on your normal.")
        DriftState.WATCH -> Quad("Watch", "◐", WatchC, "${joinSpoken(moved).replaceFirstChar { it.uppercase() }} slipping. $n ${if (n == 1) "day" else "days"} off your normal.")
        DriftState.DRIFTING -> Quad("Drifting", "↗", DriftC, "Your ${joinSpoken(moved)} ${if (moved.size > 1) "have" else "has"} been off your normal for $n days.")
    }
    Surface(onClick = open, shape = RoundedCornerShape(26.dp), color = Panel, modifier = Modifier.semantics { contentDescription = "$word. $reason Open your twin" }) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Caption("Compared with your twin")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(40.dp).background(color, CircleShape), contentAlignment = Alignment.Center) { Text(symbol, color = FieldColors.OnStatus, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                Text(word, fontSize = 32.sp, fontWeight = FontWeight.Bold, color = color)
            }
            Text(reason, fontSize = 18.sp, lineHeight = 24.sp)
            // 14 dots, one per day; filled when that day was off your normal. Three in a row is what the twin looks for.
            val last = s.days.indexOfLast { it.values.isNotEmpty() }
            if (last >= 0) {
                val from = (last - 13).coerceAtLeast(0)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    for (i in from..last) {
                        val score = scoreDay(s.days, i)?.first
                        val m = Modifier.size(12.dp)
                        when {
                            score == null -> Box(m.padding(4.dp).background(Hairline, CircleShape))
                            score >= DRIFT_AT -> Box(m.background(DriftC, CircleShape))
                            score >= WATCH_AT -> Box(m.background(WatchC, CircleShape))
                            else -> Box(m.border(1.5.dp, Muted, CircleShape))
                        }
                    }
                }
                Caption("Last 14 days · filled = a day off your normal")
            }
        }
    }
}

/** A normal needs MIN_BASELINE_DAYS days, plus one more day to compare with it. */
private const val TWIN_READY_DAYS = MIN_BASELINE_DAYS + 1

private data class Quad(val a: String, val b: String, val c: Color, val d: String)

/** Full-width row: name and value on the left, the line over your normal band on the right. */
@Composable
internal fun SignalRow(s: NormalSummary, signal: Signal, label: String, onClick: (() -> Unit)?) {
    val last = s.days.indexOfLast { it.values.isNotEmpty() }
    val recent = if (last < 0) emptyList() else s.days.subList((last - 13).coerceAtLeast(0), last + 1)
    val values = recent.map { it.values[signal] }
    val latest = values.lastOrNull { it != null }
    val normal = s.report.signals.find { it.signal == signal }?.normal ?: if (last > 0) normalBefore(s.days, last, signal) else null
    val color = colorFor(signal)
    val inner: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().height(96.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(.45f)) {
                Caption(label)
                Text(latest?.let { showSignal(signal, it) } ?: "—", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = color)
                Caption(normal?.let { "usual " + showSignal(signal, it.mean) } ?: "learning")
            }
            BandSparkline(values, normal, color, Modifier.weight(.55f).fillMaxHeight())
        }
    }
    if (onClick != null) Surface(onClick = onClick, shape = RoundedCornerShape(20.dp), color = Panel) { inner() }
    else Surface(shape = RoundedCornerShape(20.dp), color = Panel) { inner() }
}

/* ---------------------------------------------------------------- Twin */

private val TwinAxes = listOf(Signal.SLEEP, Signal.BEDTIME, Signal.STEPS, Signal.LATE_PHONE, Signal.PICKUPS, Signal.RESTING_HR)
private fun axisName(s: Signal) = when (s) { Signal.LATE_PHONE -> "Late phone"; Signal.RESTING_HR -> "Heart"; else -> s.label }

/** Per axis: your recent value (last 3 days), your normal before them, and how far apart in usual spreads. */
internal data class TwinPoint(val signal: Signal, val recent: Double?, val normal: Normal?) {
    val z get() = if (recent == null || normal == null) 0.0 else ((recent - normal.mean) / normal.spread).coerceIn(-2.4, 2.4)
    val outside get() = recent != null && normal != null && kotlin.math.abs((recent - normal.mean) / normal.spread) >= 1.0
}

internal fun twinPoints(days: List<DaySignals>): List<TwinPoint> {
    val last = days.indexOfLast { it.values.isNotEmpty() }
    if (last < 0) return emptyList()
    val start = (last - 2).coerceAtLeast(0)
    return TwinAxes.map { sig ->
        val recent = (start..last).mapNotNull { days[it].values[sig] }.takeIf { it.isNotEmpty() }?.average()
        TwinPoint(sig, recent, normalBefore(days, start, sig))
    }
}

/** A perfect hexagon band = your twin (within one usual spread). The line = you, last 3 days. Out = more than usual. */
@Composable
internal fun TwinRadar(points: List<TwinPoint>, modifier: Modifier = Modifier) {
    val pal = LocalFieldPalette.current
    val measurer = rememberTextMeasurer()
    Canvas(modifier) {
        val c = Offset(size.width / 2, size.height / 2)
        val big = min(size.width, size.height) / 2 - 30.dp.toPx()
        fun at(i: Int, r: Float): Offset { val a = -PI / 2 + i * 2 * PI / points.size; return Offset(c.x + r * cos(a).toFloat(), c.y + r * sin(a).toFloat()) }
        fun radius(z: Double) = (big * (z + 2.5) / 5).toFloat()
        fun hex(r: Float) = Path().apply { points.indices.forEach { i -> val p = at(i, r); if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }; close() }
        drawPath(hex(big), pal.track, style = Stroke(1.dp.toPx()))
        points.indices.forEach { i -> drawLine(pal.track, c, at(i, big), 1.dp.toPx()) }
        // Your normal: one solid, regular shape. Recent days: a pink outline on top. Inward = less, outward = more.
        drawPath(hex(radius(0.0)), pal.steady.copy(alpha = .35f))
        drawPath(hex(radius(0.0)), pal.steady, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
        val you = Path().apply { points.forEachIndexed { i, p -> val o = at(i, radius(p.z)); if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }; close() }
        drawPath(you, pal.drift, style = Stroke(3.dp.toPx(), join = StrokeJoin.Round))
        points.forEachIndexed { i, p ->
            drawCircle(if (p.outside) pal.drift else pal.ink, 4.dp.toPx(), at(i, radius(p.z)))
            val style = TextStyle(color = if (p.outside) pal.ink else pal.muted, fontSize = 12.sp, fontWeight = if (p.outside) FontWeight.Bold else FontWeight.Normal)
            val text = measurer.measure(axisName(p.signal), style)
            val o = at(i, big + 16.dp.toPx())
            drawText(text, topLeft = Offset((o.x - text.size.width / 2).coerceIn(0f, size.width - text.size.width), o.y - text.size.height / 2))
        }
    }
}

@Composable
internal fun TwinPage(rows: List<Event>, prefs: SharedPreferences, demo: Boolean, rewind: () -> Unit) {
    val goal = prefs.getString("goal", "").orEmpty()
    val s = rememberNormalSummary(rows, goal, demo)
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Your twin", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        Text("Your twin is you on a normal week, learned from your last 14 days.", color = Muted)
        if (s == null) { Caption("Working out your normal…"); return@Column }
        if (s.report.state == DriftState.LEARNING) {
            EmptyNote("Getting to know you", "Day ${s.daysWithData.coerceAtMost(TWIN_READY_DAYS - 1)} of $TWIN_READY_DAYS. Your twin appears once there are $TWIN_READY_DAYS days of data.")
            return@Column
        }
        val points = remember(s) { twinPoints(s.days) }
        InsightCard {
            Heading("Your normal vs the last 3 days")
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).background(SteadyC, RoundedCornerShape(3.dp))); Text("  Your normal", style = MaterialTheme.typography.labelMedium, color = Muted)
                Spacer(Modifier.width(16.dp))
                Box(Modifier.width(16.dp).height(3.dp).background(DriftC)); Text("  Last 3 days", style = MaterialTheme.typography.labelMedium, color = Muted)
            }
            TwinRadar(points, Modifier.fillMaxWidth().height(290.dp).semantics {
                contentDescription = "Radar: " + points.joinToString { "${axisName(it.signal)} ${if (it.outside) "off" else "near"} your normal" }
            })
            Caption("Pink inside green = less than usual. Pink outside = more than usual. Bold = clearly off your normal.")
            ScienceChip(Sciences.TWIN)
        }
        HeartNormalCard(s, rows)
        DriftHistory(s, rewind)
        YourNormalCard(rows, goal, demo, rewind)
        Spacer(Modifier.height(12.dp))
    }
}

/** Resting heart rate against its own 14-day normal: the band, today's value, a sparkline and the drift flag. */
@Composable
internal fun HeartNormalCard(s: NormalSummary, rows: List<Event>) {
    val pal = LocalFieldPalette.current
    val since = s.days.firstOrNull()?.day?.let { dayWindow(it, java.time.ZoneId.systemDefault()).first } ?: 0L
    val readings = remember(rows, since) { rows.count { it.source == "heart" && it.start >= since } }
    val hb = remember(s, readings) { heartBaseline(s.days, readings) } ?: return
    val n = hb.normal; val now = hb.latest
    val off = now.above
    val tone = if (off) pal.drift else pal.steady
    val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM")
    InsightCard(Modifier.semantics { contentDescription = "Resting heart rate ${now.bpm.roundToInt()} bpm, normal ${(n.mean - n.spread).roundToInt()} to ${(n.mean + n.spread).roundToInt()}" }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Caption("Your heart's normal")
            Text(if (off) "Above normal · ${hb.daysAbove} ${if (hb.daysAbove == 1) "day" else "days"}" else "Within normal",
                Modifier.background(tone, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
                color = FieldColors.OnStatus, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text("${n.mean.roundToInt()}", fontSize = 40.sp, fontWeight = FontWeight.Bold)
            Text(" bpm resting", Modifier.padding(bottom = 7.dp), color = Muted)
        }
        Text("Your normal, learned from ${n.days} nights in the last $BASELINE_DAYS days. Usual band ${(n.mean - n.spread).roundToInt()}–${(n.mean + n.spread).roundToInt()} bpm.", color = Muted)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Last night (${now.day.plusDays(1).format(fmt)})", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            Text("${now.bpm.roundToInt()} bpm", color = tone, fontWeight = FontWeight.Bold)
            Text("  ·  " + (if (now.bpm >= n.mean) "+" else "−") + "${kotlin.math.abs(now.bpm - n.mean).roundToInt()} vs normal", color = Muted)
        }
        val pts = hb.series.takeLast(21)
        val measurer = rememberTextMeasurer()
        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
            val lo = minOf(pts.minOf { it.bpm }, pts.mapNotNull { it.low }.minOrNull() ?: 99.0) - 2
            val hi = maxOf(pts.maxOf { it.bpm }, pts.mapNotNull { it.high }.maxOrNull() ?: 0.0) + 2
            val bottom = size.height - 14.dp.toPx()
            fun x(i: Int) = if (pts.size == 1) size.width / 2 else i * size.width / (pts.size - 1)
            fun y(v: Double) = (bottom * (1 - (v - lo) / (hi - lo))).toFloat()
            // Each day's own normal band (it moves as the 14-day window moves), shaded.
            val band = Path()
            val banded = pts.indices.filter { pts[it].normal != null }
            if (banded.size > 1) {
                banded.forEachIndexed { k, i -> if (k == 0) band.moveTo(x(i), y(pts[i].high!!)) else band.lineTo(x(i), y(pts[i].high!!)) }
                banded.reversed().forEach { i -> band.lineTo(x(i), y(pts[i].low!!)) }
                band.close(); drawPath(band, pal.steady.copy(alpha = .18f))
            }
            val line = Path()
            pts.forEachIndexed { i, d -> if (i == 0) line.moveTo(x(i), y(d.bpm)) else line.lineTo(x(i), y(d.bpm)) }
            drawPath(line, pal.muted, style = Stroke(2.dp.toPx()))
            pts.forEachIndexed { i, d -> drawCircle(if (d.above) pal.drift else pal.steady, if (i == pts.lastIndex) 5.dp.toPx() else 3.dp.toPx(), Offset(x(i), y(d.bpm))) }
            val st = TextStyle(color = pal.muted, fontSize = 10.sp)
            drawText(measurer, pts.first().day.format(fmt), Offset(0f, size.height - 13.dp.toPx()), style = st)
            val end = measurer.measure(pts.last().day.format(fmt), st)
            drawText(end, topLeft = Offset(size.width - end.size.width, size.height - 13.dp.toPx()))
        }
        Caption("Green band = your normal for that night. Pink dots = above it. Lowest 30-min average while asleep, from ${hb.readings} heart readings in 28 days.")
        if (off && hb.daysAbove >= 2) Text("Your resting heart rate has sat above your normal for ${hb.daysAbove} nights. That alone is not a diagnosis; it often tracks stress, short sleep or getting ill. It is one of the signals behind your Twin's drift.", style = MaterialTheme.typography.bodySmall)
        ScienceChip(Sciences.RESTING_HR)
    }
}

/** Day by day, how far you were from your twin (the Bio360 drift score), so you can see when it started. */
@Composable
internal fun DriftHistory(s: NormalSummary, rewind: () -> Unit) {
    val pal = LocalFieldPalette.current
    val last = s.days.indexOfLast { it.values.isNotEmpty() }
    if (last < 0) return
    val from = (last - 20).coerceAtLeast(0)
    val scores = (from..last).map { scoreDay(s.days, it)?.first }
    val days = (from..last).map { s.days[it].day }
    var start = scores.size
    while (start > 0 && (scores[start - 1] ?: 0.0) >= WATCH_AT) start--
    val off = scores.size - start
    val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM")
    InsightCard {
        Caption("When did it start?")
        Text(if (off > 0) "You moved away from your twin on ${days[start].format(fmt)}, $off ${if (off == 1) "day" else "days"} ago"
             else "You've stayed close to your twin for the last ${scores.count { it != null }} days",
            fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)
        val measurer = rememberTextMeasurer()
        Canvas(Modifier.fillMaxWidth().height(130.dp)) {
            val top = 2.0
            fun y(v: Double) = (size.height - 16.dp.toPx()) * (1 - (v.coerceIn(0.0, top) / top)).toFloat()
            val gap = 3.dp.toPx(); val w = (size.width - gap * (scores.size - 1)) / scores.size
            listOf(WATCH_AT to "watch", DRIFT_AT to "drift").forEach { (t, label) ->
                drawLine(pal.track, Offset(0f, y(t)), Offset(size.width, y(t)), 1.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
                drawText(measurer, label, Offset(0f, y(t) - 14.dp.toPx()), style = TextStyle(color = pal.muted, fontSize = 10.sp))
            }
            scores.forEachIndexed { i, v ->
                val x = i * (w + gap)
                if (v == null) { drawRect(pal.track, Offset(x, y(0.0) - 2.dp.toPx()), Size(w, 2.dp.toPx())); return@forEachIndexed }
                val c = if (v >= DRIFT_AT) pal.drift else if (v >= WATCH_AT) pal.watch else pal.steady.copy(alpha = .55f)
                val h = (y(0.0) - y(v)).coerceAtLeast(3.dp.toPx())
                drawRoundRect(c, Offset(x, y(0.0) - h), Size(w, h), CornerRadius(3.dp.toPx()))
            }
            drawText(measurer, days.first().format(fmt), Offset(0f, size.height - 13.dp.toPx()), style = TextStyle(color = pal.muted, fontSize = 10.sp))
            val end = measurer.measure(days.last().format(fmt), TextStyle(color = pal.muted, fontSize = 10.sp))
            drawText(end, topLeft = Offset(size.width - end.size.width, size.height - 13.dp.toPx()))
        }
        Caption("Each bar is one day: how far it was from your normal, across all your signals.")
        if (off > 0) Text("▶  Replay those days", Modifier.clip(RoundedCornerShape(50)).background(Lilac).clickable { rewind() }.padding(horizontal = 16.dp, vertical = 8.dp),
            color = FieldColors.OnAccent, fontWeight = FontWeight.Bold)
    }
}

/* ---------------------------------------------------------------- Discover */

/** A concrete if-then plan for the signal that differed most between your best and worst days. */
internal fun ifThenFor(signal: Signal, lessIsBetter: Boolean): String = when (signal) {
    Signal.LATE_PHONE -> "If it's 11 pm and you're still on your phone, then it goes on the charger across the room."
    Signal.PHONE -> "If you open a social app after dinner, then set a 15-minute timer first."
    Signal.PICKUPS -> "If you pick up your phone without a reason, then put it face down for 10 minutes."
    Signal.BEDTIME -> "If it's 30 minutes before your usual bedtime, then lights down and phone away."
    Signal.STEPS -> "If you've been sitting for an hour, then walk for 5 minutes."
    Signal.LONGEST_SIT -> "If you've sat for 50 minutes, then stand up and stretch."
    Signal.SLEEP -> "If it's 10:30 pm, then start getting ready for bed."
    Signal.RESTING_HR -> if (lessIsBetter) "If you had a short night, then keep the next evening calm." else "If your heart rate is up, then take it easy today."
}

private fun outcomeName(s: Signal) = when (s) { Signal.SLEEP -> "sleep"; Signal.STEPS -> "most active"; Signal.RESTING_HR -> "calmest"; else -> "most focused" }

@Composable
internal fun GoalTipCard(s: NormalSummary) {
    val c = s.contrast ?: return
    val d = c.differences.firstOrNull() ?: return
    val higherOnBest = d.bestDays > d.worstDays
    val color = colorFor(d.signal)
    InsightCard {
        Caption("For your goal · your best vs worst days")
        Text("Your ${outcomeName(c.outcome)} days had ${if (higherOnBest) "more" else "less"} ${spoken(d.signal)}",
            fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)
        val max = maxOf(d.bestDays, d.worstDays).coerceAtLeast(1e-6)
        listOf("Best days" to d.bestDays, "Worst days" to d.worstDays).forEachIndexed { i, (name, v) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.width(88.dp), color = Muted, style = MaterialTheme.typography.labelLarge)
                Box(Modifier.weight(1f)) {
                    Box(Modifier.fillMaxWidth((v / max).toFloat().coerceIn(.04f, 1f)).height(18.dp).background(if (i == 0) color else color.copy(alpha = .4f), RoundedCornerShape(6.dp)))
                }
                Text(showSignal(d.signal, v), Modifier.padding(start = 10.dp).width(72.dp), fontWeight = FontWeight.Bold)
            }
        }
        Surface(shape = RoundedCornerShape(16.dp), color = FieldColors.AccentSoft) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Try this plan", color = Lilac, style = MaterialTheme.typography.labelLarge)
                Text(ifThenFor(d.signal, !higherOnBest), fontSize = 17.sp)
            }
        }
        ScienceChip(Sciences.IF_THEN)
    }
}

@Composable
internal fun BedtimeCard(s: NormalSummary) {
    val pal = LocalFieldPalette.current
    val nights = s.days.takeLast(14).mapNotNull { it.values[Signal.BEDTIME] }
    val spread = bedtimeSpread(s.days) ?: return
    val mean = nights.average()
    InsightCard {
        Caption("Bedtime consistency")
        Text(if (spread < 30) "Your bedtime is steady, within about ${spanText(spread)} most nights"
             else "Your bedtime moves around by about ${spanText(spread)}", fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)
        // One dot per night on a clock line; the band is your usual window.
        val lo = (nights.min() - 30).coerceAtMost(mean - spread - 15); val hi = (nights.max() + 30).coerceAtLeast(mean + spread + 15)
        Canvas(Modifier.fillMaxWidth().height(36.dp)) {
            fun x(v: Double) = (size.width * (v - lo) / (hi - lo)).toFloat()
            val cy = size.height / 2
            drawLine(pal.track, Offset(0f, cy), Offset(size.width, cy), 1.dp.toPx())
            drawRoundRect(pal.sleep.copy(alpha = .18f), Offset(x(mean - spread.coerceAtLeast(15.0)), cy - 12.dp.toPx()),
                Size(x(mean + spread.coerceAtLeast(15.0)) - x(mean - spread.coerceAtLeast(15.0)), 24.dp.toPx()), CornerRadius(8.dp.toPx()))
            nights.forEach { drawCircle(pal.sleep, 5.dp.toPx(), Offset(x(it), cy)) }
        }
        Row(Modifier.fillMaxWidth()) { Caption(showSignal(Signal.BEDTIME, lo)); Spacer(Modifier.weight(1f)); Caption("usual " + showSignal(Signal.BEDTIME, mean)); Spacer(Modifier.weight(1f)); Caption(showSignal(Signal.BEDTIME, hi)) }
        Caption("Last ${nights.size} nights")
        ScienceChip(Sciences.REGULARITY)
    }
}

@Composable
internal fun HeartAppsCard(reports: org.json.JSONArray) {
    val items = (0 until reports.length()).map { reports.getJSONObject(it) }
        .map { it.getString("app") to it.getDouble("mean_difference_bpm") }.sortedByDescending { it.second }.take(4)
    if (items.isEmpty()) return
    val top = items.first()
    InsightCard {
        Caption("Heart rate during apps")
        Text(if (top.second >= 1) "Your heart beats ${top.second.roundToInt()} bpm faster during ${top.first} than other apps" else "No app clearly raises your heart rate",
            fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)
        val max = items.maxOf { it.second }.coerceAtLeast(1.0)
        items.forEach { (app, bpm) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(app, Modifier.width(96.dp), color = Muted, maxLines = 1, style = MaterialTheme.typography.labelLarge)
                Box(Modifier.weight(1f)) {
                    Box(Modifier.fillMaxWidth((bpm.coerceAtLeast(0.0) / max).toFloat().coerceIn(.04f, 1f)).height(16.dp).background(HeartColor.copy(alpha = if (app == top.first) 1f else .5f), RoundedCornerShape(6.dp)))
                }
                Text((if (bpm >= 0) "+" else "") + bpm.roundToInt() + " bpm", Modifier.padding(start = 10.dp).width(64.dp), fontWeight = FontWeight.Bold)
            }
        }
        Caption("Compared with other apps at the same time of day, while sitting still. Could still be something else.")
        ScienceChip(Sciences.HEART_APPS)
    }
}

/** Shared by Today's "Discovery of the day": the single most interesting thing, in one line. */
internal fun discoveryOfTheDay(s: NormalSummary?, reports: org.json.JSONArray): String? {
    val top = (0 until reports.length()).map { reports.getJSONObject(it) }.maxByOrNull { it.getDouble("mean_difference_bpm") }
    if (top != null && top.getDouble("mean_difference_bpm") >= 3) return "Your heart beats ${top.getDouble("mean_difference_bpm").roundToInt()} bpm faster during ${top.getString("app")} than other apps."
    val c = s?.contrast ?: return null
    val d = c.differences.firstOrNull() ?: return null
    return "Your ${outcomeName(c.outcome)} days had ${if (d.bestDays > d.worstDays) "more" else "less"} ${spoken(d.signal)}: ${showSignal(d.signal, d.bestDays)} vs ${showSignal(d.signal, d.worstDays)}."
}

/* ---------------------------------------------------------------- Today: overview and Replay */

private data class WeekStat(val signal: Signal, val label: String, val value: Double, val usual: Double?)

/** This week's averages against the 14 days before it. Numbers first; no charts. */
@Composable
internal fun WeekOverview(s: NormalSummary, open: (String) -> Unit) {
    val last = s.days.indexOfLast { it.values.isNotEmpty() }
    if (last < 0) return
    val from = (last - 6).coerceAtLeast(0)
    val stats = listOf(Signal.SLEEP to "Sleep", Signal.STEPS to "Steps a day", Signal.PHONE to "Phone a day", Signal.RESTING_HR to "Resting heart").mapNotNull { (sig, label) ->
        val v = (from..last).mapNotNull { s.days[it].values[sig] }.takeIf { it.isNotEmpty() }?.average() ?: return@mapNotNull null
        WeekStat(sig, label, v, normalBefore(s.days, from, sig)?.mean)
    }
    if (stats.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(FieldSpace.m)) {
        SectionHeader("This week", "vs your usual")
        stats.chunked(2).forEach { pair ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(FieldSpace.m)) {
                pair.forEach { st ->
                    val target = when (st.signal) { Signal.SLEEP -> "Sleep"; Signal.STEPS -> "Steps"; else -> null }
                    val tint = metricColor(st.signal)
                    val week = (from..last).map { s.days[it].values[st.signal] }
                    val body: @Composable () -> Unit = {
                        Column(Modifier.fillMaxWidth().padding(FieldSpace.l), verticalArrangement = Arrangement.spacedBy(FieldSpace.s)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(8.dp).background(tint, CircleShape))
                                Spacer(Modifier.width(FieldSpace.s))
                                Text(st.label, style = FieldType.meta(), color = FieldColors.Muted, maxLines = 1)
                            }
                            Text(showSignal(st.signal, st.value).let { if (st.signal == Signal.PHONE) spanText(st.value) else it },
                                style = if (LocalFieldPalette.current.light) FieldType.number().copy(fontSize = 32.sp, fontWeight = FontWeight.ExtraBold) else FieldType.number(),
                                color = if (LocalFieldPalette.current.light) tint else FieldColors.Ink, maxLines = 1)
                            MiniBars(week, tint, Modifier.fillMaxWidth().height(26.dp))
                            val (text, tone) = changeText(st)
                            FieldPill(text, tone)
                        }
                    }
                    val m = Modifier.weight(1f).fillMaxHeight().fieldCard()
                    val said = changeText(st).first
                    if (target != null) Surface(onClick = { open(target) }, modifier = m.semantics { contentDescription = "${st.label}: $said. Open details" }, shape = FieldShapes.Tile, color = FieldColors.Surface) { body() }
                    else Surface(modifier = m, shape = FieldShapes.Tile, color = FieldColors.Surface) { body() }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** "▼ 1.1 h", "▲ 18%" or "about usual", coloured by whether the change is the worse direction for that signal. */
@Composable private fun changeText(st: WeekStat): Pair<String, Color> {
    val usual = st.usual ?: return "learning" to Muted
    val diff = st.value - usual
    val small = when (st.signal) { Signal.SLEEP -> kotlin.math.abs(diff) < 0.25; Signal.RESTING_HR -> kotlin.math.abs(diff) < 1.5; else -> kotlin.math.abs(diff) < usual * 0.07 }
    if (small) return "about usual" to Muted
    val arrow = if (diff > 0) "▲" else "▼"
    val amount = when (st.signal) {
        Signal.SLEEP -> spanText(kotlin.math.abs(diff) * 60)
        Signal.RESTING_HR -> "${kotlin.math.abs(diff).roundToInt()} bpm"
        else -> "${(kotlin.math.abs(diff) / usual * 100).roundToInt()}%"
    }
    val worse = if (st.signal.worseWhenHigher) diff > 0 else diff < 0
    return "$arrow $amount" to (if (worse) DriftC else SteadyC)
}

/**
 * The day Replay shows, the same on the Today card and the Replay page: the 4 am to 4 am day that holds the latest
 * record (just after midnight, or before anything synced this morning, that is still yesterday).
 */
internal fun replayDay(rows: List<Event>, today: java.time.LocalDate, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): java.time.LocalDate =
    rows.filter { dayOf(it.start, zone) <= today }.maxOfOrNull { it.start }?.let { dayOf(it, zone) } ?: today

@Composable
internal fun replayDay(rows: List<Event>, demo: Boolean): java.time.LocalDate =
    remember(rows, demo) {
        // Sample mode replays yesterday: a whole day, home → college → gym → home, whatever time the demo runs.
        if (demo && rows.isNotEmpty()) dayOf(System.currentTimeMillis(), java.time.ZoneId.systemDefault()).minusDays(1)
        else replayDay(rows, java.time.LocalDate.now())
    }

/** Heart rate during apps, matched off the UI thread: it walks every heart, step and app record of the month. */
@Composable
internal fun rememberHeartReports(rows: List<Event>, demo: Boolean): org.json.JSONArray {
    val reports by produceState(org.json.JSONArray(), rows, demo) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            matchedResponses((if (demo) appHeartSampleEvents(java.time.LocalDate.now().minusDays(1), java.time.ZoneId.systemDefault()) else rows).sortedBy { it.start }, "")
        }
    }
    return reports
}

/** The Replay invitation: the whole day as one strip (sleep, phone, moving), heart rate drawn on top. */
@Composable
internal fun ReplayHero(rows: List<Event>, shownDay: java.time.LocalDate, open: () -> Unit) {
    val zone = java.time.ZoneId.systemDefault()
    val w = remember(shownDay) { dayWindow(shownDay, zone) }
    val dayRows = remember(rows, shownDay) { rows.filter { it.end >= w.first && it.start <= w.last } }
    val hearts = dayRows.filter { it.source == "heart" }.sortedBy { it.start }
    val places = dayRows.filter { it.source in setOf("location", "maps") }.map { it.title }.distinct().size
    val apps = dayRows.count { it.source == "app" }
    val pal = LocalFieldPalette.current
    val heroShape = RoundedCornerShape(28.dp)
    val onHero = pal.onHero
    val soft = onHero.copy(alpha = .78f)
    Surface(onClick = open, shape = heroShape, color = Color.Transparent,
        modifier = (if (pal.light) Modifier.shadow(18.dp, heroShape, ambientColor = Color(0x555b2cff), spotColor = Color(0x665b2cff))
            else Modifier.border(1.dp, Lilac.copy(alpha = .35f), heroShape)).semantics { contentDescription = "Replay your day" }) {
        Column(Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Brush.linearGradient(pal.hero), heroShape).padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("REPLAY", color = if (pal.light) onHero else FieldColors.Lilac, style = FieldType.overline())
                Spacer(Modifier.weight(1f)); Text(shownDay.format(java.time.format.DateTimeFormatter.ofPattern("EEE, d MMM")), style = FieldType.meta(), color = soft)
            }
            Text("Watch your day back", style = FieldType.cardTitle().copy(fontSize = if (pal.light) 30.sp else 24.sp, lineHeight = if (pal.light) 34.sp else 30.sp, fontWeight = FontWeight.ExtraBold), color = onHero)
            Text("Places, phone, steps and heart rate together, minute by minute.", style = FieldType.body(), color = soft)
            val span = (w.last - w.first).toFloat()
            Canvas(Modifier.fillMaxWidth().height(70.dp)) {
                val track = size.height * .62f
                val top = size.height - track
                drawRoundRect(if (pal.light) Color.White.copy(alpha = .16f) else pal.track.copy(alpha = .6f), Offset(0f, top), Size(size.width, track), CornerRadius(8.dp.toPx()))
                fun x(t: Long) = (size.width * ((t - w.first).coerceIn(0, w.last - w.first) / span))
                dayRows.forEach { e ->
                    val color = when {
                        e.source == "sleep" -> pal.sleep
                        e.source == "app" -> pal.phone
                        e.source == "steps" && e.value > 40 -> pal.move
                        e.source in setOf("location", "maps") && e.end > e.start -> pal.move.copy(alpha = .6f)
                        else -> null
                    } ?: return@forEach
                    val x0 = x(e.start); val x1 = maxOf(x(e.end), x0 + 2.dp.toPx())
                    drawRect(color, Offset(x0, top + 4.dp.toPx()), Size(x1 - x0, track - 8.dp.toPx()))
                }
                if (hearts.isNotEmpty()) {
                    val lo = hearts.minOf { it.value } - 5; val hi = hearts.maxOf { it.value } + 5
                    fun at(h: Event) = Offset(x(h.start), (size.height * .55f * (1 - (h.value - lo) / (hi - lo))).toFloat() + 2.dp.toPx())
                    hearts.zipWithNext().forEach { (a, b) -> if (b.start - a.start <= 30 * MIN) drawLine(pal.heart, at(a), at(b), 1.8.dp.toPx()) }
                    hearts.forEach { drawCircle(pal.heart, 2.5.dp.toPx(), at(it)) }
                }
            }
            Row(Modifier.fillMaxWidth()) { listOf("4 am", "10 am", "4 pm", "10 pm", "4 am").forEachIndexed { i, t -> Text(t, style = FieldType.meta(), color = soft); if (i < 4) Spacer(Modifier.weight(1f)) } }
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                listOf(SleepColor to "Sleep", PhoneColor to "Phone", MoveColor to "Moving", HeartColor to "Heart").forEach { (c, n) ->
                    Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(8.dp).background(c, CircleShape)); Text(" $n", style = MaterialTheme.typography.labelMedium, color = soft) }
                }
            }
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(FieldSpace.s), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOfNotNull(if (apps > 0) "$apps app sessions" to PhoneColor else null, if (places > 0) "$places places" to MoveColor else null,
                    if (hearts.isNotEmpty()) "${hearts.size} heart readings" to HeartColor else null).forEach { (t, col) -> FieldPill(t, if (pal.light) onHero else col) }
            }
            if (pal.light) FieldPrimaryButton("Play your day", open, Modifier.fillMaxWidth(), play = true, container = Color.White, content = Color(0xff4b1fd6))
            else FieldPrimaryButton("Play your day", open, Modifier.fillMaxWidth(), play = true)
        }
    }
}
