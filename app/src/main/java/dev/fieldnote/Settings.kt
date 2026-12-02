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
    firstUse: Boolean = false,
    leaveSetup: () -> Unit = {},
    leaveSettings: () -> Unit = {},
    onReady: () -> Unit = {},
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
    var running by remember { mutableStateOf(Collector.active) }

    var share by remember { mutableStateOf(setOf("app")) }
    var days by remember { mutableStateOf("7") }
    var precise by remember { mutableStateOf(false) }
    var tokens by remember {
        mutableStateOf(JSONObject(p.getString("grants", "{}")!!).keys().asSequence().toList())
    }
    var places by remember { mutableStateOf(c.placesEnabled()) }
    var lastPlaceFix by remember { mutableLongStateOf(p.getLong("lastPlaceFix", 0)) }
    fun setPlaces(enabled: Boolean) {
        p.edit().putBoolean("livePlaces", enabled).apply()
        places = enabled
        if (running) c.startForegroundService(Intent(c, Collector::class.java))
    }
    var returnedSource by remember {mutableStateOf("")}
    var receipt by remember {mutableIntStateOf(0)}
    var sourceUnavailable by remember {mutableStateOf(false)}
    val placePermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val allowed = c.allowed(Manifest.permission.ACCESS_COARSE_LOCATION)
        setPlaces(allowed);returnedSource="Movement";receipt++
        if (!allowed) inform("Places are off. Other sources still work.")
    }
    var granted by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            places = c.placesEnabled()
            lastPlaceFix = withContext(Dispatchers.IO) {
                Journal.get(c).lastRead("phone_location")?.second ?: p.getLong("lastPlaceFix", 0)
            }
            granted =
                c.getSystemService(AppOpsManager::class.java)
                    .unsafeCheckOpNoThrow(
                        AppOpsManager.OPSTR_GET_USAGE_STATS,
                        Process.myUid(),
                        c.packageName,
                    ) == AppOpsManager.MODE_ALLOWED
            running = Collector.active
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
            .apply()
    }
    fun start() {
        save()
        runCatching {
                c.startForegroundService(Intent(c, Collector::class.java))
                p.edit().putBoolean("userPaused", false).apply()
                running = true
                if (firstUse) onReady()
            }
            .onFailure { inform(it.message ?: "Monitoring unavailable") }
    }
    val monitorPerms =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            start()
        }
    val phonePerms=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){
        granted=c.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,Process.myUid(),c.packageName)==AppOpsManager.MODE_ALLOWED
        returnedSource="Phone activity";receipt++
        if(granted && !running && !firstUse && goal.isNotBlank()) monitorPerms.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
    }
    val healthPerms =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            returnedSource="Health";receipt++
            Health.pull(c)
        }
    var linkedTimeline by remember { mutableStateOf(p.getString("timelineDocument",null)) }
    val linkTimeline=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null) scope.launch {
            val previous=linkedTimeline
            val result=withContext(Dispatchers.IO){runCatching{
                c.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
                TimelineDocument.refresh(c,uri)
            }}
            result.onSuccess {
                linkedTimeline=uri.toString()
                if(previous!=null && previous!=linkedTimeline) runCatching{c.contentResolver.releasePersistableUriPermission(android.net.Uri.parse(previous),Intent.FLAG_GRANT_READ_URI_PERMISSION)}
                refresh();inform("Added $it Timeline moments")
            }.onFailure {
                if(uri.toString()!=previous)runCatching{c.contentResolver.releasePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)}
                inform(it.localizedMessage?:"Could not read this Timeline")
            }
        }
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
    if(firstUse){
        SetupFlow(granted,Health.permissions.any{c.allowed(it)},places,returnedSource,receipt,sourceUnavailable,access={source,records->
            sourceUnavailable=false
            runCatching {
                when(source){
                    "Phone activity"->phonePerms.launch(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    "Health"->healthPerms.launch(records.toTypedArray())
                    else->placePermissions.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION))
                }
            }.onFailure{sourceUnavailable=true;returnedSource=source;receipt++}
        },finish={chosen->goal=chosen;save();if(granted||places)monitorPerms.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))else onReady()},exit=leaveSetup)
        return
    }
    var section by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var trail by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var group by androidx.compose.runtime.saveable.rememberSaveable {mutableStateOf("")}
    fun navigate(next:String){trail=ArrayList(trail+section);section=next}
    fun previous(){section=trail.lastOrNull().orEmpty();trail=ArrayList(trail.dropLast(1))}
    androidx.activity.compose.BackHandler(!firstUse && section.isNotEmpty()) { previous() }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!firstUse && section.isEmpty()) {
            FieldBack(leaveSettings)
            Text("Settings",style=MaterialTheme.typography.headlineLarge)
            Column(Modifier.background(Panel,androidx.compose.foundation.shape.RoundedCornerShape(22.dp))){
                listOf("Momo on Home","Check-ins","Connected sources","How Momo answers","Data and sharing","Appearance","Monitoring").forEachIndexed { i,label->
                    if(i>0)HorizontalDivider();SettingRow(label,icon=listOf(R.drawable.momo,R.drawable.nav_patterns,R.drawable.nav_home,R.drawable.nav_ask,R.drawable.nav_you,R.drawable.nav_patterns_fill,R.drawable.nav_home)[i]){navigate(label)}
                }
            }
            return@Column
        }
        if (!firstUse) FieldBack {previous()}
        if (firstUse || section == "Check-ins") {
        Heading("Check-ins")
        FieldInput("Your goal",goal){goal=it}
        if (!firstUse) FormField(
            minutes,
            { minutes = it.filter(Char::isDigit) },
            label = { Text("Session length in minutes") },
            singleLine = true,
        )
        Caption("Check in during long app sessions. Movement and muted apps can hold the prompt.")
        FieldTextAction(onClick = { c.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }) {
            Text(if (granted) "Usage access enabled" else "Allow app usage access")
        }
        FormAction(
            onClick = {
                if (running) {
                    c.stopService(Intent(c, Collector::class.java))
                    p.edit().putBoolean("userPaused", true).apply()
                    running = false
                } else
                    monitorPerms.launch(
                        arrayOf(
                            Manifest.permission.POST_NOTIFICATIONS,
                        )
                    )
            },
            enabled = running || (goal.isNotBlank() && minutes.toIntOrNull() in 1..180 && (!firstUse || granted)),
        ) {
            Text(if (running) "Pause monitoring" else "Start monitoring")
        }
        FieldTextAction(
            onClick = {
                save()
                inform("Monitor preferences saved")
            }
        ) {
            Text("Save preferences")
        }
        var quiet by remember { mutableStateOf(p.getBoolean("quietEnabled", false)) }
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment = Alignment.CenterVertically) {
            Text("Quiet hours",Modifier.weight(1f)); FieldSwitch(quiet, { quiet = it; p.edit().putBoolean("quietEnabled", it).apply() })
            Spacer(Modifier.width(12.dp))

        }
        if (quiet) {
            var from by remember { mutableStateOf(p.getInt("quietFrom",22*60)) }
            var until by remember { mutableStateOf(p.getInt("quietTo",7*60)) }
            fun pick(start: Boolean) {
                android.app.TimePickerDialog(c, { _, hour, minute ->
                    val time = hour * 60 + minute
                    if (start) from = time else until = time
                    p.edit().putInt(if (start) "quietFrom" else "quietTo", time).apply()
                }, (if (start) from else until)/60, (if (start) from else until)%60, true).show()
            }
            Row {
                FieldTextAction(onClick={pick(true)}) { Text("From %02d:%02d".format(from/60,from%60)) }
                FieldTextAction(onClick={pick(false)}) { Text("Until %02d:%02d".format(until/60,until%60)) }
            }
        }
        val muted = p.all.keys.filter { it.startsWith("mute:") && p.getBoolean(it, false) }
        if (muted.isNotEmpty())
            FieldTextAction(
                onClick = {
                    p.edit().apply { muted.forEach { remove(it) } }.apply()
                    inform("App mutes cleared")
                }
            ) {
                Text("Clear app mutes")
            }
        HorizontalDivider()
        }
        if (section == "Connected sources") {
        Text("Connected sources",style=MaterialTheme.typography.headlineLarge)
        val sync by JournalRefresh.state.collectAsState()
        FieldAction(if(sync.running)"Syncing…" else "Sync now",{JournalRefresh.request(c)},enabled=!sync.running)
        if(sync.message.isNotBlank())Caption(sync.message)
        Heading("On this phone")
        fun toggle(name:String){group=if(group==name)"" else name}
        SourceDisclosure(group=="phone","Phone activity",if(granted && running)"Monitoring" else if(granted)"Paused" else "Off"){toggle("phone")}
        androidx.compose.animation.AnimatedVisibility(group=="phone"){FieldAction("Manage monitoring",{navigate("Check-ins")})}

        SourceDisclosure(group=="places","Places and journeys",if(places && running)"Monitoring" else if(places)"Paused" else "Off"){toggle("places")}
        androidx.compose.animation.AnimatedVisibility(group=="places"){Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
        Caption("Use your phone’s location to add visits and journeys while monitoring is on. You can import earlier trips from Maps below.")
        FormAction(onClick = {
            if (places) setPlaces(false)
            else if (c.allowed(Manifest.permission.ACCESS_COARSE_LOCATION)) setPlaces(true)
            else placePermissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }) { Text(if (places) "Turn off live places" else "Enable live places") }
        if (places) Caption(when {
            !running -> "Places will update when you start monitoring."
            lastPlaceFix == 0L -> "Waiting for your phone’s first location."
            else -> "Last location update: " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(lastPlaceFix))
        })
        }}
        var healthCount by remember{mutableIntStateOf(0)}
        var readerOn by remember{mutableStateOf(false)}
        LaunchedEffect(Unit){while(true){
            healthCount=Health.permissions.count{c.allowed(it)}
            readerOn=Settings.Secure.getString(c.contentResolver,Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty().contains("MapsVisitsService")
            delay(1500)
        }}
        SourceDisclosure(group=="health","Health Connect",if(healthCount==0)"Off" else "$healthCount shared"){toggle("health")}
        androidx.compose.animation.AnimatedVisibility(group=="health"){Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
        FormAction(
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
        }}
        Heading("Google account and Maps")
        SourceDisclosure(group=="maps","Google Maps Timeline",if(readerOn)"Reader on" else if(linkedTimeline!=null)"File linked" else "Off"){toggle("maps")}
        androidx.compose.animation.AnimatedVisibility(group=="maps"){Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
        Caption("The optional Timeline reader saves dated visits shown while you browse Timeline in Google Maps.")
        FieldTextAction({c.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))}){Text("Set up Timeline reader")}
        Caption("While monitoring is on, Fieldnote builds your route from phone location automatically. The reader can add visits shown in Maps.")
        var fileOptions by remember {mutableStateOf(false)}
        FieldTextAction({fileOptions=!fileOptions}){Text(if(fileOptions)"Hide file options" else "Historical file options")}
        if(fileOptions){
        Caption("Choose the Timeline export from Android Location settings. Fieldnote checks this file for updates while monitoring.")
        FieldAction(if(linkedTimeline==null)"Connect Timeline file" else "Choose another Timeline file",{linkTimeline.launch(arrayOf("application/json","text/*","application/octet-stream"))})
        if(linkedTimeline!=null)FieldTextAction({
            val old=linkedTimeline
            linkedTimeline=null
            p.edit().remove("timelineDocument").remove("timelineDigest").remove("timelineModified").apply()
            runCatching{c.contentResolver.releasePersistableUriPermission(android.net.Uri.parse(old),Intent.FLAG_GRANT_READ_URI_PERMISSION)}
        }){Text("Disconnect Timeline file")}
        }
        }}
        var googleEnabled by remember { mutableStateOf(p.getBoolean("googleSync", false)) }
        var syncStatus by remember { mutableStateOf(p.getString("googleSyncStatus", "").orEmpty()) }
        var sourceTimes by remember { mutableStateOf<Pair<Long,Long>?>(null) }
        LaunchedEffect(googleEnabled) {
            while (googleEnabled) {
                sourceTimes = withContext(Dispatchers.IO) { Journal.get(c).lastRead("google_activity") }
                syncStatus = p.getString("googleSyncStatus", "").orEmpty()
                delay(2500)
            }
        }
        val connectGoogle = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            googleEnabled = p.getBoolean("googleSync", false)
            syncStatus = p.getString("googleSyncStatus", "").orEmpty()
            refresh()
        }
        SourceDisclosure(group=="google","Google activity",if(googleEnabled)"Checks on" else "Off"){toggle("google")}
        androidx.compose.animation.AnimatedVisibility(group=="google"){Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
        Caption("Connect your activity page once. Android schedules checks for recent entries. This connector is experimental.")
        FormAction(onClick = { connectGoogle.launch(Intent(c, GoogleActivitySetup::class.java)) }) {
            Text(if (googleEnabled) "Review Google connection" else "Connect Google activity")
        }
        if (googleEnabled) {
            Caption(syncStatus)
            sourceTimes?.let { (read, event) ->
                val fmt = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,java.text.DateFormat.SHORT)
                Caption("Last checked " + fmt.format(java.util.Date(read)))
                if (event > 0) Caption("Latest activity " + fmt.format(java.util.Date(event)))
            }
            FieldTextAction(onClick = { disconnectGoogle(c); googleEnabled = false }) { Text("Disconnect Google activity") }
        }
        }}
        var advanced by remember { mutableStateOf(false) }
        FieldTextAction(onClick = { advanced = !advanced }) { Text(if (advanced) "Hide advanced connections" else "Advanced connections") }
        if (advanced) {
        FormAction(
            onClick = {
                file.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
            }
        ) {
            Text("Import Google or Maps JSON")
        }
        var importer by remember { mutableStateOf(p.getString("importToken", "").orEmpty()) }
        FormAction(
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
        }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        HorizontalDivider()
        }
        if (section == "How Momo answers"){
            Text("Momo AI",style=MaterialTheme.typography.headlineLarge)
            ModelSettings(inform)
            Heading("Other assistants")
            SettingRow("Connect an MCP client",if(tokens.isEmpty())"No grants" else "${tokens.size} grants"){navigate("MCP access")}
        }
        if (section=="Data and sharing")SettingRow("Assistant access","Manage grants"){navigate("MCP access")}
        if (section == "MCP access") {
        HorizontalDivider()
        Heading("Share with another assistant")
        Caption(
            "A client with a grant can send these results to its AI provider. For example, app access reveals the name and time of a recorded app session."
        )
        Caption("For an MCP client on this phone, use http://127.0.0.1:43828/mcp and the grant as a bearer token.")
        sources.forEach { s ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                FieldCheck(s in share, { share = if (it) share + s else share - s })
                Text(s.replaceFirstChar(Char::uppercase))
            }
        }
        FormField(
            days,
            { days = it.filter(Char::isDigit) },
            label = { Text("Days of history") },
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            FieldCheck(precise, { precise = it })
            Text("Include location details")
        }
        FormAction(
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
        GatewaySettings(share, days.toIntOrNull(), precise, inform) { tokens = tokens + it }
        tokens.forEach { token ->
            FieldTextAction(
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
        }
        if(section=="Momo on Home"){
            Heading("Momo on Home");Caption("Choose whether a personal finding appears below your dashboard.")
        var showMomo by remember { mutableStateOf(p.getBoolean("showMomoNote",true)) }
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Show Momo’s note on Home",Modifier.weight(1f));FieldSwitch(showMomo,{showMomo=it;p.edit().putBoolean("showMomoNote",it).apply()})
        }
        }
        if (section == "Monitoring") {
        Heading("Monitoring")
        Caption("Send timings of app actions (Momo replies, AI calls, syncs, screen opens, setting changes) to your observability dashboard. Only action names, durations and outcomes are sent with a random install ID, never messages or health data. Leave blank to turn off.")
        var collector by remember { mutableStateOf(p.getString("collectorUrl","").orEmpty()) }
        FieldInput("Collector URL (https://…)",collector){ collector=it.trim(); p.edit().putString("collectorUrl",collector).apply() }
        Caption("Install ID: " + Telemetry.installId(c))
        FieldTextAction(onClick = { Telemetry.record("settings.monitoring_test", 0, true, 200, "test event") }, enabled = collector.startsWith("http")) { Text("Send test event") }
        }
        if (section == "Appearance") {
        Heading("Appearance")
        ThemePicker()
        FieldTextAction(onClick = example) { Text("Explore sample history") }
        }
        if (section == "Data and sharing") {
        var erase by remember { mutableStateOf(false) }
        FieldTextAction(onClick = { erase = true }) { Text("Erase Fieldnote data") }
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
                    FieldTextAction(
                        onClick = {
                            c.getSystemService(android.app.ActivityManager::class.java)
                                .clearApplicationUserData()
                        }
                    ) {
                        Text("Erase all data")
                    }
                },
                dismissButton = { FieldTextAction(onClick = { erase = false }) { Text("Keep journal") } },
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}
