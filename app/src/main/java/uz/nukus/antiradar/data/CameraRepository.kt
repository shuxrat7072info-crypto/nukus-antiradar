package uz.nukus.antiradar.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import uz.nukus.antiradar.model.CameraType
import uz.nukus.antiradar.model.RadarCamera
import java.io.File

class CameraRepository private constructor(private val context: Context) {

    private val dbFile = File(context.filesDir, "nukus_cameras_local.json")
    private val _cameras = MutableStateFlow<List<RadarCamera>>(emptyList())
    val cameras: StateFlow<List<RadarCamera>> = _cameras.asStateFlow()

    init {
        loadCameras()
    }

    @Synchronized
    fun loadCameras() {
        val list = if (dbFile.exists()) {
            runCatching { parseJsonArray(dbFile.readText(Charsets.UTF_8)) }
                .getOrElse { loadFromAssets() }
        } else {
            loadFromAssets().also { saveToDisk(it) }
        }
        _cameras.value = list
    }

    private fun loadFromAssets(): List<RadarCamera> {
        return runCatching {
            val raw = context.assets.open("nukus_cameras.json").bufferedReader(Charsets.UTF_8).use {
                it.readText()
            }
            parseJsonArray(raw)
        }.getOrDefault(emptyList())
    }

    private fun parseJsonArray(raw: String): List<RadarCamera> {
        val arr = JSONArray(raw)
        val result = ArrayList<RadarCamera>(arr.length())
        for (i in 0 until arr.length()) {
            result.add(RadarCamera.fromJson(arr.getJSONObject(i)))
        }
        return result
    }

    @Synchronized
    private fun saveToDisk(list: List<RadarCamera>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        dbFile.writeText(arr.toString(2), Charsets.UTF_8)
    }

    @Synchronized
    fun addCamera(
        lat: Double,
        lon: Double,
        speedLimit: Int,
        bearing: Double,
        type: CameraType,
        name: String
    ): RadarCamera {
        val newCamera = RadarCamera(
            id = "user_${System.currentTimeMillis()}",
            lat = lat,
            lon = lon,
            speedLimit = speedLimit,
            bearing = bearing,
            type = type,
            name = name.ifBlank { type.labelUz },
            source = "user"
        )
        val updated = listOf(newCamera) + _cameras.value
        saveToDisk(updated)
        _cameras.value = updated
        return newCamera
    }

    @Synchronized
    fun deleteCamera(id: String) {
        val updated = _cameras.value.filterNot { it.id == id }
        saveToDisk(updated)
        _cameras.value = updated
    }

    @Synchronized
    fun resetToDefault() {
        val defaults = loadFromAssets()
        saveToDisk(defaults)
        _cameras.value = defaults
    }

    fun exportJsonString(): String {
        val arr = JSONArray()
        _cameras.value.forEach { arr.put(it.toJson()) }
        return arr.toString(2)
    }

    companion object {
        @Volatile
        private var instance: CameraRepository? = null

        fun getInstance(context: Context): CameraRepository {
            return instance ?: synchronized(this) {
                instance ?: CameraRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
