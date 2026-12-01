package dev.fieldnote

import java.time.LocalDate
import java.time.ZoneId
import java.util.Random

/**
 * Stage and test data for "Your normal": `normalDays` ordinary days, then `driftDays` of drift.
 * Planted habit (for the goal tips): on about 1 in 3 ordinary nights the phone stays out until 11:40 pm,
 * bedtime moves later and sleep is shorter.
 * Planted drift: sleep about 1.5 h shorter, late-night phone about +50 min, steps about 30% lower, resting heart
 * rate about 4 bpm higher.
 * Deterministic: the same seed always gives the same data.
 */
fun driftSampleEvents(lastDay: LocalDate, zone: ZoneId, normalDays: Int = 21, driftDays: Int = 5, seed: Long = 7): List<Event> {
    val rnd = Random(seed)
    fun jitter(spread: Double) = (rnd.nextDouble() * 2 - 1) * spread
    val out = mutableListOf<Event>()
    val total = normalDays + driftDays
    for (i in 0 until total) {
        val day = lastDay.minusDays((total - 1 - i).toLong())
        val w = dayWindow(day, zone)
        val at = { hour: Double -> w.first + ((hour - DAY_STARTS_AT_HOUR) * 60 * MIN).toLong() } // clock hour, 24+ = after midnight
        val drift = i >= normalDays
        val lateHabit = !drift && rnd.nextDouble() < 0.33

        // Daytime phone sessions and pickups.
        val sessions = 14 + rnd.nextInt(5)
        repeat(sessions) { k ->
            val start = at(9.0 + k * 0.85 + jitter(0.1))
            val minutes = 12 + rnd.nextInt(6)
            out += Event("app", start, start + minutes * MIN, if (k % 3 == 0) "Instagram" else if (k % 3 == 1) "WhatsApp" else "YouTube")
        }
        repeat(55 + rnd.nextInt(12) + if (drift) 15 else 0) { k ->
            val t = at(8.0 + k * (14.0 / 70) + jitter(0.05))
            out += Event("pickup", t, t, "Phone unlocked", 1.0)
        }

        // Late-night phone and bedtime.
        val lateMinutes = when { drift -> 65 + rnd.nextInt(15); lateHabit -> 38 + rnd.nextInt(10); else -> 12 + rnd.nextInt(12) }
        val lateStart = at(23.0 + jitter(0.05))
        out += Event("app", lateStart, lateStart + lateMinutes * MIN, "Instagram")
        val bed = lateStart + lateMinutes * MIN + (10 + rnd.nextInt(10)) * MIN
        val sleepHours = when { drift -> 5.5 + jitter(0.3); lateHabit -> 6.2 + jitter(0.25); else -> 7.1 + jitter(0.3) }
        val wake = bed + (sleepHours * 60 * MIN).toLong()
        out += Event("sleep", bed, wake, "Sleep", detail = "sample")

        // Resting heart rate: a reading every 15 minutes during sleep.
        var t = bed
        while (t < wake) {
            out += Event("heart", t, t, "Heart rate", (if (drift) 62.0 else 58.0) + jitter(1.5), "sample")
            t += 15 * MIN
        }

        // Steps in 5-minute buckets: a morning walk, an evening walk, light movement in between.
        val target = (if (drift) 4200.0 else 6000.0) + jitter(700.0)
        val walks = listOf(at(9.0), at(13.0), at(18.5))
        val perWalk = target * 0.8 / walks.size / 6 // six 5-minute buckets per walk
        walks.forEach { start -> repeat(6) { b -> val s = start + b * 5 * MIN; out += Event("steps", s, s + 5 * MIN - 1, "Steps", perWalk, "sample") } }
        repeat(8) { b -> val s = at(10.0 + b); out += Event("steps", s, s + 5 * MIN - 1, "Steps", target * 0.2 / 8, "sample") }
    }
    return out.mapIndexed { i, e -> e.copy(id = -10_000L - i, seen = e.end) }.sortedBy { it.start }
}

/**
 * Stage data for "Heart rate during apps": 21 afternoons, two seated sessions each (4 pm and 5 pm), with a heart
 * reading 5 minutes before and every 5 minutes during. Planted: BGMI about +12 bpm, Instagram +4, WhatsApp +2,
 * Spotify +0 over the reading before. Kept apart from driftSampleEvents so the drift numbers don't change.
 */
fun appHeartSampleEvents(lastDay: LocalDate, zone: ZoneId, days: Int = 21, seed: Long = 5): List<Event> {
    val rnd = Random(seed)
    val apps = listOf("BGMI" to 12.0, "Instagram" to 4.0, "Spotify" to 0.0, "WhatsApp" to 2.0)
    val out = mutableListOf<Event>()
    for (i in 0 until days) {
        val w = dayWindow(lastDay.minusDays((days - 1 - i).toLong()), zone)
        listOf(16.0 to apps[i % 4], 17.0 to apps[(i + 2) % 4]).forEach { (hour, app) ->
            val start = w.first + ((hour - DAY_STARTS_AT_HOUR) * 60 * MIN).toLong()
            val minutes = 30 + rnd.nextInt(15)
            val base = 72.0 + (rnd.nextDouble() * 2 - 1) * 2
            out += Event("heart", start - 5 * MIN, start - 5 * MIN, "Heart rate", base, "sample")
            out += Event("app", start, start + minutes * MIN, app.first)
            var t = start + 5 * MIN
            while (t <= start + minutes * MIN) { out += Event("heart", t, t, "Heart rate", base + app.second + (rnd.nextDouble() * 2 - 1) * 1.5, "sample"); t += 5 * MIN }
        }
    }
    return out.mapIndexed { i, e -> e.copy(id = -50_000L - i, seen = e.end) }.sortedBy { it.start }
}
