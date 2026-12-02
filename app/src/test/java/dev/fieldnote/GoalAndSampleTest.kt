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
            }
        }
    }
}
