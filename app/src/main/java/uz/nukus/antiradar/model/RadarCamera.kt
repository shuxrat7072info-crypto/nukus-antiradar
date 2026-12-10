package uz.nukus.antiradar.model

import org.json.JSONObject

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
    MOBILE_ZONE("Ko'chma radar ehtimoli", "Kóshpeli radar itimalı", "MOBIL", "Мобильный радар", "Mobile Radar"),
    AVERAGE_ZONE("O'rtacha tezlik hududi", "Ortasha tezlik aymaǵı", "HUDUD", "Контроль средней скорости", "Average Speed Zone");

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
    val source: String = "user"
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("lat", lat)
        put("lon", lon)
        put("speedLimit", speedLimit)
        put("bearing", bearing)
        put("type", type.name)
        put("name", name)
        put("source", source)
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
                source = obj.optString("source", "osm")
            )
        }
    }
}
