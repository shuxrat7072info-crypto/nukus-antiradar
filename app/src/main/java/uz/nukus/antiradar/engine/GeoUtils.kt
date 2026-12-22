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

    /** Distance from point P to the segment A-B (flat-earth approximation, fine for short road segments). */
    fun distanceToSegmentMeters(
        lat: Double, lon: Double,
        aLat: Double, aLon: Double,
        bLat: Double, bLon: Double
    ): Double {
        val cosLat = cos(Math.toRadians(lat))
        val ax = Math.toRadians(aLon - lon) * cosLat
        val ay = Math.toRadians(aLat - lat)
        val dx = Math.toRadians(bLon - aLon) * cosLat
        val dy = Math.toRadians(bLat - aLat)
        val lenSq = dx * dx + dy * dy
        val t = if (lenSq > 0.0) (-(ax * dx + ay * dy) / lenSq).coerceIn(0.0, 1.0) else 0.0
        val x = ax + t * dx
        val y = ay + t * dy
        return EARTH_RADIUS_M * sqrt(x * x + y * y)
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
        val nameKaa: String,
        val lat: Double,
        val lon: Double,
        val radiusKm: Double
    )

    private val REGION_ANCHORS = listOf(
        RegionAnchor("Nukus", "Нукус", "Nókis", 42.4619, 59.6166, 28.0),
        RegionAnchor("Xo'jayli", "Ходжейли", "Xojeli", 42.3980, 59.4480, 18.0),
        RegionAnchor("Qo'ng'irot", "Кунград", "Qońırat", 43.0700, 58.9000, 35.0),
        RegionAnchor("Qoraqalpog'iston", "Каракалпакстан", "Qaraqalpaqstan", 43.0000, 59.5000, 220.0),
        RegionAnchor("Urganch", "Ургенч", "Úrgenish", 41.5500, 60.6300, 35.0),
        RegionAnchor("Xorazm", "Хорезм", "Xorezm", 41.4500, 60.5000, 80.0),
        RegionAnchor("Toshkent", "Ташкент", "Tashkent", 41.3111, 69.2797, 28.0),
        RegionAnchor("Toshkent vil.", "Ташкентская обл.", "Tashkent wál.", 41.1500, 69.5000, 95.0),
        RegionAnchor("Samarqand", "Самарканд", "Samarqand", 39.6542, 66.9597, 55.0),
        RegionAnchor("Buxoro", "Бухара", "Buxara", 39.7747, 64.4286, 65.0),
        RegionAnchor("Navoiy", "Навои", "Nawayı", 40.0844, 65.3792, 95.0),
        RegionAnchor("Qarshi", "Карши", "Qarshı", 38.8606, 65.7891, 70.0),
        RegionAnchor("Termiz", "Термез", "Termiz", 37.2242, 67.2783, 75.0),
        RegionAnchor("Jizzax", "Джизак", "Jizzax", 40.1158, 67.8422, 60.0),
        RegionAnchor("Guliston", "Гулистан", "Gúlistan", 40.4897, 68.7842, 45.0),
        RegionAnchor("Qo'qon", "Коканд", "Qoqan", 40.5286, 70.9425, 35.0),
        RegionAnchor("Farg'ona", "Фергана", "Ferǵana", 40.3842, 71.7843, 45.0),
        RegionAnchor("Namangan", "Наманган", "Namangan", 40.9983, 71.6726, 45.0),
        RegionAnchor("Andijon", "Андижан", "Andijan", 40.7821, 72.3442, 45.0)
    )

    fun detectRegionName(lat: Double, lon: Double, langCode: String = "uz"): String {
        var bestSpecific: RegionAnchor? = null
        var bestSpecificDistKm = Double.MAX_VALUE
        var bestBroad: RegionAnchor? = null
        var bestBroadDistKm = Double.MAX_VALUE
        for (anchor in REGION_ANCHORS) {
            val dKm = distanceMeters(lat, lon, anchor.lat, anchor.lon) / 1000.0
            if (dKm <= anchor.radiusKm) {
                if (anchor.radiusKm <= 60.0) {
                    if (dKm < bestSpecificDistKm) {
                        bestSpecificDistKm = dKm
                        bestSpecific = anchor
                    }
                } else if (dKm < bestBroadDistKm) {
                    bestBroadDistKm = dKm
                    bestBroad = anchor
                }
            }
        }
        val best = bestSpecific ?: bestBroad
        if (best != null) {
            return when (langCode) {
                "ru" -> best.nameRu
                "kaa" -> best.nameKaa
                else -> best.nameUz
            }
        }
        return when (langCode) {
            "ru" -> "Узбекистан"
            "kaa" -> "Ózbekstan"
            "en" -> "Uzbekistan"
            else -> "O'zbekiston"
        }
    }
}
