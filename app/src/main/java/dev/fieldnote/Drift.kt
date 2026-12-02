package dev.fieldnote

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/*
 * "Your normal" and drift detection, after Bio360 (Karnati, Mukherjee, Dasiga, IEEE ICHI 2026).
 *
 * 1. dailySignals: the timeline becomes one row of numbers per day.
 * 2. evaluateDrift: each number is compared with the person's own 14-day normal (Bio360 baseline-relative
 *    deviation), kept only when it lasts (persistence), and combined into one drift score. The goal does NOT
 *    change the alarm; it only sorts what is shown and aims Momo's suggestion
 *    (Bio360 Event Confidence Score).
 * 3. goalContrast: for the goal's outcome signal, compares the best and worst days to find what differs.
 *
 * Everything here is plain, testable code. The AI only explains the result (see Momo, later).
 */

/** worseWhenHigher: true if a higher value is worse for the person. floor: smallest spread allowed. */
enum class Signal(val label: String, val unit: String, val worseWhenHigher: Boolean, val floor: Double) {
    SLEEP("Sleep", "h", false, 0.25),
    BEDTIME("Bedtime", "min after 6 pm", true, 15.0),
    STEPS("Steps", "steps", false, 500.0),
    PHONE("Phone time", "min", true, 10.0),
    PICKUPS("Pickups", "pickups", true, 5.0),
    LATE_PHONE("Late-night phone", "min", true, 5.0),
    LONGEST_SIT("Longest sitting stretch", "min", true, 15.0),
    RESTING_HR("Resting heart rate", "bpm", true, 1.0),
}

/** One day runs from 4 am to 4 am, so late-night use and that night's sleep belong to the evening before. */
data class DaySignals(val day: LocalDate, val values: Map<Signal, Double>)

const val DAY_STARTS_AT_HOUR = 4L
private const val HOUR = 60 * MIN

fun dayWindow(day: LocalDate, zone: ZoneId): LongRange {
    val start = day.atStartOfDay(zone).toInstant().toEpochMilli() + DAY_STARTS_AT_HOUR * HOUR
    return start until start + DAY
}

/** The day (4 am to 4 am) that contains this moment. */
fun dayOf(time: Long, zone: ZoneId): LocalDate =
    Instant.ofEpochMilli(time - DAY_STARTS_AT_HOUR * HOUR).atZone(zone).toLocalDate()

/**
 * The newest day that is over (4 am to 4 am). Today is still running: its steps are partial, its sitting stretch
 * runs into hours that have not happened yet, and its night's sleep is not recorded, so it must not be judged.
 */
fun lastCompleteDay(now: Long, zone: ZoneId): LocalDate = dayOf(now, zone).minusDays(1)

private fun overlap(aStart: Long, aEnd: Long, bStart: Long, bEnd: Long) = max(0L, min(aEnd, bEnd) - max(aStart, bStart))

/** Merges overlapping intervals so sleep reported by two apps is not counted twice. */
private fun merged(intervals: List<Pair<Long, Long>>): List<Pair<Long, Long>> {
    val out = mutableListOf<Pair<Long, Long>>()
    for ((s, e) in intervals.sortedBy { it.first }) {
        val last = out.lastOrNull()
        if (last != null && s <= last.second) out[out.size - 1] = last.first to max(last.second, e) else out += s to e
    }
    return out
}

/** Step 1: one row of numbers per day. A signal is missing (not zero) when its source has no data that day. */
fun dailySignals(events: List<Event>, days: List<LocalDate>, zone: ZoneId): List<DaySignals> =
    days.map { day ->
        val w = dayWindow(day, zone)
        val values = mutableMapOf<Signal, Double>()

        // Sleep: sessions that START in this day's window (the night after the day), merged across apps.
        val sleeps = merged(events.filter { it.source == "sleep" && it.end > it.start && it.start in w }.map { it.start to it.end })
        if (sleeps.isNotEmpty()) {
            values[Signal.SLEEP] = sleeps.sumOf { it.second - it.first } / HOUR.toDouble()
            val main = sleeps.maxBy { it.second - it.first }
            values[Signal.BEDTIME] = (main.first - (w.first + 14 * HOUR)) / MIN.toDouble() // minutes after 6 pm
        }

        val steps = events.filter { it.source == "steps" && it.end in w }
        if (steps.isNotEmpty()) values[Signal.STEPS] = steps.sumOf { it.value }

        val apps = events.filter { it.source == "app" && it.end > w.first && it.start < w.last }
        if (apps.isNotEmpty()) {
            values[Signal.PHONE] = apps.sumOf { overlap(it.start, it.end, w.first, w.last + 1) } / MIN.toDouble()
            val lateStart = w.first + 19 * HOUR // 11 pm
            values[Signal.LATE_PHONE] = apps.sumOf { overlap(it.start, it.end, lateStart, w.last + 1) } / MIN.toDouble()
        }

        val pickups = events.filter { it.source == "pickup" && it.start in w }
        if (pickups.isNotEmpty()) values[Signal.PICKUPS] = pickups.size.toDouble()

        // Longest sitting stretch between 8 am and 10 pm: longest gap between moments of movement.
        if (steps.isNotEmpty()) {
            val from = w.first + 4 * HOUR
            val to = w.first + 18 * HOUR
            val moving =
                (steps.filter { it.value > 40 }.map { it.end } +
                    events.filter { it.source == "location" && it.value > 1.2 && it.start in w }.map { it.start })
                    .filter { it in from..to }
                    .sorted()
            val marks = listOf(from) + moving + listOf(to)
            values[Signal.LONGEST_SIT] = marks.zipWithNext { a, b -> b - a }.max() / MIN.toDouble()
        }

        // Resting heart rate: lowest 30-minute average during sleep, only with at least 20 readings.
        val sleepHeart = events.filter { e -> e.source == "heart" && e.value > 0 && sleeps.any { e.start in it.first..it.second } }
        if (sleepHeart.size >= 20) {
            val windows = sleepHeart.groupBy { it.start / (30 * MIN) }.values.filter { it.size >= 2 }
            if (windows.isNotEmpty()) values[Signal.RESTING_HR] = windows.minOf { b -> b.sumOf { it.value } / b.size }
        }
        DaySignals(day, values)
    }

/**
 * Signals linked to a goal. Used ONLY to sort the card (goal numbers first) and to aim Momo's suggestion.
 * The drift alarm itself ignores the goal, so it never misses a drift outside what the person is watching.
 */
fun goalSignals(goal: String): Set<Signal> {
    val g = goal.lowercase()
    val out = mutableSetOf<Signal>()
    if (listOf("sleep", "tired", "rest", "bed").any { it in g }) out += setOf(Signal.SLEEP, Signal.BEDTIME, Signal.LATE_PHONE)
    if (listOf("focus", "distract", "scroll", "phone", "study").any { it in g }) out += setOf(Signal.PHONE, Signal.PICKUPS, Signal.LATE_PHONE)
    if (listOf("move", "active", "fit", "walk", "step", "sit").any { it in g }) out += setOf(Signal.STEPS, Signal.LONGEST_SIT)
    if (listOf("heart", "stress", "health").any { it in g }) out += setOf(Signal.RESTING_HR, Signal.SLEEP)
    return out
}

/** Bio360 signal weighting: by physiological relevance, the same for everyone. Body signal counts a bit more. */
fun weightFor(signal: Signal): Double = if (signal == Signal.RESTING_HR) 1.5 else 1.0

data class Normal(val mean: Double, val spread: Double, val days: Int)

const val BASELINE_DAYS = 14
const val MIN_BASELINE_DAYS = 5

/** The person's normal for one signal, from the 14 days before `index`. Null until there are 5 days of data. */
fun normalBefore(days: List<DaySignals>, index: Int, signal: Signal): Normal? {
    val past = days.subList(max(0, index - BASELINE_DAYS), index).mapNotNull { it.values[signal] }
    if (past.size < MIN_BASELINE_DAYS) return null
    val mean = past.average()
    val sd = sqrt(past.sumOf { (it - mean) * (it - mean) } / (past.size - 1))
    return Normal(mean, max(sd, signal.floor), past.size)
}

/** How far a day is from normal, in the "worse" direction only, capped at 3 (Bio360 S_i). Null if no data. */
fun deviation(days: List<DaySignals>, index: Int, signal: Signal): Double? {
    val value = days[index].values[signal] ?: return null
    val normal = normalBefore(days, index, signal) ?: return null
    val z = (value - normal.mean) / normal.spread
    return (if (signal.worseWhenHigher) z else -z).coerceIn(0.0, 3.0)
}

data class SignalDrift(
    val signal: Signal,
    val value: Double,
    val normal: Normal,
    val deviation: Double,
    val persistence: Double,
    val weight: Double,
) {
    val contribution get() = deviation * weight * persistence
}

enum class DriftState { LEARNING, STEADY, WATCH, DRIFTING }

data class DriftReport(
    val day: LocalDate,
    val state: DriftState,
    val score: Double,
    val daysInARow: Int,
    val signals: List<SignalDrift>,
    val goal: Set<Signal> = emptySet(),
) {
    /** The signals that moved: goal-linked ones first, then by size. */
    val moved get() = signals.filter { it.deviation >= 1 }.sortedWith(compareByDescending<SignalDrift> { it.signal in goal }.thenByDescending { it.contribution })
}

const val WATCH_AT = 0.5
const val DRIFT_AT = 1.0

/** Drift score for one day (Bio360 Event Confidence Score): sum(S * W * P) / sum(W). */
fun scoreDay(days: List<DaySignals>, index: Int): Pair<Double, List<SignalDrift>>? {
    val parts =
        Signal.entries.mapNotNull { signal ->
            val s = deviation(days, index, signal) ?: return@mapNotNull null
            val recent = (max(0, index - 2)..index).mapNotNull { deviation(days, it, signal) }
            val persistence = recent.count { it >= 1.0 } / 3.0
            SignalDrift(signal, days[index].values.getValue(signal), normalBefore(days, index, signal)!!, s, persistence, weightFor(signal))
        }
    if (parts.isEmpty()) return null
    return parts.sumOf { it.contribution } / parts.sumOf { it.weight } to parts
}

/**
 * Step 2: drift report for the most recent day that has data (oldest first, one entry per day, gaps allowed as
 * empty rows). Trailing empty days (e.g. today before anything synced) are skipped instead of reported as "learning".
 */
fun evaluateDrift(days: List<DaySignals>, goal: String, goalSet: Set<Signal> = goalSignals(goal)): DriftReport {
    val last = days.indexOfLast { it.values.isNotEmpty() }
    if (last < 0) return DriftReport(days.lastOrNull()?.day ?: LocalDate.now(), DriftState.LEARNING, 0.0, 0, emptyList())
    val today = scoreDay(days, last) ?: return DriftReport(days[last].day, DriftState.LEARNING, 0.0, 0, emptyList())
    val (score, parts) = today
    var inARow = 0
    for (i in last downTo 0) {
        val s = scoreDay(days, i)?.first ?: break
        if (s >= WATCH_AT) inARow++ else break
    }
    val lasting = parts.count { it.persistence >= 0.66 && it.deviation >= 1.0 }
    val state =
        when {
            score >= DRIFT_AT && lasting >= 2 -> DriftState.DRIFTING
            score >= WATCH_AT -> DriftState.WATCH
            else -> DriftState.STEADY
        }
    return DriftReport(days[last].day, state, score, inARow, parts, goalSet)
}

/** For the goal tips: the signal that measures success, and whether higher is better. */
fun outcomeFor(goal: String): Signal {
    val g = goal.lowercase()
    return when {
        listOf("sleep", "tired", "rest", "bed").any { it in g } -> Signal.SLEEP
        listOf("move", "active", "fit", "walk", "step", "sit").any { it in g } -> Signal.STEPS
        listOf("heart", "stress").any { it in g } -> Signal.RESTING_HR
        else -> Signal.PHONE // focus, distraction, scrolling and anything else
    }
}

data class Difference(val signal: Signal, val bestDays: Double, val worstDays: Double)

data class GoalContrast(val outcome: Signal, val best: List<LocalDate>, val worst: List<LocalDate>, val differences: List<Difference>)

/**
 * Step 3: good days vs bad days. Splits the last 14 days with the outcome into the best 4 and worst 4,
 * and lists the other signals whose averages differ by at least one usual spread. Null with fewer than 8 days.
 */
fun goalContrast(days: List<DaySignals>, goal: String, size: Int = 4, outcome: Signal = outcomeFor(goal)): GoalContrast? {
    val recent = days.takeLast(BASELINE_DAYS).filter { it.values[outcome] != null }
    if (recent.size < 2 * size) return null
    val ordered = recent.sortedBy { it.values.getValue(outcome) * if (outcome.worseWhenHigher) 1 else -1 }
    val best = ordered.take(size)
    val worst = ordered.takeLast(size)
    val differences =
        Signal.entries.filter { it != outcome }.mapNotNull { signal ->
            val b = best.mapNotNull { it.values[signal] }
            val w = worst.mapNotNull { it.values[signal] }
            if (b.size < 2 || w.size < 2) return@mapNotNull null
            val all = recent.mapNotNull { it.values[signal] }
            val mean = all.average()
            val spread = max(sqrt(all.sumOf { (it - mean) * (it - mean) } / max(1, all.size - 1)), signal.floor)
            val diff = Difference(signal, b.average(), w.average())
            if (kotlin.math.abs(diff.bestDays - diff.worstDays) >= spread) diff else null
        }.sortedByDescending { kotlin.math.abs(it.bestDays - it.worstDays) / it.signal.floor }
    return GoalContrast(outcome, best.map { it.day }, worst.map { it.day }, differences)
}

/** Every day from `first` to `last`, inclusive, so gaps show up as empty rows instead of disappearing. */
fun dayRange(first: LocalDate, last: LocalDate): List<LocalDate> =
    generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.toList()

/** The plain-language fallback shown when the AI is off or its answer fails the checks. */
fun driftTemplate(report: DriftReport): String =
    when (report.state) {
        DriftState.LEARNING -> "Learning your normal. This needs about $MIN_BASELINE_DAYS days of data."
        DriftState.STEADY -> "Steady. Your days look like your normal."
        else -> {
            val parts =
                report.moved.take(3).joinToString(". ") { d ->
                    val diff = d.value - d.normal.mean
                    val dir = if (d.signal == Signal.BEDTIME) (if (diff > 0) "later than" else "earlier than") else if (diff > 0) "above" else "below"
                    "${d.signal.label} is ${formatAmount(kotlin.math.abs(diff), d.signal)} $dir your normal"
                }
            val lead = if (report.state == DriftState.DRIFTING) "Drifting for ${report.daysInARow} days" else "Worth watching"
            "$lead. $parts."
        }
    }

fun formatAmount(amount: Double, signal: Signal): String =
    when (signal) {
        Signal.SLEEP -> "%.1f h".format(amount)
        Signal.STEPS, Signal.PICKUPS -> "${amount.toInt()} ${signal.unit}"
        Signal.RESTING_HR -> "${amount.toInt()} bpm"
        else -> "${amount.toInt()} min"
    }

/* ---------------------------------------------------------------- resting heart rate against its own normal */

/** One day of resting heart rate with the normal it was judged against (the 14 days before it). */
data class HeartDay(val day: LocalDate, val bpm: Double, val normal: Normal?) {
    val low get() = normal?.let { it.mean - it.spread }
    val high get() = normal?.let { it.mean + it.spread }
    /** Above the band in the worse direction (the same 1-spread test the drift score uses). */
    val above get() = normal != null && (bpm - normal.mean) / normal.spread >= 1.0
}

/** The resting-HR story: the series, the latest day, its normal band, and how many days in a row it sat above the band. */
data class HeartBaseline(val series: List<HeartDay>, val latest: HeartDay, val normal: Normal, val daysAbove: Int, val readings: Int)

/** Built from the same `dailySignals` and `normalBefore` the Twin's drift alarm uses. Null until a normal exists. */
fun heartBaseline(days: List<DaySignals>, readings: Int = 0): HeartBaseline? {
    val series = days.indices.mapNotNull { i -> days[i].values[Signal.RESTING_HR]?.let { HeartDay(days[i].day, it, normalBefore(days, i, Signal.RESTING_HR)) } }
    val latest = series.lastOrNull() ?: return null
    val normal = latest.normal ?: return null
    val above = series.asReversed().takeWhile { it.above }.size
    return HeartBaseline(series, latest, normal, above, readings)
}
