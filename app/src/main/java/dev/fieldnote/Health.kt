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
            // Watch apps (e.g. Gadgetbridge) often write last night's sleep hours later, with OLD timestamps.
            // Always look back at least LOOKBACK so that late data is still imported. Duplicates are ignored by the DB.
            val from = minOf((checkpoint?.first ?: c.prefs().getLong(key, now.toEpochMilli() - 30 * DAY)) - 10 * MIN, now.toEpochMilli() - LOOKBACK)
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
        readSteps(c, mgr, db, now, ::complete)
    }

    private const val LOOKBACK = 3 * DAY
    private const val STEPS_ORIGIN = "Health Connect"
    // 5-minute buckets keep the old meaning of "more than 40 steps = moving" used by Monitor and Patterns.
    private const val BUCKET = 5 * MIN

    /**
     * Steps used to be read as raw records from EVERY app (phone, Google Fit, Gadgetbridge) and added up,
     * so one walk was counted two or three times. Now we ask Health Connect for one combined total per 5 minutes.
     * Health Connect removes the overlap itself, using the user's app priority order.
     */
    private fun readSteps(c: Context, mgr: HealthConnectManager, db: Journal, now: Instant, complete: (String?) -> Unit) {
        if (!c.allowed(permissions[2])) return complete(null)
        val key = "health.steps.aggregate"
        val checkpoint = db.lastRead(key)
        val start = (if (checkpoint == null) now.toEpochMilli() - 30 * DAY else minOf(checkpoint.first, now.toEpochMilli() - LOOKBACK)) / BUCKET * BUCKET
        val executor = java.util.concurrent.Executor { r -> Thread(r, "Health steps").start() }
        fun chunk(from: Long) {
            if (from >= now.toEpochMilli()) {
                db.recordRead(key, now.toEpochMilli(), now.toEpochMilli())
                return complete(null)
            }
            val to = minOf(from + DAY, now.toEpochMilli())
            val request = AggregateRecordsRequest.Builder<Long>(
                TimeInstantRangeFilter.Builder().setStartTime(Instant.ofEpochMilli(from)).setEndTime(Instant.ofEpochMilli(to)).build()
            ).addAggregationType(StepsRecord.STEPS_COUNT_TOTAL).build()
            mgr.aggregateGroupByDuration(request, java.time.Duration.ofMillis(BUCKET), executor,
                object : OutcomeReceiver<List<AggregateRecordsGroupedByDurationResponse<Long>>, HealthConnectException> {
                    override fun onResult(groups: List<AggregateRecordsGroupedByDurationResponse<Long>>) {
                        val sql = db.writableDatabase
                        sql.beginTransaction()
                        try {
                            // Replace per-app raw step rows only inside the window being re-aggregated, so older history is kept.
                            sql.execSQL("DELETE FROM event WHERE source='steps' AND detail<>'' AND detail<>? AND start>=? AND start<?", arrayOf<Any>(STEPS_ORIGIN, from, to))
                            groups.forEach { g ->
                                val count = g.get(StepsRecord.STEPS_COUNT_TOTAL) ?: 0L
                                // Fixed bucket end (not g.endTime, which can be "now" for the current bucket) so each bucket is one row that
                                // gets updated. Minus 1 ms so a bucket ending at midnight is not counted in two days.
                                val start = g.startTime.toEpochMilli()
                                if (count > 0) db.put(Event("steps", start, start + BUCKET - 1, "Steps", count.toDouble(), STEPS_ORIGIN))
                            }
                            sql.setTransactionSuccessful()
                        } catch (e: Exception) {
                            c.prefs().edit().putString("healthError", e.localizedMessage).apply()
                            return complete(e.localizedMessage ?: "Step import failed")
                        } finally {
                            sql.endTransaction()
                        }
                        chunk(to)
                    }
                    override fun onError(e: HealthConnectException) {
                        c.prefs().edit().putString("healthError", e.message).apply()
                        complete(e.message ?: "Step import failed")
                    }
                })
        }
        chunk(start)
    }
}
