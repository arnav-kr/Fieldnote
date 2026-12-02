package dev.fieldnote

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

/** The one sample person every screen shows: the maths must find what was planted. */
class DemoWorldTest {
    private val zone = ZoneId.systemDefault()
    private val now = System.currentTimeMillis().let { maxOf(it, LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli() + 10 * 60 * MIN) }
    private val rows = demoWorld(now, zone)
    private val last = LocalDate.now(zone).minusDays(1)
    private val days = dailySignals(rows, dayRange(last.minusDays(27), last), zone)

    @Test
    fun idsAreUniqueAndNothingIsInTheFuture() {
        assertEquals(rows.size, rows.map { it.id }.toSet().size)
        assertTrue(rows.all { it.end <= now })
    }

    @Test
    fun theTwinCatchesTheHackathonWeek() {
        val report = evaluateDrift(days, "Understand my tired days")
        println("state=${report.state} score=${report.score} moved=${report.moved.map { it.signal }}")
        assertEquals(DriftState.DRIFTING, report.state)
        val points = twinPoints(days)
        assertTrue(points.first { it.signal == Signal.SLEEP }.z < -1)
        assertTrue(points.first { it.signal == Signal.LATE_PHONE }.z > 1)
    }

    @Test
    fun discoverFindsThePlantedHabits() {
        val focus = goalLevers(Goal.FOCUS, rows, days, zone)
        println("focus levers: " + focus.map { it.name + " " + it.amount })
        assertTrue(focus.isNotEmpty())
        assertEquals("Instagram", gatewayApps(rows, zone).first().app)
        val next = nextDayCost(days)
        assertTrue(next != null && (next.pickupsChange ?: 0.0) > 0.1)
    }

    @Test
    fun gamingStillStandsOutForHeartRate() {
        val reports = matchedResponses(rows, "")
        val byApp = (0 until reports.length()).map { reports.getJSONObject(it) }.associate { it.getString("app") to it.getDouble("mean_difference_bpm") }
        println("heart: $byApp")
        assertEquals("BGMI", byApp.maxByOrNull { it.value }!!.key)
    }

    @Test
    fun replayShowsYesterdaysTrip() {
        val day = replayDay(rows, last, zone)
        assertEquals(last, day)
        assertTrue(rows.any { it.source == "location" && "MSRIT" in it.title && dayOf(it.start, zone) == last })
    }
}
