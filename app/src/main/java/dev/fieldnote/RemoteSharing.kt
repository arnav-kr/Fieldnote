package dev.fieldnote

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

private fun post(url: String, token: String, body: String): Pair<Int, String> {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.requestMethod = "POST"
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 8000
        connection.readTimeout = 28000
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Content-Type", "application/json")
        connection.doOutput = true
        val data = body.toByteArray()
        connection.setFixedLengthStreamingMode(data.size)
        connection.outputStream.use { it.write(data) }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        val bytes = stream?.use { it.readNBytes(2 * 1024 * 1024 + 1) } ?: byteArrayOf()
        require(bytes.size <= 2 * 1024 * 1024)
        return status to bytes.decodeToString()
    } finally { connection.disconnect() }
}

internal fun android.content.Context.clearGatewaySession() {
    if (!prefs().contains("gatewayGrant")) return
    val p = prefs()
    val grants = JSONObject(p.getString("grants","{}")!!)
    p.getString("gatewayGrant",null)?.let { grants.remove(it) }
    p.edit().putString("grants",grants.toString()).remove("gatewayKey").remove("gatewayGrant").apply()
}

class RemoteSharing : Service() {
    private val worker = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var job: Job? = null
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("sharing", "Assistant sharing", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 4, Intent(this, RemoteSharing::class.java).setAction("stop"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        startForeground(4, Notification.Builder(this, "sharing").setSmallIcon(android.R.drawable.ic_menu_share)
            .setContentTitle("Fieldnote is sharing with your assistant")
            .addAction(Notification.Action.Builder(null, "Disconnect", stop).build()).setOngoing(true).build(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        if (intent?.action == "stop") { stopSelf(); return START_NOT_STICKY }
        if (job?.isActive == true) return START_NOT_STICKY
        try { (application as FieldnoteApp).startBridge() } catch (_: Exception) {
            stopSelf(); return START_NOT_STICKY
        }
        job = worker.launch {
            val p = prefs()
            val origin = p.getString("gatewayOrigin","").orEmpty()
            val grant = p.getString("gatewayGrant","").orEmpty()
            try {
                val secret = decryptCredential(p.getString("gatewayKey","").orEmpty())
                var backoff = 1000L
                while (isActive && JSONObject(p.getString("grants","{}")!!).has(grant)) {
                    try {
                        val (status, text) = post("$origin/phone/poll", secret, "")
                        when (status) {
                            401,403 -> { p.edit().putString("gatewayStatus","Pairing key rejected").apply(); break }
                            204 -> Unit
                            200 -> {
                                val packet = JSONObject(text)
                                val (code, answer) = post("http://127.0.0.1:43828/mcp",grant,packet.getJSONObject("request").toString())
                                ensureActive()
                                if (!JSONObject(p.getString("grants","{}")!!).has(grant)) break
                                val reply = JSONObject().put("ticket",packet.getString("ticket")).put("status",code)
                                if (answer.isNotBlank() && code == 200) reply.put("body",JSONObject(answer))
                                post("$origin/phone/reply", secret, reply.toString())
                            }
                            else -> error("Gateway unavailable")
                        }
                        p.edit().putString("gatewayStatus","Connected").apply()
                        backoff = 1000
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) {
                        p.edit().putString("gatewayStatus","Reconnecting").apply()
                        delay(backoff)
                        backoff = minOf(60000L, backoff * 2)
                    }
                }
            } finally { stopSelf() }
        }
        return START_NOT_STICKY
    }
    override fun onDestroy() {
        worker.cancel()
        clearGatewaySession()
        super.onDestroy()
    }
}

@Composable
internal fun GatewaySettings(sources: Set<String>, days: Int?, precise: Boolean, inform: (String) -> Unit,
                            onGrant: (String) -> Unit) {
    val c = LocalContext.current
    val p = c.prefs()
    var expanded by remember { mutableStateOf(false) }
    var origin by remember { mutableStateOf(p.getString("gatewayOrigin","").orEmpty()) }
    var key by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    FieldTextAction(onClick = { expanded = !expanded }) { Text("Remote access") }
    if (!expanded) return
    LaunchedEffect(Unit) {
        while (true) {
            status = if (p.contains("gatewayGrant")) p.getString("gatewayStatus","Connecting").orEmpty() else "Disconnected"
            delay(1000)
        }
    }
    Caption("Your gateway handles the selected records in transit. Your phone must be online. $status")
    if (p.contains("gatewayGrant")) {
        FormAction(onClick = { c.stopService(Intent(c,RemoteSharing::class.java)) }) { Text("Disconnect gateway") }
        return
    }
    FormField(origin,{origin=it},label={Text("Gateway HTTPS address")},singleLine=true,modifier=Modifier.fillMaxWidth())
    FormField(key,{key=it},label={Text("Phone pairing key")},singleLine=true,visualTransformation=PasswordVisualTransformation())
    FormAction(enabled=sources.isNotEmpty() && days != null && days in 1..30 && key.length>=32,onClick={
        runCatching {
            val uri=URI(origin.trim().trimEnd('/'))
            require(uri.scheme=="https" && uri.host!=null && uri.userInfo==null && uri.rawPath.isNullOrEmpty() &&
                uri.query==null && uri.fragment==null) { "Enter an HTTPS origin without a path." }
            val encrypted=encryptCredential(key)
            val token=grant(c,sources,requireNotNull(days),precise)
            onGrant(token)
            p.edit().putString("gatewayOrigin",uri.toString()).putString("gatewayKey",encrypted)
                .putString("gatewayGrant",token).putString("gatewayStatus","Connecting").apply()
            try { c.startForegroundService(Intent(c,RemoteSharing::class.java)) } catch (e: RuntimeException) { c.clearGatewaySession(); throw e }
            key=""
        }.onFailure { inform(it.message ?: "Could not start sharing") }
    }) { Text("Share selected sources") }
}
