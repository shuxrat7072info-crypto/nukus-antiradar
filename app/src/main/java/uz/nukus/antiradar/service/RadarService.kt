package uz.nukus.antiradar.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.IBinder
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import uz.nukus.antiradar.MainActivity
import uz.nukus.antiradar.R
import uz.nukus.antiradar.audio.AlertAudioManager
import uz.nukus.antiradar.data.AppStrings
import uz.nukus.antiradar.data.CameraRepository
import uz.nukus.antiradar.data.RadarSettings
import uz.nukus.antiradar.data.SoundMode
import uz.nukus.antiradar.data.TripReportRepository
import uz.nukus.antiradar.engine.GeoUtils
import uz.nukus.antiradar.engine.RadarDetector
import uz.nukus.antiradar.engine.RadarStateHolder
import uz.nukus.antiradar.integration.TelegramReporter
import uz.nukus.antiradar.model.CameraType
import uz.nukus.antiradar.navigation.ActiveRouteHolder
import uz.nukus.antiradar.navigation.RouteEngine
import uz.nukus.antiradar.overlay.OverlayController
import kotlin.math.roundToInt

class RadarService : Service(), LocationListener {

    private lateinit var locationManager: LocationManager
    private lateinit var repository: CameraRepository
    private lateinit var reportRepo: TripReportRepository
    private lateinit var settings: RadarSettings
    private lateinit var audioManager: AlertAudioManager
    private lateinit var overlayController: OverlayController
    private val detector = RadarDetector()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var lastLocation: Location? = null
    private var tripDistanceMeters = 0.0
    private var maxSpeedKmh = 0
    private var speedSampleSum = 0L
    private var speedSampleCount = 0
    private var overspeedEventsCount = 0

    private var currentSessionId = -1L
    private var sessionStartMs = 0L
    private var lastSessionFlushMs = 0L
    private var lastLoggedCamId = ""
    private var lastLoggedCamMs = 0L
    private var lastOverspeedLoggedCamId = ""
    private var lastOverspeedLoggedMs = 0L

    private var lastNavStepSpoken = -1
    private var lastNavPromptTier = 0
    private var lastRerouteMs = 0L
    private var isRerouting = false

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        repository = CameraRepository.getInstance(this)
        reportRepo = TripReportRepository.getInstance(this)
        settings = RadarSettings(this)
        audioManager = AlertAudioManager(this)
        overlayController = OverlayController(this) { quickAddCurrentLocation() }
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopRadar()
                return START_NOT_STICKY
            }
            ACTION_QUICK_ADD -> {
                quickAddCurrentLocation()
            }
            ACTION_RESET_TRIP -> {
                flushSessionToDb()
                tripDistanceMeters = 0.0
                maxSpeedKmh = 0
                speedSampleSum = 0L
                speedSampleCount = 0
                overspeedEventsCount = 0
                sessionStartMs = System.currentTimeMillis()
                currentSessionId = reportRepo.startSession(
                    RadarStateHolder.state.value.detectedRegion,
                    sessionStartMs
                )
                RadarStateHolder.update {
                    it.copy(
                        tripDistanceMeters = 0.0,
                        maxSpeedKmh = 0,
                        avgSpeedKmh = 0,
                        camerasAlertedCount = detector.totalAlertedCameras,
                        overspeedEventsCount = 0
                    )
                }
            }
            ACTION_SHOW_OVERLAY -> {
                if (overlayController.canDraw()) {
                    overlayController.show()
                    settings.overlayEnabled = true
                    RadarStateHolder.update { it.copy(isOverlayActive = overlayController.isShowing()) }
                    overlayController.update(RadarStateHolder.state.value)
                }
            }
            ACTION_HIDE_OVERLAY -> {
                overlayController.hide()
                settings.overlayEnabled = false
                RadarStateHolder.update { it.copy(isOverlayActive = false) }
            }
            else -> {
                startForeground(NOTIFICATION_ID, buildNotification("UZ Antiradar faol"))
                startLocationUpdates()
                if (currentSessionId <= 0L) {
                    sessionStartMs = System.currentTimeMillis()
                    currentSessionId = reportRepo.startSession(
                        RadarStateHolder.state.value.detectedRegion,
                        sessionStartMs
                    )
                }
                if (settings.overlayEnabled && overlayController.canDraw()) {
                    overlayController.show()
                }
                RadarStateHolder.update {
                    it.copy(
                        isRunning = true,
                        cameraCount = repository.cameras.value.size,
                        isOverlayActive = overlayController.isShowing()
                    )
                }
            }
        }
        return START_STICKY
    }

    private fun startLocationUpdates() {
        val hasFine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine) {
            stopRadar()
            return
        }

        runCatching { locationManager.removeUpdates(this) }

        if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            locationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                1000L,
                2f,
                this
            )
            locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let { onLocationChanged(it) }
        }
        if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
            locationManager.requestLocationUpdates(
                LocationManager.NETWORK_PROVIDER,
                4000L,
                15f,
                this
            )
        }
    }

    override fun onLocationChanged(location: Location) {
        val prev = lastLocation
        if (location.provider == LocationManager.NETWORK_PROVIDER &&
            prev?.provider == LocationManager.GPS_PROVIDER &&
            (location.time - prev.time) < 8000L
        ) {
            return
        }

        if (prev != null && location.provider == LocationManager.GPS_PROVIDER) {
            val stepM = GeoUtils.distanceMeters(prev.latitude, prev.longitude, location.latitude, location.longitude)
            if (stepM in 3.0..250.0) {
                tripDistanceMeters += stepM
            }
        }
        lastLocation = location

        val speedKmh = if (location.hasSpeed()) (location.speed * 3.6f).roundToInt() else 0
        val bearing = if (location.hasBearing()) location.bearing else -1f

        if (speedKmh > maxSpeedKmh && speedKmh <= 260) {
            maxSpeedKmh = speedKmh
        }
        if (speedKmh in 4..260) {
            speedSampleSum += speedKmh
            speedSampleCount++
        }
        val avgSpeed = if (speedSampleCount > 0) (speedSampleSum / speedSampleCount).toInt() else 0
        val regionName = GeoUtils.detectRegionName(location.latitude, location.longitude, settings.appLanguage.code)

        val cameras = repository.cameras.value
        val alert = detector.evaluate(
            lat = location.latitude,
            lon = location.longitude,
            speedKmh = speedKmh,
            carBearing = bearing,
            hasBearing = location.hasBearing(),
            cameras = cameras,
            baseAlertDistanceMeters = settings.alertDistanceMeters,
            highwayModeAuto = settings.highwayModeAuto,
            toleranceKmh = settings.speedToleranceKmh
        )

        val nowMs = System.currentTimeMillis()
        if (alert != null) {
            val isNewCamPass = alert.camera.id != lastLoggedCamId || (nowMs - lastLoggedCamMs) > 45_000L
            val isNewOverspeed = alert.isOverspeed &&
                (alert.camera.id != lastOverspeedLoggedCamId || (nowMs - lastOverspeedLoggedMs) > 45_000L)

            if (isNewCamPass || isNewOverspeed) {
                if (isNewOverspeed) {
                    overspeedEventsCount++
                    lastOverspeedLoggedCamId = alert.camera.id
                    lastOverspeedLoggedMs = nowMs
                }
                lastLoggedCamId = alert.camera.id
                lastLoggedCamMs = nowMs
                reportRepo.logRadarEvent(
                    camera = alert.camera,
                    driverSpeedKmh = speedKmh,
                    isOverspeed = alert.isOverspeed,
                    lat = location.latitude,
                    lon = location.longitude,
                    regionName = regionName,
                    nowMs = nowMs
                )
            }

            if (alert.shouldTriggerSound) {
                audioManager.playAlert(
                    alert = alert,
                    soundMode = settings.soundMode,
                    useAudioFocus = settings.audioFocusEnabled,
                    appLanguage = settings.appLanguage,
                    voiceLanguage = settings.voiceLanguage
                )
            }
        }

        evaluateActiveRoute(location.latitude, location.longitude)

        if (nowMs - lastSessionFlushMs >= 15_000L) {
            lastSessionFlushMs = nowMs
            flushSessionToDb(regionName, avgSpeed)
        }

        val highwayActive = settings.highwayModeAuto && speedKmh >= 70

        RadarStateHolder.update {
            it.copy(
                isRunning = true,
                hasGpsFix = true,
                speedKmh = speedKmh,
                bearing = bearing,
                hasBearing = location.hasBearing(),
                latitude = location.latitude,
                longitude = location.longitude,
                detectedRegion = regionName,
                activeAlert = alert,
                cameraCount = cameras.size,
                isOverlayActive = overlayController.isShowing(),
                isHighwayRangeActive = highwayActive,
                tripDistanceMeters = tripDistanceMeters,
                maxSpeedKmh = maxSpeedKmh,
                avgSpeedKmh = avgSpeed,
                camerasAlertedCount = detector.totalAlertedCameras,
                overspeedEventsCount = overspeedEventsCount
            )
        }

        overlayController.update(RadarStateHolder.state.value)

        val lang = settings.appLanguage
        val notifText = if (alert != null) {
            "${AppStrings.cameraLabel(alert.camera.type, lang)} • ${alert.distanceMeters} m (${alert.camera.speedLimit} km/h)"
        } else {
            "$regionName • $speedKmh km/h"
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(notifText))
    }

    private fun flushSessionToDb(
        regionName: String = RadarStateHolder.state.value.detectedRegion,
        avgSpeed: Int = if (speedSampleCount > 0) (speedSampleSum / speedSampleCount).toInt() else 0
    ) {
        if (currentSessionId <= 0L) return
        val nowMs = System.currentTimeMillis()
        val durSec = ((nowMs - sessionStartMs) / 1000L).coerceAtLeast(0L)
        reportRepo.updateSession(
            sessionId = currentSessionId,
            distanceMeters = tripDistanceMeters,
            durationSec = durSec,
            maxSpeedKmh = maxSpeedKmh,
            avgSpeedKmh = avgSpeed,
            camerasPassed = detector.totalAlertedCameras,
            overspeedCount = overspeedEventsCount,
            regionName = regionName,
            endedAt = nowMs
        )
    }

    private fun evaluateActiveRoute(lat: Double, lon: Double) {
        val currentNav = ActiveRouteHolder.state.value
        val route = currentNav.route ?: return

        val progress = RouteEngine.evaluateProgress(route, currentNav.currentStepIndex, lat, lon)
        ActiveRouteHolder.update { progress }

        if (progress.arrived) {
            if (settings.soundMode == SoundMode.VOICE_AND_BEEP) {
                audioManager.speakNavigation(
                    text = AppStrings.arrivedMessage(settings.appLanguage),
                    useAudioFocus = settings.audioFocusEnabled,
                    appLanguage = settings.appLanguage,
                    voiceLanguage = settings.voiceLanguage
                )
            }
            lastNavStepSpoken = -1
            lastNavPromptTier = 0
            ActiveRouteHolder.clear()
            return
        }

        val now = System.currentTimeMillis()
        if (progress.needsReroute && !isRerouting && (now - lastRerouteMs) > 15_000L) {
            isRerouting = true
            lastRerouteMs = now
            serviceScope.launch {
                val res = RouteEngine.fetchDrivingRoute(
                    fromLat = lat,
                    fromLon = lon,
                    toLat = route.destLat,
                    toLon = route.destLon,
                    destName = route.destinationName,
                    cameras = repository.cameras.value
                )
                isRerouting = false
                res.onSuccess { newRoute ->
                    lastNavStepSpoken = -1
                    lastNavPromptTier = 0
                    ActiveRouteHolder.update {
                        RouteEngine.evaluateProgress(newRoute, 0, lat, lon)
                    }
                }
            }
            return
        }

        if (settings.soundMode != SoundMode.VOICE_AND_BEEP) return
        val step = route.steps.getOrNull(progress.currentStepIndex) ?: return
        val dist = progress.distanceToManeuverMeters
        val tier = when {
            dist <= 75 -> 2
            dist <= 260 -> 1
            else -> 0
        }
        if (tier > 0 && (progress.currentStepIndex != lastNavStepSpoken || tier > lastNavPromptTier)) {
            lastNavStepSpoken = progress.currentStepIndex
            lastNavPromptTier = tier
            val voiceCode = audioManager.resolveVoiceCode(settings.appLanguage, settings.voiceLanguage) ?: "uz"
            val action = AppStrings.maneuverAction(step.maneuverType, step.modifier, voiceCode)
            val speech = if (tier == 2) {
                action
            } else {
                when (voiceCode) {
                    "ru" -> "Через $dist метров $action"
                    "en" -> "In $dist meters, $action"
                    else -> "$dist metrdan keyin $action"
                }
            }
            audioManager.speakNavigation(
                text = speech,
                useAudioFocus = settings.audioFocusEnabled,
                appLanguage = settings.appLanguage,
                voiceLanguage = settings.voiceLanguage
            )
        }
    }

    private fun quickAddCurrentLocation() {
        val state = RadarStateHolder.state.value
        val bearing = if (state.bearing >= 0f) state.bearing.toDouble() else -1.0
        repository.addCamera(
            lat = state.latitude,
            lon = state.longitude,
            speedLimit = 60,
            bearing = bearing,
            type = CameraType.SPEED,
            name = "${state.detectedRegion} • Mening kameram (60)"
        )
        RadarStateHolder.update { it.copy(cameraCount = repository.cameras.value.size) }
        Toast.makeText(this, "Nuqta bazaga qo'shildi (60 km/h)", Toast.LENGTH_SHORT).show()
    }

    private fun stopRadar() {
        val avgSpeed = if (speedSampleCount > 0) (speedSampleSum / speedSampleCount).toInt() else 0
        val region = RadarStateHolder.state.value.detectedRegion
        flushSessionToDb(region, avgSpeed)

        val dist = tripDistanceMeters
        val durSec = if (sessionStartMs > 0L) (System.currentTimeMillis() - sessionStartMs) / 1000L else 0L
        val cams = detector.totalAlertedCameras
        val overs = overspeedEventsCount
        val mSpd = maxSpeedKmh
        if (settings.telegramAutoSendTrip && dist >= 50.0 &&
            settings.telegramBotToken.isNotBlank() && settings.telegramChatId.isNotBlank()
        ) {
            val token = settings.telegramBotToken
            val chatId = settings.telegramChatId
            val msg = TelegramReporter.formatTripFinished(dist, durSec, mSpd, avgSpeed, cams, overs, region)
            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                TelegramReporter.sendMessage(token, chatId, msg)
            }
        }
        currentSessionId = -1L

        runCatching { locationManager.removeUpdates(this) }
        overlayController.hide()
        detector.resetCooldowns()
        RadarStateHolder.update {
            it.copy(
                isRunning = false,
                activeAlert = null,
                isOverlayActive = false
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val addIntent = Intent(this, RadarService::class.java).apply { action = ACTION_QUICK_ADD }
        val addPending = PendingIntent.getService(
            this,
            2,
            addIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, RadarService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(contentText)
            .setContentIntent(openPending)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_input_add, "+ Kamera", addPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "To'xtatish", stopPending)
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        flushSessionToDb()
        serviceScope.cancel()
        runCatching { locationManager.removeUpdates(this) }
        overlayController.hide()
        audioManager.release()
        RadarStateHolder.update { it.copy(isRunning = false, activeAlert = null, isOverlayActive = false) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "nukus_antiradar_gps"
        const val NOTIFICATION_ID = 101
        const val ACTION_START = "uz.nukus.antiradar.START"
        const val ACTION_STOP = "uz.nukus.antiradar.STOP"
        const val ACTION_QUICK_ADD = "uz.nukus.antiradar.QUICK_ADD"
        const val ACTION_SHOW_OVERLAY = "uz.nukus.antiradar.SHOW_OVERLAY"
        const val ACTION_HIDE_OVERLAY = "uz.nukus.antiradar.HIDE_OVERLAY"
        const val ACTION_RESET_TRIP = "uz.nukus.antiradar.RESET_TRIP"
    }
}
