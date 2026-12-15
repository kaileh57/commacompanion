package app.comma.navigation

import app.comma.core.Point
import kotlin.math.*

/** Synthetic neighborhoods. Preserve the central streets used by every demo route. */
internal object Districts {
    private fun block(x: Int, y: Int, w: Int, h: Int) = listOf(
        Point(x.toDouble(), y.toDouble()), Point((x + w).toDouble(), y.toDouble()),
        Point((x + w).toDouble(), (y + h).toDouble()), Point(x.toDouble(), (y + h).toDouble())
    )

    val parks = listOf(
        block(-318, 4, 235, 312), block(165, 485, 310, 150), block(648, 964, 304, 632),
        block(-1248, 821, 452, 311), block(-475, 1610, 308, 310), block(1285, 1900, 432, 500),
        block(-5200, 2050, 2200, 640), block(-2530, 320, 470, 1020), block(350, 3230, 570, 480),
        block(-1650, 2740, 700, 510), block(-1040, -1320, 500, 680), block(1530, -740, 400, 600),
        block(-5720, -3100, 1900, 1300), block(-4100, 3900, 2450, 1300),
        listOf(Point(-3460.0, 1780.0), Point(-3140.0, 1120.0), Point(-3400.0, 650.0),
            Point(-4000.0, 320.0), Point(-3820.0, 1250.0))
    )

    private fun shore(y: Double) =
        2280 + 280 * sin(y / 850) + 135 * cos(y / 460) + 150 * sin(y / 1380)

    val coast = (-56..72).map { Point(shore(it * 96.0), it * 96.0) }
    val bay = coast + listOf(Point(18000.0, 7000.0), Point(18000.0, -5500.0))
    val piers = (-15..18).map { i ->
        val y = i * 256
        block(shore(y.toDouble()).toInt() - 36, y, 180 + i.mod(4) * 47, 62 + i.mod(3) * 18)
    }

    private fun street(x: Double, y: Double): Point {
        val hills = ((-x - 2040) / 1800).coerceIn(0.0, 1.0)
        val south = ((-y - 480) / 1600).coerceIn(0.0, 1.0)
        return Point(
            x + hills * (270 * sin(y / 840.0) + y * .16) - south * (y + 480) * .22,
            y + hills * (165 * sin(x / 430.0) - x * .06) + south * x * .21
        )
    }

    val minor = mutableListOf<List<Point>>()
    val major = mutableListOf<List<Point>>()

    init {
        for (i in -158..29) {
            val x = i * 80.0
            val group = if (i % 6 == 0) major else minor
            if (x >= 1940 || x < -2050 && i % 2 != 0) continue
            if (i in -3..-2) {
                group += listOf(Point(x, -480.0), Point(x, 0.0))
                group += listOf(Point(x, 320.0), Point(x, 6480.0))
            } else if (x < -2040) {
                group += (-12..17).map { street(x, it * 400.0) }
            } else {
                val bottom = if (i % 2 == 0) -3200.0 else -480.0
                group += listOf(street(x, bottom), street(x, -480.0), street(x, 6560.0))
            }
        }
        for (i in -24..40) {
            val y = i * 160.0
            val group = if (i % 4 == 2) major else minor
            val end = if (i == 1) -320.0 else shore(y) - 40
            group += (-30..-6).map { street(it * 400.0, y) } + listOf(street(-2040.0, y), street(end, y))
            if (i == 1) group += listOf(Point(-80.0, y), Point(shore(y) - 40, y))
        }
        major += coast.map { Point(it.x - 40.0, it.y) }
        major += listOf(Point(-3400.0, -2060.0), Point(2090.0, 2240.0))
        major += listOf(Point(-3600.0, 3750.0), Point(-1400.0, 1730.0), Point(-320.0, 1600.0))
    }

    val freeways = listOf(
        (-60..90).map { Point(-530.0 + it * 25 + sin(it / 5.0) * 136, it * 72.0) },
        (-80..108).map { Point(it * 80.0, -690.0 + 410 * sin(it / 16.0) + min(2100.0, max(0.0, it * 28.0))) },
        (-24..68).map { Point(-2690.0 + sin(it / 6.0) * 310 + it * 9, it * 90.0) }
    )
}
