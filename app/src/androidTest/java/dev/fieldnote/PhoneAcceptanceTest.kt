package dev.fieldnote

import android.database.sqlite.SQLiteDatabase
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class PhoneAcceptanceTest {
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private val c get() = instrument.targetContext

    @Test fun liveGoogleSyncReceipt() {
        val since = InstrumentationRegistry.getArguments().getString("syncSince")?.toLongOrNull()
        assumeTrue("Requires a manually triggered account sync", since != null)
        assertTrue(c.prefs().getBoolean("googleSync", false))
        assertTrue("A successful import must follow the job trigger",
            c.prefs().getLong("googleLastSuccess", 0L) >= requireNotNull(since))
    }

    @Test fun registerNetworkConstrainedGoogleJob() {
        val scheduler = c.getSystemService(android.app.job.JobScheduler::class.java)
            .forNamespace("fieldnote-scheduler-test")
        try {
            assertTrue(scheduleGoogle(c, scheduler))
            val job = scheduler.allPendingJobs.single()
            assertTrue(job.isPersisted)
            assertTrue(job.isPeriodic)
            assertNotNull(job.requiredNetwork)
        } finally {
            scheduler.cancelAll()
        }
    }

    @Test fun upgradeAndImportPreserveHistory() {
        val name = "acceptance-" + java.util.UUID.randomUUID() + ".db"
        val file = c.getDatabasePath(name)

        file.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file,null).use { old ->
            old.execSQL("CREATE TABLE event(id INTEGER PRIMARY KEY, source TEXT, start INTEGER, end INTEGER, title TEXT, value REAL, detail TEXT, seen INTEGER, UNIQUE(source,start,end,title,detail))")
            old.execSQL("CREATE TABLE chat(id INTEGER PRIMARY KEY, role TEXT, body TEXT, evidence TEXT, analysis TEXT)")
            old.execSQL("INSERT INTO event VALUES(1,'note',10,10,'Earlier note',0,'',10)")
            old.version = 2
        }
        Journal(c,name).use { db ->
            val data = """[{"time":100,"title":"Watched a lecture","header":"Google My Activity"}]"""
            assertEquals(1,importHistory(db,data,"test"))
            assertEquals(0,importHistory(db,data,"test"))
            assertEquals(100L,db.lastRead("test")!!.second)
            assertEquals(2,db.events(0,101).size)
            assertNull(db.lastRead("other"))
        }
        c.deleteDatabase(name)
    }

    @Test fun checkpointsSurviveRetriesAndLateObservations() {
        val name = "recovery-" + java.util.UUID.randomUUID() + ".db"
        val event = Event("location", 100, 100, "Location fix")
        try {
            Journal(c, name).use { db ->
                db.writableDatabase.execSQL("""CREATE TRIGGER fail_checkpoint BEFORE INSERT ON source_state
                    BEGIN SELECT RAISE(ABORT, 'synthetic write failure'); END""")
                assertThrows(android.database.sqlite.SQLiteException::class.java) {
                    db.addObservation("phone_location", event)
                }
                assertTrue(db.events(0, 200).isEmpty())
                assertNull(db.lastRead("phone_location"))
                db.writableDatabase.execSQL("DROP TRIGGER fail_checkpoint")
            }
            Journal(c, name).use { db ->
                repeat(2) { db.addObservation("phone_location", event) }
                db.addObservation("phone_location", event.copy(start = 50, end = 50))
                assertEquals(2, db.events(0, 200).size)
                assertEquals(100L, db.lastRead("phone_location")!!.second)
                importHistory(db, """[{"time":120,"title":"Example"},{"timestampMs":40}]""")
                assertEquals(120L, db.lastRead("google_import")!!.second)
                assertEquals(40L, db.lastRead("maps_import")!!.second)
                assertThrows(IllegalArgumentException::class.java) {
                    importHistory(db, """[{"unexpected":true}]""", "google_activity")
                }
                assertNull(db.lastRead("google_activity"))
            }
        } finally {
            c.deleteDatabase(name)
        }
    }

    @Test fun phoneMcpChecksEachGrant() {
        val app = instrument.targetContext.applicationContext as FieldnoteApp
        app.startBridge()
        val grant = grant(app,setOf("app"),1,false)
        fun call(): Pair<Int,String> {
            val conn = URL("http://127.0.0.1:43828/mcp").openConnection() as HttpURLConnection
            try {
                conn.requestMethod="POST"
                conn.setRequestProperty("Authorization","Bearer $grant")
                conn.setRequestProperty("Content-Type","application/json")
                conn.doOutput=true
                conn.outputStream.use { it.write("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}""".toByteArray()) }
                return conn.responseCode to (if (conn.responseCode == 200) conn.inputStream.bufferedReader().use { it.readText() } else "")
            } finally { conn.disconnect() }
        }
        try {
            val result=call()
            assertEquals(200,result.first)
            assertEquals(6,JSONObject(result.second).getJSONObject("result").getJSONArray("tools").length())
        } finally {
            val grants=JSONObject(app.prefs().getString("grants","{}")!!)
            grants.remove(grant)
            app.prefs().edit().putString("grants",grants.toString()).commit()
        }
        assertEquals(401,call().first)
    }

    @Test fun physicalGatewayRoundTrip() {
        val args = InstrumentationRegistry.getArguments()
        val port = args.getString("gatewayPort")?.toIntOrNull()
        assumeTrue("Requires the USB gateway fixture", port != null)
        val prefs = c.prefs()
        check(!prefs.contains("gatewayGrant")) { "Disconnect existing remote sharing before testing" }
        val oldOrigin = prefs.getString("gatewayOrigin", null)
        val oldStatus = prefs.getString("gatewayStatus", null)
        val grant = grant(c, setOf("app"), 1, false)
        val intent = android.content.Intent(c, RemoteSharing::class.java)
        try {
            prefs.edit().putString("gatewayOrigin", "http://127.0.0.1:$port")
                .putString("gatewayKey", encryptCredential(requireNotNull(args.getString("pairingKey"))))
                .putString("gatewayGrant", grant).putString("gatewayStatus", "Connecting").commit()
            c.startForegroundService(intent)
            val deadline = SystemClock.elapsedRealtime() + 45000
            while (prefs.getString("gatewayStatus", "") != "Connected" && SystemClock.elapsedRealtime() < deadline)
                SystemClock.sleep(200)
            assertEquals("Connected", prefs.getString("gatewayStatus", ""))
        } finally {
            c.stopService(intent)
            val deadline = SystemClock.elapsedRealtime() + 5000
            while (prefs.contains("gatewayGrant") && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100)
            val revoked = !JSONObject(prefs.getString("grants","{}")!!).has(grant)
            c.clearGatewaySession()
            prefs.edit().putString("gatewayOrigin", oldOrigin).putString("gatewayStatus", oldStatus).commit()
            assertTrue("Disconnect must revoke the temporary grant", revoked)
        }
    }

    @OptIn(com.google.ai.edge.litertlm.ExperimentalApi::class)
    @Test fun benchmarkInstalledModel() {
        val file=File(instrument.targetContext.getExternalFilesDir(null),"acceptance-qwen.litertlm")
        assumeTrue("Optional model benchmark fixture",file.isFile)
        val start=SystemClock.elapsedRealtime()
        Engine(EngineConfig(modelPath=file.path,backend=Backend.CPU(),maxNumTokens=256,cacheDir=instrument.targetContext.cacheDir.path)).use { engine ->
            engine.initialize()
            val ready=SystemClock.elapsedRealtime()
            val question = "The record says a walk began at 2 pm. What time did the walk begin? Answer with only the time."
            assertTrue(isBundledQwen(file))
            val chunks = StringBuilder()
            val text = qwenReply(engine, listOf(JSONObject().put("role", "user").put("content", question))) { chunks.append(it) }
            assertEquals(text, chunks.toString().trim())
            val elapsed=SystemClock.elapsedRealtime()-ready
            val matched=Regex("(?i)2\\s*(p\\.?m)|14[:.]00").containsMatchIn(text)
            android.util.Log.i("FieldnoteBench","CPU loadMs=${ready-start} replyMs=$elapsed chars=${text.length} matched=$matched")
            assertTrue("Synthetic benchmark reply: " + text.take(250),matched)
        }
    }
}
