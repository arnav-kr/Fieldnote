package dev.fieldnote

import org.junit.Assert.*
import org.junit.Test

class PatternTest {
    @Test
    fun averagesChangesAcrossComparableDaysAndReportsExceptions() {
        val rows =
            buildList {
                    for (day in 10L..15L) {
                        val start = day * DAY + 18 * 60 * MIN
                        val target = day % 2L == 0L
                        add(
                            Event(
                                "heart",
                                start - MIN,
                                start - MIN,
                                "Heart rate",
                                70.0,
                                id = day * 10,
                            )
                        )
                        add(
                            Event(
                                "app",
                                start,
                                start + 15 * MIN,
                                if (target) "Social" else "Reader",
                                id = day * 10 + 1,
                            )
                        )
                        val during = if (day == 14L) 68.0 else if (target) 81.0 else 72.0
                        add(
                            Event(
                                "heart",
                                start + MIN,
                                start + MIN,
                                "Heart rate",
                                during,
                                id = day * 10 + 2,
                            )
                        )
                    }
                }
                .sortedBy { it.start }
        val result = matchedResponses(rows, "Social").getJSONObject(0)
        assertEquals(3, result.getInt("days"))
        assertEquals(1, result.getInt("days_with_opposite_direction"))
        assertEquals(-4.0, result.getDouble("latest_day_difference_bpm"), .01)
        assertEquals(0, matchedResponses(rows.filter { it.title != "Reader" }, "Social").length())
    }
}
