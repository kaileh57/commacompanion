package app.comma.drives

import app.comma.core.*
import app.comma.ui.*
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToLong

internal fun Totals.label(metric: Boolean): String {
    val numbers = NumberFormat.getIntegerInstance()
    val scale = if (metric) 1000.0 else 1609.344
    val units = if (metric) "km" else "mi"
    val length = numbers.format((meters / scale).roundToLong())
    val count = if (drives == 1) "1 drive" else "${numbers.format(drives)} drives"
    val time = if (seconds < 3600) duration(seconds.toInt())
        else "${numbers.format(seconds / 3600)} hr"
    return "$length $units · $count · $time"
}

internal val Drive.hours get() = "${date(timestamp, "h:mm\u202fa")} to ${date(ended, "h:mm\u202fa")}"
internal val Drive.header get() = "${date(timestamp)} – ${date(ended, "h:mm a")}"
internal fun Long.playbackTime(): String {
    val seconds = this / 1000
    return String.format(Locale.getDefault(), "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
}

/** Picker values are calendar days. Convert both edges in local time, including short/long DST days. */
internal data class DateFilter(val from: Long? = null, val to: Long? = null, val preserved: Boolean = false) {
    val active get() = from != null || to != null || preserved
    fun apply(history: List<Drive>, today: Long): List<Drive> {
        val filtered = if (preserved) history.filter(Drive::preserve) else history
        if (from == null && to == null) return filtered
        val zone = ZoneId.systemDefault()
        fun start(day: Long) = LocalDate.ofEpochDay(day).atStartOfDay(zone).toInstant().toEpochMilli()
        return filtered.within(start(maxOf(today - 364, from ?: Long.MIN_VALUE)), start(minOf(today, to ?: today) + 1) - 1)
    }
}
