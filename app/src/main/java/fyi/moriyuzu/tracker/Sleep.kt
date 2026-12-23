package fyi.moriyuzu.tracker

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * Sleep from the band. The band's own app (Google Health for the Fitbit Air) writes each night into
 * Android's Health Connect; this reads it there and sends it to the dashboard. Read only: the app never
 * writes to Health Connect.
 */
object Sleep {
    val SLEEP = HealthPermission.getReadPermission(SleepSessionRecord::class)

    /** Everything it asks for. Only [SLEEP] is needed; the heart numbers are extras. */
    val PERMISSIONS = setOf(
        SLEEP,
        HealthPermission.getReadPermission(HeartRateRecord::class),
        HealthPermission.getReadPermission(RestingHeartRateRecord::class),
        HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class),
        HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND,
    )

    data class Night(val json: JSONObject, val start: Instant, val end: Instant, val asleepMin: Long, val staged: Boolean)

    fun available(ctx: Context): Boolean = HealthConnectClient.getSdkStatus(ctx) == HealthConnectClient.SDK_AVAILABLE

    suspend fun granted(ctx: Context): Set<String> =
        if (!available(ctx)) emptySet()
        else HealthConnectClient.getOrCreate(ctx).permissionController.getGrantedPermissions()

    /** Reads recent nights and sends them. Returns the newest night, or null if there is none. Call off the main thread. */
    suspend fun sync(ctx: Context, prefs: Prefs): Night? {
        val granted = granted(ctx)
        if (SLEEP !in granted) return null
        val days = if (prefs.sleepSentOnce) 7L else 29L
        val nights = read(ctx, granted, days)
        if (nights.isNotEmpty()) {
            Api.appSleep(prefs, JSONArray(nights.map { it.json }))
            prefs.sleepSentOnce = true
        }
        return nights.maxByOrNull { it.end }
    }

    private suspend fun read(ctx: Context, granted: Set<String>, days: Long): List<Night> {
        val client = HealthConnectClient.getOrCreate(ctx)
        val now = Instant.now()
        val found = ArrayList<SleepSessionRecord>()
        var page: String? = null
        do {
            val r = client.readRecords(
                ReadRecordsRequest(SleepSessionRecord::class, TimeRangeFilter.between(now.minus(Duration.ofDays(days)), now), pageToken = page)
            )
            found += r.records
            page = r.pageToken
        } while (page != null)

        val nights = found.filter { it.endTime.isAfter(it.startTime) && !it.endTime.isAfter(now) }
            .map { toNight(client, granted, it) }
        // Two apps can write the same night. Keep one: with stages first, then the longest.
        val kept = ArrayList<Night>()
        for (n in nights.sortedWith(compareByDescending<Night> { it.staged }.thenByDescending { it.asleepMin })) {
            if (kept.none { it.start.isBefore(n.end) && n.start.isBefore(it.end) }) kept += n
        }
        return kept.sortedByDescending { it.end }.take(60)
    }

    private suspend fun toNight(client: HealthConnectClient, granted: Set<String>, s: SleepSessionRecord): Night {
        fun minutes(vararg types: Int): Long =
            s.stages.filter { it.stage in types }.sumOf { Duration.between(it.startTime, it.endTime).seconds } / 60
        val deep = minutes(SleepSessionRecord.STAGE_TYPE_DEEP)
        val rem = minutes(SleepSessionRecord.STAGE_TYPE_REM)
        val light = minutes(SleepSessionRecord.STAGE_TYPE_LIGHT)
        val sleeping = minutes(SleepSessionRecord.STAGE_TYPE_SLEEPING)
        val awake = minutes(SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED, SleepSessionRecord.STAGE_TYPE_OUT_OF_BED)
        val total = Duration.between(s.startTime, s.endTime).toMinutes()
        val staged = deep + rem + light > 0
        val asleep = if (deep + rem + light + sleeping > 0) deep + rem + light + sleeping else (total - awake).coerceAtLeast(0)

        val home = ZoneId.systemDefault()
        val startLocal = LOCAL.withZone(s.startZoneOffset ?: home).format(s.startTime)
        val endLocal = LOCAL.withZone(s.endZoneOffset ?: home).format(s.endTime)
        val j = JSONObject()
            .put("start_ms", s.startTime.toEpochMilli()).put("end_ms", s.endTime.toEpochMilli())
            .put("start_local", startLocal).put("end_local", endLocal)
            .put("source", s.metadata.dataOrigin.packageName)
        if (s.stages.isNotEmpty()) {
            j.put("deep_min", deep).put("rem_min", rem).put("light_min", light).put("sleeping_min", sleeping).put("awake_min", awake)
        }

        // Heart numbers are extras: a night still counts without them.
        val span = TimeRangeFilter.between(s.startTime, s.endTime)
        if (HealthPermission.getReadPermission(HeartRateRecord::class) in granted) extra {
            val a = client.aggregate(AggregateRequest(setOf(HeartRateRecord.BPM_AVG, HeartRateRecord.BPM_MIN), span, setOf(s.metadata.dataOrigin)))
            a[HeartRateRecord.BPM_AVG]?.let { j.put("hr_avg", it) }
            a[HeartRateRecord.BPM_MIN]?.let { j.put("hr_min", it) }
        }
        if (HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class) in granted) extra {
            val v = client.readRecords(ReadRecordsRequest(HeartRateVariabilityRmssdRecord::class, span, setOf(s.metadata.dataOrigin))).records
            if (v.isNotEmpty()) j.put("hrv_ms", Math.round(v.map { it.heartRateVariabilityMillis }.average()))
        }
        if (HealthPermission.getReadPermission(RestingHeartRateRecord::class) in granted) extra {
            // Resting heart rate is one number for the day, so look across the whole day he woke up.
            val zone = s.endZoneOffset ?: home
            val day = s.endTime.atZone(zone).toLocalDate()
            val v = client.readRecords(
                ReadRecordsRequest(
                    RestingHeartRateRecord::class,
                    TimeRangeFilter.between(day.atStartOfDay(zone).toInstant(), day.plusDays(1).atStartOfDay(zone).toInstant()),
                    setOf(s.metadata.dataOrigin)
                )
            ).records
            v.maxByOrNull { it.time }?.let { j.put("resting_hr", it.beatsPerMinute) }
        }
        return Night(j, s.startTime, s.endTime, asleep, staged)
    }

    private inline fun extra(block: () -> Unit) {
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { }
    }

    /** Sends sleep a few times a day without opening the app. Android picks the exact moment. */
    fun schedule(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            "sleep", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SleepWorker>(3, TimeUnit.HOURS).build()
        )
    }

    fun line(n: Night): String {
        val home = ZoneId.systemDefault()
        val hm = DateTimeFormatter.ofPattern("HHmm").withZone(home)
        val day = DateTimeFormatter.ofPattern("EEE d MMM").withZone(home).format(n.end)
        return "%dh %02dm asleep · %s to %s\nWoke up %s".format(n.asleepMin / 60, n.asleepMin % 60, hm.format(n.start), hm.format(n.end), day)
    }

    private val LOCAL: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
}

class SleepWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val prefs = Prefs(applicationContext)
        if (!prefs.ready) return Result.success()
        // A failed try just waits for the next one; the nights stay in Health Connect.
        return try {
            if (HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND in Sleep.granted(applicationContext)) Sleep.sync(applicationContext, prefs)
            Result.success()
        } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.success() }
    }
}

/** Android shows this when he taps the privacy link on the Health Connect permission screen. Without it, the screen won't open. */
class HealthPrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            Surface(Modifier.fillMaxSize(), color = Black) {
                Text(
                    "Yuzu Tracker reads your sleep, heart rate, resting heart rate and HRV from Health Connect. " +
                        "It sends them only to your own dashboard, so Yuzu can see how you slept. It never writes or deletes anything in Health Connect.",
                    color = Color.White, fontSize = 18.sp, modifier = Modifier.safeDrawingPadding().padding(24.dp)
                )
            }
        }
    }
}
