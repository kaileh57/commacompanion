package app.comma.core

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE
private const val DAY = 24 * HOUR

/** Relative age in the short form the garage header shows. */
fun ago(then: Long, now: Long): String {
    val age = (now - then).coerceAtLeast(0)
    return when {
        age < MINUTE -> "just now"
        age < HOUR -> "${age / MINUTE} min ago"
        age < DAY -> "${age / HOUR} hr ago"
        age < 2 * DAY -> "a day ago"
        else -> "${age / DAY} days ago"
    }
}

/** Moves the link and remembers when the device was last reachable. */
fun VehicleState.link(next: ConnectionState, now: Long) = copy(
    connection = next,
    seen = when {
        next != ConnectionState.Offline -> null
        online -> now
        else -> seen
    },
)

/** One line of reachability: the live link, or how long ago the device was last seen. */
fun CompanionState.presence(now: Long): String {
    val v = current
    // Demo devices that start offline were last reachable a day before first launch.
    return if (v.online) v.connection.summary else "Last seen ${ago(v.seen ?: (createdAt - DAY), now)}"
}
