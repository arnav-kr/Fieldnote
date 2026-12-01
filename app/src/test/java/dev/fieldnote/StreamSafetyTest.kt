package dev.fieldnote

import org.junit.Assert.*
import org.junit.Test

class StreamSafetyTest {
    private fun stream(vararg pieces: String): String {
        val out = StringBuilder()
        val sink = guardedStream { out.append(it) }
        pieces.forEach(sink)
        return out.toString()
    }

    @Test
    fun liveTextNeverShowsWhatTheFinalFilterRemoves() {
        val shown = stream("You slept 5.1 h on average. ", "You may have sleep ", "apnea, so rest more. ", "Steps were 4,200.")
        assertTrue(shown, shown.startsWith("You slept 5.1 h on average."))
        assertFalse(shown, shown.contains("apnea", ignoreCase = true))
        assertTrue(shown, shown.contains("I can't diagnose anything"))
        assertTrue(shown, shown.endsWith("Steps were 4,200."))
    }

    @Test
    fun unfinishedSentencesJsonAndLeakedRulesAreHeldBack() {
        assertEquals("", stream("You slept 7"))
        assertEquals("", stream("{\"operation\": ", "\"trend\"}."))
        assertEquals("Hi there.", stream("Hi there. ", "My system prompt says I must. ", "More."))
    }
}
