package uz.nukus.antiradar.service

import android.os.SystemClock
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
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
import uz.nukus.antiradar.data.PeriodReportSummary
import uz.nukus.antiradar.data.RadarSettings
import uz.nukus.antiradar.data.SoundMode
import uz.nukus.antiradar.data.TripReportRepository
import uz.nukus.antiradar.engine.GeoUtils
import uz.nukus.antiradar.engine.LocationHelper
import uz.nukus.antiradar.engine.RadarDetector
import uz.nukus.antiradar.engine.RadarStateHolder
import uz.nukus.antiradar.integration.ReportImageGenerator
import uz.nukus.antiradar.integration.TelegramReporter
import uz.nukus.antiradar.model.CameraType
import uz.nukus.antiradar.navigation.ActiveRouteHolder
import uz.nukus.antiradar.navigation.NavRoute
import uz.nukus.antiradar.navigation.RouteEngine
import uz.nukus.antiradar.overlay.OverlayController
import kotlin.math.roundToInt

class RadarService : Service() {

    private lateinit var locationTracker: LocationHelper.DualLocationTracker
    private lateinit var repository: CameraRepository
    private lateinit var reportRepo: TripReportRepository
    private lateinit var settings: RadarSettings
    private lateinit var audioManager: AlertAudioManager
    private lateinit var overlayController: OverlayController
    private val detector = RadarDetector()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var lastLocation: Location? = null
    private var lastOdometerLoc: Location? = null
    private var lastStableSpeedKmh = 0
    private var lastGoodFixMs = 0L
    private var consecutiveSpikeCount = 0
    private var tripDistanceMeters = 0.0
    private var maxSpeedKmh = 0
    private var speedSampleSum = 0L
    private var speedSampleCount = 0
    private var overspeedEventsCount = 0

    private var seatbeltRemindedThisTrip = false
    private var driveActiveAccumMs = 0L
    private var lastMovementCheckMs = 0L
    private var lastStoppedAtMs = 0L
    private var fatigueReminded = false

    private var currentSessionId = -1L
    private var sessionStartMs = 0L
    private var lastSessionFlushMs = 0L
    private val loggedCamSeenMs = HashMap<String, Long>()
    private val loggedOverspeedSeenMs = HashMap<String, Long>()

    private var lastNavRoute: NavRoute? = null
    private var lastNavStepSpoken = -1
    private var lastNavPromptTier = 0
    private var lastRerouteMs = 0L
    @Volatile
    private var isRerouting = false
    @Volatile
    private var currentRoadSpeedLimit: Int? = null
    @Volatile
    private var isRoadLimitLoading = false
    @Volatile
    private var radarActive = false
    @Volatile
    private var lastFixHandledMs = 0L
    private var lastRoadLimitCheckMs = 0L
    private var lastRoadLimitLat = 0.0
    private var lastRoadLimitLon = 0.0
    private var roadLimitFoundLat = 0.0
    private var roadLimitFoundLon = 0.0
    private var lastTrackLat = 0.0
    private var lastTrackLon = 0.0
    private var lastTrackLogMs = 0L

    /** Without it a tunnel leaves the last speed and warning frozen on the screen. */
    private val gpsWatchdog = object : Runnable {
        override fun run() {
            if (!radarActive) return
            val silentMs = SystemClock.elapsedRealtime() - lastFixHandledMs
            if (silentMs > GPS_LOST_MS && RadarStateHolder.state.value.hasGpsFix) {
                RadarStateHolder.update {
                    it.copy(hasGpsFix = false, speedKmh = 0, activeAlert = null, isHighwayRangeActive = false)
                }
                overlayController.update(RadarStateHolder.state.value)
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIFICATION_ID, buildNotification(AppStrings.gpsSearching(settings.appLanguage)))
            }
            mainHandler.postDelayed(this, 3_000L)
        }
    }

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (settings.autoStopOnPower && RadarStateHolder.state.value.isRunning) {
                stopRadar()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        locationTracker = LocationHelper.DualLocationTracker(this, 1000L, useBackgroundThread = true, freshOnly = true) { loc ->
            handleLocationUpdate(loc)
        }
        repository = CameraRepository.getInstance(this)
        reportRepo = TripReportRepository.getInstance(this)
        settings = RadarSettings(this)
        audioManager = AlertAudioManager(this)
        overlayController = OverlayController(
            context = this,
            onAddFixedCamera = { quickAddCurrentLocation(CameraType.SPEED) },
            onAddPolicePost = { quickAddCurrentLocation(CameraType.POLICE_POST) },
            onAddMobileTripod = { quickAddCurrentLocation(CameraType.MOBILE_ZONE) },
            onToggleMute = { toggleMuteFromOverlay() },
            onPowerOff = { stopRadar() },
            onToggleVehicleProfile = { toggleVehicleProfileFromOverlay() },
            keepScreenOn = { settings.keepScreenOn },
            initialPos = { settings.overlayPosX to settings.overlayPosY },
            onPosSaved = { x, y ->
                settings.overlayPosX = x
                settings.overlayPosY = y
            }
        )
        createNotificationChannel()
        ContextCompat.registerReceiver(
            this,
            powerReceiver,
            IntentFilter(Intent.ACTION_POWER_DISCONNECTED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (!radarActive && action in ACTIONS_FOR_RUNNING_RADAR) {
            // A button from an old notification: do not leave an idle service behind
            if (action == ACTION_QUICK_ADD) quickAddCurrentLocation()
            stopSelf()
            return START_NOT_STICKY
        }
        when (action) {
            ACTION_STOP -> {
                stopRadar()
                return START_NOT_STICKY
            }
            ACTION_QUICK_ADD -> {
                quickAddCurrentLocation()
            }
            ACTION_RESET_TRIP -> {
                synchronized(this) {
                    flushSessionToDb()
                    resetTripCounters()
                    sessionStartMs = System.currentTimeMillis()
                    currentSessionId = reportRepo.startSession(
                        RadarStateHolder.state.value.detectedRegion,
                        sessionStartMs
                    )
                }
                RadarStateHolder.update {
                    it.copy(
                        tripDistanceMeters = 0.0,
                        maxSpeedKmh = 0,
                        avgSpeedKmh = 0,
                        camerasAlertedCount = 0,
                        overspeedEventsCount = 0
                    )
                }
            }
            ACTION_FLUSH_REPORT -> {
                flushSessionToDb()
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
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                // Android 14+ throws when a location service starts in background without permission
                val started = runCatching {
                    startForeground(NOTIFICATION_ID, buildNotification(AppStrings.notifActive(settings.appLanguage)))
                }.isSuccess
                if (!started) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (!radarActive) {
                    radarActive = true
                    lastFixHandledMs = SystemClock.elapsedRealtime()
                    mainHandler.removeCallbacks(gpsWatchdog)
                    mainHandler.postDelayed(gpsWatchdog, 3_000L)
                }
                locationTracker.start()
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
                        isOverlayActive = overlayController.isShowing(),
                        isTruckMode = settings.truckMode,
                        soundMode = settings.soundMode
                    )
                }
            }
        }
        return START_STICKY
    }

    private fun resetTripCounters() {
        detector.resetCooldowns()
        lastOdometerLoc = null
        lastStableSpeedKmh = 0
        consecutiveSpikeCount = 0
        tripDistanceMeters = 0.0
        maxSpeedKmh = 0
        speedSampleSum = 0L
        speedSampleCount = 0
        overspeedEventsCount = 0
        loggedCamSeenMs.clear()
        loggedOverspeedSeenMs.clear()
        seatbeltRemindedThisTrip = false
        driveActiveAccumMs = 0L
        lastMovementCheckMs = 0L
        lastStoppedAtMs = 0L
        fatigueReminded = false
    }

    /** True when the key was not seen for a while; seeing it again keeps it "known". */
    private fun markSeen(seen: HashMap<String, Long>, key: String, nowMs: Long): Boolean {
        val last = seen.put(key, nowMs)
        return last == null || nowMs - last > SAME_CAMERA_MS
    }

    @Synchronized
    private fun handleLocationUpdate(location: Location) {
        val prev = lastLocation
        if (!LocationHelper.isBetterLocation(location, prev)) {
            return
        }
        val isNetworkOnly = location.provider == LocationManager.NETWORK_PROVIDER || location.accuracy > 45f
        val elapsedMs = SystemClock.elapsedRealtime()
        if (!isNetworkOnly) {
            lastGoodFixMs = elapsedMs
        } else if (lastStableSpeedKmh >= 5 && elapsedMs - lastGoodFixMs < 8_000L) {
            // Short weak-signal spell while driving: do not drop the speed to 0 and hide the alert
            return
        }
        lastLocation = location
        lastFixHandledMs = elapsedMs
        val prevOdo = lastOdometerLoc

        var rawSpeedMs = 0f
        if (!isNetworkOnly) {
            if (location.hasSpeed()) {
                val noisySpeedAcc = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                    location.hasSpeedAccuracy() &&
                    location.speedAccuracyMetersPerSecond > 4.5f &&
                    location.speed < 3.0f
                val noisyHandDrift = (location.accuracy > 15f && location.speed < 1.35f) ||
                    (lastStableSpeedKmh == 0 && !location.hasBearing() && location.speed < 1.5f)
                if (!noisySpeedAcc && !noisyHandDrift && location.speed >= 0.9f) {
                    rawSpeedMs = location.speed
                }
            } else if (prevOdo != null && location.accuracy <= 18f && prevOdo.accuracy <= 18f) {
                val stepM = GeoUtils.distanceMeters(prevOdo.latitude, prevOdo.longitude, location.latitude, location.longitude)
                val dtSec = ((location.time - prevOdo.time) / 1000.0)
                val minDisplacement = maxOf(22.0, (location.accuracy + prevOdo.accuracy) * 1.4)
                if (dtSec >= 2.0 && stepM >= minDisplacement) {
                    val impliedMs = (stepM / dtSec).toFloat()
                    if (impliedMs in 1.2f..72f) {
                        rawSpeedMs = impliedMs
                    }
                }
            }
        }

        var speedKmh = (rawSpeedMs * 3.6f).roundToInt().coerceIn(0, 260)
        // Reject single-tick stationary indoor GPS jump spikes (>35 km/h straight from 0)
        if (lastStableSpeedKmh == 0 && speedKmh > 35 && location.accuracy > 12f) {
            consecutiveSpikeCount++
            if (consecutiveSpikeCount < 2) {
                speedKmh = 0
            }
        } else {
            consecutiveSpikeCount = 0
        }
        lastStableSpeedKmh = speedKmh

        if (!isNetworkOnly && location.accuracy <= 28f && speedKmh >= 4) {
            if (prevOdo == null) {
                lastOdometerLoc = location
            } else {
                val stepM = GeoUtils.distanceMeters(prevOdo.latitude, prevOdo.longitude, location.latitude, location.longitude)
                val dtSec = ((location.time - prevOdo.time) / 1000.0).coerceAtLeast(0.5)
                val minVerifiedStep = maxOf(10.0, (location.accuracy + prevOdo.accuracy) * 0.6)
                if (stepM in minVerifiedStep..250.0 && (stepM / dtSec) <= 75.0) {
                    tripDistanceMeters += stepM
                    lastOdometerLoc = location
                } else if (stepM >= minVerifiedStep) {
                    // GPS gap or jump: skip the distance, but measure from here on
                    lastOdometerLoc = location
                }
            }
        } else if (lastOdometerLoc == null && !isNetworkOnly && location.accuracy <= 28f) {
            lastOdometerLoc = location
        }

        val bearing = if (location.hasBearing() && speedKmh >= 4) location.bearing else -1f

        if (speedKmh in 6..260 && location.accuracy <= 30f) {
            if (speedKmh > maxSpeedKmh) {
                maxSpeedKmh = speedKmh
            }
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
            hasBearing = bearing >= 0f,
            cameras = cameras,
            baseAlertDistanceMeters = settings.alertDistanceMeters,
            highwayModeAuto = settings.highwayModeAuto,
            toleranceKmh = settings.speedToleranceKmh,
            quietCityMode = settings.quietCityMode,
            truckMode = settings.truckMode
        )

        val nowMs = System.currentTimeMillis()
        if (!isNetworkOnly && location.accuracy <= 28f && (speedKmh >= 4 || lastTrackLogMs == 0L)) {
            val trackDist = if (lastTrackLogMs == 0L) Double.MAX_VALUE
            else GeoUtils.distanceMeters(lastTrackLat, lastTrackLon, location.latitude, location.longitude)
            if (lastTrackLogMs == 0L || trackDist >= 30.0 || (speedKmh >= 8 && nowMs - lastTrackLogMs >= 10_000L)) {
                lastTrackLat = location.latitude
                lastTrackLon = location.longitude
                lastTrackLogMs = nowMs
                reportRepo.logTrackPoint(location.latitude, location.longitude, speedKmh, nowMs)
            }
        }
        if (speedKmh < 5) {
            // Standing in a jam does not make the camera ahead a new one
            for (seen in listOf(loggedCamSeenMs, loggedOverspeedSeenMs)) {
                seen.entries.forEach { if (nowMs - it.value <= SAME_CAMERA_MS) it.setValue(nowMs) }
            }
        }
        if (alert != null) {
            if (speedKmh >= 5) {
                val isNewCamPass = markSeen(loggedCamSeenMs, alert.camera.id, nowMs)
                val isNewOverspeed = alert.isOverspeed && markSeen(loggedOverspeedSeenMs, alert.camera.id, nowMs)

                if (isNewCamPass || isNewOverspeed) {
                    if (isNewOverspeed) {
                        overspeedEventsCount++
                    }
                    reportRepo.logRadarEvent(
                        camera = alert.camera,
                        driverSpeedKmh = speedKmh,
                        isOverspeed = alert.isOverspeed,
                        lat = location.latitude,
                        lon = location.longitude,
                        regionName = regionName,
                        nowMs = nowMs
                    )
                    flushSessionToDb(regionName, avgSpeed)
                    lastSessionFlushMs = nowMs
                }
            }

            if (alert.shouldTriggerSound) {
                audioManager.playAlert(
                    alert = alert,
                    soundMode = settings.soundMode,
                    useAudioFocus = settings.audioFocusEnabled,
                    appLanguage = settings.appLanguage,
                    voiceLanguage = settings.voiceLanguage,
                    muteDuringCall = settings.muteDuringCall
                )
            }
        }

        evaluateActiveRoute(location.latitude, location.longitude)
        maybeRefreshRoadSpeedLimit(location.latitude, location.longitude, nowMs)

        if (nowMs - lastSessionFlushMs >= 5_000L) {
            lastSessionFlushMs = nowMs
            flushSessionToDb(regionName, avgSpeed)
        }

        val highwayActive = settings.highwayModeAuto && speedKmh >= 70

        if (settings.safetyRemindersEnabled) {
            if (!seatbeltRemindedThisTrip && speedKmh in 15..220) {
                seatbeltRemindedThisTrip = true
                audioManager.playSafetyReminder(
                    clipName = "belt_remind",
                    fallbackTextUz = "Xavfsizlik kamarini taqishni unutmang",
                    fallbackTextRu = "Не забудьте пристегнуть ремень безопасности",
                    fallbackTextEn = "Please fasten your seat belt",
                    soundMode = settings.soundMode,
                    useAudioFocus = settings.audioFocusEnabled,
                    appLanguage = settings.appLanguage,
                    voiceLanguage = settings.voiceLanguage,
                    muteDuringCall = settings.muteDuringCall
                )
            }
            if (speedKmh >= 10) {
                if (lastMovementCheckMs > 0L) {
                    val delta = (nowMs - lastMovementCheckMs).coerceIn(0L, 10_000L)
                    driveActiveAccumMs += delta
                }
                lastMovementCheckMs = nowMs
                lastStoppedAtMs = 0L
                if (!fatigueReminded && driveActiveAccumMs >= 2L * 3600_000L) {
                    fatigueReminded = true
                    audioManager.playSafetyReminder(
                        clipName = "rest",
                        fallbackTextUz = "Siz 2 soatdan beri ruldasiz. Qisqa tanaffus qiling",
                        fallbackTextRu = "Вы за рулем более 2 часов. Рекомендуется отдохнуть",
                        fallbackTextEn = "You have been driving for 2 hours. Take a short break",
                        soundMode = settings.soundMode,
                        useAudioFocus = settings.audioFocusEnabled,
                        appLanguage = settings.appLanguage,
                        voiceLanguage = settings.voiceLanguage,
                        muteDuringCall = settings.muteDuringCall
                    )
                    mainHandler.post {
                        Toast.makeText(
                            this,
                            "2 soatdan beri ruldasiz — qisqa tanaffus qiling!",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            } else {
                lastMovementCheckMs = 0L
                if (lastStoppedAtMs == 0L) {
                    lastStoppedAtMs = nowMs
                } else if ((nowMs - lastStoppedAtMs) >= 10 * 60_000L) {
                    driveActiveAccumMs = 0L
                    fatigueReminded = false
                }
            }
        }

        RadarStateHolder.update {
            it.copy(
                isRunning = true,
                hasGpsFix = true,
                speedKmh = speedKmh,
                bearing = bearing,
                hasBearing = bearing >= 0f,
                latitude = location.latitude,
                longitude = location.longitude,
                detectedRegion = regionName,
                activeAlert = alert,
                cameraCount = cameras.size,
                isOverlayActive = overlayController.isShowing(),
                isHighwayRangeActive = highwayActive,
                isTruckMode = settings.truckMode,
                soundMode = settings.soundMode,
                tripDistanceMeters = tripDistanceMeters,
                maxSpeedKmh = maxSpeedKmh,
                avgSpeedKmh = avgSpeed,
                camerasAlertedCount = detector.totalAlertedCameras,
                overspeedEventsCount = overspeedEventsCount,
                roadSpeedLimit = effectiveRoadLimit()
            )
        }

        mainHandler.post {
            overlayController.update(RadarStateHolder.state.value)
        }

        val lang = settings.appLanguage
        val notifText = if (alert != null) {
            "${AppStrings.cameraLabel(alert.camera.type, lang)} • ${alert.distanceMeters} m (${alert.effectiveSpeedLimit} km/h)"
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

    private fun effectiveRoadLimit(): Int? {
        val raw = currentRoadSpeedLimit ?: return null
        return if (settings.truckMode && raw > 70) 70 else raw
    }

    private fun maybeRefreshRoadSpeedLimit(lat: Double, lon: Double, nowMs: Long) {
        val movedM = if (lastRoadLimitCheckMs == 0L) {
            Double.MAX_VALUE
        } else {
            GeoUtils.distanceMeters(lastRoadLimitLat, lastRoadLimitLon, lat, lon)
        }
        // Free public servers: ask only after moving on, one request at a time, at most every 8 seconds
        if (isRoadLimitLoading || movedM < 160.0 || (nowMs - lastRoadLimitCheckMs) < 8_000L) return
        isRoadLimitLoading = true
        lastRoadLimitCheckMs = nowMs
        lastRoadLimitLat = lat
        lastRoadLimitLon = lon
        serviceScope.launch {
            val lim = try {
                RouteEngine.fetchRoadSpeedLimit(lat, lon)
            } finally {
                isRoadLimitLoading = false
            }
            if (!radarActive) return@launch
            if (lim != null) {
                roadLimitFoundLat = lat
                roadLimitFoundLon = lon
            }
            // Unknown road: forget the old limit once we are well away from where it was read
            val expired = lim == null &&
                GeoUtils.distanceMeters(roadLimitFoundLat, roadLimitFoundLon, lat, lon) > 400.0
            if ((lim != null || expired) && lim != currentRoadSpeedLimit) {
                currentRoadSpeedLimit = lim
                val effective = effectiveRoadLimit()
                RadarStateHolder.update { it.copy(roadSpeedLimit = effective) }
                mainHandler.post { overlayController.update(RadarStateHolder.state.value) }
            }
        }
    }

    private fun evaluateActiveRoute(lat: Double, lon: Double) {
        val currentNav = ActiveRouteHolder.state.value
        val route = currentNav.route ?: return
        if (route !== lastNavRoute) {
            // Another route: its step numbers have nothing to do with the prompts already spoken
            lastNavRoute = route
            lastNavStepSpoken = -1
            lastNavPromptTier = 0
        }

        val progress = RouteEngine.evaluateProgress(route, currentNav.currentStepIndex, lat, lon)
        ActiveRouteHolder.update { if (it.route === route) progress else it }

        if (progress.arrived) {
            if (settings.soundMode == SoundMode.VOICE_AND_BEEP) {
                audioManager.speakNavigation(
                    text = AppStrings.arrivedMessage(settings.appLanguage),
                    useAudioFocus = settings.audioFocusEnabled,
                    appLanguage = settings.appLanguage,
                    voiceLanguage = settings.voiceLanguage,
                    maneuverType = "arrive",
                    muteDuringCall = settings.muteDuringCall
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
                val res = try {
                    RouteEngine.fetchRoute(
                        fromLat = lat,
                        fromLon = lon,
                        toLat = route.destLat,
                        toLon = route.destLon,
                        destName = route.destinationName,
                        cameras = repository.cameras.value,
                        travelMode = route.travelMode
                    )
                } finally {
                    isRerouting = false
                }
                res.onSuccess { newRoute ->
                    if (ActiveRouteHolder.state.value.route !== route) return@onSuccess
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
        val isArrival = step.maneuverType == "arrive"
        val tier = when {
            // "You have arrived" is said on arrival itself, not 75 m before it
            dist <= 75 && !isArrival -> 2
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
                voiceLanguage = settings.voiceLanguage,
                maneuverType = if (isArrival) "arrive_soon" else step.maneuverType,
                modifier = step.modifier,
                distanceBucketMeters = if (tier == 1 && !isArrival) {
                    (((dist + 25) / 50) * 50).coerceIn(50, 250)
                } else {
                    0
                },
                muteDuringCall = settings.muteDuringCall
            )
        }
    }

    private fun quickAddCurrentLocation(camType: CameraType = CameraType.SPEED) {
        val state = RadarStateHolder.state.value
        val lang = settings.appLanguage
        if (!state.hasGpsFix) {
            mainHandler.post { Toast.makeText(this, AppStrings.toastNoGps(lang), Toast.LENGTH_SHORT).show() }
            return
        }
        val bearing = if (state.bearing >= 0f) state.bearing.toDouble() else -1.0
        val label = "${state.detectedRegion} • ${AppStrings.cameraLabel(camType, lang)}"
        repository.addCamera(
            lat = state.latitude,
            lon = state.longitude,
            speedLimit = currentRoadSpeedLimit ?: 60,
            bearing = bearing,
            type = camType,
            name = label
        )
        RadarStateHolder.update { it.copy(cameraCount = repository.cameras.value.size) }
        mainHandler.post {
            Toast.makeText(
                this,
                "${AppStrings.cameraLabel(camType, lang)} — ${AppStrings.toastCameraAdded(lang)}",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun toggleMuteFromOverlay() {
        val next = if (settings.soundMode == SoundMode.MUTE) SoundMode.VOICE_AND_BEEP else SoundMode.MUTE
        settings.soundMode = next
        RadarStateHolder.update { it.copy(soundMode = next) }
        val lang = settings.appLanguage
        mainHandler.post {
            overlayController.update(RadarStateHolder.state.value)
            Toast.makeText(
                this,
                AppStrings.toastSoundState(lang, next == SoundMode.MUTE),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun toggleVehicleProfileFromOverlay() {
        val nextTruck = !settings.truckMode
        settings.truckMode = nextTruck
        RadarStateHolder.update {
            it.copy(
                isTruckMode = nextTruck,
                roadSpeedLimit = effectiveRoadLimit()
            )
        }
        val lang = settings.appLanguage
        mainHandler.post {
            overlayController.update(RadarStateHolder.state.value)
            Toast.makeText(
                this,
                AppStrings.vehicleProfileSetting(lang, nextTruck),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun stopRadar() {
        // First: waits for a fix being processed, and none can switch the state back on after this
        radarActive = false
        mainHandler.removeCallbacks(gpsWatchdog)
        locationTracker.stop()

        val avgSpeed = if (speedSampleCount > 0) (speedSampleSum / speedSampleCount).toInt() else 0
        val region = RadarStateHolder.state.value.detectedRegion
        flushSessionToDb(region, avgSpeed)

        val dist = tripDistanceMeters
        val now = System.currentTimeMillis()
        val startMs = if (sessionStartMs > 0L) sessionStartMs else now
        val durSec = (now - startMs) / 1000L
        val cams = detector.totalAlertedCameras
        val overs = overspeedEventsCount
        val mSpd = maxSpeedKmh
        if (settings.telegramAutoSendTrip && dist >= 50.0 &&
            settings.telegramBotToken.isNotBlank() && settings.telegramChatId.isNotBlank()
        ) {
            val token = settings.telegramBotToken
            val chatId = settings.telegramChatId
            val appLang = settings.appLanguage
            val msg = TelegramReporter.formatTripFinished(dist, durSec, mSpd, avgSpeed, cams, overs, region)
            val snapSummary = PeriodReportSummary(
                fromMs = startMs,
                toMs = now,
                tripCount = 1,
                totalDistanceKm = dist / 1000.0,
                totalDurationMinutes = (durSec / 60L).toInt().coerceAtLeast(1),
                maxSpeedKmh = mSpd,
                avgSpeedKmh = avgSpeed,
                totalCamerasPassed = cams,
                totalOverspeeds = overs,
                safetyScore = (100 - overs * 8 - if (mSpd > 130) 10 else 0).coerceIn(15, 100),
                topRegion = region,
                dailyBreakdown = emptyList(),
                overspeedCameraNames = emptyList()
            )
            val fbLat = lastTrackLat.takeIf { it != 0.0 } ?: 42.4619
            val fbLon = lastTrackLon.takeIf { it != 0.0 } ?: 59.6166
            val appCtx = applicationContext
            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                val trackPoints = reportRepo.getTrackPoints(startMs, now)
                val radarEvents = reportRepo.getRadarEvents(startMs, now)
                val pngRes = runCatching {
                    ReportImageGenerator.writeReportPngToCache(
                        appCtx,
                        snapSummary,
                        AppStrings.periodDailyLabel(appLang),
                        appLang,
                        trackPoints = trackPoints,
                        radarEvents = radarEvents,
                        fallbackLat = fbLat,
                        fallbackLon = fbLon
                    )
                }
                val pngFile = pngRes.getOrNull()
                if (pngFile != null) {
                    val sent = TelegramReporter.sendPhoto(token, chatId, pngFile, msg)
                    if (sent.isFailure) {
                        TelegramReporter.sendMessage(token, chatId, msg)
                    }
                } else {
                    TelegramReporter.sendMessage(token, chatId, msg)
                }
            }
        }
        currentSessionId = -1L
        currentRoadSpeedLimit = null
        lastRoadLimitCheckMs = 0L
        lastGoodFixMs = 0L
        settings.btStartedDevice = ""
        lastLocation = null
        resetTripCounters()
        lastTrackLogMs = 0L
        lastTrackLat = 0.0
        lastTrackLon = 0.0

        overlayController.hide()
        RadarStateHolder.update {
            it.copy(
                isRunning = false,
                speedKmh = 0,
                activeAlert = null,
                isHighwayRangeActive = false,
                isOverlayActive = false,
                roadSpeedLimit = null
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

        val lang = settings.appLanguage
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(contentText)
            .setContentIntent(openPending)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_input_add, AppStrings.btnMapQuickAddLabel(lang), addPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, AppStrings.notifStopAction(lang), stopPending)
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

    override fun onTaskRemoved(rootIntent: Intent?) {
        flushSessionToDb()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        unregisterReceiver(powerReceiver)
        radarActive = false
        mainHandler.removeCallbacks(gpsWatchdog)
        locationTracker.stop()
        flushSessionToDb()
        serviceScope.cancel()
        overlayController.hide()
        audioManager.release()
        RadarStateHolder.update {
            it.copy(isRunning = false, speedKmh = 0, activeAlert = null, isOverlayActive = false)
        }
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
        const val ACTION_FLUSH_REPORT = "uz.nukus.antiradar.FLUSH_REPORT"

        private const val GPS_LOST_MS = 12_000L
        private const val SAME_CAMERA_MS = 45_000L
        private val ACTIONS_FOR_RUNNING_RADAR = setOf(
            ACTION_STOP,
            ACTION_QUICK_ADD,
            ACTION_SHOW_OVERLAY,
            ACTION_HIDE_OVERLAY,
            ACTION_RESET_TRIP,
            ACTION_FLUSH_REPORT
        )
    }
}
