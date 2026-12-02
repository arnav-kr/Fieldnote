package dev.fieldnote

import org.junit.Assert.*
import org.junit.Test

class SharingPrivacyTest {
    @Test
    fun habitsLevelKeepsMomosOwnRepliesOnThePhone() {
        val chat = listOf("user" to "Where was I last night?", "assistant" to "11:40 pm  Koramangala hostel · 2 h", "user" to "And before?")
        assertEquals(chat, sharedHistory(chat, ShareLevel.FULL))
        assertEquals(listOf("user" to "Where was I last night?", "user" to "And before?"), sharedHistory(chat, ShareLevel.HABITS))
        assertTrue(sharedHistory(chat, ShareLevel.NUMBERS).isEmpty())
    }

    @Test
    fun seeWhatWasSentShowsThisThreadsOwnRequest() {
        SentLog.record("mine")
        val other = Thread { SentLog.record("someone else's") }
        other.start(); other.join()
        assertEquals("mine", SentLog.latest())
    }
}
