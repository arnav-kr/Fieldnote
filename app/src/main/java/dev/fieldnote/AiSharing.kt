package dev.fieldnote

import android.content.Context
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONObject

/*
 * What Momo's cloud AI may see. The phone does all the maths; the AI only gets what the person allowed.
 *  OFF      - nothing leaves the phone (default). Every insight still works without AI.
 *  NUMBERS  - daily numbers and the drift summary only. No app names, no places, no event text.
 *  HABITS   - adds app names and times of day; places become "home" or "a place".
 *  FULL     - everything Momo uses, including place names and messages as typed.
 * Never sent at any level: GPS coordinates, contacts, phone numbers, emails, web links, account details.
 * Every request is logged on the phone so the person can see exactly what was sent.
 */
enum class ShareLevel(val label: String, val explain: String, val example: String) {
    OFF("Off", "Nothing leaves your phone. All insights still work without AI.", "Nothing is sent."),
    NUMBERS("Numbers only", "Daily numbers and the drift summary. No app names, no places.",
        "Sleep 5.4 h (usual 6.6 h) for 4 days · late-night phone 78 min (usual 40 min) · goal: sleep better"),
    HABITS("Numbers and habits", "Adds app names and times of day. Places become \"home\" or \"a place\".",
        "…plus: 11:42 pm Instagram 38 min · at home"),
    FULL("Full permission", "Everything Momo uses, including place names and your messages as typed. Never GPS, contacts, phone numbers or emails.",
        "…plus: 6:10 pm at Koramangala hostel · your messages word for word"),
}

fun Context.shareLevel(): ShareLevel = ShareLevel.entries.find { it.name == prefs().getString("aiShare", null) } ?: ShareLevel.OFF

/** Your own server stays in your hands, so it gets everything Momo uses; cloud providers get the chosen level. */
fun Context.effectiveLevel(): ShareLevel = if (provider() == Provider.OLLAMA) ShareLevel.FULL else shareLevel()

val Provider.shortName get() = when (this) {
    Provider.GROQ -> "Groq AI"; Provider.CEREBRAS -> "Cerebras AI"; Provider.GEMINI -> "Gemini"; Provider.CLAUDE -> "Claude"
    Provider.OLLAMA -> "Your server's AI"; Provider.OPENAI -> "Cloud AI"; else -> "AI"
}

/** Cloud AI is used only when a cloud provider is chosen AND the person allowed some sharing. Own server counts as local. */
fun Context.aiAllowed(): Boolean = when (val p = provider()) {
    Provider.SUMMARY, Provider.DEVICE -> false
    Provider.OLLAMA -> true
    else -> p.isCloud && shareLevel() != ShareLevel.OFF
}

private val email = Regex("[\\w.+-]+@[\\w-]+\\.[\\w.]+")
private val phone = Regex("(?<!\\d)(\\+?\\d[\\d -]{7,}\\d)(?!\\d)")
private val coords = Regex("-?\\d{1,3}\\.\\d{2,}\\s*,\\s*-?\\d{1,3}\\.\\d{2,}(\\s*±\\s*\\d+\\s*m)?")
private val link = Regex("https?://\\S+")

/** Removes things that must never leave the phone, at every level. */
fun scrub(text: String): String =
    text.replace(coords, "[location removed]").replace(email, "[email removed]").replace(link, "[link removed]").replace(phone, "[number removed]")

/** Place names become "home" / "a place" / "on the move" below FULL. */
fun generalPlace(title: String): String {
    val t = title.lowercase()
    return when {
        "home" in t -> "home"
        "motion" in t || "route" in t || "moving" in t || "walking" in t -> "on the move"
        else -> "a place"
    }
}

/** The numbers-only view of the last week, plus the person's usual, built from the drift engine. */
fun numbersSummary(rows: List<Event>, today: LocalDate, zone: ZoneId): String {
    val days = dailySignals(rows, dayRange(today.minusDays(20), today), zone)
    val report = evaluateDrift(days, "")
    val usual = report.signals.associate { it.signal to it.normal.mean }
    return buildString {
        appendLine("Daily numbers (one line per day, day = 4 am to 4 am):")
        days.takeLast(7).filter { it.values.isNotEmpty() }.forEach { d ->
            append(d.day.toString()).append(": ")
            appendLine(d.values.entries.joinToString(", ") { (s, v) -> "${s.label.lowercase()} ${showSignal(s, v)}" })
        }
        if (usual.isNotEmpty()) appendLine("Usual (last 14 days): " + usual.entries.joinToString(", ") { (s, v) -> "${s.label.lowercase()} ${showSignal(s, v)}" })
        appendLine("Drift check: ${report.state.name.lowercase()}" + if (report.state == DriftState.DRIFTING) " for ${report.daysInARow} days" else "")
    }.trim()
}

/** One line per recorded moment for HABITS (places generalised, no details) or FULL (names kept, still scrubbed). */
fun habitLine(e: Event, level: ShareLevel, describe: (Event) -> String): String? {
    val time = "${date(e.start)} ${clock(e.start)}"
    return when (level) {
        ShareLevel.OFF, ShareLevel.NUMBERS -> null
        ShareLevel.HABITS -> when (e.source) {
            "location", "maps" -> "$time ${generalPlace(e.title)}"
            "app" -> "$time ${e.title} ${(e.end - e.start) / MIN} min"
            "google", "note", "context" -> null // search terms, notes and replies stay on the phone at this level
            else -> "$time ${e.describe()}"
        }
        ShareLevel.FULL -> "$time ${scrub(describe(e).take(300))}"
    }
}

/** On-phone log of everything sent to an AI, newest first, kept for the "See what was sent" button. */
object SentLog {
    private val items = ArrayDeque<String>()
    // The request made by the calling thread: several AI jobs can run at once (chat, the drift card, the goal reading),
    // and "See what was sent" must show this reply's own request, not whichever was logged last.
    private val mine = ThreadLocal<String>()
    @Synchronized fun record(text: String) { items.addFirst(text); while (items.size > 30) items.removeLast(); mine.set(text) }
    fun latest(): String = mine.get() ?: synchronized(this) { items.firstOrNull().orEmpty() }
}

/**
 * Earlier chat turns an AI may see. Below FULL, Momo's own earlier replies stay on the phone: built-in summaries quote
 * place names and event details that "Numbers and habits" promises not to send. The person's own earlier questions
 * were already sent when they were asked, so HABITS keeps them for follow-ups. NUMBERS sends no history.
 */
fun sharedHistory(previous: List<Pair<String, String>>, level: ShareLevel): List<Pair<String, String>> = when (level) {
    ShareLevel.FULL -> previous
    ShareLevel.HABITS -> previous.filter { it.first == "user" }
    ShareLevel.NUMBERS, ShareLevel.OFF -> emptyList()
}

/** The exact text of a request, as the provider receives it. */
fun sentText(messages: JSONArray): String =
    (0 until messages.length()).joinToString("\n\n") { i ->
        val m = messages.getJSONObject(i)
        m.optString("role").uppercase() + ":\n" + m.optString("content")
    }

/** Applies scrub() to every message before it leaves the phone. */
fun scrubbed(messages: JSONArray): JSONArray =
    JSONArray((0 until messages.length()).map { i ->
        val m = messages.getJSONObject(i)
        JSONObject(m.toString()).put("content", if (m.optString("role") == "system") m.optString("content") else scrub(m.optString("content")))
    })
