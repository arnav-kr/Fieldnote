package dev.fieldnote

import org.json.JSONObject
import java.io.BufferedReader

internal fun readModelStream(reader: BufferedReader, provider: Provider, onText: (String) -> Unit): String {
    val response = StringBuilder()
    if (provider == Provider.OLLAMA) {
        var done = false
        reader.forEachLine { line ->
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            if (line.isBlank()) return@forEachLine
            val packet = JSONObject(line)
            require(!packet.has("error")) { "The model stopped answering." }
            val chunk = packet.optJSONObject("message")?.optString("content").orEmpty()
            if (chunk.isNotEmpty()) { response.append(chunk); onText(chunk) }
            done = packet.optBoolean("done")
        }
        require(done && response.isNotBlank()) { "The response was interrupted." }
        return response.toString()
    }
    val data = mutableListOf<String>()
    var finished = false
    fun dispatch() {
        if (data.isEmpty()) return
        val event = data.joinToString("\n")
        data.clear()
        if (event == "[DONE]") { finished = true; return }
        val packet = JSONObject(event)
        require(!packet.has("error")) { "The model stopped answering." }
        val text = when (provider) {
            Provider.OPENAI, Provider.GROQ, Provider.CEREBRAS -> {
                val choice = packet.optJSONArray("choices")?.optJSONObject(0)
                if (choice?.isNull("finish_reason") == false) finished = true
                choice?.optJSONObject("delta")?.optString("content").orEmpty()
            }
            Provider.CLAUDE -> {
                if (packet.optString("type") == "message_stop") finished = true
                packet.optJSONObject("delta")?.optString("text").orEmpty()
            }
            Provider.GEMINI -> {
                val candidate = packet.optJSONArray("candidates")?.optJSONObject(0)
                if (candidate?.has("finishReason") == true) finished = true
                val parts = candidate?.optJSONObject("content")?.optJSONArray("parts")
                (0 until (parts?.length() ?: 0)).joinToString("") {
                    val part = parts!!.getJSONObject(it)
                    if (part.optBoolean("thought")) "" else part.optString("text")
                }
            }
            else -> error("Unsupported stream")
        }
        if (text.isNotEmpty()) { response.append(text); onText(text) }
    }
    reader.forEachLine { line ->
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        if (line.isEmpty()) dispatch()
        else if (line.startsWith("data:")) data.add(line.substring(5).removePrefix(" "))
    }
    dispatch()
    require(finished && response.isNotBlank()) { "The response was interrupted." }
    return response.toString()
}
