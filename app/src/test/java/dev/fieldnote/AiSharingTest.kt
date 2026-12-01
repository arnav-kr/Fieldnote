package dev.fieldnote

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class AiSharingTest {
    @Test
    fun neverSentAtAnyLevelIsRemoved() {
        val s = scrub("at 12.9716,77.5946 ±12 m, mail me at riya@gmail.com or call +91 98450 12345, see https://x.y/z")
        assertFalse(s, s.contains("12.9716") || s.contains("@gmail") || s.contains("98450") || s.contains("https"))
    }

    @Test
    fun placesAreGeneralisedBelowFull() {
        assertEquals("home", generalPlace("Home"))
        assertEquals("on the move", generalPlace("In motion"))
        assertEquals("a place", generalPlace("Koramangala hostel"))
    }

    @Test
    fun eachLevelSendsOnlyWhatItAllows() {
        val e = Event("location", 1_000, 2_000, "Koramangala hostel", detail = "12.93,77.62 ±10 m")
        assertNull(habitLine(e, ShareLevel.NUMBERS) { it.title })
        assertTrue(habitLine(e, ShareLevel.HABITS) { it.title }!!.endsWith("a place"))
        val full = habitLine(e, ShareLevel.FULL) { it.title + " " + it.detail }!!
        assertTrue(full.contains("Koramangala"))
        assertFalse(full.contains("77.62")) // still no GPS at full permission
        assertNull(habitLine(Event("google", 1, 2, "searched: fever medicine"), ShareLevel.HABITS) { it.title })
    }

    @Test
    fun numbersOnlySummaryHasNoNamesOrPlaces() {
        val zone = ZoneId.of("Asia/Kolkata"); val last = LocalDate.of(2026, 11, 30)
        val text = numbersSummary(driftSampleEvents(last, zone), last, zone)
        assertTrue(text.contains("sleep"))
        assertFalse(text, text.contains("Instagram") || text.contains("YouTube") || text.contains("Home"))
    }
}
