package dev.fieldnote

import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject

private data class SessionResponse(
    val app: Event,
    val change: Double,
    val hour: Int,
    val evidence: List<Long>,
)

// Within-person comparisons use changes from pre-session pulse and match on clock time.
// With sparse movement coverage, the result explicitly leaves exertion unresolved.
fun matchedResponses(events: List<Event>, term: String): JSONArray {
    val bucket = 60 * MIN
    val indexed =
        events
            .filter { it.source == "heart" || it.source == "location" || it.source == "steps" }
            .groupBy { it.start / bucket }
    val responses =
        events
            .filter { it.source == "app" && it.end - it.start in 5 * MIN..120 * MIN }
            .mapNotNull { app ->
                val nearby =
                    ((app.start - 10 * MIN) / bucket..app.end / bucket).flatMap {
                        indexed[it].orEmpty()
                    }
                if (
                    nearby.any {
                        it.end >= app.start &&
                            it.start <= app.end &&
                            (it.source == "location" && it.value > 1.2 ||
                                it.source == "steps" && it.value > 40)
                    }
                )
                    return@mapNotNull null
                val before =
                    nearby.lastOrNull {
                        it.source == "heart" && it.start in app.start - 10 * MIN..app.start
                    } ?: return@mapNotNull null
                val during =
                    nearby.filter {
                        it.source == "heart" && it.start > app.start && it.start <= app.end
                    }
                if (during.isEmpty()) return@mapNotNull null
                val hour = Instant.ofEpochMilli(app.start).atZone(ZoneId.systemDefault()).hour
                SessionResponse(
                    app,
                    during.map { it.value }.average() - before.value,
                    hour,
                    listOf(app.id, before.id) + during.map { it.id },
                )
            }
    val reports = JSONArray()
    for ((name, same) in responses.groupBy { it.app.title }) {
        if (term.isNotBlank() && !name.contains(term, true)) continue
        val byDay = same.groupBy { date(it.app.start) }.toSortedMap()
        if (byDay.size < 3) continue
        val pairs =
            byDay.values.mapNotNull { day ->
                val focus = day.last()
                val control =
                    responses
                        .filter {
                            it.app.title != name &&
                                date(it.app.start) != date(focus.app.start) &&
                                minOf(abs(it.hour - focus.hour), 24 - abs(it.hour - focus.hour)) <=
                                    1
                        }
                        .minByOrNull {
                            abs((it.app.end - it.app.start) - (focus.app.end - focus.app.start))
                        }
                control?.let { focus to it }
            }
        if (pairs.size < 3) continue
        val differences = pairs.map { it.first.change - it.second.change }
        reports.put(
            JSONObject()
                .put("app", name)
                .put("days", pairs.size)
                .put("mean_difference_bpm", differences.average())
                .put("latest_day_difference_bpm", differences.last())
                .put(
                    "days_with_opposite_direction",
                    differences.count { it * differences.average() < 0 },
                )
                .put(
                    "evidence_ids",
                    JSONArray(pairs.flatMap { it.first.evidence + it.second.evidence }.distinct()),
                )
                .put(
                    "coverage",
                    "Compared with another app near the same hour on a different day. Sessions with recorded movement are excluded. Unobserved exertion is possible.",
                )
        )
    }
    return reports
}
