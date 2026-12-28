package uz.nukus.antiradar.engine

import uz.nukus.antiradar.model.BeamDirection
import uz.nukus.antiradar.model.CameraType
import uz.nukus.antiradar.model.RadarCamera
import kotlin.math.abs
import kotlin.math.roundToInt

class RadarDetector {

    private enum class TrackedStage { NONE, FAR, NEAR }

    private data class CameraTrack(
        var stage: TrackedStage = TrackedStage.NONE,
        var lastSeenMs: Long = 0L
    )

    private data class RearCamTrack(
        val camera: RadarCamera,
        val passedAtMs: Long
    )

    private data class AvgZoneState(
        val entryCamera: RadarCamera,
        val speedLimit: Int,
        val entryTimeMs: Long,
        var lastTimeMs: Long,
        var lastLat: Double,
        var lastLon: Double,
        var distanceTraveledM: Double = 0.0
    )

    private val tracks = HashMap<String, CameraTrack>()
    private var lastOverspeedBeepMs = 0L
    private var activeRearCam: RearCamTrack? = null
    private var activeAvgZone: AvgZoneState? = null

    var totalAlertedCameras: Int = 0
        private set

    @Synchronized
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
        truckMode: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): RadarAlert? {
        if (speedKmh < MIN_ALERT_SPEED_KMH) {
            // Standing in traffic does not make a camera new again
            tracks.values.forEach { it.lastSeenMs = nowMs }
            activeAvgZone?.let {
                if ((nowMs - it.lastTimeMs) > 120_000L) {
                    activeAvgZone = null
                }
            }
            return null
        }
        updateActiveAvgZone(lat, lon, nowMs)

        val effectiveRange = if (highwayModeAuto && speedKmh >= HIGHWAY_SPEED_KMH) {
            HIGHWAY_ALERT_DISTANCE_M
        } else {
            baseAlertDistanceMeters
        }
        // The range shrinks when the car slows down; keep tracks for the largest possible range
        val keepRange = maxOf(baseAlertDistanceMeters, HIGHWAY_ALERT_DISTANCE_M) + 140.0
        val degreeMargin = (effectiveRange / 111000.0) + 0.005

        var bestCamera: RadarCamera? = null
        var bestDistance = Double.MAX_VALUE
        var bestIsRearPostPass = false

        for (camera in cameras) {
            if (abs(lat - camera.lat) > degreeMargin || abs(lon - camera.lon) > degreeMargin * 1.4) {
                continue
            }

            val dist = GeoUtils.distanceMeters(lat, lon, camera.lat, camera.lon)
            if (dist > effectiveRange) {
                val track = tracks[camera.id]
                if (track != null) {
                    if (dist > keepRange) tracks.remove(camera.id) else track.lastSeenMs = nowMs
                }
                continue
            }

            var isRearPostPassCandidate = false
            if (hasBearing && carBearing >= 0f) {
                val bearingToCam = GeoUtils.bearingDegrees(lat, lon, camera.lat, camera.lon)
                val approachAngleDiff = GeoUtils.angleDifference(carBearing.toDouble(), bearingToCam)

                when (camera.beamDirection) {
                    BeamDirection.REAR -> {
                        if (dist <= 55.0 && approachAngleDiff <= 75.0) {
                            activeRearCam = RearCamTrack(camera, nowMs)
                        }
                        val rearTrack = activeRearCam
                        if (approachAngleDiff > 95.0 &&
                            rearTrack != null &&
                            rearTrack.camera.id == camera.id &&
                            dist <= REAR_POST_PASS_M &&
                            (nowMs - rearTrack.passedAtMs) <= 22_000L
                        ) {
                            isRearPostPassCandidate = true
                        } else if (dist > 60.0 && approachAngleDiff > 60.0) {
                            continue
                        }
                    }
                    BeamDirection.BOTH -> {
                        if (dist > 15.0 && approachAngleDiff > 95.0) continue
                        if (dist > 60.0 && approachAngleDiff > 65.0) continue
                    }
                    BeamDirection.FRONT -> {
                        if (dist > 15.0 && approachAngleDiff > 95.0) continue
                        if (dist > 60.0 && approachAngleDiff > 65.0) continue
                        // At any distance: the opposite camera is often just a few metres to the side
                        if (camera.travelBearing >= 0.0) {
                            val camAngleDiff = GeoUtils.angleDifference(carBearing.toDouble(), camera.travelBearing)
                            if (camAngleDiff > 80.0) continue
                        }
                    }
                }
            }

            // Prefer real enforcement cameras over hazard/dummy markers when both are within range
            val replacesHazard = (bestCamera?.type?.isHazardOnly == true) && !camera.type.isHazardOnly
            val sameTier = (bestCamera == null) ||
                (bestCamera.type.isHazardOnly == camera.type.isHazardOnly)
            if (replacesHazard || (sameTier && dist < bestDistance)) {
                bestDistance = dist
                bestCamera = camera
                bestIsRearPostPass = isRearPostPassCandidate
            }
        }

        // Clear stale rear-pass tracker
        activeRearCam?.let {
            if ((nowMs - it.passedAtMs) > 22_000L ||
                GeoUtils.distanceMeters(lat, lon, it.camera.lat, it.camera.lon) > REAR_POST_PASS_M + 25.0
            ) {
                activeRearCam = null
            }
        }

        // Handle entering/exiting Avtodoriya average-speed zone
        if (bestCamera != null && bestCamera.type == CameraType.AVERAGE_ZONE && bestDistance <= 65.0) {
            val currentZone = activeAvgZone
            if (currentZone == null) {
                activeAvgZone = AvgZoneState(
                    entryCamera = bestCamera,
                    speedLimit = bestCamera.effectiveSpeedLimit(truckMode),
                    entryTimeMs = nowMs,
                    lastTimeMs = nowMs,
                    lastLat = lat,
                    lastLon = lon,
                    distanceTraveledM = 0.0
                )
            } else if (currentZone.entryCamera.id != bestCamera.id && currentZone.distanceTraveledM >= 150.0) {
                activeAvgZone = null
            }
        }

        val target = bestCamera ?: return buildFallbackAvgZoneAlert(
            speedKmh = speedKmh,
            toleranceKmh = toleranceKmh,
            quietCityMode = quietCityMode,
            truckMode = truckMode,
            nowMs = nowMs
        )

        val distInt = bestDistance.toInt().coerceAtLeast(0)
        val effectiveLimit = target.effectiveSpeedLimit(truckMode)
        val zone = activeAvgZone
        val avgZoneSpeed = if (target.type == CameraType.AVERAGE_ZONE && zone != null) {
            computeAvgZoneKmh(zone, nowMs, speedKmh)
        } else {
            -1
        }

        val isHazardOnly = target.type.isHazardOnly
        val isOverspeed = !isHazardOnly && (
            speedKmh > (effectiveLimit + toleranceKmh) ||
                (avgZoneSpeed > (effectiveLimit + toleranceKmh))
            )
        // With a short range the second (near) alert must not follow right after the first one
        val nearThreshold = minOf(NEAR_THRESHOLD_METERS, effectiveRange / 2)
        val isNear = !bestIsRearPostPass && distInt <= nearThreshold

        val track = tracks.getOrPut(target.id) { CameraTrack() }
        if ((nowMs - track.lastSeenMs) > CAMERA_COOLDOWN_MS) {
            track.stage = TrackedStage.NONE
        }

        track.lastSeenMs = nowMs

        var shouldSound = false
        if (track.stage == TrackedStage.NONE) {
            track.stage = if (isNear) TrackedStage.NEAR else TrackedStage.FAR
            shouldSound = true
            totalAlertedCameras++
        } else if (track.stage == TrackedStage.FAR && isNear) {
            track.stage = TrackedStage.NEAR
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
            effectiveRangeMeters = effectiveRange,
            effectiveSpeedLimit = effectiveLimit,
            avgZoneSpeedKmh = avgZoneSpeed,
            isRearPostPass = bestIsRearPostPass
        )
    }

    private fun updateActiveAvgZone(lat: Double, lon: Double, nowMs: Long) {
        val zone = activeAvgZone ?: return
        val stepM = GeoUtils.distanceMeters(zone.lastLat, zone.lastLon, lat, lon)
        if (stepM in 1.0..300.0) {
            zone.distanceTraveledM += stepM
        }
        zone.lastLat = lat
        zone.lastLon = lon
        zone.lastTimeMs = nowMs
        if (zone.distanceTraveledM > 5000.0 || (nowMs - zone.entryTimeMs) > 600_000L) {
            activeAvgZone = null
        }
    }

    private fun computeAvgZoneKmh(zone: AvgZoneState, nowMs: Long, fallbackSpeed: Int): Int {
        val elapsedSec = (nowMs - zone.entryTimeMs) / 1000.0
        if (elapsedSec < 3.0 || zone.distanceTraveledM < 25.0) return fallbackSpeed
        return ((zone.distanceTraveledM / elapsedSec) * 3.6).roundToInt().coerceIn(0, 260)
    }

    private fun buildFallbackAvgZoneAlert(
        speedKmh: Int,
        toleranceKmh: Int,
        quietCityMode: Boolean,
        truckMode: Boolean,
        nowMs: Long
    ): RadarAlert? {
        val zone = activeAvgZone ?: return null
        val effectiveLimit = zone.entryCamera.effectiveSpeedLimit(truckMode)
        val avgKmh = computeAvgZoneKmh(zone, nowMs, speedKmh)
        val isOverspeed = speedKmh > (effectiveLimit + toleranceKmh) || avgKmh > (effectiveLimit + toleranceKmh)
        var shouldSound = false
        if (isOverspeed && (nowMs - lastOverspeedBeepMs) > OVERSPEED_REPEAT_MS) {
            lastOverspeedBeepMs = nowMs
            shouldSound = true
        }
        if (quietCityMode && !isOverspeed) {
            shouldSound = false
        }
        return RadarAlert(
            camera = zone.entryCamera,
            distanceMeters = zone.distanceTraveledM.toInt(),
            progressPercent = 65,
            stage = if (isOverspeed) AlertStage.OVERSPEED else AlertStage.FAR,
            isOverspeed = isOverspeed,
            shouldTriggerSound = shouldSound,
            effectiveRangeMeters = 1000,
            effectiveSpeedLimit = effectiveLimit,
            avgZoneSpeedKmh = avgKmh,
            isRearPostPass = false
        )
    }

    @Synchronized
    fun resetCooldowns() {
        tracks.clear()
        lastOverspeedBeepMs = 0L
        totalAlertedCameras = 0
        activeRearCam = null
        activeAvgZone = null
    }

    companion object {
        private const val MIN_ALERT_SPEED_KMH = 5
        private const val HIGHWAY_SPEED_KMH = 70
        private const val HIGHWAY_ALERT_DISTANCE_M = 950
        private const val NEAR_THRESHOLD_METERS = 220
        private const val REAR_POST_PASS_M = 105.0
        private const val CAMERA_COOLDOWN_MS = 45_000L
        private const val OVERSPEED_REPEAT_MS = 5_000L
    }
}
