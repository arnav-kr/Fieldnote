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
    val dark = isSystemInDarkTheme()
    val c = LocalContext.current
    val p = c.prefs()
    var dynamic by remember { mutableStateOf(p.getBoolean("dynamic", false)) }
    DisposableEffect(p) {
        val listener =
            android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == "dynamic") dynamic = p.getBoolean(key, false)
            }
        p.registerOnSharedPreferenceChangeListener(listener)
        onDispose { p.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val colors =
        when {
            dynamic && dark -> dynamicDarkColorScheme(c)
            dynamic -> dynamicLightColorScheme(c)
            dark ->
                darkColorScheme(
                    primary = Color(0xffc4d99d),
                    secondaryContainer = Color(0xff334332),
                    surface = Color(0xff151b17),
                    surfaceContainer = Color(0xff212923),
                    onSurface = Color(0xffedf0e6),
                )
            else ->
                lightColorScheme(
                    primary = Color(0xff456238),
                    onPrimary = Color.White,
                    primaryContainer = Color(0xffdcebc3),
                    onPrimaryContainer = Color(0xff23391e),
                    secondaryContainer = Color(0xffdeeadb),
                    surface = Color(0xfff9faf4),
                    surfaceContainer = Color(0xffedf0e6),
                    onSurface = Color(0xff20291f),
                    outline = Color(0xff70796b),
                )
        }
    MaterialExpressiveTheme(colorScheme = colors, content = content)
}

@Composable
fun Mark(kind: String, modifier: Modifier = Modifier) {
    val ink = LocalContentColor.current
    Canvas(modifier.size(24.dp)) {
        val u = size.minDimension / 24
        val w = 1.8f * u
        fun pt(x: Int, y: Int) = Offset(x * u, y * u)
        fun line(x: Int, y: Int, a: Int, b: Int) =
            drawLine(ink, pt(x, y), pt(a, b), w, StrokeCap.Round)
        when (kind) {
            "Now" -> {
                drawCircle(ink, 5 * u, pt(12, 12), style = Stroke(w))
                for (i in 0..7) {
                    val a = i * PI / 4
                    drawLine(
                        ink,
                        Offset((12 + 8 * cos(a)).toFloat() * u, (12 + 8 * sin(a)).toFloat() * u),
                        Offset((12 + 10 * cos(a)).toFloat() * u, (12 + 10 * sin(a)).toFloat() * u),
                        w,
                        StrokeCap.Round,
                    )
                }
            }
            "Timeline" -> {
                line(5, 4, 5, 20)
                for (y in listOf(6, 12, 18)) {
                    drawCircle(ink, 2 * u, pt(5, y))
                    line(10, y, 20, y)
                }
            }
            "Chat" -> {
                drawPath(
                    Path().apply {
                        moveTo(3 * u, 4 * u)
                        lineTo(21 * u, 4 * u)
                        lineTo(21 * u, 16 * u)
                        lineTo(10 * u, 16 * u)
                        lineTo(5 * u, 21 * u)
                        lineTo(5 * u, 16 * u)
                        lineTo(3 * u, 16 * u)
                        close()
                    },
                    ink,
                    style = Stroke(w),
                )
                line(7, 9, 17, 9)
            }
            else -> {
                for (y in listOf(6, 12, 18)) {
                    line(3, y, 21, y)
                    drawCircle(ink, 2.5f * u, pt(if (y == 12) 8 else 16, y))
                }
            }
        }
    }
}

@Composable
fun Landscape(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawCircle(Color(0xfff9ce8a), h * .21f, Offset(w * .77f, h * .37f))
        fun hill(color: Color, start: Float, a: Float, b: Float, end: Float) {
            drawPath(
                Path().apply {
                    moveTo(0f, h * start)
                    cubicTo(w * .32f, h * a, w * .63f, h * b, w, h * end)
                    lineTo(w, h)
                    lineTo(0f, h)
                    close()
                },
                color,
            )
        }
        hill(Color(0xffa9c6a5), .88f, .05f, .92f, .46f)
        hill(Color(0xff789e83), .74f, 1.2f, .06f, .69f)
        hill(Color(0xff496f5c), .95f, .33f, 1.28f, .64f)
    }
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
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            clock(e.start),
            Modifier.width(54.dp),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Column(Modifier.weight(1f)) {
            Text(e.title, fontWeight = FontWeight.Medium)
            Caption(if (e.source == "location") "Location · " + e.detail else e.describe())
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
    var demo by rememberSaveable { mutableStateOf(false) }
    var examples by remember { mutableStateOf(fixture(System.currentTimeMillis())) }
    var tab by rememberSaveable { mutableStateOf("Now") }
    var settings by rememberSaveable { mutableStateOf(false) }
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
    LaunchedEffect(revision, demo) {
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
    fun send() {
        val q = input.trim()
        if (q.isBlank() || busy) return
        val prior = if (demo) sampleChat else messages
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
                    val result =
                        runInterruptible(Dispatchers.IO) {
                            answer(c, q, snapshot, prior) { piece ->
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
            settings -> settings = false
            else -> tab = "Now"
        }
    }
    val latest =
        rows
            .filter { it.source == "decision" && System.currentTimeMillis() - it.end <= 60 * MIN }
            .maxByOrNull { it.end }
    val focused = rows.find { it.id == selected }
    val wide = LocalWindowInfo.current.containerSize.width >= with(LocalDensity.current) { 720.dp.roundToPx() }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            if (!settings && !welcome)
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    listOf("Now", "Timeline", "Chat").forEach { dest ->
                        NavigationBarItem(
                            tab == dest,
                            {
                                tab = dest
                                selected = null
                            },
                            { Mark(dest) },
                            label = { Text(dest) },
                        )
                    }
                }
        },
    ) { pad ->
        Row(Modifier.fillMaxSize().padding(pad).imePadding()) {
            Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 20.dp)) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 62.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Fieldnote",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    if (demo)
                        TextButton(
                            onClick = {
                                if (!busy) {
                                    demo = false
                                    sampleChat = emptyList()
                                    revision++
                                }
                            }
                        ) {
                            Text("Exit example")
                        }
                    if (!welcome)
                        IconButton(onClick = { settings = !settings }) {
                            if (settings) Text("×", fontSize = 26.sp)
                            else
                                Box(Modifier.semantics { contentDescription = "Connections" }) {
                                    Mark("Settings")
                                }
                        }
                }
                when {
                    welcome ->
                        Column(
                            Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            Landscape(
                                Modifier.fillMaxWidth()
                                    .height(150.dp)
                                    .clip(RoundedCornerShape(32.dp))
                                    .background(Color(0xffdfe8d0))
                            )
                            Text(
                                "Your days, in context.",
                                style = MaterialTheme.typography.displaySmall,
                            )
                            Text(
                                "Fieldnote can connect your app use, journeys and watch readings to goals you choose. Observations and corrections are saved on this phone."
                            )
                            Text(
                                "Monitoring runs only after you start it. A paired PC receives context when you enable its model. An external AI client can process data covered by its grant. You can revoke access in Connections."
                            )
                            Button(
                                onClick = {
                                    p.edit().putBoolean("welcome", true).apply()
                                    welcome = false
                                    settings = true
                                }
                            ) {
                                Text("Set up my companion")
                            }
                            TextButton(
                                onClick = {
                                    p.edit().putBoolean("welcome", true).apply()
                                    welcome = false
                                    demo = true
                                }
                            ) {
                                Text("Explore an example evening")
                            }
                        }
                    settings ->
                        ConnectionsScreen(
                            startBridge,
                            { revision++ },
                            {
                                demo = true
                                settings = false
                                tab = "Now"
                            },
                            ::inform,
                        )
                    tab == "Now" ->
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            item {
                                Caption(
                                    LocalDate.now()
                                        .format(DateTimeFormatter.ofPattern("EEEE, MMMM d"))
                                )
                            }
                            item {
                                Surface(
                                    shape = RoundedCornerShape(32.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                ) {
                                    Column {
                                        Column(
                                            Modifier.padding(22.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Text(
                                                if (demo) "Example evening"
                                                else if (p.getBoolean("running", false))
                                                    "Monitoring"
                                                else "Monitoring paused",
                                                style = MaterialTheme.typography.labelLarge,
                                            )
                                            Text(
                                                latest?.title
                                                    ?: if (rows.isEmpty()) "Your first moment"
                                                    else "Your day so far",
                                                style = MaterialTheme.typography.headlineLarge,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Text(
                                                latest?.detail
                                                    ?: if (rows.isEmpty())
                                                        "Choose a goal and connect a source to start observing."
                                                    else
                                                        "Your latest observation was at " +
                                                            clock(rows.last().start) +
                                                            "."
                                            )
                                            FilledTonalButton(
                                                onClick = {
                                                    if (latest != null) selected = latest.id
                                                    else settings = true
                                                }
                                            ) {
                                                Text(
                                                    if (latest != null) "Why now?"
                                                    else "Open connections"
                                                )
                                            }
                                        }
                                        Landscape(Modifier.fillMaxWidth().height(82.dp))
                                    }
                                }
                            }
                            item {
                                OutlinedButton(
                                    onClick = { tab = "Chat" },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Mark("Chat")
                                    Spacer(Modifier.width(10.dp))
                                    Text("Ask about this moment")
                                }
                            }
                            item { Heading("Recent observations") }
                            items(
                                rows.asReversed().filter { it.source != "decision" }.take(4),
                                key = { it.id },
                            ) { e ->
                                EventRow(e) { selected = e.id }
                            }
                            if (rows.isEmpty())
                                item {
                                    TextButton(onClick = { demo = true }) {
                                        Text("Explore an example evening")
                                    }
                                }
                        }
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
                        Heading("Chat")
                        val list = rememberLazyListState()
                        LaunchedEffect(messages.size, partial.length) {
                            if (messages.isNotEmpty()) list.scrollToItem(messages.lastIndex)
                        }
                        LazyColumn(
                            Modifier.weight(1f).fillMaxWidth(),
                            state = list,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(vertical = 16.dp),
                        ) {
                            if (messages.isEmpty())
                                item {
                                    Text(
                                        "What would you like to understand?",
                                        style = MaterialTheme.typography.headlineMedium,
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    listOf(
                                            "Why did this check-in happen?",
                                            "How has my week changed?",
                                            "What if I stopped scrolling earlier?",
                                        )
                                        .forEach { q ->
                                            OutlinedButton(
                                                onClick = {
                                                    input = q
                                                    send()
                                                }
                                            ) {
                                                Text(q)
                                            }
                                        }
                                }
                            items(messages) { (role, body, ids) ->
                                Column {
                                    Caption(if (role == "user") "You" else "Fieldnote")
                                    Text(body)
                                    val analysis = analyses[body]
                                    if (
                                        role == "user" &&
                                            !demo &&
                                            Regex(
                                                    "remind me|monitor my|nudge me",
                                                    RegexOption.IGNORE_CASE,
                                                )
                                                .containsMatchIn(body)
                                    ) {
                                        TextButton(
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
                                        TextButton(onClick = { selected = ids.last() }) {
                                            Text("Open evidence · " + ids.size)
                                        }
                                }
                            }
                            if (busy)
                                item { Text(partial.ifEmpty { "Looking through your timeline…" }) }
                        }
                        OutlinedTextField(
                            input,
                            { input = it },
                            Modifier.fillMaxWidth(),
                            placeholder = { Text("Ask Fieldnote…") },
                            maxLines = 4,
                            trailingIcon = {
                                TextButton(onClick = { if (busy) job?.cancel() else send() }) {
                                    Text(if (busy) "Stop" else "Send")
                                }
                            },
                            shape = RoundedCornerShape(22.dp),
                        )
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
    if (!wide && focused != null)
        ModalBottomSheet(onDismissRequest = { selected = null }) {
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
        Caption(focused.source.uppercase() + " · " + clock(focused.start))
        Heading(focused.title)
        Text(focused.describe())
        if (focused.source == "location" && !demo && focused.detail.contains(" ±")) {
            var name by remember(focused.id) { mutableStateOf("") }
            OutlinedTextField(name, { name = it }, label = { Text("Name this place") })
            TextButton(
                enabled = name.isNotBlank(),
                onClick = {
                    if (savePlace(c, focused, name)) inform("Future visits will use this name")
                },
            ) {
                Text("Remember place")
            }
        }
        Caption("Received " + clock(focused.seen))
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
            OutlinedTextField(
                note,
                { note = it },
                label = { Text("Correct this episode") },
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(enabled = note.isNotBlank(), onClick = { record(note.trim()) }) {
                Text("Save correction")
            }
            if (focused.source == "decision" && focused.title != "Check-in held") {
                Row {
                    listOf("Tense", "Absorbed", "Moving").forEach { v ->
                        TextButton(onClick = { record(v) }) { Text(v) }
                    }
                }
                val pkg =
                    rows.lastOrNull { it.source == "app" && it.start == focused.start }?.detail
                        ?: if (focused == latest) p.getString("promptPackage", "").orEmpty() else ""
                if (!demo && pkg.isNotBlank())
                    TextButton(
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
