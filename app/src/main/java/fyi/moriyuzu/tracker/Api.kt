package fyi.moriyuzu.tracker

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Talks to the dashboard Worker's POST /run (same door the Yuzu tools use). Call from a background thread. */
object Api {
    class ApiError(msg: String) : Exception(msg)

    private fun post(url: String, key: String, body: JSONObject, timeoutMs: Int = 20000): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Authorization", "Bearer $key")
            c.setRequestProperty("User-Agent", "YuzuTracker/1")
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else (c.errorStream ?: c.inputStream)
            val text = stream.bufferedReader().use { it.readText() }
            val j = try { JSONObject(text) } catch (e: Exception) { throw ApiError("Unexpected reply (HTTP $code)") }
            if (code == 401) throw ApiError("Wrong dashboard key")
            if (!j.optBoolean("ok", false)) throw ApiError(j.optString("error", "HTTP $code"))
            return j
        } finally {
            c.disconnect()
        }
    }

    fun appState(p: Prefs): JSONObject =
        post(p.dashboardUrl + "/run", p.dashboardKey, JSONObject().put("action", "app_state"))

    fun appLog(p: Prefs, session: JSONObject): JSONObject =
        post(p.dashboardUrl + "/run", p.dashboardKey, JSONObject(session.toString()).put("action", "app_log"), 30000)

    fun appHistory(p: Prefs): JSONObject =
        post(p.dashboardUrl + "/run", p.dashboardKey, JSONObject().put("action", "app_history"))

    fun appEdit(p: Prefs, change: JSONObject): JSONObject =
        post(p.dashboardUrl + "/run", p.dashboardKey, JSONObject(change.toString()).put("action", "app_edit"))

    /** Sends nights of sleep. Sending the same night twice just replaces it. */
    fun appSleep(p: Prefs, nights: JSONArray): JSONObject =
        post(p.dashboardUrl + "/run", p.dashboardKey, JSONObject().put("action", "app_sleep").put("nights", nights), 30000)

    /** Asks the yuzu-voice Worker for an MP3 of Yuzu saying [text]. Returns the file, or throws. */
    fun yuzuSpeech(p: Prefs, text: String, out: File): File {
        val c = URL(p.voiceUrl + "/v1/audio/speech").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 8000
            c.readTimeout = 15000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Authorization", "Bearer ${p.voiceKey}")
            val body = JSONObject()
                .put("model", p.voiceModel)
                .put("voice", p.voiceId)
                .put("input", text)
                .put("response_format", "mp3")
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            if (c.responseCode !in 200..299) throw ApiError("voice HTTP ${c.responseCode}")
            c.inputStream.use { inp -> out.outputStream().use { inp.copyTo(it) } }
            if (out.length() < 200) throw ApiError("voice too short")
            return out
        } finally {
            c.disconnect()
        }
    }
}

fun JSONArray.toIntList(): List<Int> = (0 until length()).map { optInt(it) }
