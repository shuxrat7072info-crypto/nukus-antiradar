package uz.nukus.antiradar.model

import org.json.JSONObject

enum class CameraType(val labelUz: String, val shortBadge: String, val labelRu: String) {
    SPEED("Tezlik radari", "RADAR", "Камера скорости"),
    RED_LIGHT("Svetofor / Chorraha", "SVETOFOR", "Камера светофора"),
    LANE_CAM("Chiziq / Yo'lak", "CHIZIQ", "Камера полосы"),
    NO_STOP("To'xtash taqiqlangan", "NO STOP", "Камера остановки"),
    SCHOOL_ZONE("Maktab hududi (30)", "MAKTAB", "Школьная зона"),
    MOBILE_ZONE("Ko'chma radar ehtimoli", "MOBIL", "Мобильный радар"),
    AVERAGE_ZONE("O'rtacha tezlik hududi", "HUDUD", "Контроль средней скорости");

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
