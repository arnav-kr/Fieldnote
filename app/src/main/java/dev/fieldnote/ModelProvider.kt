package dev.fieldnote

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.withTimeout
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

enum class Provider(val label: String, val defaultModel: String = "") {
    SUMMARY("No AI (built-in insights)"),
    GROQ("Groq · free, fast, doesn't train on your data", "llama-3.3-70b-versatile"),
    CEREBRAS("Cerebras · free", "llama-3.3-70b"),
    OLLAMA("Your own server (Ollama)"),
    GEMINI("Google Gemini · free tier: Google may use the data"),
    CLAUDE("Anthropic Claude"),
    OPENAI("Other OpenAI-compatible API"),
    /** Removed from the app (too slow and too weak on most phones). Kept only so old settings migrate. */
    DEVICE("On this phone (removed)"),
}

/** Providers that speak the OpenAI chat-completions format. */
val Provider.openAiStyle get() = this == Provider.OPENAI || this == Provider.GROQ || this == Provider.CEREBRAS

/** Cloud providers: data leaves the phone, so the sharing level and consent apply. */
val Provider.isCloud get() = this != Provider.SUMMARY && this != Provider.DEVICE && this != Provider.OLLAMA

fun Context.provider(): Provider {
    val saved = prefs().getString("provider", null)
    val found = Provider.entries.find { it.name == saved }
        ?: if (prefs().getString("model", "").isNullOrBlank()) Provider.SUMMARY else Provider.OLLAMA
    return if (found == Provider.DEVICE) Provider.SUMMARY else found // the on-phone model was removed
}

private fun key(): SecretKey {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    return store.getKey("fieldnote-provider", null) as? SecretKey
        ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder("fieldnote-provider",
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
}

private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
fun encryptCredential(value: String): String {
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key())
    return encode(cipher.iv) + "." + encode(cipher.doFinal(value.toByteArray()))
}

internal fun decryptCredential(value: String): String {
    if (value.isEmpty()) return ""
    val parts = value.split('.')
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(parts.first(), 0)))
    return cipher.doFinal(Base64.decode(parts.last(), 0)).decodeToString()
}

fun modelEndpoint(provider: Provider, base: String, model: String): URI {
    val endpoint = when (provider) {
        Provider.OLLAMA -> base.trimEnd('/') + "/api/chat"
        Provider.OPENAI -> base.trimEnd('/') + "/chat/completions"
        Provider.GROQ -> "https://api.groq.com/openai/v1/chat/completions"
        Provider.CEREBRAS -> "https://api.cerebras.ai/v1/chat/completions"
        Provider.GEMINI -> {
            require(model.matches(Regex("[A-Za-z0-9._-]+"))) { "Enter a model ID." }
            "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
        }
        Provider.CLAUDE -> "https://api.anthropic.com/v1/messages"
        else -> error("This option runs on the phone.")
    }
    return URI(endpoint).also {
        require(it.host != null && it.userInfo == null && it.query == null && it.fragment == null &&
            (it.scheme == "https" || (it.scheme == "http" && it.host == "127.0.0.1"))) {
            "Use an HTTPS server address, or HTTP on 127.0.0.1."
        }
    }
}

/** Cloud models often wrap JSON in ```json fences or a sentence: keep only the object itself. */
fun jsonObjectIn(text: String): JSONObject = JSONObject(text.substring(text.indexOf('{'), text.lastIndexOf('}') + 1))

internal fun Message.visibleText(): String = contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }

fun localModelFile(c: Context) = File(c.noBackupFilesDir, "companion.litertlm")

internal fun isBundledQwen(file: File): Boolean {
    if (file.length() != ModelDownload.bytes) return false
    val header = file.inputStream().use { it.readNBytes(4096) }
    return header.toString(Charsets.ISO_8859_1).contains("88b9e2cb-d61f-4a99-a789-6476fdee28e9")
}

@OptIn(com.google.ai.edge.litertlm.ExperimentalApi::class)
internal fun qwenReply(engine: Engine, turns: List<JSONObject>, onText: (String) -> Unit, stopWhen: ((String) -> Boolean)? = null): String {
    val prompt = buildString {
        for (turn in turns) {
            val role = turn.getString("role")
            require(role in setOf("user", "system", "assistant"))
            val content = turn.getString("content").replace("<|", "< |")
            append("<|im_start|>$role\n$content<|im_end|>\n")
        }
        append("<|im_start|>assistant\n<think>\n\n</think>\n\n")
    }
    return engine.createSession().use { session ->
        val reply = StringBuilder()
        val done = java.util.concurrent.CompletableFuture<Unit>()
        session.generateContentStream(listOf(com.google.ai.edge.litertlm.InputData.Text(prompt)),
            object : com.google.ai.edge.litertlm.ResponseCallback {
                override fun onNext(response: String) {
                    reply.append(response)
                    onText(response)
                    // Short jobs (one label, one JSON object) stop as soon as the answer is complete.
                    if (stopWhen?.invoke(reply.toString()) == true) { session.cancelProcess(); done.complete(Unit) }
                }
                override fun onDone() { done.complete(Unit) }
                override fun onError(throwable: Throwable) { done.completeExceptionally(throwable) }
            })
        try {
            done.get(120, java.util.concurrent.TimeUnit.SECONDS)
        } finally {
            if (!done.isDone) session.cancelProcess()
        }
        reply.toString().trim().also { require(it.isNotEmpty()) { "The model returned no visible answer." } }
    }
}

fun modelReply(c: Context, provider: Provider, model: String, messages: JSONArray,
               planning: Boolean, stopWhen: ((String) -> Boolean)? = null, onText: (String) -> Unit): String = modelRequest(c, provider, model, messages, planning,
    c.prefs().getString("endpoint", "http://127.0.0.1:11434").orEmpty(), c.prefs().getString("credential", "").orEmpty(), stopWhen, onText)

/** Every AI call, timed per provider for the observability dashboard (Telemetry.kt). */
internal fun modelRequest(c: Context, provider: Provider, model: String, messages: JSONArray,
    planning: Boolean, base: String, credential: String, stopWhen: ((String) -> Boolean)? = null, onText: (String) -> Unit): String =
    Telemetry.timed(if (planning) "ai.plan" else "ai.chat", provider.name) {
        modelRequestUntimed(c, provider, model, messages, planning, base, credential, stopWhen, onText)
    }

private fun modelRequestUntimed(c: Context, provider: Provider, model: String, messages: JSONArray,
    planning: Boolean, base: String, credential: String, stopWhen: ((String) -> Boolean)?, onText: (String) -> Unit): String {

    val turns = (0 until messages.length()).map(messages::getJSONObject)
    if (provider == Provider.DEVICE) {
        val file = localModelFile(c)
        require(file.isFile) { "Choose an on-device model first." }
        val prompt = turns.joinToString("\n\n") { it.getString("role") + ": " + it.getString("content") }
        return synchronized(deviceEngineLock){
            val memory=android.app.ActivityManager.MemoryInfo()
            c.getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(memory)
            require(!memory.lowMemory){"Android is low on memory. Close another app or use built-in summaries."}
            deviceEngine(c, file).let { engine ->
            if (isBundledQwen(file)) return@let qwenReply(engine, turns, onText, stopWhen)
            engine.createConversation().use { conversation ->
                val text = StringBuilder()
                runBlocking {
                    withTimeout(120000) {
                        conversation.sendMessageAsync(prompt, mapOf("enable_thinking" to false)).takeWhile { stopWhen?.invoke(text.toString()) != true }.collect { message ->
                            val chunk = message.visibleText()
                            text.append(chunk)
                            onText(chunk)
                        }
                    }
                }
                text.toString().also { require(it.isNotBlank()) { "The model returned no visible answer." } }
            }
        }
    }}

    val endpoint = modelEndpoint(provider, base, model)
    val url = if (provider == Provider.GEMINI && !planning) URI(endpoint.toString().replace(":generateContent", ":streamGenerateContent?alt=sse")) else endpoint
    val secret = decryptCredential(credential)
    val system = turns.filter { it.optString("role") == "system" }.joinToString("\n") { it.getString("content") }
    val dialogue = turns.filter { it.optString("role") != "system" }
    val conn = url.toURL().openConnection() as HttpURLConnection
    try {
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 10000
        conn.readTimeout = 90000
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        val body = when (provider) {
            Provider.GEMINI -> {
                conn.setRequestProperty("x-goog-api-key", secret)
                fun parts(text: String) = JSONArray().put(JSONObject().put("text", text))
                JSONObject().put("systemInstruction", JSONObject().put("parts", parts(system)))
                    .put("contents", JSONArray(dialogue.map {
                        JSONObject().put("role", if (it.optString("role") == "assistant") "model" else "user")
                            .put("parts", parts(it.getString("content")))
                    }))
            }
            Provider.CLAUDE -> {
                conn.setRequestProperty("x-api-key", secret)
                conn.setRequestProperty("anthropic-version", "2023-06-01")
                JSONObject().put("model", model).put("max_tokens", 1024).put("stream", !planning)
                    .put("system", system).put("messages", JSONArray(dialogue))
            }
            else -> {
                if (secret.isNotEmpty()) conn.setRequestProperty("Authorization", "Bearer $secret")
                JSONObject().put("model", model).put("messages", messages)
                    .put("stream", !planning).apply {
                        if (provider == Provider.OLLAMA && planning) put("format", "json")
                    }
            }
        }
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
        require(conn.responseCode in 200..299) { "Model server returned HTTP ${conn.responseCode}." }
        return conn.inputStream.bufferedReader().use { reader ->
            if (!planning) return@use readModelStream(reader, provider, onText)
            val response = JSONObject(reader.readText())
            val reply = when (provider) {
                Provider.GEMINI -> response.getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts").let { parts ->
                        (0 until parts.length()).joinToString("") {
                            val part = parts.getJSONObject(it)
                            if (part.optBoolean("thought")) "" else part.optString("text")
                        }
                    }
                Provider.CLAUDE -> response.getJSONArray("content").let { blocks ->
                    (0 until blocks.length()).joinToString("") { blocks.getJSONObject(it).optString("text") }
                }
                Provider.OPENAI, Provider.GROQ, Provider.CEREBRAS -> response.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
                else -> response.getJSONObject("message").getString("content")
            }
            reply.also(onText)
        }
    } finally { conn.disconnect() }
}

private val deviceEngineLock=Any()

/*
 * The on-phone model stays loaded. Before, every AI job built a new Engine and loaded all ~600 MB of weights from
 * storage, used it once and closed it: one chat message could load the model two or three times. Now it is
 * loaded once (or ahead of time by warmUpDeviceModel) and reused until the model file changes or memory is short.
 * Callers hold deviceEngineLock: the engine runs one job at a time.
 */
private var loadedEngine: Engine? = null
private var loadedKey = ""

private fun deviceEngine(c: Context, file: File): Engine {
    val key = file.absolutePath + ":" + file.length() + ":" + file.lastModified()
    loadedEngine?.let { if (loadedKey == key) return it }
    releaseDeviceEngineLocked()
    return Engine(EngineConfig(modelPath = file.absolutePath, backend = Backend.CPU(), maxNumTokens = 2048, cacheDir = c.cacheDir.path))
        .also { it.initialize(); loadedEngine = it; loadedKey = key }
}

private fun releaseDeviceEngineLocked() { runCatching { loadedEngine?.close() }; loadedEngine = null; loadedKey = "" }

/** Frees the model's memory (model removed or replaced, or Android asks for memory). */
fun releaseDeviceEngine() = synchronized(deviceEngineLock) { releaseDeviceEngineLocked() }

/** Loads the on-phone model in the background so the first question doesn't pay the loading time. */
fun warmUpDeviceModel(c: Context) {
    if (c.provider() != Provider.DEVICE) return
    val file = localModelFile(c)
    if (!file.isFile) return
    Thread({ runCatching { synchronized(deviceEngineLock) { deviceEngine(c.applicationContext, file) } } }, "Momo warm-up").apply { isDaemon = true }.start()
}
internal fun availableModels(provider:Provider,base:String,key:String):List<String> =
    Telemetry.timed("ai.models",provider.name){availableModelsUntimed(provider,base,key)}

private fun availableModelsUntimed(provider:Provider,base:String,key:String):List<String>{
    val endpoint=when(provider){
        Provider.OLLAMA,Provider.OPENAI,Provider.GROQ,Provider.CEREBRAS->{
            val checked=modelEndpoint(provider,base,"probe")
            checked.toString().removeSuffix(if(provider==Provider.OLLAMA)"/api/chat" else "/chat/completions")+
                if(provider==Provider.OLLAMA)"/api/tags" else "/models"
        }
        Provider.GEMINI->"https://generativelanguage.googleapis.com/v1beta/models"
        Provider.CLAUDE->"https://api.anthropic.com/v1/models"
        else->return emptyList()
    }
    val connection=java.net.URL(endpoint).openConnection() as HttpURLConnection
    try{
        connection.instanceFollowRedirects=false;connection.connectTimeout=4000;connection.readTimeout=8000
        if(key.isNotEmpty())when(provider){
            Provider.GEMINI->connection.setRequestProperty("x-goog-api-key",key)
            Provider.CLAUDE->{connection.setRequestProperty("x-api-key",key);connection.setRequestProperty("anthropic-version","2023-06-01")}
            else->connection.setRequestProperty("Authorization","Bearer $key")
        }
        val json=JSONObject(connection.inputStream.bufferedReader().use{it.readText()})
        val items=json.optJSONArray("models")?:json.getJSONArray("data")
        return (0 until items.length()).mapNotNull{i->
            val item=items.getJSONObject(i)
            if(provider==Provider.GEMINI && item.optJSONArray("supportedGenerationMethods")?.toString()?.contains("generateContent")!=true)null
            else item.optString("id",item.optString("name")).removePrefix("models/").takeIf{it.isNotBlank()}
        }.distinct()
    }finally{connection.disconnect()}
}
