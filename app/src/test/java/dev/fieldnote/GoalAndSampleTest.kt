package dev.fieldnote

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class GoalAndSampleTest {
    @Test fun customGoalBecomesAFourthChip() {
        assertEquals(listOf("Focus", "Sleep", "Move"), goalChips("").map { it.first })
        assertEquals(3, goalChips(presetGoals[1]).size) // a preset isn't a custom goal
        val chips = goalChips("Sleep before midnight on weekdays")
        assertEquals(4, chips.size)
        assertEquals("Sleep before midnight on weekdays", chips.last().second)
        assertTrue(chips.last().first.length <= 22)
        assertEquals(Goal.SLEEP, goalOf(chips.last().second))
        assertTrue(customGoalNote("Walk more after college").contains("steps"))
        assertFalse(isCustomGoal("  "))
    }

    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = LocalDate.of(2026, 12, 2).atTime(7, 30).atZone(zone).toInstant().toEpochMilli()

    @Test fun sampleWeekdayVisitsHomeCollegeCafeGymInOrder() {
        val rows = sampleHistory(now, zone)
        assertTrue(rows.all { it.end <= now })
        val day = LocalDate.of(2026, 11, 30) // a Monday
        val stays = rows.filter { it.source == "location" && it.title !in setOf("In motion", "Route point") && LocalDate.ofInstant(java.time.Instant.ofEpochMilli(it.start), zone) == day }
            .map { it.title }.fold(mutableListOf<String>()) { a, t -> if (a.lastOrNull() != t) a += t; a }
        assertEquals("Home", stays.first())
        assertTrue(stays.containsAll(listOf("RIT College", "Third Wave")))
        assertEquals("Home", stays.last())
        // Trips have moving fixes, so the replay character walks or rides between places.
        assertTrue(rows.count { it.source == "location" && it.title in setOf("In motion", "Route point") } > 100)
        // Every day has sleep and a believable step count.
        val steps = rows.filter { it.source == "steps" }.groupBy { LocalDate.ofInstant(java.time.Instant.ofEpochMilli(it.start), zone) }
            .filterKeys { it < LocalDate.of(2026, 12, 2) }.mapValues { (_, v) -> v.sumOf { it.value } }
        assertTrue(steps.values.all { it in 3000.0..16000.0 })
        assertTrue(steps.values.max() - steps.values.min() > 2000) // variation so charts aren't flat
        assertEquals(27, rows.filter { it.source == "sleep" }.map { LocalDate.ofInstant(java.time.Instant.ofEpochMilli(it.end), zone) }.distinct().count { it < LocalDate.of(2026, 12, 2) })
    }

    @Test fun routeInterpolationStaysOnTheRoads() {
        val r = SamplePlaces.route(SamplePlaces.home, SamplePlaces.college)
        assertEquals(r.first(), alongRoute(r, 0.0))
        assertEquals(r.last(), alongRoute(r, 1.0))
        val mid = alongRoute(r, 0.5)
        assertTrue(mid.first in 13.02..13.04 && mid.second in 77.55..77.57)
        val stops = listOf(Triple("Home", 13.0285, 77.552), Triple("RIT College", 13.0306, 77.5649), Triple("Home", 13.0285, 77.552))
        assertTrue(googleMapsRoute(stops).startsWith("https://www.google.com/maps/dir/?api=1&origin=13.0285,77.552"))
    }

    @Test fun weeklyReportSummarisesTheSampleWeek() {
        val rows = sampleHistory(now, zone)
        val d = weeklyReportData(rows, LocalDate.of(2026, 12, 1), zone)
        assertEquals(7, d.days.size)
        assertTrue(d.days.all { it.sleepMin != null && it.steps != null && it.pickups != null })
        assertEquals("Home", d.places.first().first)
        assertTrue(d.places.any { it.first == "RIT College" })
        assertTrue(d.headline.isNotBlank())
        assertTrue(d.insights.size >= 3)
        assertEquals("1 h 5 min", hm(65))
    }

    @Test fun sampleExamWeekReadsAsDrift() {
        // Whatever weekday the demo runs on, the exam week reads as drift and the replay day still has the gym.
        for (shift in 0L..6L) {
            val t = now + shift * 24 * 60 * MIN
            val rows = sampleHistory(t, zone)
            val yesterday = LocalDate.of(2026, 12, 1).plusDays(shift)
            for (goal in listOf("Understand my tired days", "Make more room for focus", "Find time to move")) {
                val s = normalSummary(rows, goal, yesterday, zone)
                println("STATE $shift $goal ${s.report.state} ${"%.2f".format(s.report.score)}")
                assertNotEquals(DriftState.STEADY, s.report.state)
                if (shift <= 2) assertEquals(DriftState.DRIFTING, s.report.state) // demo day and the two after
            }
        }
    }

    @Test fun eachGoalGetsItsOwnPlan() {
        val plans = Goal.entries.map { goalPlan(it, null, null) }
        assertEquals(3, plans.map { it.cue to it.action }.distinct().size)
        // Same strongest pattern, different goal: still a different plan.
        val social = Lever("Social apps in the first 30 min after waking", -40.0, Goal.FOCUS, 120.0, 6, 8, 5)
        val bySocial = Goal.entries.map { goalPlan(it, social.copy(goal = it), null) }
        assertEquals(3, bySocial.map { it.action }.distinct().size)
        assertTrue(bySocial.first { it.cue.isNotBlank() }.why.isNotBlank())
        // The gateway app is named in the sleep plan.
        val late = Lever("Phone after 11 pm for 45+ min", -1.2, Goal.SLEEP, 7.0, 5, 9, 5)
        assertTrue(goalPlan(Goal.SLEEP, late, "Instagram").cue.contains("Instagram"))
        assertTrue(goalPlan(Goal.SLEEP, late, "Instagram").why.contains("5 days"))
        // A custom goal uses the closest built-in's plans and quotes the person's words.
        val mine = "Walk more after college"
        val p = goalPlan(goalOf(mine), null, null, custom = mine)
        assertEquals(goalPlan(Goal.MOVE, null, null).action, p.action)
        assertTrue(p.kicker.contains(mine))
        // Focus falls back to the calmest hours when there's no lever.
        assertTrue(goalPlan(Goal.FOCUS, null, null, calmStartHour = 15).cue.contains("3 pm"))
    }

    @Test fun sampleRestingHeartRateLeavesItsNormalInExamWeek() {
        val rows = sampleHistory(now, zone)
        val s = normalSummary(rows, "", LocalDate.of(2026, 12, 1), zone)
        val hb = heartBaseline(s.days)!!
        println("HEART normal ${"%.1f".format(hb.normal.mean)}±${"%.1f".format(hb.normal.spread)} latest ${"%.1f".format(hb.latest.bpm)} above ${hb.daysAbove} n=${hb.series.size}")
        assertTrue(hb.series.size >= 20)
        assertTrue(hb.normal.mean in 55.0..75.0)
        assertTrue(hb.latest.above)
        assertTrue(hb.daysAbove >= 2)
        // Before exam week the nights sat inside the band.
        assertTrue(hb.series.dropLast(6).filter { it.normal != null }.count { !it.above } >= 8)
        assertTrue(s.report.signals.any { it.signal == Signal.RESTING_HR })
    }

    @Test fun replayDayIsALoopAndMapsLinkStartsAndEndsAtHome() {
        // Whatever day the demo runs, yesterday (the replay day) is the full loop, weekends included.
        for (shift in 0L..6L) {
            val rows = sampleHistory(now + shift * 24 * 60 * MIN, zone)
            val day = LocalDate.of(2026, 12, 1).plusDays(shift)
            val stops = if (shift == 0L) dayStops(rows, day) else {
                // dayStops clips to the real clock, so later demo days are checked straight from the rows.
                val from = day.atTime(4, 0).atZone(zone).toInstant().toEpochMilli(); val to = from + 24 * 60 * MIN
                rows.filter { it.source == "location" && it.end > it.start && it.end >= from && it.start <= to }.sortedBy { it.start }
                    .map { e -> e.detail.substringBefore(" ±").split(',').let { Triple(e.title, it[0].toDouble(), it[1].toDouble()) } }
                    .fold(mutableListOf<Triple<String, Double, Double>>()) { a, x -> if (a.lastOrNull()?.first != x.first) a += x; a }
            }
            assertEquals(listOf("Home", "RIT College", "Third Wave", "Cult Gym", "Home"), stops.map { it.first })
            val link = googleMapsRoute(stops)
            val home = "${SamplePlaces.home.lat},${SamplePlaces.home.lon}"
            assertTrue(link.contains("origin=$home") && link.contains("destination=$home"))
        }
        // The four places are not in a line: the loop encloses real area (shoelace, in degrees²).
        val p = listOf(SamplePlaces.home, SamplePlaces.college, SamplePlaces.cafe, SamplePlaces.gym)
        val area = kotlin.math.abs(p.indices.sumOf { i -> val a = p[i]; val b = p[(i + 1) % 4]; a.lon * b.lat - b.lon * a.lat }) / 2
        assertTrue("area $area", area > 2.5e-5)
    }

    @Test fun sampleHeartRateIsThereEveryMinuteAndRealistic() {
        val rows = sampleHistory(now, zone)
        val hearts = rows.filter { it.source == "heart" }.map { it.start }.sorted()
        val from = hearts.first()
        var t = from; var i = 0
        while (t < now - 10 * MIN) {
            while (i + 1 < hearts.size && hearts[i + 1] <= t) i++
            val gap = minOf(kotlin.math.abs(hearts[i] - t), hearts.getOrNull(i + 1)?.let { it - t } ?: Long.MAX_VALUE)
            assertTrue("no reading near $gap ${java.time.Instant.ofEpochMilli(t).atZone(zone)}", gap <= 5 * MIN)
            t += MIN
        }
        // Ranges by what's happening: asleep, in class, at the gym.
        fun bpmAt(place: String) = rows.filter { it.source == "location" && it.title == place && it.end > it.start }.flatMap { s -> rows.filter { it.source == "heart" && it.start > s.start && it.start < s.end }.map { it.value } }
        val rit = bpmAt("RIT College"); val gym = bpmAt("Cult Gym")
        val asleep = rows.filter { it.source == "sleep" }.flatMap { s -> rows.filter { it.source == "heart" && it.start in s.start until s.end }.map { it.value } }
        println("BPM rit ${rit.min()}-${rit.max()} gym ${gym.average()} sleep ${asleep.average()} ${asleep.min()}-${asleep.max()}")
        assertTrue(rit.all { it in 68.0..92.0 })
        assertTrue(gym.average() in 120.0..150.0)
        assertTrue(asleep.average() in 52.0..64.0)
    }
}
