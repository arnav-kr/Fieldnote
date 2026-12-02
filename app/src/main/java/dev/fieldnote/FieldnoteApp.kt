package dev.fieldnote

import android.app.Application

class FieldnoteApp : Application() {
    // Android is short on memory: give back the on-phone model; it reloads on the next question.
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) releaseDeviceEngine()
    }

    override fun onCreate() {
        super.onCreate()
        Telemetry.init(this)
        clearGatewaySession()
        Thread({
            val db=Journal.get(this).writableDatabase
            val packages=db.rawQuery("SELECT DISTINCT detail FROM event WHERE source='app' AND (title='An app' OR title=detail)",null).use { cursor->
                buildList {while(cursor.moveToNext()) add(cursor.getString(0).orEmpty())}
            }
            for(pkg in packages){
                val label=runCatching{packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg,0)).toString()}.getOrElse { readablePackage(pkg) }
                if(label!=pkg) db.execSQL("UPDATE OR IGNORE event SET title=? WHERE source='app' AND detail=? AND (title='An app' OR title=detail)",arrayOf(label,pkg))
            }
        },"Resolve app labels").start()
        if (prefs().getBoolean("googleSync", false) &&
            getSystemService(android.app.job.JobScheduler::class.java).getPendingJob(20417) == null) scheduleGoogle(this)
    }

    private var bridge: QueryServer? = null

    private var mcp: McpServer? = null

    @Synchronized
    fun startBridge() {
        val queries = bridge ?: QueryServer(this).also { bridge = it }
        if (mcp == null) mcp = McpServer(this, queries).apply { start() }
    }
}
