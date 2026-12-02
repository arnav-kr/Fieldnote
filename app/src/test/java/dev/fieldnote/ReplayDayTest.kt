package dev.fieldnote

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class ReplayDayTest {
    @Test
    fun replayOpensTheDayTheTodayCardShows() {
        val zone = ZoneId.of("Asia/Kolkata")
        val today = LocalDate.of(2026, 12, 2)
        fun at(day: LocalDate, hour: Int, minute: Int = 0) = day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
        val yesterday = today.minusDays(1)
        // 1:30 am: the newest record is from 12:40 am, still part of yesterday's 4 am to 4 am day.
        val late = listOf(Event("app", at(yesterday, 22), at(yesterday, 23), "YouTube"), Event("app", at(today, 0, 40), at(today, 1, 0), "Instagram"))
        assertEquals(yesterday, replayDay(late, today, zone))
        // Morning before anything synced today: yesterday too, not an empty today.
        assertEquals(yesterday, replayDay(late.take(1), today, zone))
        assertEquals(today, replayDay(late + Event("app", at(today, 9), at(today, 10), "Chrome"), today, zone))
        assertEquals(today, replayDay(emptyList(), today, zone))
    }
}
