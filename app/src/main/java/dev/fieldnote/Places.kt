package dev.fieldnote

import android.content.Context
import android.location.Location
import org.json.JSONArray
import org.json.JSONObject

private fun coordinate(e: Event): Pair<Double, Double>? {
    val parts = e.detail.substringBefore(" ±").split(',')
    if (parts.size != 2) return null
    return (parts[0].toDoubleOrNull() ?: return null) to (parts[1].toDoubleOrNull() ?: return null)
}

fun savePlace(c: Context, e: Event, label: String): Boolean {
    val (lat, lon) = coordinate(e) ?: return false
    val names = JSONArray(c.prefs().getString("places", "[]"))
    names.put(JSONObject().put("lat", lat).put("lon", lon).put("name", label.trim()))
    c.prefs().edit().putString("places", names.toString()).apply()
    return true
}

fun placeAt(c: Context, fix: Location): String? {
    if (fix.accuracy > 150) return null
    val names = JSONArray(c.prefs().getString("places", "[]"))
    for (i in names.length() - 1 downTo 0) {
        val named = names.getJSONObject(i)
        val meters = FloatArray(1)
        Location.distanceBetween(
            fix.latitude,
            fix.longitude,
            named.getDouble("lat"),
            named.getDouble("lon"),
            meters,
        )
        if (meters[0] < 150) return named.getString("name")
    }
    return null
}

class LocationEpisodes(private val db: Journal) {
    private var title = ""
    private var start = 0L
    private var last = 0L

    fun record(label: String, time: Long) {
        if (time <= last) return
        if (label != title || time - last > 10 * MIN) {
            finish()
            start = time
            title = label
        }
        last = time
    }

    fun finish() {
        if (last - start >= 2 * MIN && title.isNotEmpty())
            db.add(Event("location", start, last, title, detail = "Grouped location fixes"))
        title = ""
    }
}
