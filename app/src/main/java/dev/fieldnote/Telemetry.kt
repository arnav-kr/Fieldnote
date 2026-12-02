package dev.fieldnote

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/**
 * Sends timings of real app operations (Momo AI calls, syncs, screen opens, settings changes, local MCP requests)
 * to the observability collector set in Settings → Monitoring. Off when no collector URL is set.
 * Only action names, durations and outcomes are sent, with a random install id. Never prompts, replies or health data.
 */
internal object Telemetry {
    private val queue = LinkedBlockingQueue<JSONObject>(500)
    private val sender = Executors.newSingleThreadExecutor { Thread(it, "Telemetry").apply { isDaemon = true } }
    @Volatile private var app: Context? = null
    @Volatile private var draining = false

    fun init(c: Context) { app = c.applicationContext }

    fun collectorUrl(c: Context) = c.prefs().getString("collectorUrl", "").orEmpty().trim().trimEnd('/')

    fun installId(c: Context): String = c.prefs().getString("installId", null) ?: synchronized(this) {
        c.prefs().getString("installId", null) ?: ("fn-" + UUID.randomUUID().toString().replace("-", "").take(12))
            .also { c.prefs().edit().putString("installId", it).apply() }
    }

    /** Records one finished operation. Safe to call from any thread; never blocks or throws. */
    fun record(action: String, ms: Long, ok: Boolean, status: Int = 0, detail: String? = null) {
        val c = app ?: return
        if (collectorUrl(c).isEmpty()) return
        val event = JSONObject().put("action", action.take(60)).put("ms", ms.coerceIn(0, 600000)).put("ok", ok)
            .put("status", status.coerceIn(0, 599))
        if (detail != null) event.put("detail", detail.take(100))
        queue.offer(event)
        if (!draining) { draining = true; sender.execute(::drain) }
    }

    /** Times [block] and records it; failures are recorded and rethrown unchanged. */
    inline fun <T> timed(action: String, detail: String? = null, block: () -> T): T {
        val start = System.nanoTime()
        try {
            return block().also { record(action, (System.nanoTime() - start) / 1_000_000, true, 200, detail) }
        } catch (e: Throwable) {
            record(action, (System.nanoTime() - start) / 1_000_000, false, httpStatus(e), (detail?.let { "$it · " } ?: "") + e.javaClass.simpleName)
            throw e
        }
    }

    internal fun httpStatus(e: Throwable) = Regex("HTTP (\\d{3})").find(e.message.orEmpty())?.groupValues?.get(1)?.toInt() ?: 0

    private fun drain() {
        try {
            while (true) {
                val first = queue.poll(300, TimeUnit.MILLISECONDS) ?: break
                val batch = mutableListOf(first)
                queue.drainTo(batch, 49)
                val c = app ?: return
                runCatching { post(collectorUrl(c), installId(c), batch) }
            }
        } finally {
            draining = false
            if (queue.isNotEmpty()) { draining = true; sender.execute(::drain) }
        }
    }

    internal fun payload(device: String, events: List<JSONObject>) =
        JSONObject().put("device", device).put("events", JSONArray(events)).toString()

    private fun post(base: String, device: String, events: List<JSONObject>) {
        if (!base.startsWith("https://") && !base.startsWith("http://")) return
        val conn = URL("$base/v1/events").openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = false; conn.connectTimeout = 4000; conn.readTimeout = 4000
            conn.requestMethod = "POST"; conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("x-device-id", device)
            conn.outputStream.use { it.write(payload(device, events).toByteArray()) }
            conn.responseCode
        } finally { conn.disconnect() }
    }
}
