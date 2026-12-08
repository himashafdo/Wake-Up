package lk.himasha.wakeme

import lk.himasha.wakeme.core.Fix
import lk.himasha.wakeme.core.RailNetwork
import lk.himasha.wakeme.core.Route
import lk.himasha.wakeme.core.Station
import lk.himasha.wakeme.core.Stop
import lk.himasha.wakeme.core.Track
import lk.himasha.wakeme.core.TripConfig
import lk.himasha.wakeme.core.TripEngine
import lk.himasha.wakeme.core.TripProgress
import lk.himasha.wakeme.core.TriggerMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripEngineTest {
    // A straight north-south line, 11 stations 2 km apart (1 degree of latitude ≈ 111.2 km).
    private val dLat = 2000.0 / 111_195.0
    private val stations = (0..10).map { Station("s$it", "S$it", 6.0 + it * dLat, 80.0) }
    private val track = Track(DoubleArray(stations.size) { stations[it].lat }, DoubleArray(stations.size) { 80.0 })
    private val route = Route("r", "Test Line", "S0 – S10", stations.mapIndexed { i, s -> Stop(s, i * 2000.0) }, track)
    private val network = RailNetwork(stations, listOf(route))

    /** Rides from km [fromM] towards [toM] at [speed] m/s, one fix every [everySec] s. Returns km where the alarm fired. */
    private fun ride(cfg: TripConfig, fromM: Double, toM: Double, speed: Double = 15.0, everySec: Int = 10): Pair<Double?, TripEngine> {
        val e = TripEngine(network, cfg)
        val dir = if (toM > fromM) 1 else -1
        var t = 0L
        var km = fromM
        while ((toM - km) * dir > -500) {
            val p = e.onFix(Fix(6.0 + km / 111_195.0, 80.0001, 10f, t))
            if (p?.shouldAlarm == true) return km to e
            km += dir * speed * everySec
            t += everySec * 1000L
        }
        return null to e
    }

    @Test fun minutesMode_firesAboutRightTime() {
        val (at, _) = ride(TripConfig("s10", "s0", TriggerMode.MINUTES, 5), 0.0, 20_000.0)
        assertNotNull(at)
        val remaining = 20_000 - at!!
        // 5 min at 15 m/s = 4500 m; allow one extra fix for confirmation.
        assertTrue("fired with $remaining m left", remaining in 4_000.0..4_700.0)
    }

    @Test fun stationsMode_firesAfterLeavingNthStationBefore() {
        val (at, _) = ride(TripConfig("s10", "s0", TriggerMode.STATIONS, 2), 0.0, 20_000.0)
        assertNotNull(at)
        // 2 stations before S10 is S8 (16 km). Must fire after passing it, before S9 (18 km).
        assertTrue("fired at $at", at!! in 16_000.0..18_000.0)
    }

    @Test fun worksInReverseWithoutFromStation() {
        val (at, _) = ride(TripConfig("s2", null, TriggerMode.STATIONS, 1), 20_000.0, 4_000.0)
        assertNotNull(at)
        assertTrue("fired at $at", at!! in 4_000.0..6_000.0)
    }

    @Test fun inaccurateFixesIgnored() {
        val e = TripEngine(network, TripConfig("s10", "s0", TriggerMode.MINUTES, 5))
        assertNull(e.onFix(Fix(6.0, 80.0, 500f, 0)))
    }

    @Test fun gpsJumpRejected() {
        val e = TripEngine(network, TripConfig("s10", "s0", TriggerMode.MINUTES, 5))
        e.onFix(Fix(6.0, 80.0, 10f, 0))
        // 18 km in 10 s: impossible, ignore.
        assertNull(e.onFix(Fix(6.0 + 18_000 / 111_195.0, 80.0, 10f, 10_000)))
        assertFalse(e.alarmed)
    }

    @Test fun progressValues() {
        val e = TripEngine(network, TripConfig("s10", "s0", TriggerMode.MINUTES, 1))
        e.onFix(Fix(6.0 + 9_000 / 111_195.0, 80.0, 10f, 0))
        val p: TripProgress = e.onFix(Fix(6.0 + 9_150 / 111_195.0, 80.0, 10f, 10_000))!!
        assertEquals(10_850.0, p.remainingM, 30.0)
        assertEquals(5, p.stationsLeft) // S5..S9
        assertEquals("S5", p.nextStopName)
        assertEquals(0.4575f, p.fraction, 0.01f)
        assertNotNull(p.etaSec)
    }
}
