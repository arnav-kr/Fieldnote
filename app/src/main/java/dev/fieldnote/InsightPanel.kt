package dev.fieldnote

import androidx.compose.ui.draw.clip

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun InsightPanel(result: JSONObject, open: (Long) -> Unit) {
    // Guardrail and small-talk replies have no investigation to show.
    if (!result.has("evidence") || !result.has("operation")) return
    val evidence = result.getJSONArray("evidence")
    val op = result.getString("operation")
    var expanded by remember(result.toString()) { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when (op) {
                "explore_branch" -> {
                    Heading("What happened on similar days")
                    Caption(
                        "Decision point · " + clock(result.optLong("anchor", result.getLong("to")))
                    )
                    val options = result.getJSONArray("comparable_evenings")
                    if (options.length() == 0)
                        Text("More evenings with session and sleep data are needed.")
                    for (i in 0 until minOf(5, options.length())) {
                        val row = options.getJSONObject(i)
                        Text(
                            "Session ended " +
                                clock(row.getLong("session_end")) +
                                " → sleep " +
                                clock(row.getLong("sleep_start")),
                            Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).clickable { open(row.getLong("app_id")) }
                                .padding(vertical = 8.dp),
                        )
                    }
                }
                "compare_windows" -> {
                    Heading("Earlier and later")
                    DayList("Earlier", result.getJSONArray("first_half"))
                    DayList("Later", result.getJSONArray("second_half"))
                }
                "trend" -> {
                    Heading("Across your days")
                    DayList("Recorded days", result.getJSONArray("observed_days"))
                }
                "trace_sequence" -> {
                    Heading("Around this moment")
                    Caption("What your phone recorded before and after")
                }
                "replay_as_of" -> {
                    Heading("Your day up to this point")
                    Caption("Shows what Fieldnote had recorded by this time")
                }
                else -> Heading("Recorded evidence")
            }
            if (evidence.length() > 0) {
                FieldTextAction(onClick = { expanded = !expanded }) {
                    Text(
                        if (expanded) "Collapse observations"
                        else "See observations · " + evidence.length()
                    )
                }
                if (expanded || op == "trace_sequence") {
                    val limit = if (expanded) evidence.length() else minOf(3, evidence.length())
                    for (i in 0 until limit) {
                        val row = evidence.getJSONObject(i)
                        Text(
                            clock(row.getLong("start")) + "   " + row.getString("title"),
                            Modifier.fillMaxWidth()
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).clickable { open(row.getLong("id")) }
                                .padding(vertical = 10.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DayList(label: String, days: JSONArray) {
    Caption(label)
    if (days.length() == 0) Text("No recorded days")
    for (i in maxOf(0, days.length() - 7) until days.length()) {
        val row = days.getJSONObject(i)
        val value =
            when {
                row.has("mean_bpm") -> row.getDouble("mean_bpm").toInt().toString() + " bpm"
                row.has("recorded_minutes") -> row.getLong("recorded_minutes").toString() + " min"
                else -> row.getInt("episodes").toString() + " observations"
            }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(row.getString("day"))
            Text(value)
        }
    }
}
