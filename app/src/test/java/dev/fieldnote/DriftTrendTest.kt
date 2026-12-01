package dev.fieldnote

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class DriftTrendTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val last = LocalDate.of(2026, 11, 30)

    private fun longDays(n: Int = 180) =
        dailySignals(longSampleEvents(last, zone, n), dayRange(last.minusDays((n - 1).toLong()), last), zone)

    @Test
    fun slowRestingHeartRateRiseIsNoted() {
        val trends = longTrends(longDays())
        val hr = trends.single { it.signal == Signal.RESTING_HR }
        assertTrue("change ${hr.change}", hr.change >= 5.0)
        assertTrue(trendText(hr).startsWith("Resting heart rate is"))
        assertNull(trends.firstOrNull { it.signal == Signal.SLEEP }) // sleep stayed the same
        assertNull(trends.firstOrNull { it.signal == Signal.STEPS })
    }

    @Test
    fun theShortAlarmStaysQuietDuringTheSameSlowChange() {
        // The point of two clocks: the 14-day alarm absorbs slow change.
        val days = longDays()
        assertNotEquals(DriftState.DRIFTING, evaluateDrift(days, "Keep my heart healthy").state)
    }

    @Test
    fun notEnoughHistoryMeansNoLongCheck() {
        assertFalse(longCheckReady(longDays(90)))
        assertTrue(longTrends(longDays(90)).isEmpty())
    }

    @Test
    fun onPhoneModelRepliesWithoutJsonAreStillHeldToTheList() {
        assertEquals(LifeTag.ILLNESS, parseTag("ILLNESS"))
        assertEquals(LifeTag.TRAVEL, parseTag("The tag is TRAVEL."))
        assertNull(parseTag("ILLNESS or TRAVEL")) // two tags: rejected
        assertNull(parseTag("sick")) // not a tag name
    }
}
