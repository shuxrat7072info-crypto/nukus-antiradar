package uz.nukus.antiradar.engine

import uz.nukus.antiradar.model.RadarCamera

class RadarDetector {

    private val alertedTimestamps = HashMap<String, Long>()
    private var lastOverspeedBeepMs = 0L

    fun evaluate(
        lat: Double,
        lon: Double,
        speedKmh: Int,
        carBearing: Float,
        hasBearing: Boolean,
        cameras: List<RadarCamera>,
        alertDistanceMeters: Int,
        toleranceKmh: Int,
        nowMs: Long = System.currentTimeMillis()
    ): RadarAlert? {
        var bestCamera: RadarCamera? = null
        var bestDistance = Double.MAX_VALUE

        for (camera in cameras) {
            val dist = GeoUtils.distanceMeters(lat, lon, camera.lat, camera.lon)
            if (dist > alertDistanceMeters) continue

            // Filter by direction when moving so cameras behind or on parallel streets don't trigger
            if (hasBearing && speedKmh >= 8 && dist > 60.0) {
                val bearingToCam = GeoUtils.bearingDegrees(lat, lon, camera.lat, camera.lon)
                val approachAngleDiff = GeoUtils.angleDifference(carBearing.toDouble(), bearingToCam)
                if (approachAngleDiff > 60.0) continue

                if (camera.bearing >= 0.0) {
                    val camAngleDiff = GeoUtils.angleDifference(carBearing.toDouble(), camera.bearing)
                    if (camAngleDiff > 65.0) continue
                }
            }

            if (dist < bestDistance) {
                bestDistance = dist
                bestCamera = camera
            }
        }

        val target = bestCamera ?: return null
        val isOverspeed = speedKmh > (target.speedLimit + toleranceKmh)

        val lastAlerted = alertedTimestamps[target.id] ?: 0L
        val isNewApproach = (nowMs - lastAlerted) > CAMERA_COOLDOWN_MS
        val isRepeatOverspeed = isOverspeed && (nowMs - lastOverspeedBeepMs) > OVERSPEED_REPEAT_MS

        val shouldTriggerSound = isNewApproach || isRepeatOverspeed
        if (isNewApproach) {
            alertedTimestamps[target.id] = nowMs
        }
        if (isRepeatOverspeed) {
            lastOverspeedBeepMs = nowMs
        }

        return RadarAlert(
            camera = target,
            distanceMeters = bestDistance.toInt(),
            isOverspeed = isOverspeed,
            shouldTriggerSound = shouldTriggerSound
        )
    }

    fun resetCooldowns() {
        alertedTimestamps.clear()
        lastOverspeedBeepMs = 0L
    }

    companion object {
        private const val CAMERA_COOLDOWN_MS = 45_000L
        private const val OVERSPEED_REPEAT_MS = 6_000L
    }
}
