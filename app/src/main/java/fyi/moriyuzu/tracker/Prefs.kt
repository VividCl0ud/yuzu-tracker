package fyi.moriyuzu.tracker

import android.content.Context
import android.content.SharedPreferences

/** App settings, filled in once on the Settings screen. Keys never leave the phone except to Mori's own Workers. */
class Prefs(context: Context) {
    private val p: SharedPreferences = context.getSharedPreferences("yuzu", Context.MODE_PRIVATE)

    var dashboardUrl: String
        get() = p.getString("dashboard_url", DEFAULT_DASHBOARD) ?: DEFAULT_DASHBOARD
        set(v) = p.edit().putString("dashboard_url", v.trim().trimEnd('/')).apply()
    var dashboardKey: String
        get() = p.getString("dashboard_key", "") ?: ""
        set(v) = p.edit().putString("dashboard_key", v.trim()).apply()
    var voiceOn: Boolean
        get() = p.getBoolean("voice_on", true)
        set(v) = p.edit().putBoolean("voice_on", v).apply()
    var yuzuVoice: Boolean
        get() = p.getBoolean("yuzu_voice", true)
        set(v) = p.edit().putBoolean("yuzu_voice", v).apply()
    var voiceUrl: String
        get() = p.getString("voice_url", DEFAULT_VOICE_URL) ?: DEFAULT_VOICE_URL
        set(v) = p.edit().putString("voice_url", v.trim().trimEnd('/')).apply()
    var voiceKey: String
        get() = p.getString("voice_key", "") ?: ""
        set(v) = p.edit().putString("voice_key", v.trim()).apply()
    var voiceId: String
        get() = p.getString("voice_id", DEFAULT_VOICE_ID) ?: DEFAULT_VOICE_ID
        set(v) = p.edit().putString("voice_id", v.trim()).apply()
    var voiceModel: String
        get() = p.getString("voice_model", "s3-pro") ?: "s3-pro"
        set(v) = p.edit().putString("voice_model", v.trim()).apply()
    var packLb: Int
        get() = p.getInt("pack_lb", 40)
        set(v) = p.edit().putInt("pack_lb", v).apply()
    var lastKind: String
        get() = p.getString("last_kind", "run") ?: "run"
        set(v) = p.edit().putString("last_kind", v).apply()
    /** False until the first sleep reached the dashboard, so the first send covers about a month. */
    var sleepSentOnce: Boolean
        get() = p.getBoolean("sleep_sent_once", false)
        set(v) = p.edit().putBoolean("sleep_sent_once", v).apply()

    val ready: Boolean get() = dashboardUrl.startsWith("https://") && dashboardKey.length >= 32

    companion object {
        const val DEFAULT_DASHBOARD = "https://yuzu-pullups.anthonyrodallegas420.workers.dev"
        const val DEFAULT_VOICE_URL = "https://yuzu-voice.anthonyrodallegas420.workers.dev"
        const val DEFAULT_VOICE_ID = "13d95c67350c43e1980a76a475dd2a5c"
    }
}
