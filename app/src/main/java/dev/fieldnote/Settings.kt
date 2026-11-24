package dev.fieldnote

import android.Manifest
import android.app.AppOpsManager
import android.content.*
import android.os.Process
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
fun ConnectionsScreen(
    startBridge: () -> Unit,
    refresh: () -> Unit,
    example: () -> Unit,
    inform: (String) -> Unit,
) {
    val c = LocalContext.current
    val p = c.prefs()
    val scope = rememberCoroutineScope()
    var goal by remember {
        mutableStateOf(
            p.getString("goal", "Notice long phone sessions when I may be feeling tense").orEmpty()
        )
    }
    var minutes by remember { mutableStateOf(p.getInt("minutes", 25).toString()) }
    var model by remember { mutableStateOf(p.getString("model", "").orEmpty()) }
    var running by remember { mutableStateOf(p.getBoolean("running", false)) }
    var dynamic by remember { mutableStateOf(p.getBoolean("dynamic", false)) }
    var share by remember { mutableStateOf(setOf("app")) }
    var days by remember { mutableStateOf("7") }
    var precise by remember { mutableStateOf(false) }
    var tokens by remember {
        mutableStateOf(JSONObject(p.getString("grants", "{}")!!).keys().asSequence().toList())
    }
    var granted by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            granted =
                c.getSystemService(AppOpsManager::class.java)
                    .unsafeCheckOpNoThrow(
                        AppOpsManager.OPSTR_GET_USAGE_STATS,
                        Process.myUid(),
                        c.packageName,
                    ) == AppOpsManager.MODE_ALLOWED
            running =
                p.getBoolean("running", false) &&
                    System.currentTimeMillis() - p.getLong("tick", 0) < 60 * MIN
            error =
                listOfNotNull(p.getString("error", null), p.getString("healthError", null))
                    .joinToString("\n")
            delay(1500)
        }
    }
    fun save() {
        p.edit()
            .putString("goal", goal.trim())
            .putInt("minutes", minutes.toIntOrNull()?.coerceIn(1, 180) ?: 25)
            .putString("model", model.trim())
            .apply()
    }
    fun start() {
        save()
        runCatching {
                c.startForegroundService(Intent(c, Collector::class.java))
                running = true
            }
            .onFailure { inform(it.message ?: "Monitoring unavailable") }
    }
    val monitorPerms =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            start()
        }
    val healthPerms =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            Health.pull(c)
        }
    val file =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null)
                scope.launch {
                    val result =
                        withContext(Dispatchers.IO) {
                            runCatching {
                                val data =
                                    c.contentResolver.openInputStream(uri)?.use {
                                        it.bufferedReader().readText()
                                    } ?: error("Unable to open file")
                                importHistory(Journal.get(c), data)
                            }
                        }
                    inform(
                        result.fold(
                            { "Imported $it new observations" },
                            { it.message ?: "Import failed" },
                        )
                    )
                    refresh()
                }
        }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Connections", style = MaterialTheme.typography.headlineLarge)
        Heading("Your monitor")
        OutlinedTextField(
            goal,
            { goal = it },
            label = { Text("Goal") },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            minutes,
            { minutes = it.filter(Char::isDigit) },
            label = { Text("Session length in minutes") },
            singleLine = true,
        )
        Caption("Check in during long app sessions. Movement and muted apps can hold the prompt.")
        TextButton(onClick = { c.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }) {
            Text(if (granted) "Usage access enabled" else "Allow app usage access")
        }
        Button(
            onClick = {
                if (running) {
                    c.stopService(Intent(c, Collector::class.java))
                    running = false
                } else
                    monitorPerms.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                            Manifest.permission.POST_NOTIFICATIONS,
                        )
                    )
            },
            enabled = running || (goal.isNotBlank() && minutes.toIntOrNull() in 1..180),
        ) {
            Text(if (running) "Pause monitoring" else "Start monitoring")
        }
        TextButton(
            onClick = {
                save()
                inform("Monitor preferences saved")
            }
        ) {
            Text("Save preferences")
        }
        val muted = p.all.keys.filter { it.startsWith("mute:") && p.getBoolean(it, false) }
        if (muted.isNotEmpty())
            TextButton(
                onClick = {
                    p.edit().apply { muted.forEach { remove(it) } }.apply()
                    inform("App mutes cleared")
                }
            ) {
                Text("Clear app mutes")
            }
        HorizontalDivider()
        Heading("Health & history")
        OutlinedButton(
            onClick = {
                healthPerms.launch(
                    if (android.os.Build.VERSION.SDK_INT >= 35)
                        Health.permissions +
                            "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"
                    else Health.permissions
                )
            }
        ) {
            Text("Connect Health Connect")
        }
        OutlinedButton(
            onClick = {
                file.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
            }
        ) {
            Text("Import Google or Maps JSON")
        }
        var importer by remember { mutableStateOf(p.getString("importToken", "").orEmpty()) }
        OutlinedButton(
            onClick = {
                if (importer.isNotEmpty()) {
                    importer = ""
                    p.edit().remove("importToken").apply()
                } else
                    runCatching {
                            startBridge()
                            importer = java.util.UUID.randomUUID().toString()
                            p.edit().putString("importToken", importer).apply()
                            c.getSystemService(android.content.ClipboardManager::class.java)
                                .setPrimaryClip(
                                    ClipData.newPlainText("Google import token", importer)
                                )
                            inform("Google connector token copied")
                        }
                        .onFailure { inform(it.message ?: "Cannot open connector") }
            }
        ) {
            Text(
                if (importer.isEmpty()) "Pair Google activity scraper"
                else "Disconnect Google scraper"
            )
        }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        HorizontalDivider()
        Heading("Local model")
        Caption(
            "Use a local Ollama model over the paired USB tunnel. An empty model name uses recorded observations directly."
        )
        OutlinedTextField(
            model,
            { model = it },
            label = { Text("Installed Ollama model") },
            singleLine = true,
        )
        TextButton(
            onClick = {
                save()
                inform("Model preference saved")
            }
        ) {
            Text("Save model")
        }
        HorizontalDivider()
        Heading("External AI access")
        Caption(
            "A client with a grant can send these results to its AI provider. For example, app access reveals the name and time of a recorded app session."
        )
        sources.forEach { s ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(s in share, { share = if (it) share + s else share - s })
                Text(s.replaceFirstChar(Char::uppercase))
            }
        }
        OutlinedTextField(
            days,
            { days = it.filter(Char::isDigit) },
            label = { Text("Days of history") },
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(precise, { precise = it })
            Text("Include location details")
        }
        OutlinedButton(
            enabled = share.isNotEmpty() && days.toIntOrNull() in 1..30,
            onClick = {
                runCatching {
                        startBridge()
                        val token = grant(c, share, days.toInt(), precise)
                        tokens = tokens + token
                        c.getSystemService(android.content.ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("Fieldnote grant", token))
                        inform("Grant copied for your client")
                    }
                    .onFailure { inform(it.message ?: "Cannot open local bridge") }
            },
        ) {
            Text("Create and copy client grant")
        }
        tokens.forEach { token ->
            TextButton(
                onClick = {
                    val grants = JSONObject(p.getString("grants", "{}")!!)
                    grants.remove(token)
                    p.edit().putString("grants", grants.toString()).apply()
                    tokens = tokens - token
                }
            ) {
                Text("Revoke grant …" + token.takeLast(6))
            }
        }
        HorizontalDivider()
        Heading("Appearance")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(
                dynamic,
                {
                    dynamic = it
                    p.edit().putBoolean("dynamic", it).apply()
                },
            )
            Spacer(Modifier.width(12.dp))
            Text("Use device colors")
        }
        TextButton(onClick = example) { Text("Explore example evening") }
        var erase by remember { mutableStateOf(false) }
        TextButton(onClick = { erase = true }) { Text("Erase Fieldnote data") }
        if (erase)
            AlertDialog(
                onDismissRequest = { erase = false },
                title = { Text("Erase this journal?") },
                text = {
                    Text(
                        "Android will clear all Fieldnote observations, chats, preferences and grants on this phone and close the app."
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            c.getSystemService(android.app.ActivityManager::class.java)
                                .clearApplicationUserData()
                        }
                    ) {
                        Text("Erase all data")
                    }
                },
                dismissButton = { TextButton(onClick = { erase = false }) { Text("Keep journal") } },
            )
        Spacer(Modifier.height(24.dp))
    }
}
