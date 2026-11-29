package dev.fieldnote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConversationalTextTest {
    @Test fun chatKeepsProseAndHidesInvestigationPayloads() {
        assertEquals("Your evenings varied.", conversationalText("Your evenings varied."))
        assertEquals("Your evenings varied.", conversationalText("""{"answer":"Your evenings varied."}"""))
        assertNull(conversationalText("""{"observed_days":[{"episodes":6}]}"""))
        assertNull(conversationalText("Here are the results.\n" + """{"matches":2}"""))
        assertNull(conversationalText("```json\n{\"matches\":2}\n```"))
    }
}
