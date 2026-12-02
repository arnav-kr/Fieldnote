package dev.fieldnote

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.material3.*
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle


import android.webkit.*
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.*
import org.json.JSONArray

private const val activityHost = "myactivity.google.com"
private const val syncJob = 20417
private fun allowed(uri: Uri) = uri.scheme == "https" && uri.userInfo == null &&
    uri.port in listOf(-1, 443) && uri.host in setOf(activityHost, "accounts.google.com")

private fun activityBrowser(context: Context) = WebView(context).apply {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
            !allowed(request.url)
    }
}

internal fun scheduleGoogle(c: Context, scheduler: JobScheduler = c.getSystemService(JobScheduler::class.java)): Boolean {
    val job = JobInfo.Builder(syncJob, ComponentName(c, GoogleActivityJob::class.java))
        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
        .setPeriodic(60 * 60 * 1000L).setPersisted(true).build()
    return scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS
}

internal suspend fun refreshGoogle(c:Context):Int{
    val web=activityBrowser(c)
    try {
        web.loadUrl("https://myactivity.google.com/myactivity")
        return withTimeout(35000){
            var count:Int?=null
            while(count==null){
                delay(1200)
                val host=Uri.parse(web.url.orEmpty()).host
                if(host=="accounts.google.com")error("Sign in to Google again")
                if(host==activityHost && web.progress==100)try{count=collectPage(c,web)}catch(_:UnrecognizedPage){}
            }
            c.prefs().edit().putLong("googleLastSuccess",System.currentTimeMillis()).putString("googleSyncStatus","$count new moments").apply()
            count
        }
    }finally{web.destroy()}
}
private class UnrecognizedPage : Exception("No dated activity was recognized. Your history was kept.")

private suspend fun collectPage(c: Context, web: WebView): Int {
    val script = withContext(Dispatchers.IO) {
        c.assets.open("google-activity.js").bufferedReader().use { it.readText() }
    }
    val json = suspendCancellableCoroutine<String> { result ->
        web.evaluateJavascript(script) { if (result.isActive) result.resumeWith(Result.success(it ?: "null")) }
    }
    val rows = runCatching { JSONArray(json) }.getOrNull()
    if (rows == null || rows.length() == 0) throw UnrecognizedPage()
    return withContext(Dispatchers.IO) { importHistory(Journal.get(c), rows.toString(), "google_activity") }
}

fun disconnectGoogle(c: Context) {
    c.prefs().edit().putBoolean("googleSync", false).remove("googleSyncStatus").apply()
    c.getSystemService(JobScheduler::class.java).cancel(syncJob)
    CookieManager.getInstance().removeAllCookies { CookieManager.getInstance().flush() }
    WebStorage.getInstance().deleteAllData()
}

class GoogleActivitySetup : ComponentActivity() {
    private lateinit var web: WebView
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = activityBrowser(this)
        var status by mutableStateOf("")
        var busy by mutableStateOf(false)
        var signedIn by mutableStateOf(false)
        fun sync(){
            if(!signedIn || busy)return
            busy=true
            scope.launch {
                try {
                    var count = collectPage(this@GoogleActivitySetup, web)
                    var unchanged=0
                    for(page in 1..18){
                        web.evaluateJavascript("window.scrollTo(0, document.scrollingElement.scrollHeight)",null)
                        delay(900)
                        val added=collectPage(this@GoogleActivitySetup,web)
                        count+=added
                        unchanged=if(added==0)unchanged+1 else 0
                        if(unchanged>=3)break
                    }
                    CookieManager.getInstance().flush()
                    check(scheduleGoogle(this@GoogleActivitySetup)) { "Android could not schedule checks." }
                    prefs().edit().putBoolean("googleSync", true)
                        .putLong("googleLastSuccess", System.currentTimeMillis())
                        .putString("googleSyncStatus", "$count new moments").apply()
                    finish()
                } catch (e: Exception) {
                    status = e.localizedMessage ?: "Activity could not be connected."
                    busy=false
                }
            }
        }
        val connected=prefs().getBoolean("googleSync",false)
        web.loadUrl("https://myactivity.google.com/myactivity")
        setContent { FieldTheme {
            var showAccount by remember {mutableStateOf(false)}
            LaunchedEffect(Unit){
                while(true){
                    if(Uri.parse(web.url.orEmpty()).host!=activityHost) signedIn=false
                    else web.evaluateJavascript("""Boolean(document.querySelector('[aria-label^="Open details of activity"],[aria-label*="Google Account:"],a[href*="SignOutOptions"]'))"""){signedIn=it=="true" && Uri.parse(web.url.orEmpty()).host==activityHost}
                    delay(700)
                }
            }
            Surface(color=FieldColors.Canvas,contentColor=Ink){Column(Modifier.fillMaxSize().background(FieldColors.Canvas).systemBarsPadding().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                FieldBack {finish()}
                Heading("Google activity")
                if(!showAccount){
                    Momo(Modifier.size(72.dp),greet=true)
                    Text(if(connected && signedIn)"Your activity is connected" else "Give Momo context for your screen time",style=MaterialTheme.typography.headlineLarge)
                    Text("Google saves some searches, videos and app activity. Fieldnote can read dated entries automatically and match them with your timeline.")
                    Caption("Fieldnote reuses its Google session. If Google asks you to sign in, it’s because this app has a separate session from Maps and Chrome.")
                    FieldAction(if(connected)"Review account" else "Continue to Google",{showAccount=true})
                    if(connected)FieldTextAction({sync()},enabled=signedIn && !busy){Text("Check now")}
                }else{
                    AndroidView(factory={web},modifier=Modifier.fillMaxWidth().weight(1f))
                    Caption(if(signedIn)"Google account detected" else "Waiting for Google sign-in")
                    FieldAction(if(busy)"Reading activity…" else if(connected)"Check now" else "Enable automatic checks",{sync()},enabled=signedIn && !busy)
                }
                if(status.isNotBlank())Caption(status)
            }}
        }}
    }
    override fun onDestroy() {
        scope.cancel()
        web.destroy()
        super.onDestroy()
    }
}

class GoogleActivityJob : JobService() {
    private var browser: WebView? = null
    private var task: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        if (!prefs().getBoolean("googleSync", false)) return false
        val web = activityBrowser(this)
        browser = web
        task = CoroutineScope(Dispatchers.Main).launch {
            try {
                web.loadUrl("https://myactivity.google.com/myactivity")
                val count = withTimeout(45_000) {
                    var added: Int? = null
                    while (added == null) {
                        delay(2500)
                        if (Uri.parse(web.url.orEmpty()).host == "accounts.google.com")
                            error("Open Google activity and sign in again.")
                        if (web.progress == 100 && Uri.parse(web.url.orEmpty()).host == activityHost) {
                            try { added = collectPage(this@GoogleActivityJob, web) } catch (_: UnrecognizedPage) { /* The feed can arrive after the initial page. */ }
                        }
                    }
                    added
                }
                prefs().edit().putLong("googleLastSuccess", System.currentTimeMillis())
                    .putString("googleSyncStatus", "$count new moments").apply()
            } catch (e: Exception) {
                if (e is CancellationException && e !is TimeoutCancellationException) throw e
                prefs().edit().putString("googleSyncStatus", if (e is TimeoutCancellationException) "No dated activity recognized before timeout. Your history was kept." else e.localizedMessage ?: "Could not check activity").apply()
            } finally {
                web.destroy()
                if (browser === web) browser = null
            }
            jobFinished(params, false)
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean {
        task?.cancel()
        return prefs().getBoolean("googleSync", false)
    }
}
