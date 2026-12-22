package uz.nukus.antiradar.engine

import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import uz.nukus.antiradar.data.SoundMode
import uz.nukus.antiradar.model.RadarCamera

enum class AlertStage {
    FAR,
    NEAR,
    OVERSPEED
}

data class RadarAlert(
    val camera: RadarCamera,
    val distanceMeters: Int,
    val progressPercent: Int,
    val stage: AlertStage,
    val isOverspeed: Boolean,
    val shouldTriggerSound: Boolean,
    val effectiveRangeMeters: Int,
    val effectiveSpeedLimit: Int = camera.speedLimit,
    val avgZoneSpeedKmh: Int = -1,
    val isRearPostPass: Boolean = false
)

data class RadarUiState(
    val isRunning: Boolean = false,
    val hasGpsFix: Boolean = false,
    val speedKmh: Int = 0,
    val bearing: Float = -1f,
    val hasBearing: Boolean = false,
    val latitude: Double = 42.4619,
    val longitude: Double = 59.6166,
    val detectedRegion: String = "Nukus",
    val activeAlert: RadarAlert? = null,
    val cameraCount: Int = 0,
    val isOverlayActive: Boolean = false,
    val isHighwayRangeActive: Boolean = false,
    val isTruckMode: Boolean = false,
    val soundMode: SoundMode = SoundMode.VOICE_AND_BEEP,
    val tripDistanceMeters: Double = 0.0,
    val maxSpeedKmh: Int = 0,
    val avgSpeedKmh: Int = 0,
    val camerasAlertedCount: Int = 0,
    val overspeedEventsCount: Int = 0,
    val roadSpeedLimit: Int? = null
)

object RadarStateHolder {
    private val _state = MutableStateFlow(RadarUiState())
    val state: StateFlow<RadarUiState> = _state.asStateFlow()

    fun update(transform: (RadarUiState) -> RadarUiState) {
        _state.update(transform)
    }
}
