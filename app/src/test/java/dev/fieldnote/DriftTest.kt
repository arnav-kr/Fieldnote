package dev.fieldnote

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class DriftTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val last = LocalDate.of(2026, 11, 30)

    private fun sampleDays(normalDays: Int = 21, driftDays: Int = 5): List<DaySignals> {
        val events = driftSampleEvents(last, zone, normalDays, driftDays)
        return dailySignals(events, dayRange(last.minusDays((normalDays + driftDays - 1).toLong()), last), zone)
    }

    @Test
    fun oneDayBecomesTheExpectedNumbers() {
        val day = LocalDate.of(2026, 11, 10)
        val w = dayWindow(day, zone)
        fun at(hour: Double) = w.first + ((hour - 4) * 60 * MIN).toLong()
        val events =
            listOf(
                Event("app", at(10.0), at(11.0), "YouTube"),
                Event("app", at(23.0), at(23.5), "Instagram"),
                Event("pickup", at(9.0), at(9.0), "Phone unlocked", 1.0),
                Event("pickup", at(12.0), at(12.0), "Phone unlocked", 1.0),
                Event("sleep", at(23.5), at(30.5), "Sleep"), // 11:30 pm to 6:30 am
                Event("sleep", at(23.5), at(30.5), "Sleep", detail = "second app"), // same night from a second app
                Event("steps", at(9.0), at(9.0) + 5 * MIN - 1, "Steps", 500.0),
                Event("steps", at(17.0), at(17.0) + 5 * MIN - 1, "Steps", 700.0),
            )
        val row = dailySignals(events, listOf(day), zone).single().values
        assertEquals(7.0, row.getValue(Signal.SLEEP), 0.01) // not 14: overlapping apps are merged
        assertEquals(330.0, row.getValue(Signal.BEDTIME), 0.01) // 11:30 pm is 330 min after 6 pm
        assertEquals(90.0, row.getValue(Signal.PHONE), 0.01)
        assertEquals(30.0, row.getValue(Signal.LATE_PHONE), 0.01)
        assertEquals(2.0, row.getValue(Signal.PICKUPS), 0.01)
        assertEquals(1200.0, row.getValue(Signal.STEPS), 0.01)
        assertEquals(480.0, row.getValue(Signal.LONGEST_SIT), 1.0) // 9:05 am to 5:05 pm with no movement
        assertNull(row[Signal.RESTING_HR]) // no heart readings
    }

    @Test
    fun plantedDriftIsFound() {
        val report = evaluateDrift(sampleDays(), "Help me sleep better")
        assertEquals(DriftState.DRIFTING, report.state)
        assertTrue("score ${report.score}", report.score >= DRIFT_AT)
        assertTrue(report.daysInARow >= 3)
        val moved = report.moved.map { it.signal }
        assertTrue(moved.toString(), Signal.SLEEP in moved)
        assertTrue(moved.toString(), Signal.LATE_PHONE in moved)
    }

    @Test
    fun ordinaryDaysAreNeverCalledDrifting() {
        val days = sampleDays(normalDays = 26, driftDays = 0)
        for (end in 8..days.lastIndex) {
            val report = evaluateDrift(days.subList(0, end + 1), "Help me sleep better")
            assertNotEquals("day $end score ${report.score}", DriftState.DRIFTING, report.state)
        }
    }

    @Test
    fun tooFewDaysMeansLearning() {
        val days = sampleDays(normalDays = 4, driftDays = 0)
        assertEquals(DriftState.LEARNING, evaluateDrift(days, "Help me sleep better").state)
    }

    @Test
    fun missingDaysDoNotBreakIt() {
        val days = sampleDays().mapIndexed { i, d -> if (i % 4 == 1) DaySignals(d.day, emptyMap()) else d }
        val report = evaluateDrift(days, "Help me sleep better")
        assertNotEquals(DriftState.LEARNING, report.state)
    }

    @Test
    fun goalDoesNotChangeTheAlarmOnlyTheOrder() {
        val days = sampleDays()
        val sleepGoal = evaluateDrift(days, "Help me sleep better")
        val moveGoal = evaluateDrift(days, "Help me move more")
        assertEquals(sleepGoal.score, moveGoal.score, 1e-9)
        assertEquals(sleepGoal.state, moveGoal.state)
        assertTrue(sleepGoal.moved.first().signal in goalSignals("Help me sleep better"))
        assertTrue(moveGoal.moved.first().signal in goalSignals("Help me move more"))
    }

    @Test
    fun goodNightsVsBadNightsFindsThePlantedHabit() {
        val contrast = goalContrast(sampleDays(normalDays = 21, driftDays = 0), "Help me sleep better")!!
        assertEquals(Signal.SLEEP, contrast.outcome)
        val late = contrast.differences.first { it.signal == Signal.LATE_PHONE }
        assertTrue("best ${late.bestDays} worst ${late.worstDays}", late.worstDays > late.bestDays + 10)
    }

    @Test
    fun templateSaysWhatMovedInPlainWords() {
        val text = driftTemplate(evaluateDrift(sampleDays(), "Help me sleep better"))
        assertTrue(text, text.startsWith("Drifting for"))
        assertTrue(text, "Sleep is" in text && "below your normal" in text)
    }

    @Test
    fun todayIsNotJudgedUntilItIsOver() {
        val today = last.plusDays(1)
        val elevenAm = dayWindow(today, zone).first + 7 * 60 * MIN
        assertEquals(last, lastCompleteDay(elevenAm, zone))
        assertEquals(last.minusDays(1), lastCompleteDay(dayWindow(today, zone).first - 1, zone)) // 3:59 am still belongs to yesterday
        // A drift that is four days old stays a drift on the morning of day five.
        val past = driftSampleEvents(last, zone, 21, 4)
        val day = lastCompleteDay(elevenAm, zone)
        val report = evaluateDrift(dailySignals(past, dayRange(day.minusDays(27), day), zone), "")
        assertEquals(DriftState.DRIFTING, report.state)
        assertTrue(Signal.SLEEP in report.moved.map { it.signal })
    }
}
