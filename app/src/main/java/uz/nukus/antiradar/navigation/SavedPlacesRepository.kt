package uz.nukus.antiradar.navigation

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class SavedPlacesRepository(context: Context) {

    private val prefs = context.getSharedPreferences("uz_places_prefs", Context.MODE_PRIVATE)

    fun getHome(): PlaceResult? = readPlace(KEY_HOME)
    fun setHome(place: PlaceResult) = writePlace(KEY_HOME, place)
    fun clearHome() = prefs.edit().remove(KEY_HOME).apply()

    fun getWork(): PlaceResult? = readPlace(KEY_WORK)
    fun setWork(place: PlaceResult) = writePlace(KEY_WORK, place)
    fun clearWork() = prefs.edit().remove(KEY_WORK).apply()

    fun getRecents(): List<PlaceResult> {
        val raw = prefs.getString(KEY_RECENTS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { i -> fromJson(arr.getJSONObject(i)) }
        }.getOrDefault(emptyList())
    }

    fun addRecent(place: PlaceResult) {
        val current = getRecents().filterNot {
            kotlin.math.abs(it.lat - place.lat) < 0.0002 && kotlin.math.abs(it.lon - place.lon) < 0.0002
        }
        val updated = (listOf(place) + current).take(10)
        saveRecents(updated)
    }

    fun removeRecent(place: PlaceResult) {
        val updated = getRecents().filterNot {
            kotlin.math.abs(it.lat - place.lat) < 0.0002 &&
                kotlin.math.abs(it.lon - place.lon) < 0.0002 &&
                it.name == place.name
        }
        saveRecents(updated)
    }

    fun clearRecents() = prefs.edit().remove(KEY_RECENTS).apply()

    private fun saveRecents(list: List<PlaceResult>) {
        val arr = JSONArray()
        list.forEach { arr.put(toJson(it)) }
        prefs.edit().putString(KEY_RECENTS, arr.toString()).apply()
    }

    private fun readPlace(key: String): PlaceResult? {
        val raw = prefs.getString(key, null) ?: return null
        return runCatching { fromJson(JSONObject(raw)) }.getOrNull()
    }

    private fun writePlace(key: String, place: PlaceResult) {
        prefs.edit().putString(key, toJson(place).toString()).apply()
    }

    private fun toJson(p: PlaceResult) = JSONObject().apply {
        put("name", p.name)
        put("subtitle", p.subtitle)
        put("lat", p.lat)
        put("lon", p.lon)
    }

    private fun fromJson(o: JSONObject) = PlaceResult(
        name = o.optString("name", "Joy"),
        subtitle = o.optString("subtitle", ""),
        lat = o.getDouble("lat"),
        lon = o.getDouble("lon")
    )

    companion object {
        private const val KEY_HOME = "home_place"
        private const val KEY_WORK = "work_place"
        private const val KEY_RECENTS = "recent_places"
    }
}
