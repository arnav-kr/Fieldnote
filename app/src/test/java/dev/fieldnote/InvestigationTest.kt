package dev.fieldnote

import org.junit.Assert.*
import org.junit.Test

class InvestigationTest {
    private val start = 100 * DAY
    private val now = start + 25 * MIN

    private fun sample(source: String, time: Long, value: Double, received: Long = time) =
        Event(source, time, time, source, value, seen = received)

    @Test fun correctionAppearsOnlyAfterItWasKnown() {
        val trip = Event("location", 1, 2, "Walk", seen = 3, id = 1)
        val first = Event("note", 1, 2, "Bus", detail = "Episode 1", seen = 4, id = 2)
        val last = first.copy(title = "Tram", seen = 6, id = 3)
        val rows = listOf(last, trip, first)
        assertFalse(correctedMomentDescriptions(rows, 3)(trip).contains("correction"))
        assertTrue(correctedMomentDescriptions(rows, 5)(trip).startsWith("Your correction: Bus"))
        assertTrue(correctedMomentDescriptions(rows, 6)(trip).startsWith("Your correction: Tram"))
    }

    @Test
    fun modelGetsMeasuredTrendAcrossWindowWithoutRawHistory() {
        val readings = (0..9).map { sample("heart", start + it * DAY, 65.0 + it) }
        val result = investigate("trend", readings, start, start + 10 * DAY, source = "heart")
        val context = analysisContext(result, 2)
        val days = context.getJSONObject("observed_days")
        assertEquals(10, days.getInt("total"))
        val sample = days.getJSONArray("sample")
        assertEquals(2, sample.length())
        assertEquals(65.0, sample.getJSONObject(0).getDouble("mean_bpm"), 0.001)
        assertEquals(74.0, sample.getJSONObject(1).getDouble("mean_bpm"), 0.001)
        assertFalse(context.has("evidence"))
    }

    @Test
    fun replayExcludesDelayedBatchesAndLaterCorrections() {
        val observations =
            listOf(
                sample("heart", start, 80.0, now + DAY),
                sample("heart", now, 84.0),
                sample("note", start, 0.0, now + MIN),
            )
        val result = investigate("replay_as_of", observations, start, now + DAY, anchor = now)
        assertEquals(1, result.getJSONArray("evidence").length())
    }

    @Test
    fun decreasingPulseAndMovementSuppressCheckIns() {
        val pulse = listOf(sample("heart", start - MIN, 106.0), sample("heart", now - MIN, 79.0))
        assertTrue(evaluateSession("HR", "app", "Social", start, now, pulse, false).hold)
        assertTrue(
            evaluateSession(
                    "Phone use",
                    "app",
                    "Social",
                    start,
                    now,
                    listOf(sample("location", now - MIN, 2.0)),
                    false,
                )
                .hold
        )
        assertFalse(
            evaluateSession("Phone use", "app", "Social", start, now, emptyList(), false).hold
        )
    }

    @Test
    fun staleHeartRateCannotTriggerPulseGoal() {
        val samples =
            listOf(sample("heart", start - MIN, 70.0), sample("heart", now - 12 * MIN, 99.0))
        assertTrue(evaluateSession("Watch my HR", "a", "Social", start, now, samples, false).hold)
    }

    @Test
    fun pastFeedbackChangesFutureDeliveryOnlyForMatchingApp() {
        val history =
            (1L..2L).flatMap { id ->
                val t = start - id * DAY
                listOf(
                    Event("app", t, t + 25 * MIN, "Example", detail = "a", seen = t + 25 * MIN),
                    Event("decision", t, t + 25 * MIN, "Check-in", seen = t + 25 * MIN, id = id),
                    Event(
                        "note",
                        t,
                        t + 25 * MIN,
                        "Absorbed",
                        detail = "Episode " + id,
                        seen = t + 26 * MIN,
                    ),
                )
            }
        assertTrue(evaluateSession("phone", "a", "Example", start, now, history, false).hold)
        assertFalse(evaluateSession("phone", "b", "Other", start, now, history, false).hold)
    }

    @Test
    fun alternativesUseHistoricalPairsAndLeaveRowsIntact() {
        val t = start - DAY
        val rows =
            listOf(
                Event("app", t - 30 * MIN, t, "News", seen = t, id = 1),
                Event(
                    "sleep",
                    t + 60 * MIN,
                    t + 9 * 60 * MIN,
                    "Sleep",
                    seen = t + 9 * 60 * MIN,
                    id = 2,
                ),
            )
        val copy = rows.toList()
        val result = investigate("explore_branch", rows, t - DAY, now, anchor = start)
        assertEquals(1, result.getJSONArray("comparable_evenings").length())
        assertEquals(copy, rows)
    }
}
