package lk.himasha.wakeme.core

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

enum class TriggerMode { MINUTES, STATIONS }

/** What the user asked for. Persisted so a restarted service can resume. */
data class TripConfig(
    val toId: String,
    val fromId: String?,
    val mode: TriggerMode,
    /** minutes before arrival, or number of stations before */
    val value: Int,
)

data class Fix(
    val lat: Double,
    val lng: Double,
    val accuracyM: Float,
    val timeMs: Long,
)

data class Tick(val name: String, val fraction: Float, val passed: Boolean)

data class TripProgress(
    val routeName: String,
    val destinationName: String,
    val remainingM: Double,
    val etaSec: Int?,
    /** Stations still to pass before the destination (not counting it). */
    val stationsLeft: Int,
    val nextStopName: String?,
    /** 0 = where tracking started, 1 = destination. */
    val fraction: Float,
    val speedMps: Double,
    val offTrackM: Double,
    val ticks: List<Tick>,
    val startName: String?,
    val shouldAlarm: Boolean,
)

/**
 * Pure trip logic: GPS fixes in, progress and "time to wake" out. No Android code, so it can be unit-tested.
 */
class TripEngine(private val network: RailNetwork, val config: TripConfig) {

    private class RouteState(val route: Route, val destKm: Double) {
        var dir: Int? = null // +1 = increasing chainage, -1 = decreasing
        var startKm: Double? = null
        var lastKm: Double? = null
    }

    private val candidates: List<RouteState> =
        network.candidateRoutes(config.fromId, config.toId).map { r ->
            RouteState(r, r.stopOf(config.toId)!!.km).also { st ->
                val from = config.fromId?.let { r.stopOf(it) }
                if (from != null && from.km != st.destKm) {
                    st.dir = sign(st.destKm - from.km).toInt()
                    st.startKm = from.km
                }
            }
        }

    val isValid: Boolean get() = candidates.isNotEmpty()

    private var current: RouteState? = candidates.singleOrNull()
    private var lastFix: Fix? = null
    private var lastAcceptedKm: Double? = null
    private var movingSpeed: Double? = null
    private var instantSpeed = 0.0
    private var rejectedInRow = 0
    private var triggerStreak = 0
    var alarmed = false
        private set
    var lastProgress: TripProgress? = null
        private set

    /** Feed a GPS fix. Returns updated progress, or null if the fix was rejected (then use [lastProgress]). */
    fun onFix(fix: Fix): TripProgress? {
        if (!isValid) return null
        if (fix.accuracyM > MAX_ACCURACY_M) return null
        val prev = lastFix
        if (prev != null && fix.timeMs <= prev.timeMs) return null

        // Choose the route: closest to the GPS point, with hysteresis so we don't flap between branches.
        val projections = candidates.map { it to it.route.track.project(fix.lat, fix.lng, it.lastKm) }
        val (bestState, bestProj) = projections.minBy { it.second.offTrack }
        val cur = current
        val curProj = projections.firstOrNull { it.first === cur }?.second
        val st = if (cur == null || curProj == null || bestProj.offTrack < curProj.offTrack - 300) bestState else cur
        val proj = if (st === bestState) bestProj else curProj!!
        current = st

        val km = proj.chainage

        // Reject teleports (GPS glitches): faster than 250 km/h along the track. Give up after 3 in a row.
        val lastKm = st.lastKm
        if (prev != null && lastKm != null) {
            val dt = (fix.timeMs - prev.timeMs) / 1000.0
            if (dt > 0 && abs(km - lastKm) / dt > MAX_SPEED_MPS && rejectedInRow < 3) {
                rejectedInRow++
                return null
            }
        }
        rejectedInRow = 0

        // Lock direction on the first good fix if the start station wasn't given.
        if (st.dir == null && proj.offTrack < 1_000) {
            st.dir = if (st.destKm >= km) 1 else -1
            st.startKm = km
        }
        val dir = st.dir ?: (if (st.destKm >= km) 1 else -1)
        val startKm = st.startKm ?: km

        // Speed along the track.
        if (prev != null && lastKm != null) {
            val dt = (fix.timeMs - prev.timeMs) / 1000.0
            if (dt >= 1.0) {
                val along = (km - lastKm) * dir / dt
                instantSpeed = along.coerceAtLeast(0.0)
                if (along > MOVING_MPS) {
                    movingSpeed = movingSpeed?.let { 0.7 * it + 0.3 * along } ?: along
                }
            }
        }
        st.lastKm = km
        lastAcceptedKm = km
        lastFix = fix

        val remaining = (st.destKm - km) * dir
        val eta = movingSpeed?.takeIf { it >= MOVING_MPS }?.let { (remaining.coerceAtLeast(0.0) / it).roundToInt() }

        val ahead = st.route.stops.filter { s ->
            s.station.id != config.toId &&
                (s.km - km) * dir > PASSED_MARGIN_M &&
                (st.destKm - s.km) * dir > 0
        }
        val stationsLeft = ahead.size
        val next = ahead.minByOrNull { (it.km - km) * dir }?.station?.name
            ?: network.station(config.toId)?.name

        val total = (st.destKm - startKm) * dir
        val fraction = if (total <= 0) 1f else (((km - startKm) * dir) / total).toFloat().coerceIn(0f, 1f)

        val ticks = st.route.stops
            .filter { s -> s.station.id != config.toId && (s.km - startKm) * dir > 0 && (st.destKm - s.km) * dir > 0 }
            .map { s ->
                Tick(
                    name = s.station.name,
                    fraction = if (total <= 0) 0f else (((s.km - startKm) * dir) / total).toFloat(),
                    passed = (s.km - km) * dir <= PASSED_MARGIN_M,
                )
            }
        val startName = st.route.stops.firstOrNull { abs(it.km - startKm) < 200 }?.station?.name

        // Wake-up decision.
        val wants = when {
            remaining <= SAFETY_FLOOR_M -> true // close or already passed, whatever the setting
            config.mode == TriggerMode.MINUTES -> eta != null && eta <= config.value * 60
            else -> stationsLeft <= config.value - 1
        }
        triggerStreak = if (wants) triggerStreak + 1 else 0
        // Two agreeing fixes in a row, unless we're nearly there.
        if (!alarmed && (triggerStreak >= 2 || (wants && remaining <= 400))) alarmed = true

        return TripProgress(
            routeName = st.route.name,
            destinationName = network.station(config.toId)?.name ?: "",
            remainingM = remaining,
            etaSec = eta,
            stationsLeft = stationsLeft,
            nextStopName = next,
            fraction = fraction,
            speedMps = instantSpeed,
            offTrackM = proj.offTrack,
            ticks = ticks,
            startName = startName,
            shouldAlarm = alarmed,
        ).also { lastProgress = it }
    }

    /** How often to ask for GPS: rarely when far from the wake point, often when close. */
    fun suggestedIntervalMs(): Long {
        val p = lastProgress ?: return 5_000
        val toTrigger = when (config.mode) {
            TriggerMode.MINUTES -> p.remainingM - config.value * 60 * (movingSpeed ?: 15.0)
            TriggerMode.STATIONS -> {
                val st = current ?: return 5_000
                val dir = st.dir ?: return 5_000
                val km = st.lastKm ?: return 5_000
                // The station we wake at: N-th before the destination.
                val before = st.route.stops
                    .filter { (st.destKm - it.km) * dir > 0 && (it.km - km) * dir > 0 }
                    .sortedByDescending { (it.km - km) * dir }
                val wakeStop = before.getOrNull(config.value - 1)
                if (wakeStop == null) 0.0 else (wakeStop.km - km) * dir
            }
        }.coerceAtMost(p.remainingM - SAFETY_FLOOR_M)
        return when {
            toTrigger > 20_000 -> 30_000
            toTrigger > 5_000 -> 10_000
            toTrigger > 1_500 -> 4_000
            else -> 2_000
        }
    }

    companion object {
        const val MAX_ACCURACY_M = 100f
        const val MAX_SPEED_MPS = 70.0
        const val MOVING_MPS = 2.0
        const val PASSED_MARGIN_M = 150.0
        const val SAFETY_FLOOR_M = 600.0
    }
}
