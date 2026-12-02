package dev.fieldnote

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.util.Random
import kotlin.math.roundToInt

/** Real places around Ramaiah Institute of Technology, Bangalore, used by sample mode. */
internal data class SamplePlace(val name: String, val lat: Double, val lon: Double)

internal object SamplePlaces {
    val home = SamplePlace("Home", 13.0285, 77.5520)                // Yeshwanthpur, near the railway station road
    val college = SamplePlace("RIT College", 13.0306, 77.5649)       // Ramaiah Institute of Technology, MSR Nagar
    val cafe = SamplePlace("Third Wave", 13.0338, 77.5694)    // New BEL Road
    val gym = SamplePlace("Cult Gym", 13.0352, 77.5745)              // New BEL Road, Sanjaynagar side
    val all = listOf(home, college, cafe, gym)
    /** Corners along the roads between places, so routes bend like streets instead of crossing blocks. */
    val roads: Map<Pair<String, String>, List<Pair<Double, Double>>> = mapOf(
        (home.name to college.name) to listOf(13.0262 to 77.5545, 13.0270 to 77.5600, 13.0295 to 77.5630),
        (college.name to cafe.name) to listOf(13.0318 to 77.5662, 13.0331 to 77.5680),
        (college.name to gym.name) to listOf(13.0318 to 77.5662, 13.0333 to 77.5690, 13.0344 to 77.5719),
        (gym.name to home.name) to listOf(13.0331 to 77.5741, 13.0318 to 77.5700, 13.0290 to 77.5660, 13.0270 to 77.5600, 13.0262 to 77.5545),
        (home.name to cafe.name) to listOf(13.0262 to 77.5545, 13.0270 to 77.5600, 13.0318 to 77.5662),
        (cafe.name to gym.name) to listOf(13.0344 to 77.5719),
    )
    fun route(from: SamplePlace, to: SamplePlace): List<Pair<Double, Double>> {
        val mid = roads[from.name to to.name] ?: roads[to.name to from.name]?.reversed() ?: emptyList()
        return listOf(from.lat to from.lon) + mid + listOf(to.lat to to.lon)
    }
}

/** A point [f] (0..1) of the way along a polyline, by distance. */
internal fun alongRoute(points: List<Pair<Double, Double>>, f: Double): Pair<Double, Double> {
    val legs = points.zipWithNext { a, b -> Math.hypot(a.first - b.first, a.second - b.second) }
    var left = legs.sum() * f.coerceIn(0.0, 1.0)
    for ((i, len) in legs.withIndex()) {
        if (left <= len || i == legs.lastIndex) {
            val t = if (len == 0.0) 0.0 else (left / len).coerceIn(0.0, 1.0)
            val (a, b) = points[i] to points[i + 1]
            return (a.first + (b.first - a.first) * t) to (a.second + (b.second - a.second) * t)
        }
        left -= len
    }
    return points.last()
}

/**
 * Sample mode: three weeks of a believable student's life near RIT, Bangalore. Weekdays are home, commute, classes,
 * lunch at a cafe, the gym on most evenings and home. Weekends are slower. Gym days come with more steps and longer
 * sleep, and late video nights with shorter sleep and more phone pickups the next day, so Discover has real patterns
 * to find. Deterministic per date. Feeds the same screens as the journal and is never written to it.
 */
internal fun sampleHistory(now: Long, zone: ZoneId = ZoneId.systemDefault()): List<Event> {
    val today = localDay(now, zone)
    val records = mutableListOf<Event>()
    var lateNight = false
    for (offset in 27 downTo 0) {
        val day = today.minusDays(offset.toLong())
        val r = Random(day.toEpochDay() * 7919)
        val dayStart = day.atStartOfDay(zone).toInstant().toEpochMilli()
        fun at(hour: Double) = dayStart + (hour * 60 * MIN).toLong()
        val weekend = day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY
        // The last five days are an exam week: later nights on the phone, shorter sleep, fewer steps, a higher resting
        // heart rate. That's the drift "Your twin" spots; earlier weeks are the usual it learns from.
        val exams = offset in 1..5
        val gymDay = (!exams || offset == 1) && day.dayOfWeek in setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY) && r.nextInt(6) != 0
        val day0 = mutableListOf<Event>()

        // Last night's sleep: a late video night means a later bedtime and a shorter night.
        // Last night's sleep belongs to the previous day (days run 4 am to 4 am), so exam nights are offsets 0..4.
        val examNight = offset in 0..4
        val bed = (if (examNight) 1.9 else if (lateNight) 0.0 else -0.35) + r.nextGaussian() * 0.12           // hours after midnight
        val wake = (if (weekend && !examNight) 7.2 else 6.75) + r.nextGaussian() * 0.12
        day0 += Event("sleep", at(bed), at(wake), "Sleep", 0.0, "Sample watch")
        var sh = bed + 0.25
        // Overnight heart rate: settles from ~6 bpm above resting to its low in the small hours, every 10 minutes. The
        // nightly resting level wanders a little (±1-2 bpm, a touch higher after a late night) and climbs through exam
        // week, so the Twin's 14-day band is honest. Its own Random keeps the rest of the day identical.
        val hr = Random(day.toEpochDay() * 104729)
        val resting = 55.5 + hr.nextGaussian() * 0.6 + (if (lateNight && !examNight) 0.5 else 0.0) +
            (if (examNight) doubleArrayOf(8.0, 7.5, 7.0, 6.5, 6.0)[offset.toInt()] else 0.0)
        while (sh < wake) {
            val settle = 6.0 * kotlin.math.exp(-(sh - bed) / 1.3) + (if (sh > wake - 0.6) 3.0 else 0.0)
            day0 += Event("heart", at(sh), at(sh), "Heart rate", (resting + settle + hr.nextGaussian() * 1.2).roundToInt().toDouble(), "Sample watch"); sh += 1.0 / 6
        }

        // The day's plan: stays at places joined by trips.
        data class Stay(val place: SamplePlace, val from: Double, val to: Double)
        val h = SamplePlaces.home; val c = SamplePlaces.college; val cafe = SamplePlaces.cafe; val g = SamplePlaces.gym
        val leave = wake + 1.35 + r.nextGaussian() * 0.1
        val stays = if (!weekend) buildList {
            add(Stay(h, 0.0, leave)); add(Stay(c, leave + 0.5, 13.0)); add(Stay(cafe, 13.15, 13.85))
            if (gymDay && exams) { add(Stay(c, 14.0, 17.2)); add(Stay(g, 17.55, 18.1)); add(Stay(h, 18.6, 24.0)) }
            else if (gymDay) { add(Stay(c, 14.0, 16.4)); add(Stay(g, 16.75, 18.1)); add(Stay(h, 18.6, 24.0)) }
            else { add(Stay(c, 14.0, 17.1)); add(Stay(h, 17.65, 24.0)) }
        } else buildList {
            add(Stay(h, 0.0, 11.0)); add(Stay(cafe, 11.4, 13.1))
            if (gymDay) { add(Stay(g, 13.4, 14.6)); add(Stay(h, 15.1, 24.0)) } else add(Stay(h, 13.5, 24.0))
        }
        stays.forEach { s -> day0 += Event("location", at(s.from), at(s.to), s.place.name, 0.0, "${s.place.lat},${s.place.lon} ±10 m") }
        // Trips: a fix every 3 minutes along the roads. Short hops are walked; longer ones are by auto.
        stays.zipWithNext().forEach { (a, b) ->
            val route = SamplePlaces.route(a.place, b.place)
            val minutes = ((b.from - a.to) * 60).roundToInt().coerceAtLeast(6)
            val walked = minutes <= 12
            val count = (minutes / 3).coerceAtLeast(2)
            for (i in 0 until count) {
                val (lat, lon) = alongRoute(route, i.toDouble() / count)
                val t = at(a.to) + i * minutes * MIN / count
                day0 += Event("location", t, t, if (walked) "In motion" else "Route point", if (walked) 1.4 else 6.0, "%.5f,%.5f ±8 m".format(lat, lon))
                day0 += Event("heart", t, t, "Heart rate", (if (walked) 96.0 else 82.0) + r.nextInt(8), "Sample watch")
            }
            day0 += Event("steps", at(a.to), at(b.from), "Steps", (if (walked) 105.0 else 28.0) * minutes + r.nextInt(120), "Sample watch")
            if (!walked && r.nextInt(3) == 0) day0 += Event("app", at(a.to) + 2 * MIN, at(b.from) - 2 * MIN, "Spotify")
        }
        // Steps and heart rate while at each place; the gym is the big one.
        stays.forEach { s ->
            val perHour = when (s.place) { g -> 2100.0; c -> 430.0; cafe -> 260.0; else -> 210.0 }
            var t = s.from
            while (t < s.to - 0.05) {
                val step = minOf(1.0, s.to - t)
                day0 += Event("steps", at(t), at(t + step), "Steps", (perHour * step * (0.8 + r.nextDouble() * 0.4) * (if (exams && s.place != g) 0.45 else 1.0)).roundToInt().toDouble(), "Sample watch")
                val bpm = when (s.place) { g -> 128.0 + r.nextInt(22); c -> 74.0 + r.nextInt(8); cafe -> 76.0 + r.nextInt(6); else -> 68.0 + r.nextInt(8) }
                day0 += Event("heart", at(t + step / 2), at(t + step / 2), "Heart rate", bpm, "Sample watch")
                t += step
            }
            if (s.place == g) day0 += Event("app", at(s.from) + 3 * MIN, at(s.from) + 40 * MIN, "Spotify")
        }
        // Phone: morning check, a few class-time looks, lunch scroll, evening videos.
        lateNight = exams || r.nextInt(10) < (if (weekend) 4 else 2)
        val evening = stays.last().from
        fun app(name: String, from: Double, minutes: Int) { day0 += Event("app", at(from), at(from) + minutes * MIN, name) }
        app("WhatsApp", wake + 0.1, 5 + r.nextInt(5)); app("Instagram", wake + 0.6, 8 + r.nextInt(10))
        if (!weekend) { app("Google Classroom", 10.1, 4 + r.nextInt(4)); app("WhatsApp", 11.5, 3 + r.nextInt(4)) }
        app("Instagram", if (weekend) 12.0 else 13.3, 10 + r.nextInt(12))
        app("WhatsApp", evening + 0.3, 6 + r.nextInt(6))
        app("YouTube", 21.0 + r.nextDouble() * 0.5, if (lateNight) 75 + r.nextInt(30) else 25 + r.nextInt(20))
        if (lateNight) app("Instagram", 23.1, if (exams) 70 + r.nextInt(25) else 25 + r.nextInt(15))
        if (r.nextInt(3) == 0) app("BGMI", 19.6, 25 + r.nextInt(20))
        val pickups = (if (exams) 64 else if (lateNight) 40 else 28) + r.nextInt(8) + (if (gymDay) -3 else 3)
        repeat(pickups) { i -> val t = at(wake + (23.2 - wake) * (i + r.nextDouble()) / pickups); day0 += Event("pickup", t, t, "Phone unlocked", 1.0) }
        records += day0.filter { it.end <= now }
    }
    return records.mapIndexed { i, e -> e.copy(id = -100L - i, seen = e.end) }.sortedBy { it.start }
}

private fun localDay(now: Long, zone: ZoneId): LocalDate = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
