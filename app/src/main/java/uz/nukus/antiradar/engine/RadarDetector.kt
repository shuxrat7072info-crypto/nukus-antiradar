package uz.nukus.antiradar.engine

import uz.nukus.antiradar.model.RadarCamera
import kotlin.math.abs

class RadarDetector {

    private enum class TrackedStage { NONE, FAR, NEAR }

    private data class CameraTrack(
        var stage: TrackedStage = TrackedStage.NONE,
        var lastAlertMs: Long = 0L
    )

    private val tracks = HashMap<String, CameraTrack>()
    private var lastOverspeedBeepMs = 0L
    var totalAlertedCameras: Int = 0
        private set

    fun evaluate(
        lat: Double,
        lon: Double,
        speedKmh: Int,
        carBearing: Float,
        hasBearing: Boolean,
        cameras: List<RadarCamera>,
        baseAlertDistanceMeters: Int,
        highwayModeAuto: Boolean,
        toleranceKmh: Int,
        quietCityMode: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): RadarAlert? {
        val effectiveRange = if (highwayModeAuto && speedKmh >= HIGHWAY_SPEED_KMH) {
            HIGHWAY_ALERT_DISTANCE_M
        } else {
            baseAlertDistanceMeters
        }
        val degreeMargin = (effectiveRange / 111000.0) + 0.005

        var bestCamera: RadarCamera? = null
        var bestDistance = Double.MAX_VALUE

        for (camera in cameras) {
            // Fast bounding-box pre-filter for 2,000+ nationwide cameras
            if (abs(lat - camera.lat) > degreeMargin || abs(lon - camera.lon) > degreeMargin * 1.4) {
                continue
            }

            val dist = GeoUtils.distanceMeters(lat, lon, camera.lat, camera.lon)
            if (dist > effectiveRange) {
                val track = tracks[camera.id]
                if (track != null && dist > effectiveRange + 140.0) {
                    tracks.remove(camera.id)
                }
                continue
            }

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
        val distInt = bestDistance.toInt().coerceAtLeast(0)
        val isOverspeed = speedKmh > (target.speedLimit + toleranceKmh)
        val isNear = distInt <= NEAR_THRESHOLD_METERS

        val track = tracks.getOrPut(target.id) { CameraTrack() }
        if ((nowMs - track.lastAlertMs) > CAMERA_COOLDOWN_MS) {
            track.stage = TrackedStage.NONE
        }

        var shouldSound = false
        if (track.stage == TrackedStage.NONE) {
            track.stage = if (isNear) TrackedStage.NEAR else TrackedStage.FAR
            track.lastAlertMs = nowMs
            shouldSound = true
            totalAlertedCameras++
        } else if (track.stage == TrackedStage.FAR && isNear) {
            track.stage = TrackedStage.NEAR
            track.lastAlertMs = nowMs
            shouldSound = true
        }

        if (isOverspeed && (nowMs - lastOverspeedBeepMs) > OVERSPEED_REPEAT_MS) {
            lastOverspeedBeepMs = nowMs
            shouldSound = true
        }
        if (quietCityMode && !isOverspeed) {
            shouldSound = false
        }

        val stage = when {
            isOverspeed -> AlertStage.OVERSPEED
            isNear -> AlertStage.NEAR
            else -> AlertStage.FAR
        }

        val progress = ((1.0 - (bestDistance / effectiveRange.coerceAtLeast(1))) * 100.0)
            .toInt()
            .coerceIn(0, 100)

        return RadarAlert(
            camera = target,
            distanceMeters = distInt,
            progressPercent = progress,
            stage = stage,
            isOverspeed = isOverspeed,
            shouldTriggerSound = shouldSound,
            effectiveRangeMeters = effectiveRange
        )
    }

    fun resetCooldowns() {
        tracks.clear()
        lastOverspeedBeepMs = 0L
        totalAlertedCameras = 0
    }

    companion object {
        private const val HIGHWAY_SPEED_KMH = 70
        private const val HIGHWAY_ALERT_DISTANCE_M = 950
        private const val NEAR_THRESHOLD_METERS = 220
        private const val CAMERA_COOLDOWN_MS = 45_000L
        private const val OVERSPEED_REPEAT_MS = 5_000L
    }
}
