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

    fun pull(c: Context) {
        val mgr = c.getSystemService(HealthConnectManager::class.java) ?: return
        val now = Instant.now()
        fun <T : android.health.connect.datatypes.Record> read(
            type: Class<T>,
            permission: String,
            emit: (T) -> Unit,
        ) {
            if (!c.allowed(permission)) return
            val key = "health." + type.simpleName
            val from = c.prefs().getLong(key, now.toEpochMilli() - 7 * DAY) - 10 * MIN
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
                            res.records.forEach(emit)
                            if (res.nextPageToken != -1L) page(res.nextPageToken)
                            else
                                c.prefs()
                                    .edit()
                                    .putLong(key, now.toEpochMilli())
                                    .remove("healthError")
                                    .apply()
                        }

                        override fun onError(e: HealthConnectException) {
                            c.prefs().edit().putString("healthError", e.message).apply()
                        }
                    },
                )
            }
            page(null)
        }
        val db = Journal.get(c)
        read(HeartRateRecord::class.java, permissions[0]) { r ->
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
        read(SleepSessionRecord::class.java, permissions[1]) { r ->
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
        read(StepsRecord::class.java, permissions[2]) { r ->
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
