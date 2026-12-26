package li.gkd.app.apkhandoff

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

object ApkHandoffPolicy {
    private val safeFileName = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,119}\\.apk")
    private val displayedDate = DateTimeFormatter.ofPattern("MMM d HH:mm", Locale.US)
    private val displayedDateText = Regex("[A-Za-z]{3} [0-9]{1,2} [0-9]{2}:[0-9]{2}")

    data class Row(val fileName: String, val displayedTime: String)
    data class Listing(val rows: List<Row>, val atTop: Boolean, val hasMore: Boolean)

    fun isApkName(name: String): Boolean = safeFileName.matches(name) && ".." !in name

    /** An older visible row in verified descending order bounds every unseen row. */
    private fun freshRows(
        list: Listing,
        since: LocalDateTime,
        now: LocalDateTime,
    ): List<Row>? {
        if (!list.atTop) return null
        val start = since.withSecond(0).withNano(0)
        val end = now.withSecond(0).withNano(0)
        if (end < start) return null
        val times = list.rows.map { row -> parseTime(row.displayedTime, end) }
        // Old rows can use a different Samsung date format. Never guess that a missing time is old.
        if (times.any { it == null }) return null
        val known = times.filterNotNull()
        if (known.zipWithNext().any { (first, next) -> next > first } || known.any { it > end }) return null
        if (list.hasMore && known.none { it < start }) return null
        return list.rows.zip(known).filter { (_, time) -> time >= start }.map { (row, _) -> row }
    }

    fun mayDownload(name: String, list: Listing, since: LocalDateTime, now: LocalDateTime): Boolean =
        isApkName(name) &&
            list.rows.none { it.fileName == name } &&
            freshRows(list, since, now) != null

    fun findNewRow(
        name: String,
        list: Listing,
        since: LocalDateTime,
        now: LocalDateTime,
    ): Int? {
        if (!isApkName(name)) return null
        val fresh = freshRows(list, since, now) ?: return null
        if (fresh.count { it.fileName == name } != 1 || list.rows.count { it.fileName == name } != 1) return null
        return list.rows.indexOfFirst { it.fileName == name }
    }

    private fun parseTime(text: String, now: LocalDateTime): LocalDateTime? {
        val clean = text.replace("\u200e", "").replace("\u200f", "").trim().replace(Regex(" +"), " ")
        if (!displayedDateText.matches(clean)) return null
        return try {
            val parse = displayedDate.parse(clean)
            val month = java.time.Month.from(parse)
            val day = parse.get(java.time.temporal.ChronoField.DAY_OF_MONTH)
            val time = java.time.LocalTime.from(parse)
            val year = if (now.monthValue == 1 && month == java.time.Month.DECEMBER) now.year - 1 else now.year
            LocalDateTime.of(java.time.LocalDate.of(year, month, day), time)
        } catch (_: java.time.DateTimeException) {
            null
        }
    }
}
