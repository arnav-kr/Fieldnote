package dev.fieldnote

import org.junit.Assert.*
import org.junit.Test

class FindingPickTest {
    private val offered = listOf(Finding.GATEWAY, Finding.NEXT_DAY, Finding.CALM)

    @Test
    fun aiPickMustNameAnOfferedFinding() {
        assertEquals(Finding.NEXT_DAY, parsePick("```json\n{\"pick\": \"B\", \"why\": \"Short nights change your whole next day.\"}\n```", offered)?.first)
        assertNull(parsePick("{\"pick\": \"D\", \"why\": \"Something long enough here.\"}", offered))
        assertNull(parsePick("I think B", offered))
    }

    @Test
    fun codePicksByGoalWhenTheAiIsOff() {
        assertEquals(Finding.CALM, codePick(Goal.FOCUS, offered))
        assertEquals(Finding.GATEWAY, codePick(Goal.SLEEP, offered))
        assertEquals(Finding.NEXT_DAY, codePick(Goal.MOVE, offered))
        assertEquals(Finding.CALM, codePick(Goal.SLEEP, listOf(Finding.CALM)))
    }

    @Test
    fun percentagesAreNotMultipliedTwice() {
        val d = DiscoverData(Goal.FOCUS, emptyList(), emptyList(), NextDay(10, 43.0, -16.0), null, null, null)
        assertEquals("The day after a night under 6 h (10 short nights): 43% more phone unlocks and 16% fewer steps", findingText(d, Finding.NEXT_DAY, ShareLevel.NUMBERS))
    }
}
