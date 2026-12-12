package site.learnfastacademy.app.core.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Server timestamps are "yyyy-MM-dd HH:mm:ss" in Asia/Karachi (PKT) or ISO-8601. */
object Dates {
    private val pkt = TimeZone.getTimeZone("Asia/Karachi")
    private fun fmt(p: String) = SimpleDateFormat(p, Locale.US).apply { timeZone = pkt }

    fun parse(s: String?): Date? {
        if (s.isNullOrBlank()) return null
        val patterns = listOf("yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd")
        for (p in patterns) runCatching { return fmt(p).parse(s) }
        return null
    }

    fun pretty(s: String?): String = parse(s)?.let { SimpleDateFormat("d MMM yyyy, h:mm a", Locale.getDefault()).format(it) } ?: (s ?: "—")
    fun day(s: String?): String = parse(s)?.let { SimpleDateFormat("d MMM", Locale.getDefault()).format(it) } ?: (s ?: "—")
    fun toServer(d: Date): String = fmt("yyyy-MM-dd HH:mm:ss").format(d)
    fun today(): String = fmt("yyyy-MM-dd").format(Date())
    fun isPast(s: String?): Boolean = parse(s)?.before(Date()) == true

    fun relativeDue(s: String?): String {
        val d = parse(s) ?: return "—"
        val diff = d.time - System.currentTimeMillis()
        val h = diff / 3_600_000
        return when {
            diff < 0 -> "Overdue · ${pretty(s)}"
            h < 1 -> "Due in ${diff / 60_000} min"
            h < 24 -> "Due in $h h"
            h < 48 -> "Due tomorrow"
            else -> "Due ${pretty(s)}"
        }
    }

    fun duration(sec: Int): String = if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, sec / 60 % 60, sec % 60) else "%d:%02d".format(sec / 60, sec % 60)
}
