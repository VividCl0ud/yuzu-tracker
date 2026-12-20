package fyi.moriyuzu.tracker

import android.content.Context
import org.json.JSONObject
import java.io.File

/** Finished sessions wait here until the dashboard has them, so a run is never lost to bad signal. */
object Store {
    private fun dir(ctx: Context) = File(ctx.filesDir, "pending").apply { mkdirs() }

    fun save(ctx: Context, j: JSONObject) {
        File(dir(ctx), j.getString("session_id") + ".json").writeText(j.toString())
    }

    fun pending(ctx: Context): List<JSONObject> =
        dir(ctx).listFiles { f -> f.name.endsWith(".json") }?.sortedBy { it.lastModified() }?.mapNotNull {
            try { JSONObject(it.readText()) } catch (e: Exception) { null }
        } ?: emptyList()

    fun remove(ctx: Context, id: String) {
        File(dir(ctx), "$id.json").delete()
    }
}

object Hub {
    private var v: Voice? = null
    fun voice(ctx: Context): Voice = v ?: Voice(ctx.applicationContext).also { v = it }
}
