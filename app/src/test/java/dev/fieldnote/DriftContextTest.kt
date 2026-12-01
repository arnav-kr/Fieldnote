package dev.fieldnote

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class DriftContextTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val last = LocalDate.of(2026, 11, 30)

    @Test
    fun aiAnswerIsAcceptedOnlyFromTheFixedList() {
        assertEquals(LifeTag.ILLNESS, parseTag("Sure! {\"tag\": \"ILLNESS\"}"))
        assertEquals(LifeTag.EXAMS_OR_WORK, parseTag("{\"tag\":\"exams_or_work\"}"))
        assertNull(parseTag("{\"tag\": \"HEARTBREAK\"}")) // not on the list
        assertNull(parseTag("They seem stressed")) // not JSON
    }

    @Test
    fun keywordFallbackUnderstandsCommonRepliesIncludingHinglish() {
        assertEquals(LifeTag.EXAMS_OR_WORK, keywordTag("exams ho rahe hain"))
        assertEquals(LifeTag.ILLNESS, keywordTag("bukhar hai since monday"))
        assertEquals(LifeTag.TRAVEL, keywordTag("was on a train trip"))
        assertEquals(LifeTag.UNSURE, keywordTag("hmm"))
        assertEquals(LifeTag.EXERCISE, keywordTag("started a new workout plan at the gym"))
        assertEquals(LifeTag.UNSURE, keywordTag("I will tell you later"))
    }

    @Test
    fun goalReadingRejectsUnknownSignals() {
        val read = parseGoal("{\"outcome\": \"SLEEP\", \"watch\": [\"LATE_PHONE\", \"MOOD\"]}")!!
        assertEquals(Signal.SLEEP, read.first)
        assertEquals(setOf(Signal.SLEEP, Signal.LATE_PHONE), read.second)
        assertNull(parseGoal("{\"outcome\": \"HAPPINESS\"}"))
    }

    @Test
    fun numbersAloneSayHabitsForTheSampleDrift() {
        val days = dailySignals(driftSampleEvents(last, zone), dayRange(last.minusDays(25), last), zone)
        assertEquals(CodeVerdict.HABITS, codeVerdict(evaluateDrift(days, "Help me sleep better")))
    }

    @Test
    fun momoRemembersALastAnswerAboutTheSameKindOfDrift() {
        val old = contextEvent(1_000, 2_000, LifeTag.EXAMS_OR_WORK, "mid-sems", listOf(Signal.SLEEP))
        val unrelated = contextEvent(3_000, 4_000, LifeTag.TRAVEL, "goa trip", listOf(Signal.STEPS))
        val found = rememberedContext(listOf(old, unrelated), listOf(Signal.SLEEP, Signal.LATE_PHONE), before = 10_000)!!
        assertEquals(LifeTag.EXAMS_OR_WORK, found.tag)
        assertEquals("mid-sems", found.reply)
        assertNull(rememberedContext(listOf(old), listOf(Signal.STEPS), before = 10_000))
    }
}
