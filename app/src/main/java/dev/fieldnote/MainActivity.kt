package dev.fieldnote

import android.app.*
import android.content.*
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.*
import kotlinx.coroutines.*

class MainActivity : ComponentActivity() {
    private var why by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent.getBooleanExtra("why", false)) why++
        if (
            prefs().getString("grants", "{}") != "{}" ||
                prefs().getString("importToken", "").orEmpty().isNotBlank()
        )
            runCatching { startBridge() }
                .onFailure { prefs().edit().putString("error", it.message).apply() }
        setContent { FieldTheme { Fieldnote(why, ::startBridge) } }
    }

    // Bug 12c: after Phone activity was connected, monitoring often stayed "Paused" and users had to find
    // Profile > Connected sources > Manage monitoring > Start. Now: whenever the app opens, if usage access is
    // granted, a goal exists and the user did not pause it on purpose, monitoring starts by itself.
    override fun onResume() {
        super.onResume()
        warmUpDeviceModel(this)
        val p = prefs()
        val usage = getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), packageName) == AppOpsManager.MODE_ALLOWED
        if (usage && !Collector.active && !p.getBoolean("userPaused", false) && p.getString("goal", "").orEmpty().isNotBlank())
            runCatching { startForegroundService(Intent(this, Collector::class.java)) }
                .onFailure { p.edit().putString("error", it.message).apply() }
    }

    fun startBridge() {
        (application as FieldnoteApp).startBridge()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("why", false)) why++
    }

}

@Composable
fun FieldTheme(content: @Composable () -> Unit) {
    val font = androidx.compose.ui.text.font.FontFamily(
        listOf(400,500,600,650,700,720).map { weight ->
            androidx.compose.ui.text.font.Font(R.font.dm_sans,weight=FontWeight(weight),
                variationSettings=androidx.compose.ui.text.font.FontVariation.Settings(androidx.compose.ui.text.font.FontVariation.weight(weight)))
        }
    )
    val base = Typography()
    val type = base.copy(
        displayLarge = base.displayLarge.copy(fontFamily = font, letterSpacing = 0.sp),
        displayMedium = base.displayMedium.copy(fontFamily = font, letterSpacing = 0.sp),
        displaySmall = base.displaySmall.copy(fontSize=36.sp,lineHeight=40.sp,fontWeight=FontWeight.Bold,fontFamily = font, letterSpacing = 0.sp),
        headlineLarge = base.headlineLarge.copy(fontSize=36.sp,lineHeight=40.sp,fontWeight=FontWeight.Bold,fontFamily = font, letterSpacing = 0.sp),
        headlineMedium = base.headlineMedium.copy(fontFamily = font, letterSpacing = 0.sp),
        headlineSmall = base.headlineSmall.copy(fontFamily = font, letterSpacing = 0.sp),
        titleLarge = base.titleLarge.copy(fontSize=20.sp,lineHeight=26.sp,fontWeight=FontWeight.SemiBold,fontFamily = font, letterSpacing = 0.sp),
        titleMedium = base.titleMedium.copy(fontFamily = font, letterSpacing = 0.sp),
        titleSmall = base.titleSmall.copy(fontFamily = font, letterSpacing = 0.sp),
        bodyLarge = base.bodyLarge.copy(fontFamily = font, letterSpacing = 0.sp),
        bodyMedium = base.bodyMedium.copy(fontFamily = font, letterSpacing = 0.sp),
        bodySmall = base.bodySmall.copy(fontFamily = font, letterSpacing = 0.sp),
        labelLarge = base.labelLarge.copy(fontFamily = font, letterSpacing = 0.sp),
        labelMedium = base.labelMedium.copy(fontFamily = font, letterSpacing = 0.sp),
        labelSmall = base.labelSmall.copy(fontFamily = font, letterSpacing = 0.sp),
    )
    val dark = fieldIsDark()
    val pal = if (dark) DarkPalette else LightPalette
    val scheme = fieldColorScheme(pal)
    // Status and navigation bar icons: light icons on the dark theme, dark icons on the light one.
    val activity = androidx.activity.compose.LocalActivity.current as? androidx.activity.ComponentActivity
    LaunchedEffect(activity, dark) {
        activity ?: return@LaunchedEffect
        val clear = android.graphics.Color.TRANSPARENT
        val style = if (dark) androidx.activity.SystemBarStyle.dark(clear) else androidx.activity.SystemBarStyle.light(clear, clear)
        activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }
    CompositionLocalProvider(LocalFieldPalette provides pal) {
        MaterialExpressiveTheme(colorScheme = scheme, typography = type, content = content)
    }
}

/** Material roles from the Fieldnote palette, so menus, dialogs, sheets, snackbars and switches follow the theme. */
internal fun fieldColorScheme(pal: FieldPalette): ColorScheme {
    val base = if (pal.light) lightColorScheme() else darkColorScheme()
    return base.copy(
        primary = pal.accent, onPrimary = pal.onAccent, secondary = pal.sleep, onSecondary = pal.onAccent,
        tertiary = pal.move, error = pal.bad, onError = pal.onStatus,
        primaryContainer = pal.accentSoft, onPrimaryContainer = pal.ink,
        secondaryContainer = pal.surfaceHigh, onSecondaryContainer = pal.ink,
        tertiaryContainer = pal.surfaceHigh, onTertiaryContainer = pal.ink,
        surface = pal.canvas, background = pal.canvas, onSurface = pal.ink, onBackground = pal.ink,
        surfaceVariant = pal.surfaceHigh, onSurfaceVariant = pal.muted,
        surfaceContainerLowest = pal.canvas, surfaceContainerLow = pal.surface, surfaceContainer = pal.sheet,
        surfaceContainerHigh = pal.sheet, surfaceContainerHighest = pal.surfaceHigh, surfaceBright = pal.surface, surfaceDim = pal.canvas,
        outline = pal.faint, outlineVariant = pal.hairline,
        inverseSurface = pal.ink, inverseOnSurface = pal.canvas, inversePrimary = pal.accent,
        scrim = Color.Black,
    )
}

@Composable
fun Heading(s: String) {
    Text(s, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
}

@Composable
fun Caption(s: String) {
    Text(
        s,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun EventRow(e: Event, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onOpen).padding(vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            clock(e.start),
            Modifier.width(54.dp),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Column(Modifier.weight(1f)) {
            Text(momentLabel(e), fontWeight = FontWeight.Medium)
            Caption(if (e.source == "location") if (e.end > e.start) "Part of your journey" else "Location from your phone" else e.describe())
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Fieldnote(notification: Int, startBridge: () -> Unit) {
    val c = LocalContext.current
    val db = remember { Journal.get(c) }
    val p = c.prefs()
    val scope = rememberCoroutineScope()
    var welcome by rememberSaveable { mutableStateOf(!p.getBoolean("welcome", false)) }
    var demo by rememberSaveable { mutableStateOf(p.getBoolean("sampleHistoryEnabled",false)) }
    // Built off the main thread: 28 days of sample records take a moment.
    var examples by remember { mutableStateOf(emptyList<Event>()) }
    LaunchedEffect(Unit) { examples = withContext(Dispatchers.Default) { sampleHistory(System.currentTimeMillis()) } }
    var tab by rememberSaveable { mutableStateOf("Now") }
    // Screen opens for the observability dashboard: time from switching tab to the first drawn frame.
    LaunchedEffect(tab) {
        val began = System.nanoTime()
        withFrameNanos { }
        Telemetry.record("screen." + tab, (System.nanoTime() - began) / 1_000_000, true, 200)
    }
    var selectedWeek by rememberSaveable { mutableIntStateOf(0) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var firstSetup by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<Long?>(null) }
    var rows by remember { mutableStateOf(emptyList<Event>()) }
    var revision by remember { mutableIntStateOf(0) }
    var messages by remember { mutableStateOf(emptyList<Triple<String, String, List<Long>>>()) }
    var analyses by remember { mutableStateOf(emptyMap<String, org.json.JSONObject>()) }
    var sampleAnalyses by remember { mutableStateOf(emptyMap<String, org.json.JSONObject>()) }
    var sampleChat by remember { mutableStateOf(emptyList<Triple<String, String, List<Long>>>()) }
    var busy by remember { mutableStateOf(false) }
    var partial by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    var input by rememberSaveable { mutableStateOf("") }
    val snack = remember { SnackbarHostState() }
    fun inform(s: String) {
        scope.launch { snack.showSnackbar(s) }
    }
    LaunchedEffect(revision, demo, examples.size) {
        var version = -1L
        while (true) {
            val now = System.currentTimeMillis()
            val current = withContext(Dispatchers.IO) { db.version() }
            if (version != current) {
                rows =
                    if (demo) examples
                    else withContext(Dispatchers.IO) { db.events(now - 30 * DAY, now) }
                version = current
                messages = if (demo) sampleChat else withContext(Dispatchers.IO) { db.messages() }
                analyses =
                    if (demo) sampleAnalyses else withContext(Dispatchers.IO) { db.analyses() }
            }
            delay(5000)
        }
    }
    LaunchedEffect(notification) {
        if (notification > 0) {
            tab = "Now"
            selected =
                withContext(Dispatchers.IO) {
                    db.events(System.currentTimeMillis() - DAY, System.currentTimeMillis())
                        .lastOrNull { it.source == "decision" }
                        ?.id
                }
        }
    }
    var questionMoment by rememberSaveable(demo) { mutableStateOf<Long?>(null) }
    fun askAbout(event: Event) {
        questionMoment = event.id
        input = "What was happening around this time?"
        selected = null
        tab = "Chat"
    }
    var attachment by rememberSaveable { mutableStateOf<String?>(null) }
    val chooseAttachment = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) attachment=uri.toString()
    }
    val sentPreviews=remember(demo){mutableStateMapOf<Int,android.graphics.Bitmap>()}
    var attachmentName by remember(attachment) { mutableStateOf("") }
    var thumbnail by remember(attachment) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(attachment){
        val uri=attachment?.let(android.net.Uri::parse)?:return@LaunchedEffect
        val preview=withContext(Dispatchers.IO){
            runCatching {
                val name=c.contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use { cursor ->
                    if(cursor.moveToFirst())cursor.getString(0) else null
                }?:"Attachment"
                val bmp=if(c.contentResolver.getType(uri)?.startsWith("image/")==true)
                    runCatching { c.contentResolver.loadThumbnail(uri,android.util.Size(128,128),null) }.getOrNull() else null
                name to bmp
            }.getOrNull()
        }
        if(preview==null){attachment=null;inform("This attachment could not be opened")}else{attachmentName=preview.first;thumbnail=preview.second}
    }
    fun send() {
        val withFile=attachment!=null
        if(withFile && attachmentName.isBlank())return
        val q = if(withFile) listOf(input.trim(),"Attachment: $attachmentName").filter { it.isNotBlank() }.joinToString("\n") else input.trim()
        if (q.isBlank() || busy) return
        attachment=null
        val prior = if (demo) sampleChat else messages
        if(withFile)thumbnail?.let { sentPreviews[prior.size]=it }
        val anchor = rows.firstOrNull { it.id == questionMoment }
        questionMoment = null
        val snapshot = rows
        val sample = demo
        input = ""
        partial = ""
        busy = true
        if (sample) sampleChat = prior + Triple("user", q, emptyList()) else db.say("user", q)
        messages = prior + Triple("user", q, emptyList())
        job =
            scope.launch {
                try {
                    if(withFile){
                        val reply="Attachment added to this conversation. This version can answer from timeline records; file contents aren’t analyzed."
                        if(sample)sampleChat=sampleChat+Triple("assistant",reply,emptyList()) else db.say("assistant",reply)
                        return@launch
                    }
                    val result =
                        runInterruptible(Dispatchers.IO) {
                            answer(c, q, snapshot, prior, anchor) { piece ->
                                scope.launch { partial += piece }
                            }
                        }
                    if (sample) {
                        sampleChat = sampleChat + Triple("assistant", result.body, result.ids)
                        sampleAnalyses = sampleAnalyses + (result.body to result.analysis)
                    } else db.say("assistant", result.body, result.ids, result.analysis)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    inform("Reply interrupted: " + (e.localizedMessage ?: "Connection error"))
                } finally {
                    busy = false
                    partial = ""
                    revision++
                }
            }
    }
    BackHandler(enabled = settings || selected != null || tab != "Now") {
        when {
            selected != null -> selected = null
            settings -> {settings=false;if(firstSetup){firstSetup=false;welcome=true}}
            else -> tab = "Now"
        }
    }
    val latest =
        rows
            .filter { it.source == "decision" && System.currentTimeMillis() - it.end <= 60 * MIN }
            .maxByOrNull { it.end }
    val focused = rows.find { it.id == selected }
    val wide = LocalWindowInfo.current.containerSize.width >= with(LocalDensity.current) { 720.dp.roundToPx() }
    var nestedPage by remember(tab,settings){mutableStateOf(false)}
    val transition=remember { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(tab,settings,welcome){
        transition.snapTo(.75f)
        transition.animateTo(1f,androidx.compose.animation.core.tween(180))
    }
    // Screens moved to the light design (Today so far) switch the whole shell to the light palette.
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            if (!settings && !welcome && tab !in metricNames && tab!="Replay" && focused==null && (tab!="Chat" || WindowInsets.ime.getBottom(LocalDensity.current)==0))
                FieldDock(tab) { tab = it; selected = null }

        },
    ) { pad ->
        Row(Modifier.fillMaxSize().padding(pad).imePadding()) {
            Column(Modifier.weight(1f).fillMaxHeight().graphicsLayer { alpha=transition.value }.padding(horizontal = if(tab=="Replay")0.dp else 20.dp)) {
                if(!nestedPage && !settings && !firstSetup && tab !in metricNames && tab!="Replay" && focused==null) Row(
                    Modifier.fillMaxWidth().heightIn(min = 60.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Fieldnote",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    if(welcome||firstSetup) Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                        repeat(3){ i->Spacer(Modifier.size(19.dp,4.dp).background(if(i==0||firstSetup && i==1)Lilac else FieldColors.Disabled,RoundedCornerShape(4.dp)))}
                    }
                    if (demo)
                        FieldTextAction(
                            onClick = {
                                if (!busy) {
                                    demo = false
                                    p.edit().putBoolean("sampleHistoryEnabled",false).apply()
                                    sampleChat = emptyList()
                                    revision++
                                }
                            }
                        ) {
                            Text("Exit example")
                        }
                    if (!welcome && settings && !firstSetup)
                        IconButton(onClick = { settings = !settings }) {
                            Text("×",Modifier.semantics {contentDescription="Close settings"},fontSize=26.sp)
                        }
                }
                when {
                    !wide && focused!=null -> {
                        FieldBack{selected=null}
            EpisodeDetail(
                focused,
                rows,
                demo,
                latest,
                { selected = it },
                {
                    examples = examples + it
                    revision++
                },
                { revision++ },
                ::inform,
            )
                    }
                    welcome ->
                        Column(
                            Modifier.fillMaxSize().padding(bottom=16.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(Modifier.fillMaxWidth().weight(1f),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                                Momo(Modifier.size(180.dp),greet=true)
                                Text("Hi, I’m Momo.",style=MaterialTheme.typography.displaySmall,fontWeight=FontWeight.Bold)
                                Text("I’ll help you spot patterns in your life and figure out what works for you.",Modifier.padding(horizontal=20.dp),textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                            }
                            FieldAction("Get started",{welcome=false;firstSetup=true;settings=true})
                        }
                    settings ->
                        ConnectionsScreen(
                            startBridge,
                            { revision++ },
                            {
                                demo = true
                                p.edit().putBoolean("sampleHistoryEnabled",true).apply()
                                settings = false
                                tab = "Now"
                            },
                            ::inform,
                            firstUse = firstSetup,
                            leaveSetup = { firstSetup=false;settings=false;welcome=true },
                            leaveSettings={settings=false},
                            onReady = {
                                p.edit().putBoolean("welcome",true).apply()
                                firstSetup = false
                                settings = false
                                revision++
                            },
                        )
                    tab == "Now" -> OverviewPage(rows, p, demo, selectedWeek, { selectedWeek=it }, { tab = it }, { settings = true })
                    tab == "Twin" -> TwinPage(rows, p, demo) { tab = "Replay" }
                    tab == "Patterns" -> PatternPage(rows, p, demo, {nestedPage=it}, { tab = "Replay" }) { selected = it }
                    tab == "You" -> ProfilePage(p,{nestedPage=it}) { settings = true }
                    tab == "Replay" -> ReplayPage(rows,replayDay(rows,demo),demo){tab="Now"}
                    tab in metricNames -> MetricPage(tab, rows, demo, selectedWeek) { tab = "Now" }
                    tab == "Timeline" -> {
                        Heading("Timeline")
                        if (rows.isEmpty())
                            Text(
                                "Observations appear here when a connected source has data.",
                                Modifier.padding(vertical = 20.dp),
                            )
                        val listState = rememberLazyListState()
                        LazyColumn(state = listState) {
                            rows
                                .asReversed()
                                .groupBy { date(it.start) }
                                .forEach { (day, dayRows) ->
                                    item(key = day.toString()) {
                                        Text(
                                            day.toString(),
                                            Modifier.padding(top = 18.dp, bottom = 6.dp),
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    items(dayRows, key = { it.id }) { e ->
                                        EventRow(e) { selected = e.id }
                                    }
                                }
                        }
                    }
                    else -> {
                        Text("Ask Momo",style=MaterialTheme.typography.headlineLarge,fontWeight=FontWeight.Bold)
                        val list = rememberLazyListState()
                        LaunchedEffect(messages.size, busy, partial.isEmpty()) {
                            if (messages.isNotEmpty()) list.scrollToItem(if (busy) messages.size else messages.lastIndex)
                        }
                        LazyColumn(
                            Modifier.weight(1f).fillMaxWidth(),
                            state = list,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(vertical = 16.dp),
                        ) {
                            if(messages.isEmpty()) item {
                                Row(verticalAlignment=Alignment.CenterVertically){
                                    Momo(Modifier.size(36.dp),greet=true);Column(Modifier.padding(start=8.dp).background(Panel,RoundedCornerShape(20.dp,20.dp,20.dp,6.dp)).padding(14.dp)){Caption("Momo");Text("What would you like to know about your week?")}
                                }
                            }
                            itemsIndexed(messages) { messageIndex,(role, body, ids) ->
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=if(role=="user") Arrangement.End else Arrangement.Start){
                                if(role!="user") Momo(Modifier.size(36.dp),greet=true)
                                Surface(shape=RoundedCornerShape(20.dp,20.dp,if(role=="user")6.dp else 20.dp,if(role=="user")20.dp else 6.dp),color=if(role=="user")Lilac else Panel,contentColor=if(role=="user")FieldColors.OnAccent else Ink){
                                Column(Modifier.widthIn(max=320.dp).padding(14.dp)) {
                                    if(role!="user") Caption("Momo")
                                    if(role=="user")sentPreviews[messageIndex]?.let { Image(it.asImageBitmap(),"Attached image",Modifier.size(88.dp).clip(RoundedCornerShape(12.dp))) }
                                    Text(if (role == "user") body else conversationalText(body) ?: "This earlier reply contained analysis data. Ask Momo again for a summary.")
                                    val analysis = analyses[body]
                                    analysis?.optString("engine")?.takeIf { role != "user" && it.isNotBlank() }?.let { engine ->
                                        Caption(engine + " · " + "%.1f s".format(analysis.optDouble("seconds", 0.0)))
                                    }
                                    analysis?.optString("sent")?.takeIf { role != "user" && it.isNotBlank() }?.let { SentDetails(it) }
                                    if (
                                        role == "user" &&
                                            !demo &&
                                            Regex(
                                                    "remind me|monitor my|nudge me",
                                                    RegexOption.IGNORE_CASE,
                                                )
                                                .containsMatchIn(body)
                                    ) {
                                        FieldTextAction(
                                            onClick = {
                                                p.edit().putString("goal", body).apply()
                                                settings = true
                                            }
                                        ) {
                                            Text("Review this monitor")
                                        }
                                    }
                                    if (analysis != null) InsightPanel(analysis) { selected = it }
                                    else if (ids.isNotEmpty())
                                        FieldTextAction(onClick = { selected = ids.last() }) {
                                            Text("Open evidence · " + ids.size)
                                        }
                                }
                            }
                            }}
                            if (busy)
                                item { MomoReplyInProgress(partial) }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            listOf("How has my week changed?","Why did this check-in happen?","What if I stopped scrolling earlier?").forEach { q ->
                                Box(Modifier.clip(RoundedCornerShape(16.dp)).background(Panel).clickable(enabled=!busy){input=q;send()}.padding(horizontal=14.dp,vertical=12.dp)){Text(q,fontSize=14.sp,color=Ink)}
                            }
                        }
                        if(attachment!=null)Row(verticalAlignment=Alignment.CenterVertically){
                            thumbnail?.let { Image(it.asImageBitmap(),"Attachment preview",Modifier.size(40.dp)) }
                            Text(attachmentName,Modifier.weight(1f),maxLines=1)
                            FieldTextAction({attachment=null}){Text("Remove")}
                        }
                        Composer(input,{input=it},(attachment==null && input.isNotBlank())||attachmentName.isNotBlank(),busy,
                            {chooseAttachment.launch(arrayOf("*/*"))},{if(busy)job?.cancel() else send()})
                    }
                }
            }
            if (wide && focused != null) {
                VerticalDivider()
                Box(Modifier.weight(1f).fillMaxHeight().padding(top = 16.dp)) {
                    EpisodeDetail(
                        focused,
                        rows,
                        demo,
                        latest,
                        { selected = it },
                        {
                            examples = examples + it
                            revision++
                        },
                        { revision++ },
                        ::inform,
                    )
                }
            }
        }
    }

}

@Composable
private fun EpisodeDetail(
    focused: Event,
    rows: List<Event>,
    demo: Boolean,
    latest: Event?,
    select: (Long?) -> Unit,
    addSample: (Event) -> Unit,
    refresh: () -> Unit,
    inform: (String) -> Unit,
) {
    val c = LocalContext.current
    val db = Journal.get(c)
    val p = c.prefs()
    fun record(value: String) {
        val note =
            Event("note", focused.start, focused.end, value, detail = "Episode " + focused.id)
        if (demo) addSample(note.copy(id = -(rows.size + 1L))) else db.add(note)
        select(null)
        refresh()
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 22.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Caption(observationSource(focused.source) + " · " + date(focused.start) + " · " + clock(focused.start))
        val correction = rows.lastOrNull { it.source == "note" && it.detail == "Episode " + focused.id }
        Heading(correction?.title ?: momentLabel(focused))
        if (correction != null) Caption("You updated this moment. Originally recorded as " + momentLabel(focused))
        Text(if (focused.source == "location" && focused.detail.contains(" ±")) "Recorded by your phone" else focused.describe())
        if (focused.source == "location" && !demo && focused.detail.contains(" ±")) {
            var name by remember(focused.id) { mutableStateOf("") }
            FormField(name, { name = it }, label = { Text("Name this place") })
            FieldTextAction(
                enabled = name.isNotBlank(),
                onClick = {
                    if (savePlace(c, focused, name)) inform("Future visits will use this name")
                },
            ) {
                Text("Remember place")
            }
        }
        Caption("Added to your timeline " + date(focused.seen) + " at " + clock(focused.seen))
        Heading("Around this moment")
        EpisodePlot(focused, rows)
        val around =
            rows
                .filter {
                    it.id != focused.id &&
                        it.end >= focused.start - 15 * MIN &&
                        it.start <= focused.end + 15 * MIN
                }
                .takeLast(12)
        around.forEach { e -> EventRow(e) { select(e.id) } }
        Column {
            var note by remember(focused.id) { mutableStateOf("") }
            FormField(
                note,
                { note = it },
                label = { Text("Correct this episode") },
                modifier = Modifier.fillMaxWidth(),
            )
            FieldTextAction(enabled = note.isNotBlank(), onClick = { record(note.trim()) }) {
                Text("Save correction")
            }
            if (focused.source == "decision" && focused.title != "Check-in held") {
                if (!demo) FieldTextAction(onClick = {
                    p.edit().putLong("snoozeUntil", System.currentTimeMillis() + 120 * MIN).apply()
                    select(null); inform("Check-ins paused for two hours")
                }) { Text("Give me two hours") }
                Row {
                    listOf("Tense", "Absorbed", "Moving").forEach { v ->
                        FieldTextAction(onClick = { record(v) }) { Text(v) }
                    }
                }
                val pkg =
                    rows.lastOrNull { it.source == "app" && it.start == focused.start }?.detail
                        ?: if (focused == latest) p.getString("promptPackage", "").orEmpty() else ""
                if (!demo && pkg.isNotBlank())
                    FieldTextAction(
                        onClick = {
                            p.edit().putBoolean("mute:" + pkg, true).apply()
                            select(null)
                            inform("Future check-ins muted for this app")
                        }
                    ) {
                        Text("Mute check-ins for this app")
                    }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
