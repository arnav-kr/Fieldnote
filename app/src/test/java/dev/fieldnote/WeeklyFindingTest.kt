package dev.fieldnote

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class WeeklyFindingTest {
    private fun history(): List<Event> = (0..13).flatMap { day ->
        val t=LocalDate.of(2026,11,2).plusDays(day.toLong()).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val high=day%2==0
        listOf(Event("app",t,t+(if(high)60 else 20)*MIN,"App"),
            Event("steps",t,t+MIN,"Steps",if(high)2500.0 else 8000.0))
    }
    @Test fun comparesOnlyRecordedDaysAcrossWeeks(){
        val rows=history()
        val finding=requireNotNull(weeklyFinding(rows,"Find time to move"))
        assertEquals("Fewer steps on days with more phone use",finding.title)
        assertEquals(2,finding.weeks.size)
        assertNull(weeklyFinding(rows.filter { it.source=="steps" },"Find time to move"))
        assertNull(weeklyFinding(rows.take(12),"Find time to move"))
    }
}
