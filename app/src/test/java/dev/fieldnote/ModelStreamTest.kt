package dev.fieldnote

import org.junit.Assert.*
import org.junit.Test

class ModelStreamTest {
    private fun stream(provider: Provider, vararg data: String): String {
        val body = data.joinToString("\n\n") { "data: $it" } + "\n\n"
        val chunks = mutableListOf<String>()
        val result = readModelStream(body.reader().buffered(),provider,chunks::add)
        assertEquals(result,chunks.joinToString(""))
        return result
    }
    @Test fun streamsAllHostedFormats() {
        assertEquals("Ready", stream(Provider.OPENAI,"""{"choices":[{"delta":{"content":"Ready"}}]}""","[DONE]"))
        assertEquals("Ready", stream(Provider.CLAUDE,"""{"delta":{"text":"Ready"}}""","""{"type":"message_stop"}"""))
        assertEquals("Ready", stream(Provider.GEMINI,"""{"candidates":[{"content":{"parts":[{"thought":true,"text":"internal"},{"text":"Ready"}]},"finishReason":"STOP"}]}"""))
    }
    @Test fun interruptedStreamIsRecoverable() {
        assertThrows(IllegalArgumentException::class.java) { stream(Provider.OPENAI,"""{"choices":[{"delta":{"content":"partial"}}]}""") }
    }
    @Test fun ollamaRequiresFinalPacket() {
        val chunk = """{"message":{"content":"Ready"},"done":false}"""
        fun read(raw: String) = readModelStream(raw.reader().buffered(),Provider.OLLAMA) {}
        assertEquals("Ready", read(chunk + "\n" + """{"done":true}"""))
        assertThrows(IllegalArgumentException::class.java) { read(chunk) }
    }
}
