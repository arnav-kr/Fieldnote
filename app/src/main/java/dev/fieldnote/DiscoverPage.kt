package dev.fieldnote

import android.content.SharedPreferences
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val Helps: Color @Composable get() = LocalFieldPalette.current.good
private val Hurts: Color @Composable get() = LocalFieldPalette.current.watch
private val Line2: Color @Composable get() = LocalFieldPalette.current.track

/** Everything Discover shows, worked out off the UI thread. */
internal data class DiscoverData(
    val goal: Goal,
    val levers: List<Lever>,
    val gateways: List<Gateway>,
    val nextDay: NextDay?,
    val byHour: DoubleArray?,
    val week: Double?,
    val usual: Double?,
)

@Composable
private fun rememberDiscover(rows: List<Event>, goal: Goal, demo: Boolean): DiscoverData? {
    val data by produceState<DiscoverData?>(null, rows, goal, demo) {
        value = withContext(Dispatchers.Default) {
            val zone = ZoneId.systemDefault()
            val today = if (demo) LocalDate.now().minusDays(1) else lastCompleteDay(System.currentTimeMillis(), zone)
            val events = if (demo) discoverSampleEvents(today, zone) else rows
            val days = dailySignals(events, dayRange(today.minusDays(27), today), zone)
            val values = days.indices.map { goalValue(goal, events, days, it, zone) }
            val last = values.indexOfLast { it != null }
            val week = if (last < 0) null else values.subList((last - 6).coerceAtLeast(0), last + 1).filterNotNull().takeIf { it.isNotEmpty() }?.average()
            val usual = if (last < 7) null else values.subList(0, (last - 6).coerceAtLeast(0)).filterNotNull().takeIf { it.size >= 5 }?.average()
            DiscoverData(goal, goalLevers(goal, events, days, zone).take(4), gatewayApps(events, zone), nextDayCost(days), pickupsByHour(events, zone), week, usual)
        }
    }
    return data
}

@Composable
internal fun DiscoverBody(rows: List<Event>, prefs: SharedPreferences, demo: Boolean, reports: org.json.JSONArray) {
    var goalText by remember { mutableStateOf(prefs.getString("goal", "").orEmpty()) }
    val custom = remember(goalText) { prefs.customGoal() }
    val goal = goalOf(goalText)
    val chips = goalChips(custom)
    // The selected chip: the exact goal text, or the preset with the same meaning for older saved goals.
    val selected = chips.firstOrNull { it.second == goalText.trim() }?.second
        ?: chips.take(3).firstOrNull { goalOf(it.second) == goal }?.second
    Text("Discover", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
    Text(if (isCustomGoal(goalText)) "What goes with your better days for “${goalText.trim()}”." else "What goes with your better days, found in your own data.", color = Muted)
    // Goal chips instead of a dropdown: one tap to switch. The person's own goal is the fourth chip.
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        chips.forEach { (label, text) ->
            val on = text == selected
            Text(label,
                Modifier.clip(RoundedCornerShape(50)).background(if (on) Lilac else Panel).clickable { goalText = text; prefs.saveGoal(text) }
                    .heightIn(min = 40.dp).padding(horizontal = 18.dp, vertical = 9.dp),
                color = if (on) FieldColors.OnAccent else Ink, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
        }
    }
    if (isCustomGoal(goalText)) Caption(customGoalNote(goalText))
    val d = rememberDiscover(rows, goal, demo)
    if (d == null) { Caption("Looking through your days…"); return }
    GoalHeader(d, goalText)
    if (d.levers.isNotEmpty()) LeverChart(d)
    PlanCard(d, prefs)
    val cards = buildList<@Composable () -> Unit> {
        add { GatewayCard(d.gateways) }
        add { NextDayCard(d.nextDay) }
        add { CalmHoursCard(d.byHour) }
    }.let { if (goal == Goal.FOCUS) listOf(it[2], it[1], it[0]) else if (goal == Goal.MOVE) listOf(it[1], it[2], it[0]) else it }
    cards.forEach { it() }
    HeartAppsCard(reports)
    if (d.levers.isEmpty() && d.gateways.isEmpty() && d.nextDay == null && d.byHour == null)
        EmptyNote("Discoveries take a few weeks", "Each finding needs at least 3 days with a habit and 3 without. Keep Fieldnote running and they'll appear here.")
}

@Composable
private fun GoalHeader(d: DiscoverData, goalText: String = "") {
    val week = d.week ?: return
    val (big, unit) = when (d.goal) {
        Goal.FOCUS -> "${week.roundToInt()}" to "unlocks a day"
        Goal.SLEEP -> "%.1f h".format(week) to "sleep a night"
        Goal.MOVE -> "%,d".format(week.toInt()) to "steps a day"
    }
    Surface(shape = RoundedCornerShape(22.dp), color = Panel) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Caption(if (isCustomGoal(goalText)) "Your goal: ${shortGoal(goalText.trim())}" else "Your goal this week")
            Row(verticalAlignment = Alignment.Bottom) {
                Text(big, fontSize = 40.sp, fontWeight = FontWeight.Bold, color = Lilac)
                Text("  $unit", Modifier.padding(bottom = 8.dp), color = Muted)
            }
            d.usual?.let { u ->
                val better = if (d.goal.higherIsBetter) week > u else week < u
                val same = abs(week - u) / u < 0.05
                Text(if (same) "About your usual" else (if (better) "Better than your usual of " else "Your usual is ") + when (d.goal) {
                    Goal.FOCUS -> "${u.roundToInt()}"; Goal.SLEEP -> "%.1f h".format(u); Goal.MOVE -> "%,d".format(u.toInt()) },
                    color = if (same) Muted else if (better) Helps else Hurts)
            }
        }
    }
}

/** Help-vs-hurt bars around a centre line; "seen on x of y days" under each. */
@Composable
private fun LeverChart(d: DiscoverData) {
    val pal = LocalFieldPalette.current
    Surface(shape = RoundedCornerShape(22.dp), color = Panel) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("What goes with your better days", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Caption("Your days with each habit vs without it. Patterns, not proof.")
            val max = d.levers.maxOf { it.relative }.coerceAtLeast(1e-6)
            d.levers.forEach { l ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(l.name, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Canvas(Modifier.weight(1f).height(18.dp)) {
                            val mid = size.width / 2
                            drawLine(pal.track, Offset(mid, 0f), Offset(mid, size.height), 2.dp.toPx())
                            val w = (mid - 4.dp.toPx()) * (l.relative / max).toFloat()
                            val x = if (l.helps) mid + 2.dp.toPx() else mid - 2.dp.toPx() - w
                            drawRoundRect(if (l.helps) pal.good else pal.watch, Offset(x, 2.dp.toPx()), Size(w, size.height - 4.dp.toPx()), CornerRadius(5.dp.toPx()))
                        }
                        Text(l.amount, Modifier.padding(start = 10.dp).width(128.dp), color = if (l.helps) Helps else Hurts, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                    }
                    Caption("Seen on ${l.agreeDays} of ${l.withDays} days with it")
                }
            }
            Row { Caption("◀ goes with worse days"); Spacer(Modifier.weight(1f)); Caption("goes with better days ▶") }
        }
    }
}

private fun planFor(l: Lever?, gateway: String?): Pair<String, String> = when {
    l == null -> "it's 11 pm" to "my phone goes on the charger across the room"
    l.name.startsWith("Phone after 11") -> "it's 11 pm and I open ${gateway ?: "my phone"}" to "I put it on the charger across the room"
    l.name.startsWith("Social apps") -> "I wake up" to "social apps stay closed until after breakfast"
    l.name.startsWith("A short night") -> "I slept under 6 h" to "my phone stays in another room for my first study block"
    l.name.startsWith("Walking") -> "I finish breakfast" to "I walk for 10 minutes before opening my phone"
    else -> "it's 11 pm" to "my phone goes on the charger across the room"
}

/** IF → THEN, built from the strongest habit, with a 5-day try. */
@Composable
private fun PlanCard(d: DiscoverData, prefs: SharedPreferences) {
    val lever = d.levers.firstOrNull()
    val gateway = d.gateways.firstOrNull { it.longNights * 2 > it.nights }?.app
    val (cue, action) = planFor(lever, gateway)
    val key = "plan:$cue→$action"
    var started by remember(key) { mutableStateOf(prefs.getLong(key, 0L)) }
    Surface(shape = RoundedCornerShape(22.dp), color = Panel) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Your plan", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Caption(if (lever != null) "From your strongest pattern: ${lever.name.lowercase()}" else "A starting plan")
            Row(Modifier.fillMaxWidth().background(FieldColors.SurfaceHigh, RoundedCornerShape(16.dp)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("IF", Modifier.width(52.dp), color = Muted, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(cue, fontSize = 17.sp)
            }
            Text("↓", Modifier.fillMaxWidth().padding(start = 18.dp), color = Lilac, fontSize = 18.sp)
            Row(Modifier.fillMaxWidth().background(FieldColors.AccentSoft, RoundedCornerShape(16.dp)).border(1.dp, Lilac.copy(alpha = .5f), RoundedCornerShape(16.dp)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("THEN", Modifier.width(52.dp), color = Lilac, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(action, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
            if (started == 0L) {
                Text("Try it for 5 days", Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Lilac).clickable {
                    started = System.currentTimeMillis(); prefs.edit().putLong(key, started).apply()
                }.padding(vertical = 12.dp), color = FieldColors.OnAccent, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            } else {
                val done = ((System.currentTimeMillis() - started) / (24 * 60 * MIN)).toInt().coerceIn(0, 5)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(5) { i -> Box(Modifier.size(14.dp).then(if (i < done + 1) Modifier.background(Lilac, CircleShape) else Modifier.border(1.5.dp, Muted, CircleShape))) }
                    Caption(if (done >= 5) "5 days done. See how it went on Today." else "Day ${done + 1} of 5. Momo will compare before and after.")
                }
            }
            ScienceChip(Sciences.IF_THEN)
        }
    }
}

@Composable
private fun FindingCard(kicker: String, headline: String, science: Science?, content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(22.dp), color = Panel) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Caption(kicker)
            Text(headline, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)
            content()
            if (science != null) ScienceChip(science)
        }
    }
}

/** The app that opens your long nights, vs the ones that don't. */
@Composable
private fun GatewayCard(list: List<Gateway>) {
    val top = list.firstOrNull { it.longNights * 2 > it.nights } ?: return
    FindingCard("The app that starts your long nights",
        "When your night starts with ${top.app}, you're still on your phone 45+ min later ${top.longNights} times out of ${top.nights}", Sciences.LATE_APPS) {
        list.take(4).forEach { g ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(g.app, Modifier.width(96.dp), color = Muted, maxLines = 1, style = MaterialTheme.typography.labelLarge)
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    repeat(g.nights.coerceAtMost(12)) { i -> Box(Modifier.weight(1f).height(16.dp).background(if (i < g.longNights) Hurts else Line2, RoundedCornerShape(3.dp))) }
                    repeat((12 - g.nights).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
                }
                Text("${g.medianMinutes} min", Modifier.padding(start = 10.dp).width(56.dp), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
            }
        }
        Caption("Each block is one late night that app opened. Orange = it ran past 45 min. Right: a typical night's length.")
    }
}

/** What a night under 6 h costs the next day. */
@Composable
private fun NextDayCard(n: NextDay?) {
    n ?: return
    val p = n.pickupsChange; val st = n.stepsChange
    if ((p == null || abs(p) < 10) && (st == null || abs(st) < 5)) return
    val parts = listOfNotNull(p?.takeIf { abs(it) >= 10 }?.let { "pick up your phone ${abs(it).roundToInt()}% ${if (it > 0) "more" else "less"}" },
        st?.takeIf { abs(it) >= 5 }?.let { "walk ${abs(it).roundToInt()}% ${if (it < 0) "less" else "more"}" })
    FindingCard("What a short night does to your next day", "After nights under 6 h, you " + parts.joinToString(" and ") + " the next day", Sciences.NEXT_DAY) {
        listOfNotNull(p?.let { "Phone unlocks" to it }, st?.let { "Steps" to it }).forEach { (name, v) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.width(110.dp), color = Muted, style = MaterialTheme.typography.labelLarge)
                Box(Modifier.weight(1f)) {
                    Row(Modifier.fillMaxWidth()) {
                        Box(Modifier.weight(1f).height(14.dp).background(Line2, RoundedCornerShape(4.dp)))
                    }
                    val bad = if (name == "Steps") v < 0 else v > 0
                    Box(Modifier.fillMaxWidth((abs(v) / 50).toFloat().coerceIn(.05f, 1f)).height(14.dp).background(if (bad) Hurts else Helps, RoundedCornerShape(4.dp)))
                }
                Text((if (v > 0) "+" else "−") + "${abs(v).roundToInt()}%", Modifier.padding(start = 10.dp).width(56.dp), fontWeight = FontWeight.Bold)
            }
        }
        Caption("Compared with the day after your other nights. Based on ${n.shortNights} short nights.")
    }
}

/** Unlocks per hour across the day, with your calmest 2 hours marked. */
@Composable
private fun CalmHoursCard(byHour: DoubleArray?) {
    val pal = LocalFieldPalette.current
    byHour ?: return
    val (best, worst) = calmestHours(byHour)
    FindingCard("Your calmest hours", "Your phone is quietest ${hourText(best.first)}–${hourText(best.first + 2)}: ${best.second.roundToInt()} unlocks an hour, vs ${worst.second.roundToInt()} at ${hourText(worst.first)}–${hourText(worst.first + 2)}", Sciences.CALM_HOURS) {
        val hours = (7..23).toList()
        val max = hours.maxOf { byHour[it] }.coerceAtLeast(1.0)
        Canvas(Modifier.fillMaxWidth().height(90.dp)) {
            val gap = 3.dp.toPx(); val w = (size.width - gap * (hours.size - 1)) / hours.size
            hours.forEachIndexed { i, h ->
                val v = byHour[h]; val bh = (size.height * (v / max)).toFloat().coerceAtLeast(3.dp.toPx())
                val c = if (h == best.first || h == best.first + 1) pal.good else if (h == worst.first || h == worst.first + 1) pal.watch else pal.track
                drawRoundRect(c, Offset(i * (w + gap), size.height - bh), Size(w, bh), CornerRadius(3.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth()) { listOf("7 am", "12 pm", "6 pm", "11 pm").forEachIndexed { i, t -> Caption(t); if (i < 3) Spacer(Modifier.weight(1f)) } }
        Text("Put your hardest work in your calm hours.", color = Lilac)
    }
}
