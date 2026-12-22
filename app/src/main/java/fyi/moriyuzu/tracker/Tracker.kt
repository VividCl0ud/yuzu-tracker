package fyi.moriyuzu.tracker

import android.location.Location
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID
import kotlin.math.roundToInt

enum class Stage(val label: String) { WARMUP("WARM-UP"), MAIN("MAIN SET"), COOLDOWN("COOL-DOWN"), FREE("") }
enum class RepPhase { NONE, READY, REP, REST, DONE }

/** Everything the screen shows, copied out of the tracker once a second and on every GPS fix. */
data class Snap(
    val active: Boolean = false,
    val finished: Boolean = false,
    val paused: Boolean = false,
    val kind: String = "run",
    val movingMs: Long = 0,
    val distM: Double = 0.0,
    val stage: Stage = Stage.FREE,
    val hasStages: Boolean = false,
    val mainMs: Long = 0,
    val mainDistM: Double = 0.0,
    val repPhase: RepPhase = RepPhase.NONE,
    val repIdx: Int = 0,
    val repCount: Int = 0,
    val repLabel: String = "",
    val repTargetM: Double = 0.0,
    val repDistM: Double = 0.0,
    val repMs: Long = 0,
    val restLeftMs: Long = 0,
    val reps: List<Int> = emptyList(),
    val splits: List<Int> = emptyList(),
    val gpsAcc: Float = -1f,
    val gpsAgeMs: Long = -1,
    val plan: Plan? = null,
    val shoe: String = "",
    val packLb: Int = 0,
    val day: String = "",
    val sessionId: String = "",
    val pausedMs: Long = 0,
    val locked: Boolean = false,
    val waitMs: Long = 0,
    val locationOff: Boolean = false,
    val roughAcc: Float = -1f,
    /** The mile he's in right now. Starts over at every mile and at every part of a planned session. */
    val mileNo: Int = 1,
    val mileMs: Long = 0,
    val mileDistM: Double = 0.0,
    val lastMileS: Int = 0,
) {
    /** Average pace of the current mile, seconds per mile. Null for the first few steps, or while standing still. */
    val milePaceS: Int?
        get() = if (mileDistM < MILE_PACE_MIN_M) null
        else ((mileMs / 1000.0) / (mileDistM / METERS_PER_MILE)).roundToInt().takeIf { it in 1..3599 }
    /** Seconds per mile over the main part only (whole session when there are no stages). */
    val avgPaceS: Int?
        get() = if (mainDistM > 80) ((mainMs / 1000.0) / (mainDistM / METERS_PER_MILE)).roundToInt() else null
    val miles: Double get() = distM / METERS_PER_MILE
}

const val METERS_PER_MILE = 1609.344
/** About 100 feet: enough for GPS to give a sane pace. */
const val MILE_PACE_MIN_M = 30.0

fun fmtTime(ms: Long): String {
    val s = (ms / 1000).toInt()
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
fun fmtSec(s: Int): String = fmtTime(s * 1000L)
/** "11:52" spoken as "11 52", which voices read naturally. */
fun sayTime(s: Int): String {
    val m = s / 60; val sec = s % 60
    return if (m == 0) "$sec seconds" else if (sec == 0) "$m minutes flat" else "$m ${"%02d".format(sec)}"
}

/**
 * The recorder. The foreground service feeds it GPS fixes and a 1-second tick; the screen calls
 * start / pause / next / go / finish. One session at a time, kept in memory while the service runs.
 */
object Tracker {
    private val _s = MutableStateFlow(Snap())
    val state: StateFlow<Snap> = _s

    var speak: (String) -> Unit = {}

    private var s = Snap()
    private var lastTick = 0L
    private var last: Location? = null
    private var lastFixAt = 0L
    private var rejects = 0
    private var lastSplitAtMs = 0L
    private var restWarned = false

    @Synchronized
    fun start(kind: String, plan: Plan?, useStages: Boolean, shoe: String, packLb: Int) {
        val stages = useStages && plan != null && kind == "run" && !plan.done
        s = Snap(
            active = true, kind = kind, plan = if (stages) plan else null, hasStages = stages,
            stage = if (stages) Stage.WARMUP else Stage.FREE, shoe = shoe, packLb = packLb,
            day = LocalDate.now().toString(), sessionId = UUID.randomUUID().toString(),
            repCount = if (stages && plan!!.isIntervals) plan.reps else 0,
            repLabel = if (stages) plan!!.repLabel else "",
            repTargetM = if (stages) plan!!.repMeters else 0.0,
        )
        lastTick = SystemClock.elapsedRealtime()
        last = null; lastFixAt = 0L; rejects = 0; lastSplitAtMs = 0L; offWarned = false
        publish()
        speak(
            if (stages) "Warm-up. ${plan!!.warmup.take(140)}"
            else if (kind == "ruck") "Ruck started. ${packLb} pounds. Let's go."
            else if (kind == "walk") "Walk started. Nice and easy."
            else "Run started. Have fun."
        )
    }

    @Synchronized
    fun tick() {
        if (!s.active) return
        val now = SystemClock.elapsedRealtime()
        val dt = now - lastTick
        lastTick = now
        if (s.paused) {
            s = s.copy(pausedMs = s.pausedMs + dt)
        } else if (!s.locked) {
            // the clock waits for GPS, so time spent indoors finding the sky never counts
            s = s.copy(waitMs = s.waitMs + dt)
        } else {
            s = s.copy(movingMs = s.movingMs + dt, mileMs = s.mileMs + dt)
            if (s.stage == Stage.MAIN || s.stage == Stage.FREE) s = s.copy(mainMs = s.mainMs + dt)
            when (s.repPhase) {
                RepPhase.REP -> s = s.copy(repMs = s.repMs + dt)
                RepPhase.REST -> {
                    val left = s.restLeftMs - dt
                    if (left <= 10_000 && !restWarned && s.restLeftMs > 10_000) { restWarned = true; speak("10 seconds") }
                    if (left <= 0) startRep() else s = s.copy(restLeftMs = left)
                }
                else -> {}
            }
        }
        s = s.copy(gpsAgeMs = if (lastFixAt > 0) now - lastFixAt else -1)
        publish()
    }

    @Synchronized
    fun onLocation(loc: Location) {
        if (!s.active) return
        lastFixAt = SystemClock.elapsedRealtime()
        s = s.copy(gpsAcc = if (loc.hasAccuracy()) loc.accuracy else -1f)
        if (s.paused) { last = null; publish(); return }
        if (loc.hasAccuracy() && loc.accuracy > 30f) { publish(); return }
        if (!s.locked) {
            s = s.copy(locked = true)
            speak("Got you! The clock's running now.")
        }
        val prev = last
        if (prev == null) { last = loc; publish(); return }
        val d = prev.distanceTo(loc).toDouble()
        val secs = (loc.elapsedRealtimeNanos - prev.elapsedRealtimeNanos) / 1e9
        if (secs <= 0) return
        val speed = d / secs
        val maxSpeed = when (s.kind) { "ruck" -> 5.0; "walk" -> 3.5; else -> 9.0 }
        if (speed > maxSpeed) {
            rejects++
            if (rejects >= 5) { last = loc; rejects = 0 }
            publish(); return
        }
        rejects = 0
        if (d < 2.0) { publish(); return }
        last = loc
        addDistance(d, speed)
        publish()
    }

    private fun addDistance(d: Double, speed: Double) {
        s = s.copy(distM = s.distM + d, mileDistM = s.mileDistM + d)
        if (s.mileDistM >= METERS_PER_MILE) {
            // carry the few metres past the mile, and the time they took, into the next one
            val over = s.mileDistM - METERS_PER_MILE
            val overMs = if (speed > 0.5) (over / speed * 1000).toLong().coerceAtMost(s.mileMs) else 0L
            s = s.copy(
                mileNo = s.mileNo + 1, lastMileS = ((s.mileMs - overMs) / 1000.0).roundToInt(),
                mileMs = overMs, mileDistM = over,
            )
        }
        if (s.stage == Stage.MAIN || s.stage == Stage.FREE) s = s.copy(mainDistM = s.mainDistM + d)
        // mile splits over the whole session
        while (s.distM >= (s.splits.size + 1) * METERS_PER_MILE) {
            val split = ((s.movingMs - lastSplitAtMs) / 1000.0).roundToInt()
            lastSplitAtMs = s.movingMs
            s = s.copy(splits = s.splits + split)
            val n = s.splits.size
            if (s.repPhase != RepPhase.REP) {
                val avg = s.avgPaceS
                speak("Mile $n, ${sayTime(split)}." + (if (avg != null) " Average ${sayTime(avg)}." else ""))
            }
        }
        if (s.repPhase == RepPhase.REP) {
            val rd = s.repDistM + d
            if (rd >= s.repTargetM) {
                val over = rd - s.repTargetM
                val fix = if (speed > 0.5) (over / speed * 1000).toLong() else 0L
                val repS = ((s.repMs - fix).coerceAtLeast(1000) / 1000.0).roundToInt()
                endRep(repS)
            } else s = s.copy(repDistM = rd)
        }
    }

    private fun startRep() {
        restWarned = false
        s = s.copy(repPhase = RepPhase.REP, repIdx = s.repIdx + 1, repDistM = 0.0, repMs = 0, restLeftMs = 0)
        speak("Go! Rep ${s.repIdx}.")
    }

    private fun endRep(repS: Int) {
        val reps = s.reps + repS
        val target = s.plan?.targetS ?: 0
        val vs = if (target > 0) {
            val diff = repS - target
            if (diff <= 0) " Right on target." else " ${diff} seconds over."
        } else ""
        if (reps.size >= s.repCount) {
            s = s.copy(reps = reps, repPhase = RepPhase.DONE, repDistM = s.repTargetM)
            speak("Rep ${reps.size}, ${sayTime(repS)}.$vs Main set done! Tap next for the cool-down.")
        } else {
            val rest = (s.plan?.restS ?: 90) * 1000L
            s = s.copy(reps = reps, repPhase = RepPhase.REST, restLeftMs = rest, repDistM = s.repTargetM)
            speak("Rep ${reps.size}, ${sayTime(repS)}.$vs Rest ${sayTime((rest / 1000).toInt())}.")
        }
    }

    /** Wi-Fi / cell location: only tells the screen roughly where he is while GPS warms up. Never counts distance. */
    @Synchronized
    fun onRough(loc: Location) {
        if (!s.active || s.locked) return
        s = s.copy(roughAcc = if (loc.hasAccuracy()) loc.accuracy else -1f)
        publish()
    }

    private var offWarned = false
    @Synchronized
    fun setLocationOff(off: Boolean) {
        if (!s.active || s.locationOff == off) return
        s = s.copy(locationOff = off)
        if (off && !offWarned) { offWarned = true; speak("Your phone's location is off, silly. Switch it on so I can find you!") }
        publish()
    }

    @Synchronized
    fun go() {
        if (s.repPhase == RepPhase.READY || s.repPhase == RepPhase.REST) { startRep(); publish() }
    }

    @Synchronized
    fun pause() { if (s.active && !s.paused) { s = s.copy(paused = true); last = null; publish(); speak("Paused.") } }

    @Synchronized
    fun resume() { if (s.active && s.paused) { s = s.copy(paused = false); lastTick = SystemClock.elapsedRealtime(); publish(); speak("Back on.") } }

    @Synchronized
    fun next() {
        val p = s.plan ?: return
        if (s.stage == Stage.WARMUP || s.stage == Stage.MAIN) s = s.copy(mileNo = 1, mileMs = 0, mileDistM = 0.0, lastMileS = 0)
        when (s.stage) {
            Stage.WARMUP -> {
                s = s.copy(stage = Stage.MAIN, repPhase = if (p.isIntervals) RepPhase.READY else RepPhase.NONE)
                speak(if (p.isIntervals) "Main set. ${p.reps} times ${p.repLabel}. Tap go when you're ready." else "Main set. ${p.main.take(160)}")
            }
            Stage.MAIN -> {
                s = s.copy(stage = Stage.COOLDOWN, repPhase = if (s.repPhase == RepPhase.NONE) RepPhase.NONE else RepPhase.DONE)
                speak("Cool-down. ${p.cooldown.take(160)}")
            }
            else -> {}
        }
        publish()
    }

    @Synchronized
    fun finish() {
        if (!s.active) return
        tick()
        s = s.copy(active = false, finished = true)
        publish()
        val avg = s.avgPaceS
        speak("Finished. ${"%.2f".format(s.miles)} miles" + (if (avg != null) ", average ${sayTime(avg)}." else "."))
    }

    @Synchronized
    fun reset() { s = Snap(); name = ""; comment = ""; publish() }

    /** "Sunday Evening Run": the name the summary screen starts with. */
    fun defaultName(): String {
        val now = java.time.LocalDateTime.now()
        val day = now.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.UK)
        val part = when (now.hour) { in 4..11 -> "Morning"; in 12..16 -> "Afternoon"; in 17..20 -> "Evening"; else -> "Night" }
        return "$day $part " + s.kind.replaceFirstChar { it.uppercase() }
    }

    /** The finished session, as sent to the dashboard (app_log). */
    var name: String = ""
    /** What he wrote under the title. Kept apart from the note, which the app fills with splits. */
    var comment: String = ""

    fun toJson(): JSONObject {
        val x = s
        val noteParts = mutableListOf("Recorded with Yuzu Tracker.")
        if (x.splits.isNotEmpty()) noteParts += "Mile splits: " + x.splits.joinToString(", ") { fmtSec(it) } + "."
        x.avgPaceS?.let { noteParts += (if (x.hasStages) "Main-part average " else "Average ") + fmtSec(it) + "/mi." }
        if (x.pausedMs > 60_000) noteParts += "Paused ${fmtTime(x.pausedMs)}."
        if (x.shoe.isNotEmpty()) noteParts += "Shoes: ${x.shoe}."
        return JSONObject()
            .put("session_id", x.sessionId)
            .put("name", name.trim())
            .put("comment", comment.trim())
            .put("kind", x.kind)
            .put("day", x.day)
            .put("distance_mi", (x.miles * 100).roundToInt() / 100.0)
            .put("duration_s", (x.movingMs / 1000).toInt())
            .put("reps", JSONArray(x.reps))
            .put("rep_label", if (x.reps.isNotEmpty()) x.repLabel else "")
            .put("splits", JSONArray(x.splits))
            .put("pack_lb", if (x.kind == "ruck") x.packLb else JSONObject.NULL)
            .put("note", noteParts.joinToString(" "))
    }

    private fun publish() { _s.value = s }
}
