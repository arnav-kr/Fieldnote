package dev.fieldnote

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import org.json.JSONArray
import org.json.JSONObject

const val MIN = 60_000L
const val DAY = 1440 * MIN

fun clock(t: Long) =
    Instant.ofEpochMilli(t)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("HH:mm"))

fun date(t: Long) = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).toLocalDate()

data class Event(
    val source: String,
    val start: Long,
    val end: Long,
    val title: String,
    val value: Double = 0.0,
    val detail: String = "",
    val seen: Long = System.currentTimeMillis(),
    val id: Long = 0,
) {
    fun json() =
        JSONObject()
            .put("id", id)
            .put("source", source)
            .put("start", start)
            .put("end", end)
            .put("received", seen)
            .put("title", title)
            .put("value", value)
            .put("detail", detail)
}

class Journal(context: Context, databaseName: String = "fieldnote.db") : SQLiteOpenHelper(context, databaseName, null, 3) {
    companion object {
        @Volatile private var instance: Journal? = null

        fun get(c: Context) =
            instance
                ?: synchronized(this) {
                    instance ?: Journal(c.applicationContext).also { instance = it }
                }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE event(id INTEGER PRIMARY KEY, source TEXT, start INTEGER, end INTEGER, title TEXT, value REAL, detail TEXT, seen INTEGER, UNIQUE(source,start,end,title,detail))"
        )
        createSourceState(db)
        db.execSQL("CREATE INDEX event_time ON event(start,end)")
        db.execSQL(
            "CREATE TABLE chat(id INTEGER PRIMARY KEY, role TEXT, body TEXT, evidence TEXT, analysis TEXT)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        if (old < 3) createSourceState(db)
        if (old < 2) db.execSQL("ALTER TABLE chat ADD COLUMN analysis TEXT")
    }

    private fun createSourceState(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS source_state(source TEXT PRIMARY KEY, last_read INTEGER NOT NULL, latest_event INTEGER NOT NULL)")
    }

    fun recordRead(source: String, latest: Long, readAt: Long = System.currentTimeMillis()) {
        writableDatabase.execSQL(
            "INSERT INTO source_state(source,last_read,latest_event) VALUES(?,?,?) " +
                "ON CONFLICT(source) DO UPDATE SET last_read=MAX(last_read,excluded.last_read), latest_event=MAX(latest_event,excluded.latest_event)",
            arrayOf<Any>(source, readAt, latest)
        )
    }

    fun lastRead(source: String): Pair<Long,Long>? =
        readableDatabase.rawQuery("SELECT last_read, latest_event FROM source_state WHERE source=?", arrayOf(source)).use {
            if (it.moveToFirst()) it.getLong(0) to it.getLong(1) else null
        }

    fun addObservation(connector: String, event: Event) {
        val database = writableDatabase
        database.beginTransaction()
        try {
            add(event)
            recordRead(connector, event.end)
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
    }

    fun add(e: Event) =
        writableDatabase.insertWithOnConflict(
            "event",
            null,
            ContentValues().apply {
                put("source", e.source)
                put("start", e.start)
                put("end", e.end)
                put("title", e.title)
                put("value", e.value)
                put("detail", e.detail)
                put("seen", e.seen)
            },
            SQLiteDatabase.CONFLICT_IGNORE,
        )

    /** Insert or update: used for hourly step totals, which grow as more data arrives. */
    fun put(e: Event) {
        writableDatabase.execSQL(
            "INSERT INTO event(source,start,end,title,value,detail,seen) VALUES(?,?,?,?,?,?,?) " +
                "ON CONFLICT(source,start,end,title,detail) DO UPDATE SET value=excluded.value",
            arrayOf<Any?>(e.source, e.start, e.end, e.title, e.value, e.detail, e.seen)
        )
    }

    fun events(from: Long, to: Long, asOf: Long = Long.MAX_VALUE): List<Event> {
        return readableDatabase
            .rawQuery(
                "SELECT source,start,end,title,value,detail,seen,id FROM event WHERE start<=? AND end>=? AND seen<=? ORDER BY start,id",
                arrayOf(to.toString(), from.toString(), asOf.toString()),
            )
            .use { c ->
                buildList {
                    while (c.moveToNext()) add(
                        Event(
                            c.getString(0),
                            c.getLong(1),
                            c.getLong(2),
                            c.getString(3),
                            c.getDouble(4),
                            c.getString(5),
                            c.getLong(6),
                            c.getLong(7),
                        )
                    )
                }
            }
    }

    fun say(
        role: String,
        body: String,
        ids: List<Long> = emptyList(),
        analysis: JSONObject? = null,
    ) {
        writableDatabase.insertOrThrow(
            "chat",
            null,
            ContentValues().apply {
                put("role", role)
                put("body", body)
                put("evidence", ids.joinToString(","))
                put("analysis", analysis?.toString())
            },
        )
    }

    fun analyses() =
        readableDatabase
            .rawQuery("SELECT body,analysis FROM chat WHERE analysis IS NOT NULL", null)
            .use { c ->
                buildMap { while (c.moveToNext()) put(c.getString(0), JSONObject(c.getString(1))) }
            }

    fun version(): Long =
        android.database.DatabaseUtils.longForQuery(
            readableDatabase,
            "SELECT COALESCE(MAX(id),0) FROM event",
            null,
        )

    fun messages() =
        readableDatabase.rawQuery("SELECT role,body,evidence FROM chat ORDER BY id", null).use { c
            ->
            buildList {
                while (c.moveToNext()) add(
                    Triple(
                        c.getString(0),
                        c.getString(1),
                        c.getString(2).split(",").mapNotNull { it.toLongOrNull() },
                    )
                )
            }
        }
}

val sources =
    listOf(
        "app",
        "location",
        "heart",
        "steps",
        "sleep",
        "google",
        "maps",
        "note",
        "decision",
        "pattern",
    )
val operations =
    listOf(
        "find_episodes",
        "compare_windows",
        "trace_sequence",
        "trend",
        "replay_as_of",
        "explore_branch",
    )

fun investigate(
    op: String,
    events: List<Event>,
    from: Long,
    to: Long,
    term: String = "",
    source: String = "",
    anchor: Long = to,
    selectedId: Long? = null,
): JSONObject {
    require(op in operations && from <= to)
    val visible =
        events.filter {
            it.start <= to &&
                it.end >= from &&
                (op != "replay_as_of" || (it.seen <= anchor && it.end <= anchor))
        }
    val found =
        visible.filter {
            (source.isBlank() || it.source == source) &&
                (term.isBlank() || it.title.contains(term, true) || it.detail.contains(term, true))
        }
    val result =
        JSONObject()
            .put("operation", op)
            .put("from", from)
            .put("to", to)
            .put("anchor", anchor)
            .put("matches", found.size)
    var evidence = found
    fun daily(rows: List<Event>) =
        rows
            // A night belongs to the morning it ended, so one day never shows two nights' sleep (e.g. 23:40 and 00:20).
            .groupBy { date(if (it.source == "sleep") it.end else it.start) }
            .map { (day, items) ->
                JSONObject().put("day", day.toString()).put("episodes", items.size).apply {
                    if (source == "heart") put("mean_bpm", items.map { it.value }.average())
                    if (source == "app" || source == "sleep")
                        put("recorded_minutes", items.sumOf { it.end - it.start } / MIN)
                }
            }
    when (op) {
        "trend" -> result.put("observed_days", JSONArray(daily(found)))
        "compare_windows" -> {
            val split = from + (to - from) / 2
            val sessions = found.filter { it.source == "app" }
            val responses =
                sessions.mapNotNull { app ->
                    val before =
                        visible.filter {
                            it.source == "heart" && it.start in (app.start - 10 * MIN)..app.start
                        }
                    val during =
                        visible.filter {
                            it.source == "heart" && it.start > app.start && it.start <= app.end
                        }
                    if (before.isEmpty() || during.isEmpty()) null
                    else
                        JSONObject()
                            .put("session", app.id)
                            .put("before_bpm", before.map { it.value }.average())
                            .put("during_bpm", during.map { it.value }.average())
                            .put(
                                "movement_recorded",
                                visible.any {
                                    it.source == "location" &&
                                        it.start in app.start..app.end &&
                                        it.value > 1.2
                                },
                            )
                }
            result
                .put("aligned_sessions", JSONArray(responses))
                .put("matched_app_comparisons", matchedResponses(visible, term))
            result.put("first_half", JSONArray(daily(found.filter { it.start < split })))
            result.put("second_half", JSONArray(daily(found.filter { it.start >= split })))
        }
        "trace_sequence" -> {
            val focus = selectedId?.let { id -> found.firstOrNull { it.id == id } }
                ?: found.minByOrNull { kotlin.math.abs(it.start - anchor) }
            evidence =
                if (focus == null) emptyList()
                else
                    visible.filter {
                        it.end >= focus.start - 30 * MIN && it.start <= focus.end + 30 * MIN
                    }
            result.put("anchor_id", focus?.id)
        }
        "explore_branch" -> {
            val local = Instant.ofEpochMilli(anchor).atZone(ZoneId.systemDefault())
            val matches =
                visible
                    .filter {
                        it.source == "app" &&
                            it.seen <= anchor &&
                            it.start < anchor &&
                            (term.isBlank() || it.title.contains(term, true))
                    }
                    .filter {
                        val h = Instant.ofEpochMilli(it.end).atZone(ZoneId.systemDefault()).hour
                        val d = kotlin.math.abs(h - local.hour)
                        minOf(d, 24 - d) <= 1
                    }
            val pairs =
                matches.mapNotNull { app ->
                    visible
                        .firstOrNull {
                            it.source == "sleep" &&
                                it.seen <= anchor &&
                                it.start in app.end..(app.end + 6 * 60 * MIN) &&
                                it.start <= anchor
                        }
                        ?.let { app to it }
                }
            evidence = pairs.flatMap { listOf(it.first, it.second) }.distinctBy { it.id }
            result
                .put(
                    "comparable_evenings",
                    JSONArray(
                        pairs
                            .groupBy { date(it.first.start) }
                            .values
                            .map { group ->
                                val (app, sleep) = group.last()
                                JSONObject()
                                    .put("session_end", app.end)
                                    .put("sleep_start", sleep.start)
                                    .put("app_id", app.id)
                                    .put("sleep_id", sleep.id)
                            }
                    ),
                )
                .put(
                    "interpretation",
                    "Observed alternatives around the chosen hour. A causal effect cannot be estimated from these examples alone.",
                )
        }
    }
    return result
        .put("evidence", JSONArray(evidence.takeLast(80).map { it.json() }))
        .put("coverage", "Only recorded intervals are represented. Gaps have unknown activity.")
}
