package lk.himasha.wakeme.core

import kotlin.math.roundToInt

object Format {
    fun eta(sec: Int?): String = when {
        sec == null -> "—"
        sec < 60 -> "<1 min"
        sec < 3600 -> "${(sec / 60.0).roundToInt()} min"
        else -> "%d h %02d min".format(sec / 3600, (sec % 3600) / 60)
    }

    fun distance(m: Double): String = when {
        m < 0 -> "0 m"
        m < 1000 -> "${(m / 10).roundToInt() * 10} m"
        m < 10_000 -> "%.1f km".format(m / 1000)
        else -> "${(m / 1000).roundToInt()} km"
    }

    fun stations(n: Int): String = if (n == 1) "1 station" else "$n stations"

    fun trigger(c: TripConfig): String = when (c.mode) {
        TriggerMode.MINUTES -> "${c.value} min before"
        TriggerMode.STATIONS -> if (c.value == 1) "1 station before" else "${c.value} stations before"
    }
}
