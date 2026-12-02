package dev.fieldnote

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.provider.MediaStore
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** One day's numbers for the weekly report. */
internal data class ReportDay(val day: LocalDate, val sleepMin: Int?, val steps: Int?, val pickups: Int?, val screenMin: Int?, val restingHr: Int?)

/** Everything the PDF shows, worked out from journal events (pure, so it's tested on the JVM). */
internal data class WeeklyReportData(
    val from: LocalDate, val to: LocalDate, val days: List<ReportDay>, val previous: List<ReportDay>,
    val places: List<Pair<String, Int>>, val apps: List<Pair<String, Int>>, val headline: String, val insights: List<String>,
)

private fun avg(values: List<Int?>) = values.filterNotNull().takeIf { it.isNotEmpty() }?.average()

internal fun reportDays(rows: List<Event>, days: List<LocalDate>, zone: ZoneId): List<ReportDay> {
    val byDay = rows.groupBy { dayOf(it.start, zone) }
    val sleepByDay = rows.filter { it.source == "sleep" && it.end > it.start }.groupBy { dayOf(it.end, zone) }
    return days.map { d ->
        val e = byDay[d].orEmpty()
        ReportDay(d,
            sleepByDay[d]?.let { (sleepMillis(it) / MIN).toInt() }?.takeIf { it > 0 },
            e.filter { it.source == "steps" }.takeIf { it.isNotEmpty() }?.sumOf { it.value }?.roundToInt(),
            e.count { it.source == "pickup" }.takeIf { it > 0 },
            e.filter { it.source == "app" }.takeIf { it.isNotEmpty() }?.sumOf { (it.end - it.start) / MIN }?.toInt(),
            e.filter { it.source == "heart" }.map { it.value }.sorted().let { if (it.size < 3) null else it[it.size / 5].roundToInt() })
    }
}

internal fun weeklyReportData(rows: List<Event>, to: LocalDate, zone: ZoneId = ZoneId.systemDefault()): WeeklyReportData {
    val week = (6 downTo 0).map { to.minusDays(it.toLong()) }
    val before = (13 downTo 7).map { to.minusDays(it.toLong()) }
    val days = reportDays(rows, week, zone); val previous = reportDays(rows, before, zone)
    val inWeek = rows.filter { dayOf(it.start, zone) in week.first()..week.last() }
    val moving = setOf("In motion", "Route point", "Journey", "Location fix", "Maps visit")
    val places = inWeek.filter { it.source == "location" && it.title !in moving && it.end > it.start }
        .groupBy { it.title }.mapValues { (_, v) -> (v.sumOf { it.end - it.start } / MIN).toInt() }
        .toList().sortedByDescending { it.second }.take(5)
    val apps = inWeek.filter { it.source == "app" }.groupBy { momentLabel(it) }
        .mapValues { (_, v) -> (v.sumOf { it.end - it.start } / MIN).toInt() }.toList().sortedByDescending { it.second }.take(5)
    val sleep = avg(days.map { it.sleepMin }); val sleepBefore = avg(previous.map { it.sleepMin })
    val steps = avg(days.map { it.steps }); val stepsBefore = avg(previous.map { it.steps })
    val pickups = avg(days.map { it.pickups }); val pickupsBefore = avg(previous.map { it.pickups })
    fun pct(a: Double?, b: Double?) = if (a == null || b == null || b == 0.0) null else ((a - b) / b * 100).roundToInt()
    // Lead with the biggest change against last week, then say what held steady.
    val changes = listOfNotNull(
        pct(steps, stepsBefore)?.let { Triple(it, if (it > 0) "you moved more" else "you moved less", "${"%,d".format(steps!!.roundToInt())} steps a day") },
        pct(sleep, sleepBefore)?.let { Triple(it, if (it > 0) "your nights got longer" else "your nights got shorter", "${hm(sleep!!.roundToInt())} of sleep") },
        pct(pickups, pickupsBefore)?.let { Triple(it, if (it > 0) "you reached for your phone more" else "you reached for your phone less", "${pickups!!.roundToInt()} pickups a day") },
    ).sortedByDescending { kotlin.math.abs(it.first) }
    val headline = changes.firstOrNull { kotlin.math.abs(it.first) >= 5 }?.let { (p, what, number) ->
        "This week ${what}: $number, ${if (p > 0) "up" else "down"} ${kotlin.math.abs(p)}% on last week."
    } ?: "A steady week: ${steps?.let { "%,d".format(it.roundToInt()) + " steps" } ?: "your usual"} a day and ${sleep?.let { hm(it.roundToInt()) } ?: "usual"} sleep a night."
    val insights = buildList {
        days.filter { it.sleepMin != null }.maxByOrNull { it.sleepMin!! }?.let { add("Your longest night was ${it.day.dayOfWeek.display()}, ${hm(it.sleepMin!!)}.") }
        days.filter { it.steps != null }.maxByOrNull { it.steps!! }?.let { add("Your most active day was ${it.day.dayOfWeek.display()} with ${"%,d".format(it.steps)} steps.") }
        // Active days vs the next night: the habit behind the week.
        val pairs = days.zipWithNext().mapNotNull { (a, b) -> if (a.steps == null || b.sleepMin == null) null else a.steps to b.sleepMin }
        if (pairs.size >= 4) {
            val median = pairs.map { it.first }.sorted()[pairs.size / 2]
            val high = pairs.filter { it.first >= median }.map { it.second }.average(); val low = pairs.filter { it.first < median }.map { it.second }.average()
            if (!high.isNaN() && !low.isNaN() && high - low >= 10) add("After your more active days you slept about ${(high - low).roundToInt()} min longer.")
        }
        days.filter { it.pickups != null }.maxByOrNull { it.pickups!! }?.let { add("Most phone pickups: ${it.day.dayOfWeek.display()} (${it.pickups}).") }
        places.firstOrNull { it.first != "Home" }?.let { add("Outside home you spent the most time at ${it.first} (${hm(it.second)}).") }
    }.take(4)
    return WeeklyReportData(week.first(), week.last(), days, previous, places, apps, headline, insights)
}

private fun java.time.DayOfWeek.display() = name.lowercase().replaceFirstChar { it.uppercase() }
internal fun hm(min: Int) = if (min < 60) "${min} min" else "${min / 60} h ${min % 60} min"

/** Draws the report with the light Fieldnote palette, DM Sans and Momo. A4 portrait. */
internal object WeeklyReportPdf {
    private const val W = 595; private const val H = 842; private const val M = 40f
    private val ink = Color.rgb(17, 17, 20); private val muted = Color.rgb(93, 93, 102); private val faint = Color.rgb(124, 124, 134)
    private val canvasGrey = Color.rgb(244, 244, 247); private val hair = Color.rgb(227, 227, 234); private val track = Color.rgb(230, 230, 238)
    private val accent = Color.rgb(108, 77, 255); private val sleepC = Color.rgb(91, 77, 255); private val moveC = Color.rgb(0, 164, 99)
    private val phoneC = Color.rgb(232, 111, 0); private val heartC = Color.rgb(235, 31, 98); private val good = Color.rgb(0, 143, 85); private val bad = Color.rgb(216, 27, 87)

    fun render(c: Context, d: WeeklyReportData, name: String, sample: Boolean): PdfDocument {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, 1).create())
        draw(page.canvas, c, d, name, sample)
        doc.finishPage(page)
        return doc
    }

    /** Draws the page onto any canvas (the PDF page, or a bitmap in design reviews). */
    fun draw(cv: Canvas, c: Context, d: WeeklyReportData, name: String, sample: Boolean) {
        val base = runCatching { c.resources.getFont(R.font.dm_sans) }.getOrDefault(Typeface.SANS_SERIF)
        fun face(weight: Int) = Typeface.create(base, weight, false)
        fun paint(size: Float, color: Int = ink, weight: Int = 400) = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color; typeface = face(weight) }
        cv.drawColor(Color.WHITE)
        val fmt = DateTimeFormatter.ofPattern("d MMM")
        // Header: Momo, title, range.
        c.getDrawable(R.drawable.momo)?.let { it.setBounds(M.toInt(), 34, M.toInt() + 52, 34 + 48); it.draw(cv) }
        cv.drawText("WEEKLY REPORT · ${d.from.format(fmt).uppercase()} – ${d.to.format(DateTimeFormatter.ofPattern("d MMM yyyy")).uppercase()}", M + 64, 50f, paint(9f, faint, 700).apply { letterSpacing = 0.12f })
        cv.drawText(if (name.isBlank()) "Your week with Fieldnote" else "$name’s week with Fieldnote", M + 64, 76f, paint(22f, ink, 700))
        var y = 112f
        // Headline.
        y = wrap(cv, d.headline, M, y, W - 2 * M, paint(17f, ink, 600), 22f) + 4f
        y += 10f
        // Key numbers.
        val tiles = listOf(
            Triple("Sleep a night", avg(d.days.map { it.sleepMin }) to avg(d.previous.map { it.sleepMin }), sleepC) to { v: Double -> hm(v.roundToInt()) },
            Triple("Steps a day", avg(d.days.map { it.steps }) to avg(d.previous.map { it.steps }), moveC) to { v: Double -> "%,d".format(v.roundToInt()) },
            Triple("Pickups a day", avg(d.days.map { it.pickups }) to avg(d.previous.map { it.pickups }), phoneC) to { v: Double -> v.roundToInt().toString() },
            Triple("Resting heart", avg(d.days.map { it.restingHr }) to avg(d.previous.map { it.restingHr }), heartC) to { v: Double -> "${v.roundToInt()} bpm" },
        )
        val tw = (W - 2 * M - 3 * 10f) / 4
        tiles.forEachIndexed { i, (t, show) ->
            val x = M + i * (tw + 10f)
            cv.drawRoundRect(RectF(x, y, x + tw, y + 74f), 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = canvasGrey })
            cv.drawCircle(x + 14f, y + 18f, 3.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = t.third })
            cv.drawText(t.first, x + 22f, y + 21f, paint(9f, muted, 500))
            val (now, before) = t.second
            cv.drawText(now?.let(show) ?: "—", x + 12f, y + 47f, paint(17f, ink, 600))
            if (now != null && before != null && before > 0) {
                val p = ((now - before) / before * 100).roundToInt()
                val better = if (t.first.startsWith("Pickups") || t.first.startsWith("Resting")) p < 0 else p > 0
                cv.drawText((if (p >= 0) "+$p%" else "$p%") + " vs last week", x + 12f, y + 63f, paint(8.5f, if (p == 0) faint else if (better) good else bad, 600))
            }
        }
        y += 96f
        // Charts.
        val cw = (W - 2 * M - 14f) / 2
        bars(cv, "Steps", "per day", d.days.map { it.steps?.toDouble() }, d.days, M, y, cw, moveC, ::paint) { "%,d".format(it.roundToInt()) }
        bars(cv, "Sleep", "hours a night", d.days.map { it.sleepMin?.div(60.0) }, d.days, M + cw + 14f, y, cw, sleepC, ::paint) { "%.1f".format(it) }
        y += 164f
        bars(cv, "Phone pickups", "per day", d.days.map { it.pickups?.toDouble() }, d.days, M, y, cw, phoneC, ::paint) { it.roundToInt().toString() }
        bars(cv, "Screen time", "minutes a day", d.days.map { it.screenMin?.toDouble() }, d.days, M + cw + 14f, y, cw, accent, ::paint) { it.roundToInt().toString() }
        y += 170f
        // Insights and places side by side.
        cv.drawText("What stood out", M, y, paint(13f, ink, 650))
        var iy = y + 20f
        d.insights.forEach { line ->
            cv.drawCircle(M + 3f, iy - 3.5f, 2.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent })
            iy = wrap(cv, line, M + 12f, iy, cw - 12f, paint(10f, ink), 14f) + 4f
        }
        val px = M + cw + 14f
        cv.drawText("Places this week", px, y, paint(13f, ink, 650))
        var ly = y + 20f
        val maxPlace = d.places.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
        if (d.places.isEmpty()) cv.drawText("No places recorded", px, ly, paint(10f, faint))
        d.places.forEach { (place, min) ->
            cv.drawText(place, px, ly, paint(10f, ink, 500))
            cv.drawText(hm(min), px + cw, ly, paint(10f, muted).apply { textAlign = Paint.Align.RIGHT })
            cv.drawRoundRect(RectF(px, ly + 5f, px + cw, ly + 9f), 2f, 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = track })
            cv.drawRoundRect(RectF(px, ly + 5f, px + cw * min / maxPlace, ly + 9f), 2f, 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = sleepC })
            ly += 24f
        }
        if (d.apps.isNotEmpty()) {
            iy += 10f
            cv.drawText("Top apps", M, iy, paint(13f, ink, 650)); iy += 18f
            d.apps.take(3).forEach { (app, min) ->
                if (iy > H - 60f) return@forEach
                cv.drawText(app, M, iy, paint(10f, ink, 500)); cv.drawText(hm(min), M + cw, iy, paint(10f, muted).apply { textAlign = Paint.Align.RIGHT }); iy += 16f
            }
        }
        // Footer.
        cv.drawLine(M, H - 46f, W - M, H - 46f, Paint().apply { color = hair; strokeWidth = 0.8f })
        cv.drawText("Fieldnote · Know Thyself · " + (if (sample) "Made from sample history" else "Patterns in your own data, not medical advice."), M, H - 30f, paint(8.5f, faint))
        cv.drawText("Made on your phone. Nothing left the device.", W - M, H - 30f, paint(8.5f, faint).apply { textAlign = Paint.Align.RIGHT })
    }

    private fun wrap(cv: Canvas, text: String, x: Float, y0: Float, width: Float, p: Paint, lh: Float): Float {
        var y = y0; var line = ""
        for (word in text.split(' ')) {
            val next = if (line.isEmpty()) word else "$line $word"
            if (p.measureText(next) > width && line.isNotEmpty()) { cv.drawText(line, x, y, p); y += lh; line = word } else line = next
        }
        if (line.isNotEmpty()) { cv.drawText(line, x, y, p); y += lh }
        return y
    }

    private fun bars(cv: Canvas, title: String, unit: String, values: List<Double?>, days: List<ReportDay>, x: Float, y: Float, w: Float, color: Int,
                     paint: (Float, Int, Int) -> Paint, label: (Double) -> String) {
        cv.drawRoundRect(RectF(x, y, x + w, y + 154f), 16f, 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = canvasGrey })
        cv.drawText(title, x + 14f, y + 22f, paint(12f, ink, 650))
        cv.drawText(unit, x + 14f + paint(12f, ink, 650).measureText(title) + 6f, y + 22f, paint(9f, faint, 400))
        val known = values.filterNotNull()
        val max = (known.maxOrNull() ?: 1.0).coerceAtLeast(1e-6)
        val mean = known.takeIf { it.isNotEmpty() }?.average()
        val top = y + 44f; val bottom = y + 126f; val slot = (w - 28f) / values.size
        mean?.let {
            val my = bottom - ((it / max) * (bottom - top)).toFloat()
            cv.drawLine(x + 14f, my, x + w - 14f, my, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = faint; strokeWidth = 0.7f; pathEffect = DashPathEffect(floatArrayOf(3f, 3f), 0f) })
            cv.drawText("avg ${label(it)}", x + w - 14f, y + 22f, paint(8f, faint, 500).apply { textAlign = Paint.Align.RIGHT })
        }
        values.forEachIndexed { i, v ->
            val bx = x + 14f + i * slot + slot * 0.18f; val bw = slot * 0.64f
            val dayLabel = days[i].day.dayOfWeek.name.take(1)
            cv.drawText(dayLabel, bx + bw / 2, y + 142f, paint(8.5f, faint, 500).apply { textAlign = Paint.Align.CENTER })
            if (v == null) return@forEachIndexed
            val h = ((v / max) * (bottom - top)).toFloat().coerceAtLeast(2f)
            val strong = v == known.maxOrNull()
            cv.drawRoundRect(RectF(bx, bottom - h, bx + bw, bottom), 4f, 4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; alpha = if (strong) 255 else 150 })
            if (strong) cv.drawText(label(v), bx + bw / 2, bottom - h - 4f, paint(8f, ink, 600).apply { textAlign = Paint.Align.CENTER })
        }
    }
}

/** Builds this week's PDF, saves it to Downloads and opens it. Returns a message for the person. */
internal fun downloadWeeklyReport(c: Context, rows: List<Event>, sample: Boolean): String {
    val began = System.nanoTime()
    return try {
        val zone = ZoneId.systemDefault()
        val to = dayOf(System.currentTimeMillis(), zone).minusDays(if (sample) 1 else 0)
        val data = weeklyReportData(rows, to, zone)
        val doc = WeeklyReportPdf.render(c, data, c.prefs().getString("profileName", "").orEmpty().trim().substringBefore(' '), sample)
        val name = "Fieldnote-week-${data.from}-to-${data.to}.pdf"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name); put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/Fieldnote"); put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri: Uri = c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("Couldn't create the file")
        c.contentResolver.openOutputStream(uri)!!.use { doc.writeTo(it) }
        doc.close()
        c.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        Telemetry.record("report.pdf", (System.nanoTime() - began) / 1_000_000, true, 200)
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        val share = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { c.startActivity(view) }.recoverCatching {
            c.startActivity(Intent.createChooser(share, "Share weekly report").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }
        "Saved to Downloads/Fieldnote"
    } catch (e: Exception) {
        Telemetry.record("report.pdf", (System.nanoTime() - began) / 1_000_000, false, 500, e.javaClass.simpleName)
        "Couldn't make the report: ${e.localizedMessage ?: "unknown error"}"
    }
}

/** "Download this week's report": builds the PDF off the main thread and says where it went. */
@androidx.compose.runtime.Composable
internal fun WeeklyReportCard(rows: List<Event>, demo: Boolean) {
    val c = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var note by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    androidx.compose.material3.Surface(shape = FieldShapes.Card, color = LocalFieldPalette.current.panel, modifier = androidx.compose.ui.Modifier.fieldCard(FieldShapes.Card)) {
        androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            androidx.compose.material3.Text("This week’s report", style = FieldType.cardTitle(), color = FieldColors.Ink)
            androidx.compose.material3.Text("Headlines, charts and places from the last 7 days as a PDF you can keep or share.", style = FieldType.body(), color = FieldColors.Muted)
            FieldAction(if (busy) "Making your report…" else "Download this week’s report", {
                busy = true; note = ""
                scope.launch { note = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { downloadWeeklyReport(c.applicationContext, rows, demo) }; busy = false }
            }, enabled = !busy && rows.isNotEmpty())
            if (note.isNotBlank()) androidx.compose.material3.Text(note, style = FieldType.meta(), color = FieldColors.Faint)
        }
    }
}

