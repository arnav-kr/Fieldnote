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

fun Context.placesEnabled(): Boolean =
    allowed(Manifest.permission.ACCESS_COARSE_LOCATION) && prefs().getBoolean("livePlaces", true)

class Collector : Service(), LocationListener {
    companion object {
        @Volatile var active = false
            private set
    }
    private val db by lazy { Journal.get(this) }
    private val thread = HandlerThread("Fieldnote observations")
    private lateinit var handler: Handler
    private val lm by lazy { getSystemService(LocationManager::class.java) }
    private val notices by lazy { getSystemService(NotificationManager::class.java) }
    private val episodes by lazy { LocationEpisodes(db) }
    private val sensors by lazy { getSystemService(android.hardware.SensorManager::class.java) }
    private var lastPose = ""
    private var lastPoseTime = 0L
    private val orientation = object : android.hardware.SensorEventListener {
        override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) = Unit
        override fun onSensorChanged(event: android.hardware.SensorEvent) {
            val (x,y,z) = event.values
            val pose = when {
                kotlin.math.abs(z)>8 -> "Flat"
                kotlin.math.abs(y)>7 -> "Portrait"
                kotlin.math.abs(x)>7 -> "Landscape"
                else -> return
            }
            val now=System.currentTimeMillis()
            if(now-lastPoseTime<5000 || (pose==lastPose && now-lastPoseTime<300000)) return
            lastPoseTime=now
            lastPose=pose
            db.addObservation("phone_orientation",Event("orientation",now,now,pose))
        }
    }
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
        val location = placesEnabled()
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
        sensors.getDefaultSensor(android.hardware.Sensor.TYPE_GRAVITY)?.let {
            sensors.registerListener(orientation,it,500000,handler)
        }
        active = true
        handler.post {
            if (placesEnabled()) locate(false) else {
                lm.removeUpdates(this); previous = null; episodes.finish()
            }
        }
        handler.removeCallbacks(tick)
        handler.post(tick)
        return START_STICKY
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
        if (!placesEnabled()) return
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
        db.addObservation("phone_location",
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
            db.addObservation("phone_usage", Event("app", activeSince, end, label(activePackage), detail = activePackage))
        activePackage = ""
    }

    private fun label(pkg: String) =
        runCatching {
                packageManager
                    .getApplicationLabel(packageManager.getApplicationInfo(pkg, 0))
                    .toString()
            }
            .getOrElse { readablePackage(pkg) }

    private val tick =
        object : Runnable {
            override fun run() {
                val now = System.currentTimeMillis()
                runCatching {
                        if (cursor == 0L) {
                            val state = prefs()
                            cursor = if (state.getBoolean("usagePaused", false)) {
                                state.edit().remove("usagePaused").putLong("usageResumeAt", now).apply()
                                now
                            } else state.getLong("usageResumeAt", now - 7 * DAY).coerceAtMost(now)
                            val appOps=getSystemService(AppOpsManager::class.java)
                            if(!state.getBoolean("usageWeekImported",false) && appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,android.os.Process.myUid(),packageName)==AppOpsManager.MODE_ALLOWED){
                                cursor=now-7*DAY
                                state.edit().remove("usagePackage").remove("usageClass").remove("usageSince").apply()
                            }
                            activePackage = state.getString("usagePackage", "").orEmpty()
                            activeSince = state.getLong("usageSince", 0)
                            activityClass = state.getString("usageClass", "").orEmpty()
                        }
                        val events =
                            getSystemService(UsageStatsManager::class.java).queryEvents(cursor, now)
                        val e = UsageEvents.Event()
                        var lastEventTime: Long? = null
                        while (events != null && events.hasNextEvent()) {
                            events.getNextEvent(e)
                            lastEventTime = e.timeStamp
                            when (e.eventType) {
                                UsageEvents.Event.KEYGUARD_HIDDEN ->
                                    db.addObservation("phone_unlock",Event("pickup",e.timeStamp,e.timeStamp,"Phone unlocked",1.0))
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
                        if (events != null) {
                            if(lastEventTime!=null)prefs().edit().putBoolean("usageWeekImported",true).apply()
                            if (lastEventTime != null) {
                                prefs().edit().putLong("usageResumeAt", now)
                                    .putLong("usageSince", activeSince).putString("usagePackage", activePackage)
                                    .putString("usageClass", activityClass).apply()
                            }
                            cursor = now
                        }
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
                            prefs().getString("timelineDocument",null)?.let { uri->
                                runCatching{ TimelineDocument.refresh(this@Collector,android.net.Uri.parse(uri)) }
                            }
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
        val minute = java.time.LocalTime.now().toSecondOfDay() / 60
        val quietFrom = p.getInt("quietFrom", 22 * 60)
        val quietTo = p.getInt("quietTo", 7 * 60)
        val quiet = p.getBoolean("quietEnabled", false) && (if (quietFrom < quietTo) minute in quietFrom until quietTo else minute >= quietFrom || minute < quietTo)
        if (quiet || now < p.getLong("snoozeUntil", 0)) return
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
        sensors.unregisterListener(orientation)
        handler.removeCallbacksAndMessages(null)
        lm.removeUpdates(this)
        handler.post {
            episodes.finish()
            closeSession(System.currentTimeMillis())
            prefs().edit().putBoolean("usagePaused", true).remove("usageResumeAt").remove("usageSince").remove("usagePackage")
                .remove("usageClass").apply()
        }
        thread.quitSafely()
        active = false
        super.onDestroy()
    }
}
