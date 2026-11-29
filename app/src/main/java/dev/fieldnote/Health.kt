package dev.fieldnote

import android.content.Context
import android.health.connect.*
import android.health.connect.datatypes.*
import android.os.OutcomeReceiver
import java.time.Instant

object Health {
    val permissions =
        arrayOf(
            "android.permission.health.READ_HEART_RATE",
            "android.permission.health.READ_SLEEP",
            "android.permission.health.READ_STEPS",
        )

    fun pull(c: Context, finished:(String?)->Unit={}) {
        val mgr = c.getSystemService(HealthConnectManager::class.java) ?: return finished("Health Connect unavailable")
        val pending=java.util.concurrent.atomic.AtomicInteger(3)
        val failure=java.util.concurrent.atomic.AtomicReference<String?>(null)
        fun complete(error:String?=null){
            if(error!=null)failure.set(error)
            if(pending.decrementAndGet()==0)finished(failure.get())
        }
        val now = Instant.now()
        val db = Journal.get(c)
        fun <T : android.health.connect.datatypes.Record> read(
            type: Class<T>,
            permission: String,
            observedAt: (T) -> Long,
            emit: (T) -> Unit,
        ) {
            if (!c.allowed(permission)) return complete()
            val key = "health." + type.simpleName
            val checkpoint = db.lastRead(key)
            val from = (checkpoint?.first ?: c.prefs().getLong(key, now.toEpochMilli() - 30 * DAY)) - 10 * MIN
            var latest = checkpoint?.second ?: 0L
            val range =
                TimeInstantRangeFilter.Builder()
                    .setStartTime(Instant.ofEpochMilli(from))
                    .setEndTime(now)
                    .build()
            fun page(token: Long?) {
                val builder =
                    ReadRecordsRequestUsingFilters.Builder(type)
                        .setTimeRangeFilter(range)
                        .setPageSize(500)
                if (token != null) builder.setPageToken(token)
                mgr.readRecords(
                    builder.build(),
                    java.util.concurrent.Executor { r -> Thread(r, "Health import").start() },
                    object : OutcomeReceiver<ReadRecordsResponse<T>, HealthConnectException> {
                        override fun onResult(res: ReadRecordsResponse<T>) {
                            val sql = db.writableDatabase
                            sql.beginTransaction()
                            try {
                                res.records.forEach {
                                    emit(it)
                                    latest = maxOf(latest, observedAt(it))
                                }
                                if (res.nextPageToken == -1L) db.recordRead(key, latest, now.toEpochMilli())
                                sql.setTransactionSuccessful()
                            } catch (e: Exception) {
                                c.prefs().edit().putString("healthError", e.localizedMessage).apply()
                                complete(e.localizedMessage?:"Health import failed")
                                return
                            } finally {
                                sql.endTransaction()
                            }
                            if (res.nextPageToken != -1L) page(res.nextPageToken)
                            else {
                                c.prefs()
                                    .edit()
                                    .remove("healthError")
                                    .apply()
                                complete()
                            }
                        }

                        override fun onError(e: HealthConnectException) {
                            c.prefs().edit().putString("healthError", e.message).apply()
                            complete(e.message?:"Health import failed")
                        }
                    },
                )
            }
            page(null)
        }
        read(HeartRateRecord::class.java, permissions[0], { it.endTime.toEpochMilli() }) { r ->
            r.samples.forEach { s ->
                db.add(
                    Event(
                        "heart",
                        s.time.toEpochMilli(),
                        s.time.toEpochMilli(),
                        "Heart rate",
                        s.beatsPerMinute.toDouble(),
                        r.metadata.dataOrigin.packageName,
                    )
                )
            }
        }
        read(SleepSessionRecord::class.java, permissions[1], { it.endTime.toEpochMilli() }) { r ->
            db.add(
                Event(
                    "sleep",
                    r.startTime.toEpochMilli(),
                    r.endTime.toEpochMilli(),
                    "Sleep",
                    detail = r.metadata.dataOrigin.packageName,
                )
            )
        }
        read(StepsRecord::class.java, permissions[2], { it.endTime.toEpochMilli() }) { r ->
            db.add(
                Event(
                    "steps",
                    r.startTime.toEpochMilli(),
                    r.endTime.toEpochMilli(),
                    "Steps",
                    r.count.toDouble(),
                    r.metadata.dataOrigin.packageName,
                )
            )
        }
    }
}
