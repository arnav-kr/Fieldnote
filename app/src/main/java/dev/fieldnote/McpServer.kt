package dev.fieldnote

import android.content.Context
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject

internal class McpServer(private val context: Context, private val bridge: QueryServer) :
    NanoHTTPD("127.0.0.1", 43828) {
    /** Local MCP requests, timed with their status for the observability dashboard (Telemetry.kt). */
    override fun serve(session: IHTTPSession): Response {
        val began = System.nanoTime()
        val response = runCatching { serveUntimed(session) }
        val status = response.getOrNull()?.status?.requestStatus ?: 500
        Telemetry.record("mcp.request", (System.nanoTime() - began) / 1_000_000, status < 400, status)
        return response.getOrThrow()
    }

    private fun serveUntimed(session: IHTTPSession): Response {
        val headers = session.headers
        fun reject(status: Response.Status, message: String) =
            newFixedLengthResponse(status, "text/plain", message)
        if (session.uri != "/mcp") return reject(Response.Status.NOT_FOUND, "Unknown path")
        if (headers["host"] !in setOf("127.0.0.1:43828", "localhost:43828") ||
            headers["origin"]?.let { it !in setOf("http://127.0.0.1:43828", "http://localhost:43828") } == true)
            return reject(Response.Status.FORBIDDEN, "Origin denied")
        val token = headers["authorization"]?.takeIf { it.startsWith("Bearer ") }?.substring(7)
        if (token.isNullOrBlank() || !JSONObject(context.prefs().getString("grants","{}")!!).has(token))
            return reject(Response.Status.UNAUTHORIZED, "A Fieldnote grant is required")
        if (session.method != Method.POST) return reject(Response.Status.METHOD_NOT_ALLOWED, "Use POST")
        if (headers["content-type"]?.substringBefore(';') != "application/json")
            return reject(Response.Status.BAD_REQUEST, "Expected JSON")
        val size = headers["content-length"]?.toIntOrNull()
        if (size == null || size !in 1..32768) return reject(Response.Status.BAD_REQUEST, "Invalid request size")
        val req = runCatching {
            val bytes = ByteArray(size)
            java.io.DataInputStream(session.inputStream).readFully(bytes)
            JSONObject(bytes.decodeToString())
        }.getOrElse { return reject(Response.Status.BAD_REQUEST, "Invalid JSON") }
        if (req.optString("jsonrpc") != "2.0") return reject(Response.Status.BAD_REQUEST, "Expected JSON-RPC 2.0")
        if (!req.has("id")) return newFixedLengthResponse(Response.Status.ACCEPTED,"text/plain","")
        val envelope = JSONObject().put("jsonrpc","2.0").put("id",req.get("id"))
        fun failure(code: Int, message: String) {
            envelope.put("error",JSONObject().put("code",code).put("message",message))
        }
        try {
            val result = when (req.optString("method")) {
                "initialize" -> {
                    val version = req.optJSONObject("params")?.optString("protocolVersion")
                    JSONObject().put("protocolVersion",version.takeIf { it in versions } ?: versions.last())
                        .put("capabilities",JSONObject().put("tools",JSONObject()))
                        .put("serverInfo",JSONObject().put("name","Fieldnote").put("version","0.1"))
                }
                "ping" -> JSONObject()
                "tools/list" -> JSONObject().put("tools", JSONArray(operations.map { name ->
                    JSONObject().put("name",name).put("description",descriptions.getValue(name))
                        .put("inputSchema",schema())
                }))
                "tools/call" -> {
                    val params = req.getJSONObject("params")
                    val action = params.getString("name")
                    require(action in operations)
                    val args = params.optJSONObject("arguments") ?: JSONObject()
                    val query = JSONObject().put("operation",action).put("token",token)
                    for (field in args.keys()) {
                        require(field in fields)
                        query.put(field,args.get(field))
                    }
                    val data = bridge.query(query)
                    JSONObject().put("content",JSONArray().put(JSONObject().put("type","text").put("text",data.toString())))
                }
                else -> null
            }
            if (result == null) failure(-32601,"Unknown method") else envelope.put("result",result)
        } catch (_: Exception) { failure(-32602,"Invalid request or grant") }
        return newFixedLengthResponse(Response.Status.OK,"application/json",envelope.toString())
    }
    companion object {
        private val versions = listOf("2025-03-26","2025-06-18","2025-11-25")
        private val fields = setOf("from","to","anchor","term","source")
        private val descriptions = mapOf(
            "find_episodes" to "Find moments in the selected time window.",
            "compare_windows" to "Compare the two halves of a time window.",
            "trace_sequence" to "Inspect events around an anchor time.",
            "trend" to "Summarize observations across days.",
            "replay_as_of" to "Show what was recorded by the anchor time.",
            "explore_branch" to "Compare historical alternatives near the anchor hour."
        )
        private fun schema() = JSONObject().put("type","object").put("additionalProperties",false)
            .put("properties",JSONObject().apply {
                fields.forEach { put(it,JSONObject().put("type",if (it in setOf("term","source")) "string" else "integer")) }
            })
    }
}
