package fyi.moriyuzu.tracker

import org.json.JSONObject

/** Today's session from the dashboard, split into the three parts the app walks through. */
data class Plan(
    val day: String,
    val kind: String,
    val title: String,
    val startTime: String,
    val place: String,
    val warmup: String,
    val main: String,
    val cooldown: String,
    val status: String,
    val reps: Int,
    val repLabel: String,
    val repMeters: Double,
    val targetS: Int,
    val restS: Int,
) {
    val isIntervals: Boolean get() = reps > 0 && repMeters > 0
    val done: Boolean get() = status != "planned"

    companion object {
        fun from(j: JSONObject?): Plan? {
            if (j == null) return null
            val detail = j.optString("detail", "")
            val (w, m, c) = split(detail)
            val t = j.optJSONObject("target") ?: JSONObject()
            val label = t.optString("rep_label", "")
            return Plan(
                day = j.optString("day"),
                kind = j.optString("kind"),
                title = j.optString("title"),
                startTime = j.optString("start_time"),
                place = j.optString("place"),
                warmup = w, main = m, cooldown = c,
                status = j.optString("status", "planned"),
                reps = t.optInt("reps", 0),
                repLabel = label,
                repMeters = meters(label),
                targetS = t.optInt("target_s", 0),
                restS = rest(detail),
            )
        }

        /** "800 m" -> 800, "1 mi" -> 1609.344, "1 km" -> 1000. */
        fun meters(label: String): Double {
            val m = Regex("""([\d.]+)\s*(m|mi|km|mile|miles)\b""", RegexOption.IGNORE_CASE).find(label) ?: return 0.0
            val n = m.groupValues[1].toDoubleOrNull() ?: return 0.0
            return when (m.groupValues[2].lowercase()) {
                "m" -> n
                "km" -> n * 1000
                else -> n * 1609.344
            }
        }

        /** Rest between reps from text like "with 90 s walks" or "with 2 min walks". Default 90 s. */
        fun rest(detail: String): Int {
            Regex("""with\s+(\d+)\s*s\b""", RegexOption.IGNORE_CASE).find(detail)?.let { return it.groupValues[1].toInt() }
            Regex("""with\s+(\d+)\s*min""", RegexOption.IGNORE_CASE).find(detail)?.let { return it.groupValues[1].toInt() * 60 }
            return 90
        }

        fun split(detail: String): Triple<String, String, String> {
            val iw = detail.indexOf("Warm-up:")
            val ic = detail.indexOf("Cool-down:")
            var im = detail.indexOf("Main set:")
            if (im < 0 && iw >= 0) {
                val r = Regex("""\.\s+(Run \d)""").find(detail, iw)
                if (r != null && (ic < 0 || r.range.first < ic)) im = r.groups[1]!!.range.first
            }
            if (iw < 0 && im < 0 && ic < 0) return Triple("", detail.trim(), "")
            fun cut(a: Int, b: Int) = if (a < 0) "" else detail.substring(a, if (b > a) b else detail.length).trim()
            val warm = if (iw >= 0) cut(iw + 8, listOf(im, ic).filter { it > iw }.minOrNull() ?: -1) else ""
            val main = if (im >= 0) cut(if (detail.startsWith("Main set:", im)) im + 9 else im, if (ic > im) ic else -1) else ""
            val cool = if (ic >= 0) cut(ic + 10, -1) else ""
            return Triple(warm, main, cool)
        }
    }
}
