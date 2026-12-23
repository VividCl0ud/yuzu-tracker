package fyi.moriyuzu.tracker

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

val Pink = Color(0xFFFF5FA8)
val PinkSoft = Color(0xFF3A1A2C)
val Black = Color(0xFF0B0A0D)
val CardBg = Color(0xFF17141A)
val Muted = Color(0xFFB9A8B3)
val Good = Color(0xFF7CE0A0)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val voice = Hub.voice(this)
        Tracker.speak = { voice.say(it) }
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Pink, onPrimary = Black, background = Black, surface = CardBg,
                    onSurface = Color.White, onBackground = Color.White, secondary = Pink,
                )
            ) {
                Surface(Modifier.fillMaxSize(), color = Black) { Box(Modifier.fillMaxSize().safeDrawingPadding()) { App() } }
            }
        }
    }
}

@Composable
fun App() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val st by Tracker.state.collectAsState()
    var showSettings by remember { mutableStateOf(!prefs.ready) }
    var showHistory by remember { mutableStateOf(false) }
    when {
        showSettings -> SettingsScreen(prefs) { showSettings = false }
        st.active -> LiveScreen(st)
        st.finished -> SummaryScreen(st, prefs)
        showHistory -> HistoryScreen(prefs) { showHistory = false }
        else -> HomeScreen(prefs, { showSettings = true }, { showHistory = true })
    }
}

// ------------------------------------------------------------------ small pieces

@Composable
fun Box2(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .background(CardBg, RoundedCornerShape(22.dp))
            .border(1.dp, PinkSoft, RoundedCornerShape(22.dp))
            .padding(16.dp),
        content = content
    )
}

@Composable
fun Label(t: String) = Text(t.uppercase(), color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)

@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, color: Color = Pink, textColor: Color = Black, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.height(64.dp),
        shape = RoundedCornerShape(20.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = textColor)
    ) { Text(text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold) }
}

@Composable
fun Stat(value: String, label: String, modifier: Modifier = Modifier, big: Boolean = false) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = if (big) 64.sp else 34.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
        Label(label)
    }
}

/** The box under a workout's title. */
@Composable
fun CommentBox(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, { onChange(it.take(1000)) },
        label = { Text("Comment") }, placeholder = { Text("How was it?", color = Muted) },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        maxLines = 6, modifier = Modifier.fillMaxWidth().heightIn(min = 88.dp),
    )
}

fun nextMilestone(total: Double, list: JSONArray?): Int? {
    if (list == null) return null
    for (i in 0 until list.length()) if (list.optInt(i) > total) return list.optInt(i)
    return null
}

// ------------------------------------------------------------------ home

@Composable
fun HomeScreen(prefs: Prefs, openSettings: () -> Unit, openHistory: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<JSONObject?>(null) }
    var err by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(prefs.lastKind) }
    var pack by remember { mutableIntStateOf(prefs.packLb) }
    var pending by remember { mutableIntStateOf(Store.pending(ctx).size) }
    var startWithPlan by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        // send anything saved offline first, then load today
        withContext(Dispatchers.IO) {
            for (j in Store.pending(ctx)) {
                try { Api.appLog(prefs, j); Store.remove(ctx, j.getString("session_id")) } catch (e: Exception) { }
            }
        }
        pending = Store.pending(ctx).size
        try {
            state = withContext(Dispatchers.IO) { Api.appState(prefs) }
            err = ""
        } catch (e: Exception) { err = e.message ?: "Couldn't reach the dashboard" }
    }

    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            val plan = Plan.from(state?.optJSONObject("plan"))
            val shoe = if (kind == "walk") "" else shoeFor(state, kind)
            prefs.lastKind = kind; prefs.packLb = pack
            Tracker.start(kind, plan, startWithPlan, shoe, pack)
            TrackService.start(ctx)
        } else err = "Location permission is needed to record."
    }
    fun begin(withPlan: Boolean) {
        startWithPlan = withPlan
        perms.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS))
    }

    val plan = Plan.from(state?.optJSONObject("plan"))
    val rec = state?.optJSONObject("records")

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Yuzu Tracker", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = Pink, modifier = Modifier.weight(1f))
            TextButton(onClick = openHistory) { Text("History", color = Pink) }
            TextButton(onClick = openSettings) { Text("Settings", color = Muted) }
        }
        if (err.isNotEmpty()) Text(err, color = Pink)
        if (pending > 0) Text("$pending session(s) saved on the phone, waiting to send.", color = Muted)

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (k in listOf("run", "ruck", "walk")) {
                val on = kind == k
                Box(
                    Modifier.weight(1f).height(56.dp)
                        .background(if (on) Pink else CardBg, RoundedCornerShape(18.dp))
                        .clickable { kind = k },
                    contentAlignment = Alignment.Center
                ) { Text(k.uppercase(), color = if (on) Black else Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp) }
            }
        }

        if (kind == "run") {
            Box2 {
                Label("Today")
                if (plan == null) Text("Nothing planned today. A free run still counts.", color = Color.White)
                else {
                    Text(plan.title + (if (plan.done) "  ✓" else ""), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                    val meta = listOf(plan.startTime, plan.place).filter { it.isNotBlank() }.joinToString(" · ")
                    if (meta.isNotEmpty()) Text(meta, color = Muted)
                    if (plan.warmup.isNotEmpty()) { Spacer(Modifier.height(8.dp)); Label("Warm-up"); Text(plan.warmup, color = Color.White) }
                    if (plan.main.isNotEmpty()) { Spacer(Modifier.height(8.dp)); Label("Main set"); Text(plan.main, color = Color.White) }
                    if (plan.cooldown.isNotEmpty()) { Spacer(Modifier.height(8.dp)); Label("Cool-down"); Text(plan.cooldown, color = Color.White) }
                }
            }
        } else if (kind == "ruck") {
            Box2 {
                Label("Pack weight")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { if (pack > 0) pack -= 5 }) { Text("–5", fontSize = 22.sp, color = Pink) }
                    Text("$pack lb", fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                    TextButton(onClick = { pack += 5 }) { Text("+5", fontSize = 22.sp, color = Pink) }
                }
            }
        }

        if (kind == "walk") {
            Box2 {
                Label("Walk")
                Text("Walks stay on their own Walking tab. They don't count toward running or rucking miles, shoes or celebrations, and Yuzu doesn't see them. Good for testing.", color = Color.White)
            }
        }

        Box2 {
            Label("Shoes")
            Text(if (kind == "walk") "Walks don't add shoe miles" else shoeLine(state, kind), color = Color.White, fontWeight = FontWeight.Bold)
            if (rec != null) {
                Spacer(Modifier.height(8.dp)); Label("Records")
                val best = rec.optInt("best_mile_s")
                Text(
                    "Total %.1f mi (runs %.1f, rucks %.1f)".format(rec.optDouble("total_mi"), rec.optDouble("run_mi"), rec.optDouble("ruck_mi")) +
                        (if (best > 0) "\nBest mile ${fmtSec(best)}" else "") +
                        "\nLongest run %.2f mi · longest ruck %.2f mi".format(rec.optDouble("longest_run_mi"), rec.optDouble("longest_ruck_mi")),
                    color = Color.White
                )
                nextMilestone(rec.optDouble("total_mi"), state?.optJSONArray("milestones"))?.let {
                    Text("Next celebration: $it total miles (%.1f to go)".format(it - rec.optDouble("total_mi")), color = Pink)
                }
            }
        }

        SleepCard(prefs)

        if (kind == "run" && plan != null && !plan.done) {
            BigButton("START TODAY'S SESSION", Modifier.fillMaxWidth()) { begin(true) }
            OutlinedButton(onClick = { begin(false) }, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(18.dp)) {
                Text("Free run instead", color = Pink, fontWeight = FontWeight.Bold)
            }
        } else {
            BigButton("START " + kind.uppercase(), Modifier.fillMaxWidth()) { begin(false) }
        }
        BatteryHint()
        Spacer(Modifier.height(30.dp))
    }
}

fun shoeFor(state: JSONObject?, kind: String): String {
    val arr = state?.optJSONArray("shoes") ?: return if (kind == "ruck") "Rucking Boots" else "Quick Angels"
    for (i in 0 until arr.length()) {
        val s = arr.getJSONObject(i)
        if (s.optString("kind") == kind) return s.optString("name")
    }
    return ""
}

fun shoeLine(state: JSONObject?, kind: String): String {
    val arr = state?.optJSONArray("shoes") ?: return shoeFor(null, kind)
    for (i in 0 until arr.length()) {
        val s = arr.getJSONObject(i)
        if (s.optString("kind") == kind) return s.optString("name") + " · " + s.optDouble("miles") + " mi"
    }
    return "No shoes set"
}

/** Last night from the band, or the button that connects it. */
@Composable
fun SleepCard(prefs: Prefs) {
    val ctx = LocalContext.current
    var ready by remember { mutableStateOf<Boolean?>(null) }
    var background by remember { mutableStateOf(false) }
    var night by remember { mutableStateOf<Sleep.Night?>(null) }
    var msg by remember { mutableStateOf("") }
    var asked by remember { mutableStateOf(false) }
    var again by remember { mutableIntStateOf(0) }

    LaunchedEffect(again) {
        try {
            val g = withContext(Dispatchers.IO) { Sleep.granted(ctx) }
            ready = Sleep.SLEEP in g
            background = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND in g
            if (ready == true) {
                msg = "Checking..."
                if (background) Sleep.schedule(ctx)
                night = withContext(Dispatchers.IO) { Sleep.sync(ctx, prefs) }
                msg = if (night == null) "No sleep yet. Open Google Health so your band syncs, then tap Check again." else "Sent to the dashboard \u2713"
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            ready = ready ?: false
            msg = "Couldn't send your sleep: ${e.message}. It's still safe on the phone."
        }
    }
    val ask = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { got ->
        asked = true
        if (Sleep.SLEEP !in got) msg = "Sleep wasn't allowed. You can also turn it on in Health Connect, under App permissions, Yuzu Tracker."
        again++
    }

    Box2 {
        Label("Sleep")
        night?.let { Text(Sleep.line(it), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
        if (msg.isNotEmpty()) Text(msg, color = Muted)
        when {
            !Sleep.available(ctx) -> Text("Health Connect isn't available on this phone.", color = Muted)
            ready == false -> {
                Text("Let Yuzu see how you slept. It reads your band's sleep and heart numbers, nothing else.", color = Color.White)
                TextButton(onClick = { ask.launch(Sleep.PERMISSIONS) }) { Text("Connect sleep", color = Pink, fontWeight = FontWeight.Bold) }
            }
            ready == true -> Row {
                TextButton(onClick = { again++ }) { Text("Check again", color = Pink) }
                if (!background && !asked) TextButton(onClick = { ask.launch(Sleep.PERMISSIONS) }) { Text("Allow in the background", color = Pink) }
            }
        }
    }
}

@Composable
fun BatteryHint() {
    val ctx = LocalContext.current
    val pm = ctx.getSystemService(PowerManager::class.java)
    if (!pm.isIgnoringBatteryOptimizations(ctx.packageName)) {
        TextButton(onClick = {
            ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName)))
        }) { Text("Tap once: let the app run with the screen off (battery: unrestricted)", color = Muted, textAlign = TextAlign.Center) }
    }
}

// ------------------------------------------------------------------ live

@Composable
fun LiveScreen(st: Snap) {
    var confirmFinish by remember { mutableStateOf(false) }
    val title = when {
        st.stage != Stage.FREE -> st.stage.label
        st.kind == "ruck" -> "RUCK · ${st.packLb} LB"
        st.kind == "walk" -> "WALK"
        else -> "RUN"
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Pink, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, modifier = Modifier.weight(1f))
            if (st.locked && st.gpsAgeMs in 0..10_000) Text("GPS ±${st.gpsAcc.toInt()} m", color = Good, fontSize = 13.sp)
        }
        yuzuGpsLine(st)?.let { msg ->
            Box2 { Text(msg, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
        }
        if (st.paused) Text("PAUSED", color = Pink, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)

        // the current mile only; for the first few steps of a new mile, the mile he just finished stays up
        val pace = st.milePaceS
        val part = if (st.hasStages) " · " + st.stage.label else ""
        when {
            pace != null -> Stat(fmtSec(pace), "avg pace · mile ${st.mileNo}$part", big = true)
            st.lastMileS > 0 -> Stat(fmtSec(st.lastMileS), "mile ${st.mileNo - 1} done$part", big = true)
            else -> Stat("--:--", "avg pace · starts after a few steps", big = true)
        }
        Row(Modifier.fillMaxWidth()) {
            Stat(fmtTime(st.movingMs), "time", Modifier.weight(1f))
            Stat("%.2f".format(st.miles), "miles", Modifier.weight(1f))
        }

        if (st.stage == Stage.MAIN && st.repPhase != RepPhase.NONE) RepBox(st)

        if (st.splits.isNotEmpty()) {
            Box2 {
                Label("Mile splits")
                Text(st.splits.mapIndexed { i, s -> "${i + 1}: ${fmtSec(s)}" }.joinToString("   "), color = Color.White)
            }
        }
        st.plan?.let { p ->
            val text = when (st.stage) { Stage.WARMUP -> p.warmup; Stage.MAIN -> p.main; Stage.COOLDOWN -> p.cooldown; else -> "" }
            if (text.isNotEmpty()) Box2 { Label(st.stage.label); Text(text, color = Color.White) }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (st.paused) BigButton("RESUME", Modifier.weight(1f)) { Tracker.resume() }
            else BigButton("PAUSE", Modifier.weight(1f), color = CardBg, textColor = Color.White) { Tracker.pause() }
            if (st.hasStages && st.stage != Stage.COOLDOWN) BigButton("NEXT", Modifier.weight(1f)) { Tracker.next() }
        }
        OutlinedButton(onClick = { confirmFinish = true }, modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(18.dp)) {
            Text("FINISH", color = Pink, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
        }
        Spacer(Modifier.height(30.dp))
    }
    if (confirmFinish) {
        AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text("Finish?") },
            text = { Text("%.2f mi in %s".format(st.miles, fmtTime(st.movingMs))) },
            confirmButton = { TextButton(onClick = { confirmFinish = false; Tracker.finish() }) { Text("Finish", color = Pink) } },
            dismissButton = { TextButton(onClick = { confirmFinish = false }) { Text("Keep going") } },
        )
    }
}

@Composable
fun RepBox(st: Snap) {
    Box2 {
        when (st.repPhase) {
            RepPhase.READY -> {
                Text("${st.repCount} × ${st.repLabel}" + (st.plan?.targetS?.takeIf { it > 0 }?.let { " at ${fmtSec(it)}" } ?: ""), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                BigButton("GO · REP 1", Modifier.fillMaxWidth()) { Tracker.go() }
            }
            RepPhase.REP -> {
                Label("Rep ${st.repIdx} of ${st.repCount}")
                Text(fmtTime(st.repMs), fontSize = 52.sp, fontWeight = FontWeight.ExtraBold, color = Pink)
                LinearProgressIndicator(
                    progress = { (st.repDistM / st.repTargetM).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(10.dp), color = Pink, trackColor = PinkSoft,
                )
                Text("%.0f of %.0f m".format(st.repDistM, st.repTargetM), color = Muted)
            }
            RepPhase.REST -> {
                Label("Rest · rep ${st.repIdx + 1} of ${st.repCount} next")
                Text(fmtTime(st.restLeftMs + 999), fontSize = 52.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                TextButton(onClick = { Tracker.go() }) { Text("Go now", color = Pink) }
            }
            RepPhase.DONE -> Text("Main set done! Tap NEXT for the cool-down.", color = Good, fontWeight = FontWeight.Bold)
            else -> {}
        }
        if (st.reps.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            val target = st.plan?.targetS ?: 0
            Text(
                st.reps.mapIndexed { i, r -> "${i + 1}: ${fmtSec(r)}" + (if (target > 0 && r > target) " +" + (r - target) else "") }.joinToString("   "),
                color = Color.White
            )
        }
    }
}

// ------------------------------------------------------------------ summary

@Composable
fun SummaryScreen(st: Snap, prefs: Prefs) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<JSONObject?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(Tracker.defaultName()) }
    var comment by remember { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(st.kind.replaceFirstChar { it.uppercase() } + " done!", fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = Pink)
        Row(Modifier.fillMaxWidth()) {
            Stat("%.2f".format(st.miles), "miles", Modifier.weight(1f))
            Stat(fmtTime(st.movingMs), "time", Modifier.weight(1f))
            Stat(st.avgPaceS?.let { fmtSec(it) } ?: "--", "avg /mi", Modifier.weight(1f))
        }
        if (st.splits.isNotEmpty()) Box2 { Label("Mile splits"); Text(st.splits.mapIndexed { i, s -> "${i + 1}: ${fmtSec(s)}" }.joinToString("   "), color = Color.White) }
        if (st.reps.isNotEmpty()) Box2 { Label("Reps · ${st.repLabel}"); Text(st.reps.mapIndexed { i, s -> "${i + 1}: ${fmtSec(s)}" }.joinToString("   "), color = Color.White) }

        val r = result
        if (r == null) {
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(80) },
                label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            CommentBox(comment) { comment = it }
            if (status.isNotEmpty()) Text(status, color = Muted)
            BigButton(if (busy) "SAVING…" else "SAVE", Modifier.fillMaxWidth()) {
                if (busy) return@BigButton
                busy = true
                Tracker.name = name
                Tracker.comment = comment
                val j = Tracker.toJson()
                Store.save(ctx, j)
                scope.launch {
                    try {
                        val res = withContext(Dispatchers.IO) { Api.appLog(prefs, j) }
                        Store.remove(ctx, j.getString("session_id"))
                        result = res
                        val cel = res.optJSONArray("celebrations")
                        if (cel != null) for (i in 0 until cel.length()) {
                            Hub.voice(ctx).say("Yay! " + cel.getJSONObject(i).optString("text"))
                        }
                    } catch (e: Exception) {
                        status = "Saved on the phone. It sends by itself next time the app opens with signal. (${e.message})"
                        result = JSONObject().put("offline", true)
                    }
                    busy = false
                }
            }
            TextButton(onClick = { confirmDiscard = true }) { Text("Discard", color = Muted) }
        } else {
            if (r.optBoolean("offline")) Text(status, color = Muted)
            else {
                Text("Saved to the dashboard ✓", color = Good, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                r.optJSONObject("check")?.let { c ->
                    val t = c.optString("text")
                    if (t.isNotEmpty()) Box2 { Label("Target check"); Text(t, color = Color.White) }
                }
                val cel = r.optJSONArray("celebrations")
                if (cel != null && cel.length() > 0) Box2 {
                    Label("Yuzu is celebrating")
                    for (i in 0 until cel.length()) Text("★ " + cel.getJSONObject(i).optString("text"), color = Pink, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }
                if (st.kind != "walk") Text("Now tell Yuzu how hard it felt and about any pain. She'll add it.", color = Muted)
                else Text("It's on the Walking tab. Delete it there if it was just a test.", color = Muted)
            }
            BigButton("DONE", Modifier.fillMaxWidth()) { Tracker.reset() }
        }
        Spacer(Modifier.height(30.dp))
    }
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Throw this one away?") },
            text = { Text("It won't be saved anywhere.") },
            confirmButton = { TextButton(onClick = { confirmDiscard = false; Tracker.reset() }) { Text("Discard", color = Pink) } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep it") } },
        )
    }
}

// ------------------------------------------------------------------ settings

@Composable
fun SettingsScreen(prefs: Prefs, close: () -> Unit) {
    var dUrl by remember { mutableStateOf(prefs.dashboardUrl) }
    var dKey by remember { mutableStateOf(prefs.dashboardKey) }
    var voiceOn by remember { mutableStateOf(prefs.voiceOn) }
    var yuzu by remember { mutableStateOf(prefs.yuzuVoice) }
    var vUrl by remember { mutableStateOf(prefs.voiceUrl) }
    var vKey by remember { mutableStateOf(prefs.voiceKey) }
    var vId by remember { mutableStateOf(prefs.voiceId) }
    var vModel by remember { mutableStateOf(prefs.voiceModel) }
    val ctx = LocalContext.current

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Settings", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = Pink)
        Box2 {
            Label("Dashboard")
            OutlinedTextField(dUrl, { dUrl = it }, label = { Text("Dashboard address") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(dKey, { dKey = it }, label = { Text("Dashboard key (same as Yuzu's tools)") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        }
        Box2 {
            Label("Voice")
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Voice updates", color = Color.White, modifier = Modifier.weight(1f)); Switch(voiceOn, { voiceOn = it }) }
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Yuzu's voice (phone voice if off or no signal)", color = Color.White, modifier = Modifier.weight(1f)); Switch(yuzu, { yuzu = it }) }
            OutlinedTextField(vUrl, { vUrl = it }, label = { Text("Voice relay address") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(vKey, { vKey = it }, label = { Text("Voice key (VOICE_KEY)") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(vId, { vId = it }, label = { Text("Voice ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Label("Voice model")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((id, name) in listOf("drama-3" to "Drama 3", "s3-pro" to "S3 Pro", "s2.1-pro" to "S2.1 Pro")) {
                    val on = vModel == id
                    Box(
                        Modifier.weight(1f).height(46.dp)
                            .background(if (on) Pink else Black, RoundedCornerShape(14.dp))
                            .border(1.dp, PinkSoft, RoundedCornerShape(14.dp))
                            .clickable { vModel = id },
                        contentAlignment = Alignment.Center
                    ) { Text(name, color = if (on) Black else Color.White, fontWeight = FontWeight.Bold) }
                }
            }
            Text("Drama 3 is the most expressive and costs about 3× more per line. S3 Pro is cheaper.", color = Muted, fontSize = 13.sp)
            TextButton(onClick = {
                prefs.voiceOn = true; prefs.yuzuVoice = yuzu; prefs.voiceUrl = vUrl; prefs.voiceKey = vKey; prefs.voiceId = vId; prefs.voiceModel = vModel
                Hub.voice(ctx).say("Hi! It's Yuzu. I'll read your splits.")
            }) { Text("Test voice", color = Pink) }
        }
        BigButton("SAVE", Modifier.fillMaxWidth()) {
            prefs.dashboardUrl = dUrl; prefs.dashboardKey = dKey; prefs.voiceOn = voiceOn; prefs.yuzuVoice = yuzu
            prefs.voiceUrl = vUrl; prefs.voiceKey = vKey; prefs.voiceId = vId; prefs.voiceModel = vModel
            close()
        }
        if (!prefs.ready) Text("The dashboard key is the DASHBOARD_KEY from the Running Coach tool's settings in Open WebUI.", color = Muted)
        Spacer(Modifier.height(30.dp))
    }
}

// ------------------------------------------------------------------ Yuzu's GPS lines

/** What Yuzu says about GPS while it isn't simply working. Null when all is well. */
fun yuzuGpsLine(st: Snap): String? = when {
    st.locationOff -> "Your phone's location is off, silly. Switch it on so I can find you!"
    !st.locked && st.waitMs >= 60_000 -> "Still can't find the sky. Are you indoors? Pop outside for me! The clock hasn't started, so no time is wasted."
    !st.locked && st.roughAcc > 0 -> "I can roughly see you (about ${st.roughAcc.toInt()} m), just waiting for proper GPS. The clock starts once I've got you."
    !st.locked -> "Looking for you... the clock starts once I find the sky."
    st.gpsAgeMs > 10_000 -> "Lost you for a sec... keep going, I'm looking!"
    else -> null
}

// ------------------------------------------------------------------ history

fun parseDuration(t: String): Int? {
    val p = t.trim().split(":").map { it.trim().toIntOrNull() ?: return null }
    return when (p.size) {
        1 -> p[0] * 60
        2 -> p[0] * 60 + p[1]
        3 -> p[0] * 3600 + p[1] * 60 + p[2]
        else -> null
    }
}

fun kindLabel(k: String) = when (k) { "ruck" -> "Ruck"; "walk" -> "Walk"; else -> "Run" }

@Composable
fun HistoryScreen(prefs: Prefs, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var err by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var open by remember { mutableStateOf<JSONObject?>(null) }
    var filter by remember { mutableStateOf("all") }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(reload) {
        loading = true
        try {
            val j = withContext(Dispatchers.IO) { Api.appHistory(prefs) }
            val arr = j.optJSONArray("items") ?: JSONArray()
            items = (0 until arr.length()).map { arr.getJSONObject(it) }
            err = ""
        } catch (e: Exception) { err = e.message ?: "Couldn't load the history" }
        loading = false
    }

    val sel = open
    if (sel != null) {
        EditScreen(prefs, sel, close = { open = null }, changed = { open = null; reload++ })
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("History", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = Pink, modifier = Modifier.weight(1f))
            TextButton(onClick = close) { Text("Back", color = Muted) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((k, label) in listOf("all" to "All", "run" to "Runs", "ruck" to "Rucks", "walk" to "Walks")) {
                val on = filter == k
                Box(
                    Modifier.weight(1f).height(42.dp)
                        .background(if (on) Pink else CardBg, RoundedCornerShape(14.dp))
                        .clickable { filter = k },
                    contentAlignment = Alignment.Center
                ) { Text(label, color = if (on) Black else Color.White, fontWeight = FontWeight.Bold) }
            }
        }
        if (loading) Text("Loading...", color = Muted)
        if (err.isNotEmpty()) Text(err, color = Pink)
        val shown = items.filter { filter == "all" || it.optString("kind") == filter }
        if (!loading && shown.isEmpty() && err.isEmpty()) Text("Nothing here yet.", color = Muted)
        for (it in shown) {
            val mi = it.optDouble("distance_mi", 0.0)
            val sec = it.optInt("duration_s", 0)
            val pace = if (mi > 0 && sec > 0) fmtSec((sec / mi).toInt()) + "/mi" else ""
            val title = it.optString("name").ifBlank { kindLabel(it.optString("kind")) }
            Column(
                Modifier.fillMaxWidth()
                    .background(CardBg, RoundedCornerShape(18.dp))
                    .border(1.dp, PinkSoft, RoundedCornerShape(18.dp))
                    .clickable { open = it }
                    .padding(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                    Text(kindLabel(it.optString("kind")).uppercase(), color = Pink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                if (it.optString("comment").isNotBlank())
                    Text(it.optString("comment"), color = Color.White, fontSize = 15.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(
                    listOf(it.optString("day"), "%.2f mi".format(mi), if (sec > 0) fmtSec(sec) else "", pace).filter { s -> s.isNotEmpty() }.joinToString(" · "),
                    color = Muted
                )
                if (it.optString("kind") == "run" && it.isNull("effort")) Text("Needs effort and pain from Yuzu", color = Pink, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(30.dp))
    }
}

@Composable
fun EditScreen(prefs: Prefs, item: JSONObject, close: () -> Unit, changed: () -> Unit) {
    val scope = rememberCoroutineScope()
    val kind = item.optString("kind")
    var name by remember { mutableStateOf(item.optString("name")) }
    var comment by remember { mutableStateOf(item.optString("comment")) }
    var miles by remember { mutableStateOf(if (item.isNull("distance_mi")) "" else item.optDouble("distance_mi").toString()) }
    var time by remember { mutableStateOf(if (item.optInt("duration_s") > 0) fmtSec(item.optInt("duration_s")) else "") }
    var note by remember { mutableStateOf(item.optString("note")) }
    var pack by remember { mutableStateOf(if (item.isNull("pack_lb")) "" else item.optDouble("pack_lb").let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }) }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun send(change: JSONObject) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { Api.appEdit(prefs, change.put("kind", kind).put("id", item.optInt("id"))) }
                changed()
            } catch (e: Exception) { msg = e.message ?: "That didn't work" }
            busy = false
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(kindLabel(kind) + " · " + item.optString("day"), fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Pink, modifier = Modifier.weight(1f))
            TextButton(onClick = close) { Text("Back", color = Muted) }
        }

        OutlinedTextField(name, { name = it.take(80) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        CommentBox(comment) { comment = it }

        Box2 {
            Label("Details")
            val lines = mutableListOf<String>()
            if (item.optString("place").isNotBlank()) lines += "Place: " + item.optString("place")
            if (!item.isNull("effort")) lines += "Effort: " + item.optInt("effort") + "/10"
            if (item.optInt("pain") > 0) lines += "Pain: " + item.optInt("pain") + "/10" + item.optString("pain_where").let { if (it.isNotBlank()) " ($it)" else "" }
            item.optJSONArray("reps")?.let { r -> if (r.length() > 0) lines += item.optString("rep_label").ifBlank { "Reps" } + ": " + (0 until r.length()).joinToString(", ") { fmtSec(r.optInt(it)) } }
            item.optJSONArray("splits")?.let { r -> if (r.length() > 0) lines += "Mile splits: " + (0 until r.length()).joinToString(", ") { fmtSec(r.optInt(it)) } }
            if (item.optString("check_text").isNotBlank()) lines += item.optString("check_text")
            if (kind == "run" && item.isNull("effort")) lines += "Effort and pain come from Yuzu: tell her in chat."
            Text(if (lines.isEmpty()) "Nothing else recorded." else lines.joinToString("\n"), color = Color.White)
        }

        OutlinedTextField(miles, { miles = it }, label = { Text("Miles") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(time, { time = it }, label = { Text("Time (mm:ss or h:mm:ss)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (kind == "ruck") OutlinedTextField(pack, { pack = it }, label = { Text("Pack (lb)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(note, { note = it }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp))
        if (msg.isNotEmpty()) Text(msg, color = Pink)

        BigButton(if (busy) "SAVING..." else "SAVE CHANGES", Modifier.fillMaxWidth()) {
            val c = JSONObject().put("name", name).put("comment", comment)
            val mi = miles.trim().toDoubleOrNull()
            if (miles.isNotBlank() && mi == null) { msg = "Miles must be a number, like 3.1"; return@BigButton }
            if (mi != null) c.put("distance_mi", mi)
            if (time.isNotBlank()) {
                val s = parseDuration(time) ?: run { msg = "Time must look like 25:30 or 1:02:10"; return@BigButton }
                c.put("duration_s", s)
            }
            c.put("note", note)
            if (kind == "ruck" && pack.isNotBlank()) {
                val p = pack.trim().toDoubleOrNull() ?: run { msg = "Pack must be a number"; return@BigButton }
                c.put("pack_lb", p)
            }
            send(c)
        }
        OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(18.dp)) {
            Text("DELETE", color = Pink, fontWeight = FontWeight.ExtraBold)
        }
        Spacer(Modifier.height(30.dp))
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this ${kindLabel(kind).lowercase()}?") },
            text = { Text("It disappears from the app, the dashboard and Yuzu.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; send(JSONObject().put("delete", true)) }) { Text("Delete", color = Pink) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Keep it") } },
        )
    }
}
