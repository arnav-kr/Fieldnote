package dev.fieldnote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/*
 * "Numbers go to code, words go to AI."
 *
 * - codeVerdict: plain statistics decide what the numbers alone suggest (exercise, habits, body strain, unclear).
 * - tagReply: when Momo asks "anything going on?", the AI understands the person's answer in their own words
 *   (any language) and picks ONE tag from a fixed list. The code rejects anything outside the list and falls
 *   back to keywords when the AI is off.
 * - readGoal: the AI reads a goal written in the person's own words and picks which signals it is about.
 * - rememberedContext: the next time a similar drift happens, Momo recalls what the person said last time.
 */

/** Fixed list the AI must choose from. Keywords are only the fallback when no AI is set up. */
enum class LifeTag(val label: String, val keywords: List<String>) {
    EXAMS_OR_WORK("Exams or work", listOf("exam", "test", "assignment", "deadline", "project", "viva", "submission", "office", "work", "pariksha", "padhai")),
    ILLNESS("Unwell", listOf("sick", "fever", "cold", "flu", "ill", "unwell", "headache", "cough", "covid", "bukhar", "jwara", "tabiyat")),
    TRAVEL("Travel", listOf("travel", "trip", "flight", "train", "journey", "out of town", "vacation", "holiday", "safar")),
    EXERCISE("Exercise", listOf("gym", "workout", "run", "running", "training", "sport", "match", "cricket", "football", "yoga")),
    EVENT("An event", listOf("wedding", "party", "festival", "function", "guests", "shaadi", "celebration", "fest")),
    PERSONAL("Personal or stress", listOf("stress", "family", "breakup", "sad", "anxious", "anxiety", "tension", "personal", "lonely", "fight")),
    NOTHING("Nothing I know of", listOf("nothing", "no idea", "not sure", "dunno", "kuch nahi", "pata nahi", "normal")),
    UNSURE("Not sure", emptyList()),
}

/** Keyword fallback: the first tag whose keyword appears in the reply. */
fun keywordTag(reply: String): LifeTag {
    val r = " " + reply.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ") + " "
    // Whole words only (plus simple plurals), so "will" is not "ill" and "workout" is not "work".
    fun has(k: String) = " $k " in r || " ${k}s " in r || " ${k}es " in r
    return LifeTag.entries.firstOrNull { tag -> tag.keywords.any(::has) } ?: LifeTag.UNSURE
}

/**
 * Accepts only a tag from the fixed list: {"tag": "<NAME>"}, or (small on-phone models sometimes skip the JSON)
 * a reply that names exactly one tag. Anything else is rejected (null).
 */
fun parseTag(raw: String): LifeTag? {
    Regex("\\{[^{}]*\\}").find(raw)?.value?.let { json ->
        val name = runCatching { JSONObject(json).getString("tag").trim().uppercase() }.getOrNull()
        return LifeTag.entries.firstOrNull { it.name == name }
    }
    val upper = raw.uppercase()
    return LifeTag.entries.filter { Regex("(?<![A-Z_])" + it.name + "(?![A-Z_])").containsMatchIn(upper) }.singleOrNull()
}

/** Accepts only {"outcome": SIGNAL, "watch": [SIGNAL, ...]} using known signal names. */
fun parseGoal(raw: String): Pair<Signal, Set<Signal>>? {
    val json = Regex("\\{[^{}]*\\[[^\\]]*\\][^{}]*\\}|\\{[^{}]*\\}").find(raw)?.value ?: return null
    return runCatching {
        val o = JSONObject(json)
        val outcome = Signal.valueOf(o.getString("outcome").trim().uppercase())
        val arr = o.optJSONArray("watch") ?: JSONArray()
        val watch = (0 until arr.length()).mapNotNull { i -> Signal.entries.firstOrNull { it.name == arr.getString(i).trim().uppercase() } }.toSet()
        outcome to (watch + outcome)
    }.getOrNull()
}

private fun turn(role: String, s: String) = JSONObject().put("role", role).put("content", s)

private val modelCalls = java.util.concurrent.Executors.newCachedThreadPool { r -> Thread(r, "Momo model").apply { isDaemon = true } }

/**
 * Every small AI job goes through here, with a time limit. On a slow phone the on-phone model can take a long time
 * (and handles one job at a time), so nothing in the app may wait on it forever: after the limit we fall back to code.
 */
fun boundedModelReply(
    c: Context,
    messages: JSONArray,
    timeoutMs: Long,
    stopWhen: ((String) -> Boolean)? = null,
    onText: (String) -> Unit = {},
): String? {
    if (!c.aiAllowed()) return null // no AI chosen, or sharing is Off: nothing leaves the phone
    val provider = c.provider()
    val model = c.prefs().getString("model", "").orEmpty().trim().ifBlank { provider.defaultModel }
    val safe = scrubbed(messages) // GPS, emails, phone numbers and links never leave the phone
    SentLog.record(sentText(safe))
    return boundedCall(timeoutMs, onText) { live -> modelReply(c, provider, model, safe, false, stopWhen, live) }
}

/**
 * Runs one model job with a time limit. When the limit passes or the person taps stop, the job is cancelled and its
 * streamed text is cut off, so a late reply can never spill into the next message. A stop (interrupt) is passed on.
 */
internal fun <T> boundedCall(timeoutMs: Long, onText: (String) -> Unit, work: ((String) -> Unit) -> T?): T? {
    val live = java.util.concurrent.atomic.AtomicBoolean(true)
    val job = modelCalls.submit<T?> { runCatching { work { piece -> if (live.get()) onText(piece) } }.getOrNull() }
    return try {
        job.get(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
    } catch (e: InterruptedException) {
        throw e
    } catch (_: Exception) {
        null
    } finally {
        live.set(false)
        job.cancel(true)
    }
}

/** Stops generation once a JSON object has closed: these jobs need one small object, not an essay. */
val jsonDone: (String) -> Boolean = { it.contains('{') && it.trimEnd().endsWith("}") }

private fun askModel(c: Context, system: String, user: String, timeoutMs: Long = 25_000): String? =
    boundedModelReply(c, JSONArray().put(turn("system", system)).put(turn("user", user)), timeoutMs, jsonDone)

data class TaggedReply(val tag: LifeTag, val byAi: Boolean, val sent: String = "")

/** The AI's job: understand a free-text answer. Blocking: call off the main thread. */
fun tagReply(c: Context, reply: String, moved: List<Signal>): TaggedReply {
    val system =
        "You label why someone's daily habits changed, from their own words in any language (English, Hindi, Hinglish, Kannada). " +
            "Reply with JSON only: {\"tag\": \"ONE_OF\"} where ONE_OF is one of: " + LifeTag.entries.joinToString { it.name } +
            ". Use UNSURE if the reply does not say. Do not explain.\n" +
            "Examples:\n" +
            "\"mid-sems are going on\" -> {\"tag\": \"EXAMS_OR_WORK\"}\n" +
            "\"bukhar hai since monday\" -> {\"tag\": \"ILLNESS\"}\n" +
            "\"cousin's shaadi this week\" -> {\"tag\": \"EVENT\"}\n" +
            "\"started going to the gym\" -> {\"tag\": \"EXERCISE\"}\n" +
            "\"nothing really\" -> {\"tag\": \"NOTHING\"}"
    val raw = askModel(c, system, "Signals that changed: ${moved.joinToString { it.label }}. Their answer: \"${reply.take(400)}\"")
    val ai = raw?.let(::parseTag)
    return if (ai != null) TaggedReply(ai, true, SentLog.latest()) else TaggedReply(keywordTag(reply), false)
}

/** The AI reads a goal written in the person's own words. Cached per goal text. Falls back to keywords. */
fun readGoal(c: Context, goal: String): Pair<Signal, Set<Signal>> {
    val fallback = outcomeFor(goal) to (goalSignals(goal) + outcomeFor(goal))
    if (goal.isBlank()) return fallback
    val key = "goalRead:" + goal.trim().lowercase().hashCode()
    c.prefs().getString(key, null)?.let { cached -> return parseGoal(cached) ?: fallback } // asked once per goal, success or not
    val system =
        "Map a personal goal to the daily signals it is about. Reply with JSON only: " +
            "{\"outcome\": \"SIGNAL\", \"watch\": [\"SIGNAL\", ...]}. SIGNAL is one of: " + Signal.entries.joinToString { it.name } +
            ". outcome is the one signal that shows success."
    if (!c.aiAllowed()) return fallback
    val parsed = askModel(c, system, "Goal: \"${goal.take(300)}\"", 20_000)?.let(::parseGoal)
    if (parsed == null) { c.prefs().edit().putString(key, "fallback").apply(); return fallback }
    c.prefs().edit().putString(key, JSONObject().put("outcome", parsed.first.name).put("watch", JSONArray(parsed.second.map { it.name })).toString()).apply()
    return parsed
}

/** What the numbers alone suggest. Pure statistics, no AI. */
enum class CodeVerdict(val text: String) {
    EXERCISE("The numbers look like more exercise: steps are well above your usual."),
    HABITS("The numbers point to habits: later nights and more phone time."),
    BODY("Your body numbers changed while your habits did not. Take it easy if you feel off."),
    UNCLEAR("The numbers alone can't say why."),
}

fun codeVerdict(report: DriftReport): CodeVerdict {
    fun raw(s: Signal) = report.signals.firstOrNull { it.signal == s }?.let { (it.value - it.normal.mean) / it.normal.spread }
    val moved = report.moved.map { it.signal }.toSet()
    val stepsZ = raw(Signal.STEPS) ?: 0.0
    return when {
        stepsZ >= 1.5 -> CodeVerdict.EXERCISE
        moved.any { it in setOf(Signal.LATE_PHONE, Signal.PHONE, Signal.PICKUPS, Signal.BEDTIME) } -> CodeVerdict.HABITS
        Signal.RESTING_HR in moved -> CodeVerdict.BODY
        else -> CodeVerdict.UNCLEAR
    }
}

/** A saved answer: stored as an Event("context", driftStart, driftEnd, TAG, detail = JSON{reply, signals}). */
fun contextEvent(start: Long, end: Long, tag: LifeTag, reply: String, moved: List<Signal>) =
    Event("context", start, end, tag.name, detail = JSONObject().put("reply", reply.take(400)).put("signals", JSONArray(moved.map { it.name })).toString())

data class Remembered(val tag: LifeTag, val reply: String, val when_: Long)

/** The most recent earlier answer about a drift that shared at least one signal with this one. */
fun rememberedContext(contextEvents: List<Event>, moved: List<Signal>, before: Long): Remembered? =
    contextEvents
        .filter { it.source == "context" && it.end < before }
        .sortedByDescending { it.end }
        .firstNotNullOfOrNull { e ->
            val o = runCatching { JSONObject(e.detail) }.getOrNull() ?: return@firstNotNullOfOrNull null
            val signals = o.optJSONArray("signals")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
            val tag = LifeTag.entries.firstOrNull { it.name == e.title } ?: return@firstNotNullOfOrNull null
            if (tag != LifeTag.UNSURE && moved.any { it.name in signals }) Remembered(tag, o.optString("reply"), e.end) else null
        }
