package uz.nukus.antiradar.data

import android.util.AtomicFile
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import uz.nukus.antiradar.model.BeamDirection
import uz.nukus.antiradar.model.CameraType
import uz.nukus.antiradar.model.RadarCamera
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class CameraRepository private constructor(private val context: Context) {

    private val dbFile = File(context.filesDir, "uz_cameras_local_v6.json")
    private val prevDbFileV5 = File(context.filesDir, "uz_cameras_local_v5.json")
    private val prevDbFileV4 = File(context.filesDir, "uz_cameras_local_v4.json")
    private val prevDbFileV3 = File(context.filesDir, "uz_cameras_local_v3.json")
    private val prevDbFileV2 = File(context.filesDir, "uz_cameras_local_v2.json")
    private val legacyDbFile = File(context.filesDir, "nukus_cameras_local.json")
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _cameras = MutableStateFlow<List<RadarCamera>>(emptyList())
    val cameras: StateFlow<List<RadarCamera>> = _cameras.asStateFlow()

    init {
        ioScope.launch {
            synchronized(this@CameraRepository) {
                if (_cameras.value.isEmpty()) loadCameras()
            }
        }
    }

    @Synchronized
    fun loadCameras() {
        val list = if (dbFile.exists() || File(dbFile.path + ".bak").exists()) {
            runCatching { parseJsonArray(String(AtomicFile(dbFile).readFully(), Charsets.UTF_8)) }
                .getOrElse {
                    // Keep the damaged file so user cameras can still be recovered from it
                    runCatching { dbFile.copyTo(File(dbFile.path + ".corrupt"), overwrite = true) }
                    loadFromAssets()
                }
        } else {
            val assetsList = loadFromAssets()
            val savedUserCams = ArrayList<RadarCamera>()
            for (oldFile in listOf(prevDbFileV5, prevDbFileV4, prevDbFileV3, prevDbFileV2, legacyDbFile)) {
                if (oldFile.exists()) {
                    runCatching {
                        parseJsonArray(oldFile.readText(Charsets.UTF_8))
                            .filter { it.source == "user" }
                    }.getOrNull()?.let { savedUserCams.addAll(it) }
                }
            }
            (savedUserCams.distinctBy { it.id } + assetsList).also { saveToDisk(it) }
        }
        _cameras.value = list
    }

    private fun loadFromAssets(): List<RadarCamera> {
        val assetName = runCatching {
            val list = context.assets.list("")?.toSet().orEmpty()
            if ("uz_cameras.json" in list) "uz_cameras.json" else "nukus_cameras.json"
        }.getOrDefault("uz_cameras.json")

        return runCatching {
            val raw = context.assets.open(assetName).bufferedReader(Charsets.UTF_8).use {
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
        val atomic = AtomicFile(dbFile)
        runCatching {
            val out = atomic.startWrite()
            try {
                out.write(arr.toString().toByteArray(Charsets.UTF_8))
                atomic.finishWrite(out)
            } catch (e: Exception) {
                atomic.failWrite(out)
                throw e
            }
        }
    }

    /** Always writes the newest list, so two quick edits cannot be saved in the wrong order. */
    @Synchronized
    private fun saveLatest() = saveToDisk(_cameras.value)

    @Synchronized
    fun addCamera(
        lat: Double,
        lon: Double,
        speedLimit: Int,
        bearing: Double,
        type: CameraType,
        name: String,
        beamDirection: BeamDirection = BeamDirection.FRONT
    ): RadarCamera {
        if (_cameras.value.isEmpty()) loadCameras()
        val newCamera = RadarCamera(
            id = "user_${System.currentTimeMillis()}",
            lat = lat,
            lon = lon,
            speedLimit = speedLimit,
            bearing = bearing,
            type = type,
            name = name.ifBlank { type.labelUz },
            source = "user",
            beamDirection = beamDirection
        )
        val updated = listOf(newCamera) + _cameras.value
        _cameras.value = updated
        ioScope.launch { saveLatest() }
        return newCamera
    }

    @Synchronized
    fun deleteCamera(id: String) {
        if (_cameras.value.isEmpty()) loadCameras()
        val updated = _cameras.value.filterNot { it.id == id }
        _cameras.value = updated
        ioScope.launch { saveLatest() }
    }

    fun resetToDefault() {
        ioScope.launch {
            val defaults = loadFromAssets()
            saveToDisk(defaults)
            _cameras.value = defaults
        }
    }

    suspend fun syncFromRemote(url: String = DEFAULT_OTA_URL): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 20000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "UZAntiradar/1.2")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                error("HTTP $code")
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            conn.disconnect()
            val remoteList = parseJsonArray(body)
            if (remoteList.isEmpty()) error("Bo'sh baza qaytdi")

            synchronized(this@CameraRepository) {
                val userCameras = _cameras.value.filter { it.source == "user" }
                val merged = userCameras + remoteList
                saveToDisk(merged)
                _cameras.value = merged
                merged.size
            }
        }
    }

    fun exportJsonString(): String {
        val arr = JSONArray()
        _cameras.value.forEach { arr.put(it.toJson()) }
        return arr.toString(2)
    }

    companion object {
        const val DEFAULT_OTA_URL =
            "https://raw.githubusercontent.com/shuxrat7072info-crypto/nukus-antiradar/main/app/src/main/assets/uz_cameras.json"

        @Volatile
        private var instance: CameraRepository? = null

        fun getInstance(context: Context): CameraRepository {
            return instance ?: synchronized(this) {
                instance ?: CameraRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
