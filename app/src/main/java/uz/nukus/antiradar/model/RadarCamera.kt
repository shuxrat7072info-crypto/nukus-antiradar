package uz.nukus.antiradar.model

import org.json.JSONObject

enum class BeamDirection {
    FRONT,
    BOTH,
    REAR;

    companion object {
        fun fromString(value: String?): BeamDirection {
            return entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: FRONT
        }
    }
}

enum class CameraType(
    val labelUz: String,
    val labelKaa: String,
    val shortBadge: String,
    val labelRu: String,
    val labelEn: String
) {
    SPEED("Tezlik radari", "Tezlik radarı", "RADAR", "Камера скорости", "Speed Camera"),
    RED_LIGHT("Svetofor / Chorraha", "Svetofor / Kóshe kesilispesi", "SVETOFOR", "Камера светофора", "Red Light Camera"),
    LANE_CAM("Chiziq / Yo'lak", "Sızıq / Jolaq kamerası", "CHIZIQ", "Камера полосы", "Lane Camera"),
    NO_STOP("To'xtash taqiqlangan", "Toqtaw qadaǵan", "NO STOP", "Камера остановки", "No Stopping"),
    SCHOOL_ZONE("Maktab hududi (30)", "Mektep aymaǵı (30)", "MAKTAB", "Школьная зона", "School Zone (30)"),
    MOBILE_ZONE("Mobil uchoyoq / Ko'chma", "Kóshpeli úshayaq / radar", "MOBIL", "Мобильный / Тренога", "Mobile / Tripod"),
    AVERAGE_ZONE("O'rtacha tezlik (Avtodoriya)", "Ortasha tezlik (Avtodoriya)", "AVTODORIYA", "Средняя скорость", "Average Speed Zone"),
    POLICE_POST("YPX / Politsiya posti", "JPX / Politsiya postı", "YPX POST", "Пост ДПС / ГАИ", "Police Post"),
    DUMMY_RADAR("Radar mulyaji", "Radar mulyajı", "MULYAJ", "Муляж радара", "Dummy Radar"),
    SPEED_BUMP("Sun'iy notekislik", "Jasanlı tegissizlik", "TRAMPLIN", "Искусственная неровность", "Speed Bump"),
    PEDESTRIAN_CROSS("Piyodalar o'tish joyi", "Piyadalar ótiw ornı", "PIYODA", "Пешеходный переход", "Pedestrian Crossing"),
    RAILWAY_CROSS("Temir yo'l kesishmasi", "Temir jol kesilispesi", "TEMIR YO'L", "Ж/Д переезд", "Railway Crossing"),
    DANGER_TURN("Xavfli burilish / chorraha", "Qáwipli burılıs", "XAVFLI", "Опасный поворот", "Dangerous Turn");

    val isHazardOnly: Boolean
        get() = this == DUMMY_RADAR ||
            this == SPEED_BUMP ||
            this == PEDESTRIAN_CROSS ||
            this == RAILWAY_CROSS ||
            this == DANGER_TURN

    companion object {
        fun fromString(value: String?): CameraType {
            if (value.equals("TRAFFIC_CAM", ignoreCase = true)) return RED_LIGHT
            return entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: SPEED
        }
    }
}

data class RadarCamera(
    val id: String,
    val lat: Double,
    val lon: Double,
    val speedLimit: Int = 60,
    val bearing: Double = -1.0,
    val type: CameraType = CameraType.SPEED,
    val name: String = "Tezlik radari",
    val source: String = "user",
    val beamDirection: BeamDirection = BeamDirection.FRONT,
    val pairId: String = ""
) {
    /**
     * Travel direction the camera controls, or -1 when unknown. OSM "direction" tags may mean the way
     * the camera looks instead, so those cameras warn in both directions rather than stay silent.
     */
    val travelBearing: Double
        get() = if (source == "osm") -1.0 else bearing

    fun effectiveSpeedLimit(truckMode: Boolean): Int {
        if (!truckMode) return speedLimit
        return if (speedLimit > 70) 70 else speedLimit
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("lat", lat)
        put("lon", lon)
        put("speedLimit", speedLimit)
        put("bearing", bearing)
        put("type", type.name)
        put("name", name)
        put("source", source)
        if (beamDirection != BeamDirection.FRONT) put("beamDirection", beamDirection.name)
        if (pairId.isNotBlank()) put("pairId", pairId)
    }

    companion object {
        fun fromJson(obj: JSONObject): RadarCamera {
            return RadarCamera(
                id = obj.optString("id", "cam_${System.currentTimeMillis()}"),
                lat = obj.getDouble("lat"),
                lon = obj.getDouble("lon"),
                speedLimit = obj.optInt("speedLimit", 60),
                bearing = obj.optDouble("bearing", -1.0),
                type = CameraType.fromString(obj.optString("type", "SPEED")),
                name = obj.optString("name", "Tezlik radari"),
                source = obj.optString("source", "osm"),
                beamDirection = BeamDirection.fromString(obj.optString("beamDirection", "FRONT")),
                pairId = obj.optString("pairId", "")
            )
        }
    }
}
