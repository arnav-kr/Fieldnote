package dev.fieldnote

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class ScienceTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val last = LocalDate.of(2026, 11, 30)

    @Test
    fun sleepMissedIsPlainArithmetic() {
        assertEquals(0, sleepMissedDays(7.5))
        // 1 h short a night for 5 years = 1825 h = 76 days
        assertEquals(76, sleepMissedDays(6.0))
    }

    @Test
    fun bedtimeSpreadNeedsFiveNights() {
        val day = { i: Long, v: Double -> DaySignals(last.minusDays(i), mapOf(Signal.BEDTIME to v)) }
        assertNull(bedtimeSpread((0L until 4L).map { day(it, 300.0) }))
        assertEquals(0.0, bedtimeSpread((0L until 6L).map { day(it, 300.0) })!!, 1e-9)
        assertEquals(30.0, bedtimeSpread(listOf(270.0, 330.0, 270.0, 330.0, 270.0, 330.0).mapIndexed { i, v -> day(i.toLong(), v) })!!, 1e-9)
    }

    @Test
    fun gamingStandsOutInSampleHeartData() {
        val reports = matchedResponses(appHeartSampleEvents(last, zone), "")
        val byApp = (0 until reports.length()).map { reports.getJSONObject(it) }.associate { it.getString("app") to it.getDouble("mean_difference_bpm") }
        assertEquals("BGMI", byApp.maxByOrNull { it.value }!!.key)
        assertTrue(byApp.getValue("BGMI") >= 6)
    }

    @Test
    fun twinShowsTheDrift() {
        val days = dailySignals(driftSampleEvents(last, zone), dayRange(last.minusDays(27), last), zone)
        val points = twinPoints(days)
        assertEquals(6, points.size)
        assertTrue(points.first { it.signal == Signal.SLEEP }.z < -1)
        assertTrue(points.first { it.signal == Signal.LATE_PHONE }.z > 1)
    }

    @Test
    fun everyScienceHasAllFourParts() {
        Sciences.all.forEach { assertTrue(it.key, listOf(it.plain, it.measured, it.found, it.limits, it.model).all { p -> p.isNotBlank() }) }
    }
}
