package lk.himasha.wakeme.core

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

private const val EARTH_R = 6_371_000.0
private const val DEG = PI / 180.0

object Geo {
    /** Great-circle distance in metres. */
    fun distance(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = (lat2 - lat1) * DEG
        val dLng = (lng2 - lng1) * DEG
        val h = sin(dLat / 2).let { it * it } +
            cos(lat1 * DEG) * cos(lat2 * DEG) * sin(dLng / 2).let { it * it }
        return 2 * EARTH_R * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }
}

/** Where a GPS point lands on a track: [chainage] metres from the track start, [offTrack] metres away from it. */
data class Projection(val chainage: Double, val offTrack: Double)

/**
 * A railway line as a polyline, with cumulative distance (chainage) at every vertex.
 * Points are stored as parallel arrays to keep memory low.
 */
class Track(private val lats: DoubleArray, private val lngs: DoubleArray) {
    init {
        require(lats.size == lngs.size && lats.size >= 2) { "Track needs at least 2 points" }
    }

    private val cum = DoubleArray(lats.size).also { c ->
        for (i in 1 until lats.size) c[i] = c[i - 1] + Geo.distance(lats[i - 1], lngs[i - 1], lats[i], lngs[i])
    }

    val length: Double get() = cum.last()

    /**
     * Projects a point onto the track.
     *
     * [hint] is the last known chainage. Tracks can pass close to themselves (loops, spirals, parallel
     * stretches), so a candidate far from the hint gets a penalty instead of winning on distance alone.
     */
    fun project(lat: Double, lng: Double, hint: Double? = null): Projection {
        var bestScore = Double.MAX_VALUE
        var best = Projection(0.0, Double.MAX_VALUE)
        val cosLat = cos(lat * DEG)
        for (i in 0 until lats.size - 1) {
            // Local flat-earth frame around the query point: plenty accurate over a few km.
            val ax = (lngs[i] - lng) * DEG * EARTH_R * cosLat
            val ay = (lats[i] - lat) * DEG * EARTH_R
            val bx = (lngs[i + 1] - lng) * DEG * EARTH_R * cosLat
            val by = (lats[i + 1] - lat) * DEG * EARTH_R
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val px = ax + t * dx
            val py = ay + t * dy
            val off = sqrt(px * px + py * py)
            val chain = cum[i] + t * (cum[i + 1] - cum[i])
            val score = if (hint == null) off else off + max(0.0, abs(chain - hint) - 3_000.0) * 0.5
            if (score < bestScore) {
                bestScore = score
                best = Projection(chain, off)
            }
        }
        return best
    }
}
