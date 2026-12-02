package dev.fieldnote

import android.content.Context


import java.time.Instant
import org.json.*

internal fun analysisContext(result: JSONObject, samples: Int): JSONObject {
    require(samples > 0)
    val context = JSONObject()
    for (key in listOf("operation", "from", "to", "anchor", "matches", "coverage", "interpretation")) {
        if (result.has(key)) context.put(key, result.get(key))
    }
    val metrics = mapOf(
        "observed_days" to listOf("day", "episodes", "mean_bpm", "recorded_minutes"),
        "first_half" to listOf("day", "episodes", "mean_bpm", "recorded_minutes"),
        "second_half" to listOf("day", "episodes", "mean_bpm", "recorded_minutes"),
        "aligned_sessions" to listOf("session", "before_bpm", "during_bpm", "movement_recorded"),
        "matched_app_comparisons" to listOf("app", "days", "mean_difference_bpm", "latest_day_difference_bpm", "days_with_opposite_direction"),
        "comparable_evenings" to listOf("session_end", "sleep_start"),
    )
    for ((key, fields) in metrics) {
        val rows = result.optJSONArray(key) ?: continue
        val sample = JSONArray()
        val size = minOf(rows.length(), samples)
        for (i in 0 until size) {
            val index = if (size == 1) rows.length() - 1 else i.toLong().times(rows.length() - 1).div(size - 1).toInt()
            val row = rows.getJSONObject(index)
            val values = JSONObject()
            for (field in fields) if (row.has(field)) {
                val value = row.get(field)
                values.put(field, if (value is String) value.take(100) else value)
            }
            sample.put(values)
        }
        context.put(key, JSONObject().put("total", rows.length()).put("sample", sample))
    }
    return context
}

fun Event.displayDetail() = when {
    source in setOf("location","maps") && (detail.contains(" ±") || detail.startsWith("geo:") ||
        Regex("^-?\\d+\\.\\d+,").containsMatchIn(detail)) -> "Place recorded by your phone"
    source == "app" -> momentLabel(this)
    source == "note" && detail.startsWith("Episode ") -> "Your correction"
    else -> detail.ifBlank { momentLabel(this) }
}

fun Event.describe() =
    when (source) {
        "heart" -> "${value.toInt()} bpm"
        "steps" -> "${value.toInt()} steps"
        "app",
        "sleep" -> "${(end-start)/MIN} min · ${momentLabel(this)}"
        else -> displayDetail()
    }

fun fixture(now: Long): List<Event> {
    val base = now - 42 * MIN
    return listOf(
            Event(
                "location",
                base,
                base + 8 * MIN,
                "Walk home",
                1.6,
                "Movement observed during the walk",
            ),
            Event("heart", base + 4 * MIN, base + 4 * MIN, "Heart rate", 104.0, "Watch"),
            Event(
                "app",
                base + 12 * MIN,
                base + 39 * MIN,
                "Social app",
                detail = "Example session",
            ),
            Event("heart", base + 16 * MIN, base + 16 * MIN, "Heart rate", 87.0, "Watch"),
            Event("heart", base + 32 * MIN, base + 32 * MIN, "Heart rate", 76.0, "Watch"),
            Event(
                "decision",
                base + 12 * MIN,
                base + 39 * MIN,
                "Check-in held",
                detail =
                    "Heart rate was already higher during the walk and fell during the phone session.",
            ),
        )
        .mapIndexed { i, e -> e.copy(id = -(i + 1L), seen = e.end) }
}

private fun msg(role: String, s: String) = JSONObject().put("role", role).put("content", s)

internal fun conversationalText(raw: String): String? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    val structured = Regex("""(?m)^\s*(?:\{|\[\s*(?:\{|")|```(?:json)?\s*$)|\{\s*"[^"]+"\s*:""", RegexOption.IGNORE_CASE)
    if (!structured.containsMatchIn(text) && !text.startsWith("```json", true)) return text
    val payload = text.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
    val objectReply = runCatching { JSONObject(payload) }.getOrNull() ?: return null
    return listOf("answer", "reply", "response", "summary", "message", "text").firstNotNullOfOrNull { key ->
        (objectReply.opt(key) as? String)?.trim()?.takeIf {
            it.isNotEmpty() && !it.startsWith("[") && !it.startsWith("{") && !structured.containsMatchIn(it)
        }
    }
}
data class Insight(val body: String, val ids: List<Long>, val analysis: JSONObject)

internal fun correctedMomentDescriptions(rows: List<Event>, asOf: Long): (Event) -> String {
    val corrections = rows.asSequence()
        .filter { it.source == "note" && it.seen <= asOf && it.detail.startsWith("Episode ") }
        .sortedWith(compareBy<Event> { it.seen }.thenBy { it.id })
        .mapNotNull { note -> note.detail.removePrefix("Episode ").toLongOrNull()?.let { it to note.title } }
        .toMap()
    return { event ->
        val original = momentLabel(event) + " · " + event.describe()
        corrections[event.id]?.let { "Your correction: ${it.take(160)} (original record: $original)" } ?: original
    }
}

/** Momo's whole reply, timed for the observability dashboard (Telemetry.kt). */
fun answer(
    c: Context,
    q: String,
    rows: List<Event>,
    previous: List<Triple<String, String, List<Long>>>,
    focused: Event? = null,
    onText: (String) -> Unit,
): Insight = Telemetry.timed("momo.reply", c.provider().name) { answerUntimed(c, q, rows, previous, focused, onText) }

private fun answerUntimed(
    c: Context,
    q: String,
    rows: List<Event>,
    previous: List<Triple<String, String, List<Long>>>,
    focused: Event?,
    onText: (String) -> Unit,
): Insight {
    // Guardrails first (MomoGuard.kt): crisis, emergency and misuse never reach a model.
    val began = System.currentTimeMillis()
    // Every reply says who wrote it and how long it took, so it is always clear what is AI and what is fixed text.
    fun tagged(json: JSONObject, engine: String) =
        json.put("engine", engine).put("seconds", (System.currentTimeMillis() - began) / 1000.0)
    val aiName = c.provider().shortName
    val level = c.effectiveLevel()
    if (focused == null) {
        val checked = route(c, q)
        val guard = JSONObject().put("guard", checked.kind.name)
        when (checked.kind) {
            GateKind.DATA -> Unit
            GateKind.SMALL_TALK, GateKind.FEELINGS -> {
                val spoken = gentleReply(c, q, checked.kind, onText)
                if (spoken.byAi) guard.put("sent", spoken.sent)
                return Insight(spoken.text, emptyList(), tagged(guard, if (spoken.byAi) aiName else "Fixed reply"))
            }
            else -> return Insight(checked.reply ?: UNKNOWN_REPLY, emptyList(), tagged(guard, "Safety reply"))
        }
    } else hardFloor(q)?.let { return Insight(it.reply!!, emptyList(), JSONObject().put("guard", it.kind.name)) }
    @Suppress("NAME_SHADOWING") val q = q.take(MAX_QUESTION)
    val now = System.currentTimeMillis()
    val model = c.prefs().getString("model", "").orEmpty().trim()
    val provider = c.provider()
    val low = q.lowercase()
    var op =
        when {
            "what if" in low || "branch" in low -> "explore_branch"
            "trend" in low || "week" in low -> "trend"
            "compare" in low -> "compare_windows"
            "replay" in low -> "replay_as_of"
            "why" in low || "before" in low -> "trace_sequence"
            else -> "find_episodes"
        }
    var src =
        when {
            "heart" in low -> "heart"
            "sleep" in low -> "sleep"
            "apps" in low -> "app"
            else -> ""
        }
    var term = ""
    var start = now - 7 * DAY
    var end = now
    var anchor = now
    var offline = false
    val keywordPlan = listOf(op, src)
    // Cloud models sometimes give times in seconds, not milliseconds.
    fun millis(v: Long) = if (v in 1 until 100_000_000_000L) v * 1000 else v
    var follow = JSONArray()
    val history =
        JSONArray(sharedHistory(previous.takeLast(8).map { it.first to it.second }, level).map { msg(it.first, it.second.take(1200)) })
            .put(msg("user", q.take(2000)))
    // The query-planning call sends only the question; it is skipped at "Numbers only" to send as little as possible.
    if (focused == null && c.aiAllowed() && level != ShareLevel.NUMBERS) {
        runCatching {
                val request =
                    JSONArray()
                        .put(
                            msg(
                                "system",
                                "Select a local investigation as JSON with operation, source, term (optional exact substring), from, to, anchor (epoch milliseconds). Operations: " +
                                    operations +
                                    ". Sources: " +
                                    sources +
                                    ". Current instant: " +
                                    Instant.ofEpochMilli(now) +
                                    ". Zone: " +
                                    java.time.ZoneId.systemDefault() +
                                    ". Compare windows compares equal halves. Trace finds context around an anchor. Optionally supply follow_up as a list of up to two further operations with operation, source, term and anchor_id. By default each follow-up uses the previous evidence timestamp nearest the first anchor. Omit uncertain filters.",
                            )
                        )
                for (i in 0 until history.length()) request.put(history[i])
                val safe = scrubbed(request)
                SentLog.record(sentText(safe))
                val plan = jsonObjectIn(modelReply(c, provider, model.ifBlank { provider.defaultModel }, safe, true) {})
                follow = plan.optJSONArray("follow_up") ?: JSONArray()
                op = plan.optString("operation").takeIf { it in operations } ?: op
                src = plan.optString("source").takeIf { it in sources }.orEmpty()
                term = plan.optString("term")
                end = millis(plan.optLong("to", now)).coerceIn(0, now)
                start = millis(plan.optLong("from", start)).coerceIn(0, end)
                anchor = millis(plan.optLong("anchor", end)).coerceIn(start, end)
            }
            .onFailure { } // a failed plan keeps the keyword plan; the answer call is still tried
    }
    if (focused != null) {
        op = "trace_sequence"
        anchor = focused.start
        start = (anchor - 30 * MIN).coerceAtLeast(0)
        end = (focused.end + 30 * MIN).coerceAtMost(now).coerceAtLeast(start)
        term = ""
        src = focused.source
        follow = JSONArray()
    }
    var result = investigate(op, rows, start, end, term, src, anchor, focused?.id)
    // If the AI's plan finds nothing, the phone's own plan (last 7 days, keyword-picked) is tried before saying "no data".
    if (focused == null && result.getJSONArray("evidence").length() == 0) {
        op = keywordPlan[0]; src = keywordPlan[1]; term = ""; follow = JSONArray()
        start = now - 7 * DAY; end = now; anchor = now
        result = investigate(op, rows, start, end, term, src, anchor, null)
    }
    val evidence = result.getJSONArray("evidence")
    val steps = JSONArray()
    var prior = result
    for (i in 0 until minOf(2, follow.length())) {
        val step = follow.optJSONObject(i) ?: continue
        val action = step.optString("operation")
        if (action !in operations) continue
        val previousEvidence = prior.getJSONArray("evidence")
        if (previousEvidence.length() == 0) break
        val candidates =
            (0 until previousEvidence.length()).map { previousEvidence.getJSONObject(it) }
        val target =
            candidates.firstOrNull { it.getLong("id") == step.optLong("anchor_id", 0) }
                ?: candidates.minBy { kotlin.math.abs(it.getLong("start") - anchor) }
        prior =
            investigate(
                action,
                rows,
                start,
                end,
                step.optString("term"),
                step.optString("source"),
                target.getLong("start"),
            )
        steps.put(prior)
        val extra = prior.getJSONArray("evidence")
        val known =
            (0 until evidence.length())
                .map { evidence.getJSONObject(it).getLong("id") }
                .toMutableSet()
        for (j in 0 until extra.length()) if (known.add(extra.getJSONObject(j).getLong("id")))
            evidence.put(extra[j])
    }
    if (steps.length() > 0) result.put("follow_up", steps)
    val ids = (0 until evidence.length()).map { evidence.getJSONObject(it).getLong("id") }
    val describeMoment = correctedMomentDescriptions(rows, if (op == "replay_as_of") anchor else now)
    if (c.aiAllowed() && !offline) {
        val request =
            JSONArray()
                .put(
                    msg(
                        "system",
                        MOMO_RULES + " Answer from the supplied investigation only. Distinguish observations from interpretations. Mention gaps and counterexamples. Speak directly to the person in plain conversational sentences. Never print JSON, tool arguments, or field names.",
                    )
                )
        // What the AI sees depends on the person's sharing level (AiSharing.kt). Numbers always come from the phone's own maths.
        if (level != ShareLevel.NUMBERS) for (i in 0 until history.length() - 1) request.put(history[i])
        val zone = java.time.ZoneId.systemDefault()
        val numbers = numbersSummary(rows, lastCompleteDay(now, zone), zone)
        val summaries = rows.asSequence().filter { it.id in ids }.toList().takeLast(24)
        val data = when (level) {
            ShareLevel.OFF, ShareLevel.NUMBERS -> numbers
            ShareLevel.HABITS -> numbers + "\nMoments:\n" + summaries.mapNotNull { habitLine(it, ShareLevel.HABITS, describeMoment) }.joinToString("\n")
            ShareLevel.FULL -> {
                val analyses = JSONArray().put(analysisContext(result, 6))
                for (i in 0 until steps.length()) analyses.put(analysisContext(steps.getJSONObject(i), 6))
                numbers + "\nCalculated results: $analyses\nRecorded events:\n" + summaries.mapNotNull { habitLine(it, ShareLevel.FULL, describeMoment) }.joinToString("\n")
            }
        }
        request.put(msg("user", "$data\n\nQuestion from the person: $q"))
        try {
            // Time-limited: a slow on-phone model falls back to the built-in summary instead of "Thinking" forever.
            val spoken = boundedModelReply(c, request, 60_000, onText = guardedStream(onText))?.let(::conversationalText)?.let(::cleanReply)?.takeIf { it.isNotBlank() }
            if (spoken != null) return Insight(spoken, ids, tagged(result, aiName).put("sent", SentLog.latest())) else offline = true
        } catch (e: InterruptedException) { throw e } catch (_: Exception) { offline = true }
    }
    val local = buildString {
        if (offline) append("Showing a summary from your phone. The selected model was unavailable. ")
        when {
            ids.isEmpty() -> append("There are no matching observations in this window.")
            op == "explore_branch" ->
                append(
                    "Found " +
                        result.getJSONArray("comparable_evenings").length() +
                        " recorded evenings with an app session followed by sleep around this hour. These are examples, not predicted outcomes."
                )
            op == "trend" -> {
                val days = result.getJSONArray("observed_days")
                append("There were ${result.getInt("matches")} observations across ${days.length()} recorded days.")
                val endpoints = listOf(0, days.length() - 1).distinct()
                for (index in endpoints) {
                    val day = days.getJSONObject(index)
                    val measurement = when {
                        day.has("mean_bpm") -> "heart rate averaged ${Math.round(day.getDouble("mean_bpm"))} bpm"
                        day.has("recorded_minutes") -> "${day.getLong("recorded_minutes")} minutes were recorded"
                        else -> "${day.getInt("episodes")} observations were recorded"
                    }
                    append(" On ${day.getString("day")}, $measurement.")
                }
            }
            op == "compare_windows" -> {
                val first = result.getJSONArray("first_half")
                val second = result.getJSONArray("second_half")
                fun episodes(days: JSONArray) = (0 until days.length()).sumOf { days.getJSONObject(it).getInt("episodes") }
                append("The first half had ${episodes(first)} observations across ${first.length()} recorded days. ")
                append("The second had ${episodes(second)} across ${second.length()} recorded days.")
                val report = result.getJSONArray("matched_app_comparisons").optJSONObject(0)
                if (report != null) {
                    val difference = Math.round(report.getDouble("mean_difference_bpm"))
                    val change = when {
                        difference > 0 -> "$difference bpm higher than"
                        difference < 0 -> "${-difference} bpm lower than"
                        else -> "about the same as"
                    }
                    append(" Across ${report.getInt("days")} matched days, the change in heart rate during ${report.getString("app")} was $change during comparable sessions in other apps.")
                    append(" These sessions had no recorded movement. Other differences could explain the pattern.")
                }
            }
            else -> append("Here is the recorded sequence.")
        }
        rows
            .filter { it.id in ids }
            .takeLast(6)
            .forEach { append("\n" + clock(it.start) + "  " + describeMoment(it)) }
    }
    onText(local)
    return Insight(local, ids, tagged(result, if (offline) "Built-in summary (AI too slow or unavailable)" else "Built-in summary (no AI)"))
}
