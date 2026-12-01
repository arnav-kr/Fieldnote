package dev.fieldnote

import java.time.LocalDate
import java.time.ZoneId
import java.util.Random

/*
 * The long clock: slow change over months, which the 14-day drift alarm absorbs on purpose.
 *
 * Compares the last 30 days with the same person 4 to 6 months earlier (days 120-180 ago), worse direction only.
 * - Resting heart rate does not normally rise with age in adults (US National Institute on Aging), and a rise
 *   over years is linked to higher heart-disease risk while a fall is not (HUNT study, JAMA 2011).
 * - Thresholds sit above the small seasonal swing (resting HR a little higher in winter; Quer, PLOS ONE 2020).
 * Shown as a gentle monthly note, never an alarm.
 */

data class LongTrend(val signal: Signal, val before: Double, val now: Double) {
    val change get() = now - before
}

const val TREND_RECENT_DAYS = 30
const val TREND_PAST_FROM = 120
const val TREND_PAST_TO = 180

/** A long-term change worth a note, per signal. */
private val trendThreshold: Map<Signal, (Double, Double) -> Boolean> =
    mapOf(
        Signal.RESTING_HR to { before, now -> now - before >= 5.0 }, // bpm, well above a ~2 bpm seasonal swing
        Signal.SLEEP to { before, now -> before - now >= 0.5 }, // hours
        Signal.STEPS to { before, now -> now <= before * 0.8 }, // 20% fewer
    )

/** Days needed before the long check can run at all. */
fun longCheckReady(days: List<DaySignals>): Boolean = days.size >= TREND_PAST_TO

/**
 * `days` oldest first, ending today. Needs at least 20 days with data in the recent month and 30 in the
 * 4-6-months-ago window for a signal; otherwise that signal is skipped.
 */
fun longTrends(days: List<DaySignals>): List<LongTrend> {
    if (!longCheckReady(days)) return emptyList()
    val recent = days.takeLast(TREND_RECENT_DAYS)
    val past = days.subList(days.size - TREND_PAST_TO, days.size - TREND_PAST_FROM)
    return trendThreshold.mapNotNull { (signal, worse) ->
        val r = recent.mapNotNull { it.values[signal] }
        val p = past.mapNotNull { it.values[signal] }
        if (r.size < 20 || p.size < 30) return@mapNotNull null
        val trend = LongTrend(signal, p.average(), r.average())
        if (worse(trend.before, trend.now)) trend else null
    }
}

fun trendText(t: LongTrend): String =
    when (t.signal) {
        Signal.RESTING_HR ->
            "Resting heart rate is ${t.now.toInt()} bpm this month, up from ${t.before.toInt()} bpm 4 to 6 months ago. " +
                "Resting heart rate doesn't normally rise with age, so this is worth keeping an eye on. " +
                "If it keeps rising, mention it at your next checkup."
        Signal.SLEEP -> "You're sleeping %.1f h a night this month, down from %.1f h 4 to 6 months ago.".format(t.now, t.before)
        Signal.STEPS -> "You're walking about %,d steps a day this month, down from %,d 4 to 6 months ago.".format(t.now.toInt(), t.before.toInt())
        else -> "${t.signal.label} has changed slowly over the last few months."
    }

/**
 * Stage and test data for the long clock: 180 days of sleep, steps and night-time heart rate.
 * Resting heart rate creeps from about 58 to about 65 bpm; sleep and steps stay roughly the same.
 */
fun longSampleEvents(lastDay: LocalDate, zone: ZoneId, days: Int = 180, seed: Long = 11): List<Event> {
    val rnd = Random(seed)
    fun jitter(spread: Double) = (rnd.nextDouble() * 2 - 1) * spread
    val out = mutableListOf<Event>()
    for (i in 0 until days) {
        val day = lastDay.minusDays((days - 1 - i).toLong())
        val w = dayWindow(day, zone)
        val bed = w.first + ((23.25 - DAY_STARTS_AT_HOUR) * 60 * MIN).toLong() + (jitter(20.0) * MIN).toLong()
        val wake = bed + ((7.0 + jitter(0.4)) * 60 * MIN).toLong()
        out += Event("sleep", bed, wake, "Sleep", detail = "sample")
        val resting = 58.0 + 7.0 * i / (days - 1) // slow creep
        var t = bed
        while (t < wake) {
            out += Event("heart", t, t, "Heart rate", resting + 3 + jitter(2.0), "sample")
            t += 15 * MIN
        }
        val s = w.first + ((18.0 - DAY_STARTS_AT_HOUR) * 60 * MIN).toLong()
        out += Event("steps", s, s + 5 * MIN - 1, "Steps", 6000.0 + jitter(800.0), "sample")
    }
    return out.mapIndexed { i, e -> e.copy(id = -500_000L - i, seen = e.end) }.sortedBy { it.start }
}
