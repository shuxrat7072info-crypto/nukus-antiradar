package uz.nukus.antiradar.engine

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object GeoUtils {
    private const val EARTH_RADIUS_M = 6371000.0

    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)

        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(rLat1) * cos(rLat2) * sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return EARTH_RADIUS_M * c
    }

    fun bearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)
        val dLon = Math.toRadians(lon2 - lon1)

        val y = sin(dLon) * cos(rLat2)
        val x = cos(rLat1) * sin(rLat2) - sin(rLat1) * cos(rLat2) * cos(dLon)
        val deg = Math.toDegrees(atan2(y, x))
        return (deg + 360.0) % 360.0
    }

    fun angleDifference(a: Double, b: Double): Double {
        return abs((a - b + 540.0) % 360.0 - 180.0)
    }

    private data class RegionAnchor(
        val nameUz: String,
        val nameRu: String,
        val lat: Double,
        val lon: Double,
        val radiusKm: Double
    )

    private val REGION_ANCHORS = listOf(
        RegionAnchor("Nukus", "Нукус", 42.4619, 59.6166, 28.0),
        RegionAnchor("Xo'jayli", "Ходжейли", 42.3980, 59.4480, 18.0),
        RegionAnchor("Qo'ng'irot", "Кунград", 43.0700, 58.9000, 35.0),
        RegionAnchor("Qoraqalpog'iston", "Каракалпакстан", 43.0000, 59.5000, 220.0),
        RegionAnchor("Urganch", "Ургенч", 41.5500, 60.6300, 35.0),
        RegionAnchor("Xorazm", "Хорезм", 41.4500, 60.5000, 80.0),
        RegionAnchor("Toshkent", "Ташкент", 41.3111, 69.2797, 28.0),
        RegionAnchor("Toshkent vil.", "Ташкентская обл.", 41.1500, 69.5000, 95.0),
        RegionAnchor("Samarqand", "Самарканд", 39.6542, 66.9597, 55.0),
        RegionAnchor("Buxoro", "Бухара", 39.7747, 64.4286, 65.0),
        RegionAnchor("Navoiy", "Навои", 40.0844, 65.3792, 95.0),
        RegionAnchor("Qarshi", "Карши", 38.8606, 65.7891, 70.0),
        RegionAnchor("Termiz", "Термез", 37.2242, 67.2783, 75.0),
        RegionAnchor("Jizzax", "Джизак", 40.1158, 67.8422, 60.0),
        RegionAnchor("Guliston", "Гулистан", 40.4897, 68.7842, 45.0),
        RegionAnchor("Qo'qon", "Коканд", 40.5286, 70.9425, 35.0),
        RegionAnchor("Farg'ona", "Фергана", 40.3842, 71.7843, 45.0),
        RegionAnchor("Namangan", "Наманган", 40.9983, 71.6726, 45.0),
        RegionAnchor("Andijon", "Андижан", 40.7821, 72.3442, 45.0)
    )

    fun detectRegionName(lat: Double, lon: Double, langCode: String = "uz"): String {
        var best: RegionAnchor? = null
        var bestDistKm = Double.MAX_VALUE
        for (anchor in REGION_ANCHORS) {
            val dKm = distanceMeters(lat, lon, anchor.lat, anchor.lon) / 1000.0
            if (dKm <= anchor.radiusKm && dKm < bestDistKm) {
                // Prefer specific city anchor over broad Karakalpakstan/Khorezm if within city radius
                bestDistKm = dKm
                best = anchor
                if (anchor.radiusKm <= 40.0 && dKm <= 25.0) break
            }
        }
        if (best != null) {
            return if (langCode == "ru") best.nameRu else best.nameUz
        }
        return if (langCode == "ru") "Узбекистан" else "O'zbekiston"
    }
}
