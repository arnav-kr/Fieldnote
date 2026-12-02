package dev.fieldnote

import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

/*
 * Sample mode: ONE made-up person whose 28 days feed every screen (Today, Twin, Discover, Replay, Momo), so the
 * numbers agree everywhere. Labelled "Sample history" in the app and never written to the journal.
 *
 * The story: a student. Normal weeks at college, then a hackathon week where late Instagram nights stretch,
 * sleep drops, walks stop and resting heart rate creeps up (the twin catches it). Yesterday: the trip to the
 * hackathon venue and a long day there (Replay).
 *
 * Planted patterns, each checked by DemoWorldTest so the maths is shown to find what was put in:
 * - Discover: late nights opened by Instagram run long; short nights bring more unlocks next day; a morning
 *   walk goes with fewer unlocks; calm early afternoons (discoverSampleEvents).
 * - Heart rate during apps: BGMI +12 bpm, Instagram +4, WhatsApp +2, Spotify 0, seated (appHeartSampleEvents).
 * - Drift: the last 4 days.
 */
const val DEMO_DRIFT_DAYS = 4

fun demoWorld(now: Long, zone: ZoneId = ZoneId.systemDefault()): List<Event> {
    val last = LocalDate.now(zone).minusDays(1) // yesterday: the last complete day
    val rnd = Random(17)
    fun jitter(spread: Double) = (rnd.nextDouble() * 2 - 1) * spread
    val base = discoverSampleEvents(last, zone, 28, driftDays = DEMO_DRIFT_DAYS)
    // Heart-during-apps sessions sit at 4:10 and 5:10 pm, clear of the hourly step buckets.
    val shift = 10 * MIN
    val heartApps = appHeartSampleEvents(last, zone).map { it.copy(start = it.start + shift, end = it.end + shift) }
    val out = base.filterNot { it.source == "app" && hourOf(it.start, zone) in 16..17 }.toMutableList()
    out += heartApps

    val sleeps = base.filter { it.source == "sleep" }
    for (i in 0 until 28) {
        val day = last.minusDays((27 - i).toLong())
        val w = dayWindow(day, zone)
        val at = { hour: Double -> w.first + ((hour - DAY_STARTS_AT_HOUR) * 60 * MIN).toLong() }
        val drift = i >= 28 - DEMO_DRIFT_DAYS
        val weekend = day.dayOfWeek.value >= 6
        // Places: home, the walk or bus to college, college, and home again (after the 4-5 pm sessions).
        if (day == last) {
            // Yesterday: the trip to the hackathon, stop by stop, with a fix every 3 minutes while moving so Replay draws it.
            val stops = listOf( // spread out so their labels don't overlap on the Replay map
                Stop("Home", 13.13000, 77.58500, 6.0, 8.6),
                Stop("Chai stall", 13.11300, 77.59600, 8.75, 9.0),
                Stop("Bus stop, Yelahanka", 13.09600, 77.59800, 9.15, 9.3),
                Stop("Hebbal", 13.04000, 77.59700, 9.85, 9.95),
                Stop("Breakfast, Sanjaynagar", 13.04400, 77.57400, 10.2, 10.5),
                Stop("MSRIT · hackathon", 13.03060, 77.56490, 10.65, 27.5),
            )
            stops.forEach { out += Event("location", at(it.from), at(it.to), it.name, detail = "%.5f,%.5f ±10 m".format(java.util.Locale.ROOT, it.lat, it.lon)) }
            // One moving record per leg (no coordinates, so the map shows only the named stops and the path between them).
            stops.zipWithNext().forEach { (a, b) ->
                val bus = a.name.startsWith("Bus") || a.name == "Hebbal"
                out += Event("location", at(a.to), at(b.from), if (bus) "In motion · bus" else "Walking", if (bus) 8.0 else 1.5, "sample")
            }
            // Heart rate every 5 minutes from waking to bed, so Replay always has a pulse: higher on the move,
            // a nervous pitch practice at 3 pm, calmer late at night. (4-6 pm already has the app-session readings.)
            val bed = sleeps.firstOrNull { dayOf(it.start, zone) == day }?.start ?: at(24.5)
            var t = at(6.5)
            while (t < bed) {
                val h = (t - w.first) / (60.0 * MIN) + DAY_STARTS_AT_HOUR
                val moving = stops.zipWithNext().any { (a, b) -> h >= a.to && h < b.from }
                val bpm = when {
                    moving -> 96.0
                    h in 15.0..15.7 -> 101.0
                    h < 9.0 -> 70.0
                    h >= 22.0 -> 72.0
                    else -> 79.0
                }
                if (h !in 16.0..18.0) out += Event("heart", t, t, "Heart rate", bpm + jitter(3.0), "sample")
                t += 5 * MIN
            }
        } else if (!weekend) {
            out += Event("location", at(6.0), at(8.8), "Home", detail = "$HOME_AT ±12 m")
            out += Event("location", at(8.8), at(9.3), "In motion · bus to college", 7.0, "sample")
            out += Event("location", at(9.3), at(15.9), "College", detail = "$COLLEGE_AT ±12 m")
            out += Event("location", at(18.0), at(18.5), "In motion · bus home", 7.0, "sample")
            out += Event("location", at(18.5), at(27.0), "Home", detail = "$HOME_AT ±12 m")
        } else {
            out += Event("location", at(6.0), at(27.0), "Home", detail = "$HOME_AT ±12 m")
        }
        // Resting heart rate: readings every 10 minutes through each night's sleep, a little higher while drifting.
        sleeps.filter { dayOf(it.start, zone) == day }.forEach { s ->
            var t = s.start
            while (t < s.end) {
                out += Event("heart", t, t, "Heart rate", (if (drift) 63.0 else 58.0) + jitter(1.5), "sample")
                t += 10 * MIN
            }
        }
        // Each night's late session: one check-in that went out, and on movement days one that was held.
        out.filter { it.source == "app" && it.title == "Instagram" && dayOf(it.start, zone) == day && hourOf(it.start, zone) == 23 && it.end - it.start >= 45 * MIN }
            .firstOrNull()?.let { app ->
                val asked = app.start + 25 * MIN
                out += Event("decision", app.start, asked, "How is this session feeling?",
                    detail = "Instagram has been open for 25 minutes. It's past 11 pm, and your goal is to protect your sleep.")
            }
    }
    out += Event("decision", at(last, zone, 10.3), at(last, zone, 10.5), "Check-in held",
        detail = "Movement was recorded in the last three minutes.")
    // Last night's sleep (and its heart readings) runs past 4 am; nothing else starts today.
    val today4am = dayWindow(last, zone).last + 1
    return out.filter { (it.start < today4am || it.source == "heart" && sleeps.any { s -> it.start in s.start..s.end }) && it.end <= now }
        .sortedBy { it.start }
        .mapIndexed { i, e -> e.copy(id = -200_000L - i, seen = e.end) }
}

private fun hourOf(t: Long, zone: ZoneId) = java.time.Instant.ofEpochMilli(t).atZone(zone).hour
private fun at(day: LocalDate, zone: ZoneId, hour: Double) = dayWindow(day, zone).first + ((hour - DAY_STARTS_AT_HOUR) * 60 * MIN).toLong()

// Sample places (public landmarks, no real person lives here). Home is near NMIT, Yelahanka.
private data class Stop(val name: String, val lat: Double, val lon: Double, val from: Double, val to: Double)
private const val HOME_AT = "13.11550,77.58800"
private const val COLLEGE_AT = "13.12870,77.58710"
private const val MSRIT_AT = "13.03060,77.56490"
/** The metro line from Yelahanka to Malleshwaram as a few waypoints; t in 0..1. */
private fun alongRoute(t: Double): Pair<Double, Double> {
    val way = listOf(13.1155 to 77.5880, 13.0900 to 77.5940, 13.0600 to 77.5960, 13.0358 to 77.5900, 13.0320 to 77.5700)
    val x = t.coerceIn(0.0, 1.0) * (way.size - 1); val i = x.toInt().coerceAtMost(way.size - 2); val f = x - i
    return way[i].first + (way[i + 1].first - way[i].first) * f to way[i].second + (way[i + 1].second - way[i].second) * f
}
