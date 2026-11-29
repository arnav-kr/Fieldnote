package dev.fieldnote

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class DayReplayTest {
    @Test fun daylightSavingDaysUseTheLocalClock() {
        val zone = ZoneId.of("America/New_York")
        val spring = dayWindow(LocalDate.parse("2025-03-09"), zone, Long.MAX_VALUE)
        val autumn = dayWindow(LocalDate.parse("2025-11-02"), zone, Long.MAX_VALUE)
        assertEquals(23 * 60 * MIN, spring.end - spring.start + 1)
        assertEquals(25 * 60 * MIN, autumn.end - autumn.start + 1)
    }

    @Test fun selectedRecordSurvivesTiedStartTimes() {
        val events = listOf(Event("app", 100, 200, "Maps", id = 1), Event("app", 100, 300, "Music", id = 2))
        val result = investigate("trace_sequence", events, 0, 500, anchor = 100, selectedId = 2)
        assertEquals(2L, result.getLong("anchor_id"))
    }

    @Test fun overlappingSleepWindowsCountOnce(){
        assertEquals(8*60*MIN,sleepMillis(listOf(Event("sleep",0,7*60*MIN,"Sleep"),Event("sleep",6*60*MIN,8*60*MIN,"Sleep"),Event("sleep",9*60*MIN,9*60*MIN,"Sleep"))))
        assertEquals(0L,sleepMillis(emptyList()))
    }

    @Test fun olderRecordsWithPackageNamesGetReadableLabels() {
        assertEquals("Example", momentLabel(Event("app", 0, MIN, "com.example.app")))
        assertEquals("Maps", momentLabel(Event("app", 0, MIN, "Maps")))
    }
}
