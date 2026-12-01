package dev.fieldnote

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class DiscoveriesTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val last = LocalDate.of(2026, 11, 30)
    private val events = discoverSampleEvents(last, zone)
    private val days = dailySignals(events, dayRange(last.minusDays(27), last), zone)

    @Test
    fun printAll() {
        Goal.entries.forEach { g -> println("$g: " + goalLevers(g, events, days, zone).joinToString { "${it.name} ${if (it.helps) "+" else "-"}${it.amount} (${it.agreeDays}/${it.withDays})" }) }
        println(gatewayApps(events, zone))
        println(nextDayCost(days))
        println(pickupsByHour(events, zone)?.let { calmestHours(it) })
    }

    @Test
    fun instagramStartsTheLongNights() {
        val g = gatewayApps(events, zone)
        assertEquals("Instagram", g.first().app)
        assertTrue(g.first { it.app == "WhatsApp" }.longNights == 0)
    }

    @Test
    fun shortNightsCostTheNextDay() {
        val n = nextDayCost(days)!!
        assertTrue(n.pickupsChange!! > 10)
        assertTrue(n.stepsChange!! > 5) // more steps after short nights, as in Leota 2025
    }

    @Test
    fun earlyAfternoonIsCalmest() {
        val (best, worst) = calmestHours(pickupsByHour(events, zone)!!)
        assertTrue(best.first in 12..14)
        assertTrue(worst.first in 19..20)
    }

    @Test
    fun morningSocialAppsGoWithMoreUnlocks() {
        val levers = goalLevers(Goal.FOCUS, events, days, zone)
        assertTrue(levers.isNotEmpty())
        assertFalse(levers.first { it.name.startsWith("Social apps") }.helps)
    }
}
