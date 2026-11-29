package dev.fieldnote

import android.content.Context
import java.io.Closeable
import java.net.*
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID
import org.json.*

fun timestamp(raw: String): Long? =
    raw.toLongOrNull()
        ?: runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }.getOrNull()

fun importHistory(db: Journal, text: String, connector: String? = null): Int {
    val root = JSONTokener(text).nextValue()
    val rows =
        when (root) {
            is JSONArray -> root
            is JSONObject ->
                root.optJSONArray("semanticSegments")
                    ?: root.optJSONArray("timelineObjects")
                    ?: root.optJSONArray("locations")
                    ?: error("No Timeline segments found")
            else -> error("Expected a JSON export")
        }
    var latest = 0L
    var added = 0
    var recognized = false
    val latestBySource = mutableMapOf<String, Long>()
    val tx = db.writableDatabase
    tx.beginTransaction()
    try {
        for (i in 0 until rows.length()) {
            val obj = rows.optJSONObject(i) ?: continue
            val entry =
                obj.optJSONObject("placeVisit") ?: obj.optJSONObject("activitySegment") ?: obj
            val duration = entry.optJSONObject("duration") ?: entry
            val start =
                listOf(
                        "time",
                        "startTime",
                        "startTimestamp",
                        "startTimestampMs",
                        "timestamp",
                        "timestampMs",
                    )
                    .firstNotNullOfOrNull { timestamp(duration.optString(it)) } ?: continue
            val path = entry.optJSONArray("timelinePath")
            if(path!=null) for(j in 0 until path.length()){
                val step=path.optJSONObject(j) ?: continue
                val point=step.optString("point").removePrefix("geo:").replace("°","")
                val parts=point.split(",")
                if(parts.size!=2 || (parts[0].trim().toDoubleOrNull() ?: continue) !in -90.0..90.0 || (parts[1].trim().toDoubleOrNull() ?: continue) !in -180.0..180.0) continue
                val at=timestamp(step.optString("time")) ?: step.optString("durationMinutesOffsetFromStartTime").toLongOrNull()?.let { start+it*MIN } ?: continue
                if(db.add(Event("maps",at,at,"Route point",detail=point))!=-1L) added++
                latestBySource["maps"]=maxOf(latestBySource["maps"]?:0L,at)
                recognized=true
            }
            if(path!=null && !entry.has("visit") && !entry.has("activity")) continue
            val end =
                listOf("endTime", "endTimestamp", "endTimestampMs").firstNotNullOfOrNull {
                    timestamp(duration.optString(it))
                } ?: start
            val google = entry.has("title") && entry.has("time")
            val name =
                if (google) entry.getString("title")
                else
                    entry.optJSONObject("location")?.optString("name")?.takeIf { it.isNotEmpty() }
                        ?: if (entry.has("activity") || obj.has("activitySegment")) "Journey"
                        else "Maps visit"
            val point = entry.optJSONObject("location") ?: entry.optJSONObject("startLocation") ?: entry
            val detail = when {
                google -> entry.optString("header")
                point.has("latitudeE7") && point.has("longitudeE7") ->
                    (point.getDouble("latitudeE7") / 1e7).toString() + "," + (point.getDouble("longitudeE7") / 1e7)
                else -> entry.optJSONObject("visit")?.optJSONObject("topCandidate")?.optJSONObject("placeLocation")?.optString("latLng")
                    ?: entry.optJSONObject("activity")?.optJSONObject("start")?.optString("latLng")
                    ?: entry.optJSONObject("visit")?.optJSONObject("topCandidate")?.optString("placeLocation")
                    ?: entry.optJSONObject("activity")?.optString("start").orEmpty()
            }
            latest = maxOf(latest, end, start)
            recognized = true
            val source = if (google) "google" else "maps"
            latestBySource[source] = maxOf(latestBySource[source] ?: 0L, end, start)
            if (
                db.add(
                    Event(
                        source,
                        start,
                        end.coerceAtLeast(start),
                        name,
                        detail = detail,
                    )
                ) != -1L
            )
                added++
        }
        require(rows.length() == 0 || recognized) { "No dated activity was recognized in this file." }
        if (connector != null) db.recordRead(connector, latest)
        else latestBySource.forEach { (source, timestamp) -> db.recordRead("${source}_import", timestamp) }
        tx.setTransactionSuccessful()
    } finally {
        tx.endTransaction()
    }
    return added
}

class QueryServer(private val c: Context) : Closeable {
    private val server = ServerSocket(43827, 4, InetAddress.getByName("127.0.0.1"))

    init {
        Thread(
                {
                    while (!server.isClosed) {
                        val socket =
                            try {
                                server.accept()
                            } catch (_: SocketException) {
                                break
                            }
                        socket.use {
                            it.soTimeout = 4000
                            runCatching {
                                val input = it.getInputStream().bufferedReader()
                                val line = buildString {
                                    while (length < 8192) {
                                        val ch = input.read()
                                        if (ch < 0 || ch == 10) break
                                        append(ch.toChar())
                                    }
                                }
                                val response =
                                    runCatching { query(JSONObject(line)) }
                                        .getOrElse { e ->
                                            JSONObject().put("error", e.message ?: "Request failed")
                                        }
                                it.getOutputStream().bufferedWriter().apply {
                                    write(response.toString())
                                    newLine()
                                    flush()
                                }
                            }
                        }
                    }
                },
                "Fieldnote local queries",
            )
            .apply {
                isDaemon = true
                start()
            }
    }

    internal fun query(req: JSONObject): JSONObject {
        if (req.optString("operation") == "import_google") {
            val token = c.prefs().getString("importToken", "").orEmpty()
            require(token.isNotEmpty() && req.optString("token") == token) {
                "Invalid import grant"
            }
            val row = req.getJSONObject("entry")
            val whenMs = timestamp(row.getString("time")) ?: error("Missing event timestamp")
            require(whenMs in 1..System.currentTimeMillis() + MIN)
            val id =
                Journal.get(c)
                    .add(
                        Event(
                            "google",
                            whenMs,
                            whenMs,
                            row.getString("title").take(800),
                            detail = row.optString("header").take(200),
                        )
                    )
            return JSONObject().put("added", id != -1L)
        }
        val grant =
            JSONObject(c.prefs().getString("grants", "{}")!!).optJSONObject(req.optString("token"))
                ?: error("Grant revoked or invalid")
        val permitted = grant.getString("sources").split(",").toSet()
        val now = System.currentTimeMillis()
        val floor = now - grant.getInt("days") * DAY
        val from = req.optLong("from", floor).coerceIn(floor, now)
        val to = req.optLong("to", now).coerceIn(from, now)
        val rows =
            Journal.get(c)
                .events(from, to)
                .filter { it.source in permitted && it.start >= from && it.end <= to }
                .map { e ->
                    if (e.source == "location" || e.source == "maps")
                        e.copy(
                            detail =
                                if (grant.optBoolean("precise")) e.detail else "Location withheld",
                            title =
                                if (
                                    !grant.optBoolean("precise") &&
                                        (e.source == "maps" || e.title.startsWith("At "))
                                )
                                    "Place observation"
                                else e.title,
                        )
                    else e
                }
        return investigate(
            req.getString("operation"),
            rows,
            from,
            to,
            req.optString("term"),
            req.optString("source"),
            req.optLong("anchor", to).coerceIn(from, to),
        )
    }

    override fun close() = server.close()
}

fun grant(c: Context, allowed: Set<String>, days: Int, precise: Boolean): String {
    val token = UUID.randomUUID().toString()
    val grants = JSONObject(c.prefs().getString("grants", "{}")!!)
    grants.put(
        token,
        JSONObject()
            .put("sources", allowed.joinToString(","))
            .put("days", days)
            .put("precise", precise),
    )
    c.prefs().edit().putString("grants", grants.toString()).apply()
    return token
}
