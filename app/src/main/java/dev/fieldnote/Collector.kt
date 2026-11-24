package dev.fieldnote

import android.Manifest
import android.app.*
import android.app.usage.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.*
import android.os.*
import kotlin.math.roundToInt

fun Context.prefs() = getSharedPreferences("companion", Context.MODE_PRIVATE)

fun Context.allowed(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

class Collector : Service(), LocationListener {
    private val db by lazy { Journal.get(this) }
    private val thread = HandlerThread("Fieldnote observations")
    private lateinit var handler: Handler
    private val lm by lazy { getSystemService(LocationManager::class.java) }
    private val notices by lazy { getSystemService(NotificationManager::class.java) }
    private val episodes by lazy { LocationEpisodes(db) }
    private var previous: Location? = null
    private var activePackage = ""
    private var activeSince = 0L
    private var activityClass = ""
    private var cursor = 0L
    private var highRate = false
    private var lastHealth = 0L

    override fun onBind(i: Intent?) = null

    private fun open(why: Boolean = false): PendingIntent =
        PendingIntent.getActivity(
            this,
            if (why) 2 else 1,
            Intent(this, MainActivity::class.java).putExtra("why", why),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    override fun onCreate() {
        super.onCreate()
        thread.start()
        handler = Handler(thread.looper)
        notices.createNotificationChannel(
            NotificationChannel("monitor", "Monitoring", NotificationManager.IMPORTANCE_LOW)
        )
        notices.createNotificationChannel(
            NotificationChannel("moments", "Check-ins", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val location = allowed(Manifest.permission.ACCESS_COARSE_LOCATION)
        startForeground(
            1,
            Notification.Builder(this, "monitor")
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentTitle("Fieldnote is observing")
                .setContentText("Tap to review or pause")
                .setContentIntent(open())
                .setOngoing(true)
                .build(),
            if (location) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            else ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        prefs().edit().putBoolean("running", true).apply()
        if (location) locate(false)
        handler.removeCallbacks(tick)
        handler.post(tick)
        return START_NOT_STICKY
    }

    @Suppress("MissingPermission")
    private fun locate(fast: Boolean) {
        lm.removeUpdates(this)
        highRate = fast
        val provider =
            listOf(
                    LocationManager.FUSED_PROVIDER,
                    LocationManager.GPS_PROVIDER,
                    LocationManager.NETWORK_PROVIDER,
                )
                .firstOrNull { lm.isProviderEnabled(it) } ?: return
        lm.requestLocationUpdates(
            provider,
            if (fast) 15_000L else 60_000L,
            if (fast) 15f else 35f,
            this,
            thread.looper,
        )
    }

    override fun onLocationChanged(loc: Location) {
        val old = previous
        val elapsed =
            if (old == null) 0.0 else (loc.elapsedRealtimeNanos - old.elapsedRealtimeNanos) / 1e9
        val speed =
            if (loc.hasSpeed()) loc.speed.toDouble()
            else if (old != null && elapsed > 0) old.distanceTo(loc) / elapsed else 0.0
        val moving = speed > 1.2 && loc.accuracy < 100
        val place = placeAt(this, loc)
        if (loc.accuracy <= 150)
            episodes.record(
                if (moving) "Journey" else place?.let { "At " + it } ?: "Stationary visit",
                loc.time,
            )
        db.add(
            Event(
                "location",
                loc.time,
                loc.time,
                if (moving) "In motion" else place?.let { "At " + it } ?: "Location fix",
                speed,
                "${loc.latitude},${loc.longitude} ±${loc.accuracy.roundToInt()} m",
            )
        )
        previous = loc
        if (moving != highRate && allowed(Manifest.permission.ACCESS_COARSE_LOCATION))
            locate(moving)
    }

    private fun closeSession(end: Long) {
        if (activePackage.isNotBlank() && end > activeSince)
            db.add(Event("app", activeSince, end, label(activePackage), detail = activePackage))
        activePackage = ""
    }

    private fun label(pkg: String) =
        runCatching {
                packageManager
                    .getApplicationLabel(packageManager.getApplicationInfo(pkg, 0))
                    .toString()
            }
            .getOrDefault(pkg)

    private val tick =
        object : Runnable {
            override fun run() {
                val now = System.currentTimeMillis()
                runCatching {
                        if (cursor == 0L) cursor = now - 30 * MIN
                        val events =
                            getSystemService(UsageStatsManager::class.java).queryEvents(cursor, now)
                        val e = UsageEvents.Event()
                        while (events != null && events.hasNextEvent()) {
                            events.getNextEvent(e)
                            when (e.eventType) {
                                UsageEvents.Event.ACTIVITY_RESUMED -> {
                                    if (activePackage != e.packageName) {
                                        closeSession(e.timeStamp)
                                        activePackage = e.packageName
                                        activeSince = e.timeStamp
                                    }
                                    activityClass = e.className.orEmpty()
                                }
                                UsageEvents.Event.ACTIVITY_PAUSED ->
                                    if (
                                        e.packageName == activePackage &&
                                            activityClass == e.className
                                    )
                                        closeSession(e.timeStamp)
                                UsageEvents.Event.SCREEN_NON_INTERACTIVE,
                                UsageEvents.Event.DEVICE_SHUTDOWN -> closeSession(e.timeStamp)
                            }
                        }
                        cursor = now
                        if (
                            activePackage.isNotBlank() &&
                                activePackage != packageName &&
                                now - activeSince >= prefs().getInt("minutes", 25) * MIN
                        )
                            consider(now)
                        if (
                            now - prefs().getLong("patternCheck", 0) > DAY &&
                                getSystemService(BatteryManager::class.java).isCharging
                        ) {
                            val reports = matchedResponses(db.events(now - 14 * DAY, now), "")
                            for (i in 0 until reports.length()) {
                                val r = reports.getJSONObject(i)
                                db.add(
                                    Event(
                                        "pattern",
                                        now,
                                        now,
                                        r.getString("app") +
                                            " · " +
                                            r.getInt("days") +
                                            " comparable days",
                                        r.getDouble("mean_difference_bpm"),
                                        "Average difference in heart-rate change was " +
                                            r.getDouble("mean_difference_bpm").roundToInt() +
                                            " bpm against other app sessions near the same hour. " +
                                            r.getString("coverage"),
                                    )
                                )
                            }
                            prefs().edit().putLong("patternCheck", now).apply()
                        }
                        if (now - lastHealth > 5 * MIN) {
                            lastHealth = now
                            Health.pull(this@Collector)
                        }
                        prefs().edit().remove("error").putLong("tick", now).apply()
                    }
                    .onFailure { prefs().edit().putString("error", it.localizedMessage).apply() }
                handler.postDelayed(this, 5000)
            }
        }

    private fun consider(now: Long) {
        val p = prefs()
        if (
            p.getLong("checked", 0) == activeSince ||
                now - p.getLong("lastPrompt", 0) < 60 * MIN ||
                p.getString("goal", "").isNullOrBlank()
        )
            return
        val decision =
            evaluateSession(
                p.getString("goal", "").orEmpty(),
                activePackage,
                label(activePackage),
                activeSince,
                now,
                db.events(now - 7 * DAY, now),
                p.getBoolean("mute:" + activePackage, false),
            )
        val suppressed = decision.hold
        val reason = decision.reason
        db.add(
            Event(
                "decision",
                activeSince,
                now,
                if (suppressed) "Check-in held" else "How is this session feeling?",
                detail = reason,
            )
        )
        p.edit().putLong("checked", activeSince).apply()
        if (!suppressed && allowed(Manifest.permission.POST_NOTIFICATIONS)) {
            p.edit().putLong("lastPrompt", now).putString("promptPackage", activePackage).apply()
            notices.notify(
                2,
                Notification.Builder(this, "moments")
                    .setSmallIcon(android.R.drawable.ic_menu_compass)
                    .setContentTitle("How is this session feeling?")
                    .setContentText(reason)
                    .setContentIntent(open(true))
                    .setAutoCancel(true)
                    .build(),
            )
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        lm.removeUpdates(this)
        handler.post {
            episodes.finish()
            closeSession(System.currentTimeMillis())
        }
        thread.quitSafely()
        prefs().edit().putBoolean("running", false).apply()
        super.onDestroy()
    }
}
