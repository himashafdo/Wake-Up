package lk.himasha.wakeme.core

data class Station(val id: String, val name: String, val lat: Double, val lng: Double)

/** A station on a route, [km] = chainage in metres from the route's first point. */
data class Stop(val station: Station, val km: Double)

class Route(
    val id: String,
    val name: String,
    /** e.g. "Colombo Fort – Badulla" */
    val description: String,
    val stops: List<Stop>,
    val track: Track,
) {
    private val byStation = stops.associateBy { it.station.id }
    fun stopOf(stationId: String): Stop? = byStation[stationId]
    operator fun contains(stationId: String) = stationId in byStation
}

class RailNetwork(val stations: List<Station>, val routes: List<Route>) {
    private val byId = stations.associateBy { it.id }

    fun station(id: String): Station? = byId[id]

    fun routesThrough(stationId: String): List<Route> = routes.filter { stationId in it }

    /** Distinct line names a station is on, for display. */
    fun linesOf(stationId: String): List<String> = routesThrough(stationId).map { it.name }.distinct()

    fun nearestStation(lat: Double, lng: Double, maxMeters: Double = 3_000.0): Station? =
        stations.minByOrNull { Geo.distance(lat, lng, it.lat, it.lng) }
            ?.takeIf { Geo.distance(lat, lng, it.lat, it.lng) <= maxMeters }

    /**
     * Routes the trip could be on. If a route contains both ends, only those (one is enough, since
     * shared stretches have identical geometry). Otherwise it's a trip with a change, and every route
     * through the destination is a candidate; the engine picks one live from GPS.
     */
    fun candidateRoutes(fromId: String?, toId: String): List<Route> {
        val toRoutes = routesThrough(toId)
        if (fromId != null) {
            val both = toRoutes.filter { fromId in it }
            // Prefer the shortest route that covers both, i.e. the most specific line.
            if (both.isNotEmpty()) return listOf(both.minBy { it.track.length })
        }
        return toRoutes
    }
}
