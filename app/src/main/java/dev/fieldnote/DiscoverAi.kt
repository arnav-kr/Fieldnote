package dev.fieldnote

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/*
 * "Ideas from Momo": code finds the truth, AI explains it.
 * The phone computes the findings (DiscoverPage); the AI only turns them into 3 small actions in plain words.
 * With no findings yet, the ideas are labelled as general starters, never as facts about the person.
 */

/** The phone's findings as plain lines. App names are sent only at "Numbers and habits" or above. */
internal fun findingLines(d: DiscoverData, level: ShareLevel): List<String> = buildList {
    val names = level == ShareLevel.HABITS || level == ShareLevel.FULL
    d.levers.forEach { add("${it.name}: ${it.amount} (seen on ${it.agreeDays} of ${it.withDays} days with it)") }
    findingText(d, Finding.GATEWAY, level)?.let(::add)
    findingText(d, Finding.NEXT_DAY, level)?.let(::add)
    findingText(d, Finding.CALM, level)?.let(::add)
}

/* ------------------------------------------------ one finding for your goal, picked by the AI */

/** The three findings Discover can show; only one is shown at a time, the one that fits the goal. */
internal enum class Finding { GATEWAY, NEXT_DAY, CALM }

/** One plain line per finding, or null when the phone has no such finding. Percentages are already in % units. */
internal fun findingText(d: DiscoverData, f: Finding, level: ShareLevel): String? {
    val names = level == ShareLevel.HABITS || level == ShareLevel.FULL
    return when (f) {
        Finding.GATEWAY -> d.gateways.firstOrNull { it.longNights * 2 > it.nights }?.let { g ->
            "Late nights that start with ${if (names) g.app else "one particular app"} ran 45 minutes or more on ${g.longNights} of ${g.nights} nights" }
        Finding.NEXT_DAY -> d.nextDay?.let { n ->
            val p = n.pickupsChange; val st = n.stepsChange
            if ((p == null || abs(p) < 10) && (st == null || abs(st) < 5)) null
            else "The day after a night under 6 h (${n.shortNights} short nights): " + listOfNotNull(
                p?.takeIf { abs(it) >= 10 }?.let { "${abs(it).roundToInt()}% ${if (it > 0) "more" else "fewer"} phone unlocks" },
                st?.takeIf { abs(it) >= 5 }?.let { "${abs(it).roundToInt()}% ${if (it > 0) "more" else "fewer"} steps" }).joinToString(" and ")
        }
        Finding.CALM -> d.byHour?.let { val (best, worst) = calmestHours(it); "Fewest unlocks from ${hourText(best.first)} for 2 hours; most from ${hourText(worst.first)}" }
    }
}

/** The phone's own pick, used straight away and whenever the AI is off or unsure. */
internal fun codePick(goal: Goal, available: List<Finding>): Finding? = when (goal) {
    Goal.FOCUS -> listOf(Finding.CALM, Finding.NEXT_DAY, Finding.GATEWAY)
    Goal.SLEEP -> listOf(Finding.GATEWAY, Finding.NEXT_DAY, Finding.CALM)
    Goal.MOVE -> listOf(Finding.NEXT_DAY, Finding.CALM, Finding.GATEWAY)
}.firstOrNull { it in available }

private fun codeWhy(goal: Goal, f: Finding) = when (f) {
    Finding.CALM -> "Knowing your calmest hours tells you when to protect time for ${if (goal == Goal.FOCUS) "focused work" else "your goal"}."
    Finding.NEXT_DAY -> "A short night changes your next day, so sleep is the lever behind it."
    Finding.GATEWAY -> "Long late nights start with one app, so that's where a small change matters most."
}

/** Accepts only {"pick": "A"|"B"|"C", "why": "..."} naming a finding that exists. */
internal fun parsePick(raw: String, offered: List<Finding>): Pair<Finding, String>? = runCatching {
    val o = jsonObjectIn(raw)
    val i = o.getString("pick").trim().uppercase().firstOrNull()?.minus('A') ?: return null
    val why = cleanReply(o.optString("why")).take(200)
    offered.getOrNull(i)?.let { it to why }?.takeIf { why.length > 10 && why != MISUSE_REPLY }
}.getOrNull()

internal data class Pick(val finding: Finding, val why: String, val byAi: Boolean, val sent: String = "")

@Composable
internal fun rememberPick(d: DiscoverData, prefs: SharedPreferences): Pick? {
    val c = LocalContext.current
    val level = c.effectiveLevel()
    val offered = remember(d, level) { Finding.entries.filter { findingText(d, it, level) != null } }
    val fallback = codePick(d.goal, offered)?.let { Pick(it, codeWhy(d.goal, it), false) } ?: return null
    if (offered.size < 2 || !c.aiAllowed()) return fallback
    val key = "aiPick1:" + (d.goal.name + "|" + offered.joinToString("|") { findingText(d, it, level)!! }).hashCode()
    var pick by remember(key) {
        mutableStateOf(prefs.getString(key, null)?.split("\n", limit = 3)?.let { p ->
            runCatching { Pick(Finding.valueOf(p[0]), p[1], true, p.getOrElse(2) { "" }) }.getOrNull() })
    }
    LaunchedEffect(key) {
        if (pick != null) return@LaunchedEffect
        val letters = offered.mapIndexed { i, f -> "${'A' + i}. ${findingText(d, f, level)}" }.joinToString("\n")
        val system = "You help one person choose which ONE of their findings to act on first for their goal. " +
            "Pick the finding most useful for the goal and explain why in one plain sentence under 25 words, speaking to them as 'you'. " +
            "These are patterns, not proof: never say one thing caused another. Reply with JSON only: {\"pick\": \"A\", \"why\": \"...\"}"
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
            .put(JSONObject().put("role", "user").put("content", "Goal: ${goalWords(d.goal)}.\nFindings the phone calculated:\n$letters"))
        val (reply, request) = withContext(Dispatchers.IO) { boundedModelReply(c, messages, 20_000, jsonDone) to SentLog.latest() }
        reply?.let { parsePick(it, offered) }?.let { (f, why) ->
            pick = Pick(f, why, true, request)
            prefs.edit().putString(key, listOf(f.name, why, request).joinToString("\n")).apply()
        }
    }
    return pick ?: fallback
}

/** "Momo's pick for your goal": the one finding, why it was picked, and the rest folded away. */
@Composable
internal fun PickedFinding(pick: Pick, others: Int, card: @Composable (Finding) -> Unit, rest: @Composable () -> Unit) {
    val c = LocalContext.current
    var showAll by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Momo(Modifier.size(30.dp))
            Column {
                Text("Your best place to start", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Caption(if (pick.byAi) "Picked by ${c.provider().shortName} for your goal" else "Picked for your goal")
            }
        }
        Text(pick.why, color = Muted)
        if (pick.sent.isNotBlank()) SentDetails(pick.sent)
        card(pick.finding)
        if (others > 0) {
            TextButton({ showAll = !showAll }) { Text(if (showAll) "Hide the other findings" else "See the other $others finding" + if (others > 1) "s" else "", color = Lilac) }
            if (showAll) rest()
        }
    }
}

private fun goalWords(g: Goal) = when (g) {
    Goal.FOCUS -> "focus better (fewer phone unlocks)"
    Goal.SLEEP -> "sleep better"
    Goal.MOVE -> "move more"
}

/** Turns the model's reply into at most 3 clean lines. */
internal fun ideaLines(reply: String): List<String> =
    reply.lines().map { it.trim().trimStart('-', '•', '*', ' ').replace(Regex("^\\d+[.)]\\s*"), "").trim() }
        .filter { it.length > 8 }.take(3)

@Composable
internal fun AiIdeasCard(d: DiscoverData, prefs: SharedPreferences) {
    val c = LocalContext.current
    if (!c.aiAllowed()) return
    val level = c.effectiveLevel()
    val lines = remember(d, level) { findingLines(d, level) }
    val fromData = lines.isNotEmpty()
    val key = "aiIdeas2:" + (d.goal.name + "|" + lines.joinToString("|")).hashCode()
    var ideas by remember(key) { mutableStateOf(prefs.getString(key, null)?.split("\n")) }
    var sent by remember(key) { mutableStateOf(prefs.getString("$key:sent", "").orEmpty()) }
    var failed by remember(key) { mutableStateOf(false) }
    var saved by remember { mutableStateOf(prefs.getStringSet("savedIdeas", emptySet()).orEmpty().toSet()) }
    LaunchedEffect(key) {
        if (ideas != null) return@LaunchedEffect
        val system = MOMO_RULES + " Write exactly 3 suggestions, one per line, each starting with '- '. Each is one small, concrete action " +
            "for the next few days, under 20 words, phrased as 'Try ...'. " +
            if (fromData) "Base each suggestion on one of the findings and mention the number it rests on. Use no number that is not in the findings. " +
                "These are patterns, not proof: say a habit 'went with' a change, never that it caused, reduced or increased it."
            else "There is no personal data yet: give general starter ideas and claim nothing about this person."
        val user = "Goal: ${goalWords(d.goal)}.\n" +
            if (fromData) "Findings the phone calculated from this person's own days:\n" + lines.joinToString("\n") { "- $it" }
            else "No findings yet: Fieldnote is still learning their days."
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system)).put(JSONObject().put("role", "user").put("content", user))
        val (reply, request) = withContext(Dispatchers.IO) { boundedModelReply(c, messages, 30_000) to SentLog.latest() }
        val list = reply?.let(::cleanReply)?.takeIf { it != MISUSE_REPLY }?.let(::ideaLines).orEmpty()
        if (list.isEmpty()) failed = true
        else {
            ideas = list; sent = request
            prefs.edit().putString(key, list.joinToString("\n")).putString("$key:sent", request).apply()
        }
    }
    if (failed) return
    Surface(shape = RoundedCornerShape(22.dp), color = Panel) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Momo(Modifier.size(32.dp))
                Text(if (fromData) "Ideas from Momo" else "Ideas to start with", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            Caption(if (fromData) "Written by ${c.provider().shortName} from the findings on this page. Every number comes from your phone."
                else "General ideas for your goal while Fieldnote learns your days. Not from your data yet.")
            val list = ideas
            if (list == null) Text("Momo is writing ideas…", color = Muted)
            else list.forEach { idea ->
                Row(verticalAlignment = Alignment.Top) {
                    Text("•  ", color = Lilac, fontWeight = FontWeight.Bold)
                    Text(idea, Modifier.weight(1f))
                    val isSaved = idea in saved
                    TextButton({ if (!isSaved) { saved = saved + idea; prefs.edit().putStringSet("savedIdeas", saved).apply() } }) {
                        Text(if (isSaved) "Saved" else "Save", color = if (isSaved) Muted else Lilac)
                    }
                }
            }
            if (sent.isNotBlank()) SentDetails(sent)
        }
    }
}
