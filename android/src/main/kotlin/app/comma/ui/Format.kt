package app.comma.ui

import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

fun distance(meters: Int, metric: Boolean, precise: Boolean = false): String {
    if (!precise && meters < if (metric) 1000 else 250) {
        return if (metric) "${(meters / 5f).roundToInt() * 5} m"
            else "${(meters * .328084).roundToInt() * 10} ft"
    }
    val n = meters / if (metric) 1000.0 else 1609.344
    return String.format(Locale.getDefault(), "%.1f %s", n, if (metric) "km" else "mi")
}

fun speed(mph: Int, metric: Boolean) = if (metric) "${(mph * 1.60934f).roundToInt()} km/h" else "$mph mph"

fun date(time: Long, pattern: String = "MMM d · h:mm a"): String =
    Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(pattern))

fun duration(seconds: Int): String = when {
    seconds >= 3600 -> "${seconds / 3600} hr ${seconds / 60 % 60} min"
    seconds >= 60 -> "${seconds / 60} min"
    else -> "$seconds sec"
}
