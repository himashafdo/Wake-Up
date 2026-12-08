package lk.himasha.wakeme.data

import android.content.Context
import lk.himasha.wakeme.core.RailNetwork
import lk.himasha.wakeme.core.Route
import lk.himasha.wakeme.core.Station
import lk.himasha.wakeme.core.Stop
import lk.himasha.wakeme.core.Track
import org.json.JSONObject

/** Loads the bundled, offline rail network (assets/rail.json, generated from OpenStreetMap). */
object RailRepository {
    @Volatile private var cached: RailNetwork? = null

    fun get(context: Context): RailNetwork =
        cached ?: synchronized(this) {
            cached ?: load(context.applicationContext).also { cached = it }
        }

    private fun load(context: Context): RailNetwork {
        val text = context.assets.open("rail.json").bufferedReader().use { it.readText() }
        val root = JSONObject(text)

        val stationsJson = root.getJSONArray("stations")
        val stations = List(stationsJson.length()) { i ->
            val s = stationsJson.getJSONObject(i)
            Station(s.getString("id"), s.getString("name"), s.getDouble("lat"), s.getDouble("lng"))
        }
        val byId = stations.associateBy { it.id }

        val routesJson = root.getJSONArray("routes")
        val routes = List(routesJson.length()) { i ->
            val r = routesJson.getJSONObject(i)
            val pts = r.getJSONArray("track")
            val n = pts.length() / 2
            val lats = DoubleArray(n) { pts.getDouble(it * 2) }
            val lngs = DoubleArray(n) { pts.getDouble(it * 2 + 1) }
            val stopsJson = r.getJSONArray("stops")
            val stops = List(stopsJson.length()) { j ->
                val s = stopsJson.getJSONArray(j)
                Stop(byId.getValue(s.getString(0)), s.getDouble(1))
            }
            Route(r.getString("id"), r.getString("name"), r.getString("desc"), stops, Track(lats, lngs))
        }
        return RailNetwork(stations, routes)
    }
}
