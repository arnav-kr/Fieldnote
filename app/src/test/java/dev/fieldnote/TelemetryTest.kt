package dev.fieldnote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class TelemetryTest {
    @Test fun readsHttpStatusFromModelErrors() {
        assertEquals(401, Telemetry.httpStatus(IllegalArgumentException("Model server returned HTTP 401.")))
        assertEquals(0, Telemetry.httpStatus(java.net.SocketTimeoutException("timeout")))
    }

    @Test fun payloadMatchesCollectorSchema() {
        val body = JSONObject(Telemetry.payload("fn-abc123", listOf(JSONObject().put("action", "momo.reply").put("ms", 812).put("ok", true))))
        assertEquals("fn-abc123", body.getString("device"))
        assertEquals("momo.reply", body.getJSONArray("events").getJSONObject(0).getString("action"))
    }

    @Test fun timedRethrowsAndDoesNothingWithoutCollector() {
        assertEquals(4, Telemetry.timed("test") { 2 + 2 })
        val failed = runCatching { Telemetry.timed<Int>("test") { error("HTTP 503") } }
        assertFalse(failed.isSuccess)
    }
}
