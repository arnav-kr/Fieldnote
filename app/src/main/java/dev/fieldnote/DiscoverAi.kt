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
    d.gateways.firstOrNull { it.longNights * 2 > it.nights }?.let { g ->
        add("Late nights (after 10:30 pm) that start with ${if (names) g.app else "one particular app"} ran 45 minutes or more on ${g.longNights} of ${g.nights} nights")
    }
    d.nextDay?.pickupsChange?.let { p ->
        if (abs(p) >= 0.05) add("The day after a night under 6 h: ${abs(p * 100).roundToInt()}% ${if (p > 0) "more" else "fewer"} phone unlocks (${d.nextDay.shortNights} short nights)")
    }
    d.byHour?.let { val (best, worst) = calmestHours(it); add("Fewest unlocks from ${hourText(best.first)} for 2 hours; most from ${hourText(worst.first)}") }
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
