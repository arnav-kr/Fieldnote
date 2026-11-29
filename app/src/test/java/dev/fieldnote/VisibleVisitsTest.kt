package dev.fieldnote

import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class VisibleVisitsTest {
    @Test fun datedVisitAndAmbiguousRows(){
        val day=LocalDate.of(2026,11,26)
        assertEquals(day,VisibleVisits.day("Thursday, November 26, 2026"))
        val e=requireNotNull(VisibleVisits.visit(listOf("College","9:05 AM – 1:20 PM"),day,ZoneOffset.UTC))
        assertEquals("College",e.title)
        assertEquals(255*MIN,e.end-e.start)
        assertNull(VisibleVisits.visit(listOf("College","9:05 – 1:20 PM"),day,ZoneOffset.UTC))
        assertNull(VisibleVisits.visit(listOf("College","9:00 – 10:00","10:30 – 11:00"),day,ZoneOffset.UTC))
    }
}
