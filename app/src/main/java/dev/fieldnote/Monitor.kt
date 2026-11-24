package dev.fieldnote

import java.time.Instant
import java.time.ZoneId

data class Decision(val hold: Boolean, val reason: String)

fun evaluateSession(
    goal: String,
    pkg: String,
    label: String,
    start: Long,
    now: Long,
    history: List<Event>,
    muted: Boolean,
): Decision {
    val available = history.filter { it.seen <= now && it.end <= now }
    val recent = available.filter { it.end >= now - 45 * MIN }
    val pulse = recent.filter { it.source == "heart" }
    val before = pulse.lastOrNull { it.start <= start && start - it.start <= 12 * MIN }
    val after = pulse.lastOrNull { it.start > start && now - it.start <= 5 * MIN }
    val motion =
        recent.any {
            (it.source == "location" && it.value > 1.2 || it.source == "steps" && it.value > 40) &&
                now - it.end <= 3 * MIN
        }
    val byId = available.associateBy { it.id }
    val feedback =
        available
            .filter { it.source == "note" }
            .filter { note ->
                val decision = byId[note.detail.removePrefix("Episode ").toLongOrNull()]
                decision != null &&
                    available.any {
                        it.source == "app" && it.start == decision.start && it.detail == pkg
                    }
            }
            .takeLast(3)
    val absorbed =
        feedback.takeLast(2).let { it.size == 2 && it.all { n -> n.title == "Absorbed" } }
    val requiresPulse =
        Regex("heart rate|\\bhr\\b|pulse", RegexOption.IGNORE_CASE).containsMatchIn(goal)
    val tired = Regex("tired|fatigue|sleep", RegexOption.IGNORE_CASE).containsMatchIn(goal)
    val hour = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).hour
    val eveningOnly = goal.contains("evening", true)
    val recovering = before != null && after != null && after.value <= before.value - 5
    val hold =
        muted ||
            motion ||
            recovering ||
            absorbed ||
            requiresPulse && (before == null || after == null || after.value < before.value + 5) ||
            eveningOnly && hour < 17
    val explanation = buildList {
        add("$label has been open for ${(now-start)/MIN} minutes.")
        if (before != null && after != null)
            add(
                "Before the session your watch read ${before.value.toInt()} bpm, then ${after.value.toInt()} bpm at ${clock(after.start)}."
            )
        when {
            muted -> add("You muted this app.")
            motion -> add("Movement was recorded in the last three minutes.")
            recovering -> add("The reading is falling from before the session.")
            absorbed -> add("You marked the last two similar sessions as absorbed.")
            requiresPulse && (before == null || after == null) ->
                add("Comparable fresh heart readings are missing.")
            eveningOnly && hour < 17 -> add("Your monitor is set for evenings.")
        }
        if (tired)
            available
                .lastOrNull { it.source == "sleep" && now - it.end < DAY }
                ?.let { add("Your last recorded sleep lasted ${(it.end-it.start)/MIN} minutes.") }
        if (!hold && feedback.any { it.title == "Tense" })
            add("You marked an earlier session in this app as tense.")
    }
    return Decision(hold, explanation.joinToString(" "))
}
