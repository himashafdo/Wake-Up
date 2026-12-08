package lk.himasha.wakeme.data

import android.content.Context
import androidx.core.content.edit
import lk.himasha.wakeme.core.TripConfig
import lk.himasha.wakeme.core.TriggerMode
import org.json.JSONArray
import org.json.JSONObject

/** Small persistent store: the active trip (so tracking survives restarts) and saved trips. */
class TripPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("wakeme", Context.MODE_PRIVATE)

    var activeTrip: TripConfig?
        get() = prefs.getString(KEY_ACTIVE, null)?.let { runCatching { fromJson(JSONObject(it)) }.getOrNull() }
        set(value) = prefs.edit { if (value == null) remove(KEY_ACTIVE) else putString(KEY_ACTIVE, toJson(value).toString()) }

    var savedTrips: List<TripConfig>
        get() = prefs.getString(KEY_SAVED, null)?.let { s ->
            runCatching {
                val arr = JSONArray(s)
                List(arr.length()) { fromJson(arr.getJSONObject(it)) }
            }.getOrNull()
        } ?: emptyList()
        set(value) = prefs.edit {
            putString(KEY_SAVED, JSONArray().apply { value.forEach { put(toJson(it)) } }.toString())
        }

    /** Last settings used, to pre-fill the home screen. */
    var lastMode: TriggerMode
        get() = runCatching { TriggerMode.valueOf(prefs.getString(KEY_MODE, null)!!) }.getOrDefault(TriggerMode.MINUTES)
        set(v) = prefs.edit { putString(KEY_MODE, v.name) }

    fun lastValue(mode: TriggerMode): Int = prefs.getInt("value_${mode.name}", if (mode == TriggerMode.MINUTES) 5 else 1)
    fun setLastValue(mode: TriggerMode, v: Int) = prefs.edit { putInt("value_${mode.name}", v) }

    private fun toJson(c: TripConfig) = JSONObject().apply {
        put("to", c.toId)
        c.fromId?.let { put("from", it) }
        put("mode", c.mode.name)
        put("value", c.value)
    }

    private fun fromJson(o: JSONObject) = TripConfig(
        toId = o.getString("to"),
        fromId = if (o.has("from")) o.getString("from") else null,
        mode = TriggerMode.valueOf(o.getString("mode")),
        value = o.getInt("value"),
    )

    private companion object {
        const val KEY_ACTIVE = "active_trip"
        const val KEY_SAVED = "saved_trips"
        const val KEY_MODE = "last_mode"
    }
}
