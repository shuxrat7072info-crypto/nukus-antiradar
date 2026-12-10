package uz.nukus.antiradar

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.cachemanager.CacheManager
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.TilesOverlay
import uz.nukus.antiradar.data.AppLanguage
import uz.nukus.antiradar.data.AppStrings
import uz.nukus.antiradar.data.CameraRepository
import uz.nukus.antiradar.data.RadarSettings
import uz.nukus.antiradar.data.SoundMode
import uz.nukus.antiradar.data.ThemeMode
import uz.nukus.antiradar.data.VoiceLanguage
import uz.nukus.antiradar.databinding.ActivityMainBinding
import uz.nukus.antiradar.engine.AlertStage
import uz.nukus.antiradar.engine.GeoUtils
import uz.nukus.antiradar.engine.RadarStateHolder
import uz.nukus.antiradar.engine.RadarUiState
import uz.nukus.antiradar.model.CameraType
import uz.nukus.antiradar.model.RadarCamera
import uz.nukus.antiradar.navigation.ActiveNavState
import uz.nukus.antiradar.navigation.ActiveRouteHolder
import uz.nukus.antiradar.navigation.PlaceResult
import uz.nukus.antiradar.navigation.RouteEngine
import uz.nukus.antiradar.navigation.SavedPlacesRepository
import uz.nukus.antiradar.service.RadarService
import uz.nukus.antiradar.ui.CameraAdapter
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: CameraRepository
    private lateinit var settings: RadarSettings
    private lateinit var savedPlaces: SavedPlacesRepository
    private lateinit var cameraAdapter: CameraAdapter

    private val activeMarkers = HashMap<String, Marker>()
    private val markerIconCache = HashMap<String, BitmapDrawable>()
    private val mapRefreshHandler = Handler(Looper.getMainLooper())
    private val mapRefreshRunnable = Runnable { refreshVisibleMapMarkers(force = false) }
    private var markerRefreshJob: Job? = null

    private var userMarker: Marker? = null
    private var routePolyline: Polyline? = null
    private var destinationMarker: Marker? = null
    private var lastRenderedRouteRef: Any? = null
    private var lastMapCenterInitialized = false
    private var lastUserMarkerLat = 0.0
    private var lastUserMarkerLon = 0.0
    private var lastMarkerQueryLat = Double.NaN
    private var lastMarkerQueryLon = Double.NaN
    private var lastMarkerQueryZoom = -1.0
    private var currentSearchQuery = ""
    private var selectedRegionLabel = "Nukus"
    private var lastVisibleMarkerCount = 0

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val fineGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            hasLocationPermission()
        if (fineGranted) {
            startRadarService()
        } else {
            Toast.makeText(
                this,
                "Radar ishlashi uchun GPS (Joylashuv) ruxsati kerak",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(this)) {
            sendServiceAction(RadarService.ACTION_SHOW_OVERLAY)
        } else {
            Toast.makeText(
                this,
                "Boshqa ilovalar ustidan ko'rsatish ruxsati berilmadi",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        Configuration.getInstance().apply {
            userAgentValue = "UZAntiradar/1.3.2 (Android)"
            load(applicationContext, getSharedPreferences("osmdroid_prefs", MODE_PRIVATE))
            tileDownloadThreads = 4
            tileFileSystemThreads = 4
            tileFileSystemCacheMaxBytes = 250L * 1024L * 1024L
            tileDownloadMaxQueueSize = 40
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val origHeaderTop = binding.headerBar.paddingTop
        val origNavBottom = binding.bottomNav.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.headerBar.setPadding(
                binding.headerBar.paddingLeft,
                origHeaderTop + bars.top,
                binding.headerBar.paddingRight,
                binding.headerBar.paddingBottom
            )
            binding.bottomNav.setPadding(
                binding.bottomNav.paddingLeft,
                binding.bottomNav.paddingTop,
                binding.bottomNav.paddingRight,
                origNavBottom + bars.bottom
            )
            insets
        }

        repository = CameraRepository.getInstance(this)
        settings = RadarSettings(this)
        savedPlaces = SavedPlacesRepository(this)

        setupNavigation()
        setupRadarControls()
        setupMap()
        setupCameraListAndSettings()
        applyThemeMode()
        applyKeepScreenOn()
        applyHudMirrorMode()
        applyLanguage()
        observeState()
    }

    private fun setupNavigation() {
        binding.bottomNav.setOnItemSelectedListener { item ->
            val showMap = item.itemId == R.id.nav_map
            binding.viewRadar.visibility = if (item.itemId == R.id.nav_radar) View.VISIBLE else View.GONE
            binding.viewMap.visibility = if (showMap) View.VISIBLE else View.GONE
            binding.viewCameras.visibility = if (item.itemId == R.id.nav_cameras) View.VISIBLE else View.GONE
            if (showMap) {
                binding.osmMap.onResume()
                scheduleMapMarkerRefresh(force = true, delayMs = 80L)
            } else {
                binding.osmMap.onPause()
            }
            true
        }
    }

    private fun setupRadarControls() {
        updateSoundButtonLabel()
        binding.btnSoundMode.setOnClickListener {
            val next = when (settings.soundMode) {
                SoundMode.VOICE_AND_BEEP -> SoundMode.BEEP_ONLY
                SoundMode.BEEP_ONLY -> SoundMode.MUTE
                SoundMode.MUTE -> SoundMode.VOICE_AND_BEEP
            }
            settings.soundMode = next
            updateSoundButtonLabel()
        }

        binding.btnAppLang.setOnClickListener { showAppLanguageDialog() }

        binding.btnThemeMode.setOnClickListener {
            settings.themeMode = when (settings.themeMode) {
                ThemeMode.AUTO -> ThemeMode.NIGHT
                ThemeMode.NIGHT -> ThemeMode.DAY
                ThemeMode.DAY -> ThemeMode.AUTO
            }
            applyThemeMode()
            renderRadarUi(RadarStateHolder.state.value)
        }

        binding.btnToggleRadar.setOnClickListener {
            if (RadarStateHolder.state.value.isRunning) {
                sendServiceAction(RadarService.ACTION_STOP)
            } else {
                requestPermissionsAndStart()
            }
        }

        binding.btnToggleOverlay.setOnClickListener {
            val state = RadarStateHolder.state.value
            if (!state.isRunning) {
                Toast.makeText(this, "Avval Radarni yoqing", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (state.isOverlayActive) {
                sendServiceAction(RadarService.ACTION_HIDE_OVERLAY)
            } else {
                if (Settings.canDrawOverlays(this)) {
                    sendServiceAction(RadarService.ACTION_SHOW_OVERLAY)
                } else {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    overlayPermissionLauncher.launch(intent)
                }
            }
        }

        binding.btnHudMirror.setOnClickListener {
            settings.hudMirrorMode = !settings.hudMirrorMode
            applyHudMirrorMode()
        }

        binding.btnResetTrip.setOnClickListener {
            if (RadarStateHolder.state.value.isRunning) {
                sendServiceAction(RadarService.ACTION_RESET_TRIP)
            } else {
                RadarStateHolder.update {
                    it.copy(tripDistanceMeters = 0.0, maxSpeedKmh = 0, avgSpeedKmh = 0, camerasAlertedCount = 0)
                }
            }
            Toast.makeText(this, "Safar statistikasi nollandi", Toast.LENGTH_SHORT).show()
        }

        binding.btnAddCameraHere.setOnClickListener {
            val state = RadarStateHolder.state.value
            val bearing = if (state.bearing >= 0f) state.bearing.toDouble() else -1.0
            showAddCameraDialog(state.latitude, state.longitude, bearing)
        }
    }

    private fun setupMap() {
        binding.osmMap.setTileSource(TileSourceFactory.MAPNIK)
        binding.osmMap.setMultiTouchControls(true)
        binding.osmMap.zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        binding.osmMap.isTilesScaledToDpi = true
        binding.osmMap.isFlingEnabled = true
        binding.osmMap.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        binding.osmMap.controller.setZoom(13.5)
        binding.osmMap.controller.setCenter(GeoPoint(NUKUS_LAT, NUKUS_LON))

        val eventsOverlay = MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean = false

            override fun longPressHelper(p: GeoPoint?): Boolean {
                p ?: return false
                showMapPointActionDialog(p)
                return true
            }
        })
        binding.osmMap.overlays.add(eventsOverlay)

        binding.osmMap.addMapListener(object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean {
                scheduleMapMarkerRefresh()
                return false
            }

            override fun onZoom(event: ZoomEvent?): Boolean {
                scheduleMapMarkerRefresh()
                return false
            }
        })

        updateRotateButtonLabel()
        binding.btnToggleRotate.setOnClickListener {
            settings.autoRotateMap = !settings.autoRotateMap
            updateRotateButtonLabel()
            if (!settings.autoRotateMap) {
                binding.osmMap.mapOrientation = 0f
            }
        }

        binding.btnPickRegion.setOnClickListener { showRegionPickerDialog() }
        binding.btnSearchPlace.setOnClickListener { showPlaceSearchDialog(assignMode = null) }
        binding.btnHomePlace.setOnClickListener {
            val home = savedPlaces.getHome()
            if (home != null) {
                startNavigationTo(home)
            } else {
                showPlaceSearchDialog(assignMode = "HOME")
            }
        }
        binding.btnWorkPlace.setOnClickListener {
            val work = savedPlaces.getWork()
            if (work != null) {
                startNavigationTo(work)
            } else {
                showPlaceSearchDialog(assignMode = "WORK")
            }
        }
        binding.btnStopRoute.setOnClickListener {
            ActiveRouteHolder.clear()
        }
        binding.btnOpenYandex.setOnClickListener {
            val route = ActiveRouteHolder.state.value.route
            val lat = route?.destLat ?: binding.osmMap.mapCenter.latitude
            val lon = route?.destLon ?: binding.osmMap.mapCenter.longitude
            openInYandex(lat, lon)
        }
        binding.btnSaveOffline.setOnClickListener {
            downloadVisibleAreaOffline()
        }

        binding.fabCenterGps.setOnClickListener {
            val state = RadarStateHolder.state.value
            val target = if (state.hasGpsFix) {
                GeoPoint(state.latitude, state.longitude)
            } else {
                GeoPoint(NUKUS_LAT, NUKUS_LON)
            }
            binding.osmMap.controller.animateTo(target, 15.0, 500L)
            scheduleMapMarkerRefresh(force = true, delayMs = 480L)
        }
    }

    private fun setupCameraListAndSettings() {
        cameraAdapter = CameraAdapter(
            onCameraClick = { camera ->
                binding.bottomNav.selectedItemId = R.id.nav_map
                binding.osmMap.controller.animateTo(GeoPoint(camera.lat, camera.lon), 16.0, 500L)
                scheduleMapMarkerRefresh(force = true, delayMs = 480L)
            },
            onDeleteClick = { camera ->
                AlertDialog.Builder(this)
                    .setTitle("Kamerani o'chirish")
                    .setMessage("${camera.name} (${camera.speedLimit} km/h) o'chirilsinmi?")
                    .setPositiveButton("Ha") { _, _ ->
                        repository.deleteCamera(camera.id)
                    }
                    .setNegativeButton("Bekor qilish", null)
                    .show()
            }
        )
        binding.rvCameras.layoutManager = LinearLayoutManager(this)
        binding.rvCameras.adapter = cameraAdapter

        binding.etSearchCamera.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentSearchQuery = s?.toString()?.trim().orEmpty()
                submitFilteredCameras(repository.cameras.value)
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        updateSettingsButtons()

        binding.btnDistanceSetting.setOnClickListener {
            val next = when (settings.alertDistanceMeters) {
                400 -> 550
                550 -> 800
                else -> 400
            }
            settings.alertDistanceMeters = next
            updateSettingsButtons()
        }

        binding.btnToleranceSetting.setOnClickListener {
            settings.speedToleranceKmh = if (settings.speedToleranceKmh == 5) 0 else 5
            updateSettingsButtons()
        }

        binding.btnHighwayModeSetting.setOnClickListener {
            settings.highwayModeAuto = !settings.highwayModeAuto
            updateSettingsButtons()
        }

        binding.btnAudioFocusSetting.setOnClickListener {
            settings.audioFocusEnabled = !settings.audioFocusEnabled
            updateSettingsButtons()
        }

        binding.btnKeepScreenSetting.setOnClickListener {
            settings.keepScreenOn = !settings.keepScreenOn
            applyKeepScreenOn()
            updateSettingsButtons()
        }

        binding.btnAppLangSetting.setOnClickListener { showAppLanguageDialog() }
        binding.btnVoiceLangSetting.setOnClickListener { showVoiceLanguageDialog() }

        binding.btnExportCameras.setOnClickListener {
            val json = repository.exportJsonString()
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "UZ Antiradar kameralari")
                putExtra(Intent.EXTRA_TEXT, json)
            }
            startActivity(Intent.createChooser(sendIntent, "Bazani ulashish"))
        }

        binding.btnUpdateOta.setOnClickListener {
            val lang = settings.appLanguage
            binding.btnUpdateOta.isEnabled = false
            binding.btnUpdateOta.text = AppStrings.updateOta(lang, loading = true)
            lifecycleScope.launch {
                val res = repository.syncFromRemote()
                binding.btnUpdateOta.isEnabled = true
                binding.btnUpdateOta.text = AppStrings.updateOta(settings.appLanguage, loading = false)
                res.onSuccess { total ->
                    Toast.makeText(
                        this@MainActivity,
                        "Baza yangilandi! Jami: $total ta kamera",
                        Toast.LENGTH_LONG
                    ).show()
                }.onFailure { err ->
                    Toast.makeText(
                        this@MainActivity,
                        "Yangilab bo'lmadi: ${err.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

        binding.btnResetCameras.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Bazani tiklash")
                .setMessage("Barcha kameralar ilova ichidagi standart O'zbekiston bazasiga qaytarilsinmi?")
                .setPositiveButton("Tiklash") { _, _ ->
                    repository.resetToDefault()
                    Toast.makeText(this, "Baza tiklandi", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Yo'q", null)
                .show()
        }
    }

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    RadarStateHolder.state.collect { state ->
                        renderRadarUi(state)
                    }
                }
                launch {
                    repository.cameras.collect { cameras ->
                        submitFilteredCameras(cameras)
                        scheduleMapMarkerRefresh(force = true, delayMs = 80L)
                        RadarStateHolder.update { it.copy(cameraCount = cameras.size) }
                    }
                }
                launch {
                    ActiveRouteHolder.state.collect { navState ->
                        renderNavigationUi(navState)
                    }
                }
            }
        }
    }

    private fun submitFilteredCameras(allCameras: List<RadarCamera>) {
        val state = RadarStateHolder.state.value
        val q = currentSearchQuery.lowercase(Locale.getDefault())
        val baseList = if (q.isBlank()) {
            allCameras.sortedWith(
                compareBy<RadarCamera> { it.source != "user" }
                    .thenBy { GeoUtils.distanceMeters(state.latitude, state.longitude, it.lat, it.lon) }
            ).take(200)
        } else {
            allCameras.filter { cam ->
                cam.name.lowercase(Locale.getDefault()).contains(q) ||
                    cam.type.labelUz.lowercase(Locale.getDefault()).contains(q) ||
                    cam.type.labelKaa.lowercase(Locale.getDefault()).contains(q) ||
                    cam.type.labelRu.lowercase(Locale.getDefault()).contains(q) ||
                    cam.type.labelEn.lowercase(Locale.getDefault()).contains(q) ||
                    cam.type.shortBadge.lowercase(Locale.getDefault()).contains(q) ||
                    cam.speedLimit.toString().contains(q)
            }.take(250)
        }
        cameraAdapter.submitList(baseList)
        val lang = settings.appLanguage
        binding.tvCameraListHeader.text = if (q.isBlank()) {
            AppStrings.nearestCamerasHeader(lang, baseList.size, allCameras.size)
        } else {
            AppStrings.foundCamerasHeader(lang, baseList.size, allCameras.size)
        }
    }

    private fun renderRadarUi(state: RadarUiState) {
        val isNight = settings.isNightEffective()
        val primaryTextColor = ContextCompat.getColor(
            this,
            if (isNight) R.color.text_primary else R.color.text_primary_light
        )
        val secondaryTextColor = ContextCompat.getColor(
            this,
            if (isNight) R.color.text_secondary else R.color.text_secondary_light
        )

        val lang = settings.appLanguage
        val total = repository.cameras.value.size
        binding.tvHeaderStatus.text = AppStrings.statusHeader(lang, state.isRunning, total)

        binding.tvSpeedKmh.text = state.speedKmh.toString()
        val activeRange = if (state.isHighwayRangeActive) 950 else settings.alertDistanceMeters
        binding.tvSpeedUnit.text = AppStrings.speedUnit(lang, state.isHighwayRangeActive, activeRange)

        if (!state.isRunning) {
            binding.tvGpsBadge.text = AppStrings.gpsOff(lang)
            binding.tvGpsBadge.setTextColor(secondaryTextColor)
        } else if (state.hasGpsFix) {
            binding.tvGpsBadge.text = AppStrings.gpsActive(lang)
            binding.tvGpsBadge.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
        } else {
            binding.tvGpsBadge.text = AppStrings.gpsSearching(lang)
            binding.tvGpsBadge.setTextColor(ContextCompat.getColor(this, R.color.accent_amber))
        }

        val alert = state.activeAlert
        if (alert != null) {
            val accentColor = ContextCompat.getColor(
                this,
                if (alert.isOverspeed) R.color.accent_red else R.color.accent_amber
            )
            binding.tvAlertLimit.text = alert.camera.speedLimit.toString()
            val stageTag = when (alert.stage) {
                AlertStage.OVERSPEED -> AppStrings.overspeedTag(lang)
                AlertStage.NEAR -> AppStrings.nearTag(lang)
                AlertStage.FAR -> AppStrings.farTag(lang)
            }
            binding.tvAlertBadge.text = "$stageTag • ${alert.camera.type.shortBadge}"
            binding.tvAlertBadge.setTextColor(accentColor)
            binding.tvAlertTitle.text = "${alert.camera.name} • ${AppStrings.cameraLabel(alert.camera.type, lang)}"
            binding.tvAlertDistance.text = if (alert.isOverspeed) {
                AppStrings.slowDownText(lang, alert.distanceMeters)
            } else {
                AppStrings.approachText(lang, alert.distanceMeters, alert.camera.speedLimit)
            }
            binding.tvAlertDistance.setTextColor(accentColor)
            binding.pbAlertDistance.visibility = View.VISIBLE
            binding.pbAlertDistance.progress = alert.progressPercent
            binding.pbAlertDistance.progressTintList = ColorStateList.valueOf(accentColor)
            binding.tvSpeedKmh.setTextColor(
                if (alert.isOverspeed) ContextCompat.getColor(this, R.color.accent_red) else primaryTextColor
            )
        } else {
            binding.tvAlertLimit.text = "60"
            binding.tvAlertBadge.text = AppStrings.safeBadge(lang)
            binding.tvAlertBadge.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
            binding.tvAlertTitle.text = AppStrings.noCameraTitle(lang)
            binding.tvAlertDistance.text = AppStrings.noCameraSubtitle(lang)
            binding.tvAlertDistance.setTextColor(secondaryTextColor)
            binding.pbAlertDistance.visibility = View.GONE
            binding.tvSpeedKmh.setTextColor(primaryTextColor)
        }

        binding.tvTripDistance.text = String.format(Locale.US, "%.1f km", state.tripDistanceMeters / 1000.0)
        binding.tvTripMaxSpeed.text = "Max: ${state.maxSpeedKmh}"
        binding.tvTripAvgSpeed.text = "Avg: ${state.avgSpeedKmh}"
        binding.tvTripCameras.text = "Cam: ${state.camerasAlertedCount}"

        if (state.isRunning) {
            binding.btnToggleRadar.text = AppStrings.btnStopRadar(lang)
            binding.btnToggleRadar.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.accent_red)
            )
        } else {
            binding.btnToggleRadar.text = AppStrings.btnStartRadar(lang)
            binding.btnToggleRadar.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.accent_green)
            )
        }

        binding.btnToggleOverlay.text = AppStrings.btnOverlay(lang, state.isOverlayActive)

        // Yandex-style Map HUD Speedometer & Radar Pill
        binding.tvMapHudSpeed.text = state.speedKmh.toString()
        if (alert != null) {
            binding.tvMapHudLimit.visibility = View.VISIBLE
            binding.tvMapHudLimit.text = alert.camera.speedLimit.toString()
            val hudColor = ContextCompat.getColor(
                this,
                if (alert.isOverspeed) R.color.accent_red else R.color.accent_amber
            )
            binding.tvMapHudSpeed.setTextColor(hudColor)
            binding.tvMapZoomHint.text = "${alert.distanceMeters} m • ${alert.camera.type.shortBadge}"
            binding.tvMapZoomHint.setTextColor(hudColor)
        } else {
            binding.tvMapHudLimit.visibility = View.GONE
            binding.tvMapHudSpeed.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
            binding.tvMapZoomHint.text = AppStrings.mapZoomHint(lang, lastVisibleMarkerCount)
            binding.tvMapZoomHint.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
        }

        if (state.hasGpsFix && binding.viewMap.visibility == View.VISIBLE) {
            updateUserMapMarker(state.latitude, state.longitude)
            if (!lastMapCenterInitialized) {
                binding.osmMap.controller.setCenter(GeoPoint(state.latitude, state.longitude))
                lastMapCenterInitialized = true
                scheduleMapMarkerRefresh(force = true, delayMs = 80L)
            } else if (settings.autoRotateMap) {
                if (state.hasBearing && state.speedKmh >= 8) {
                    val targetRot = -state.bearing
                    if (kotlin.math.abs(binding.osmMap.mapOrientation - targetRot) >= 4f) {
                        binding.osmMap.mapOrientation = targetRot
                    }
                }
                binding.osmMap.controller.setCenter(GeoPoint(state.latitude, state.longitude))
            }
        }
    }

    private fun scheduleMapMarkerRefresh(force: Boolean = false, delayMs: Long = 280L) {
        if (binding.viewMap.visibility != View.VISIBLE && !force) return
        mapRefreshHandler.removeCallbacks(mapRefreshRunnable)
        if (force) {
            lastMarkerQueryLat = Double.NaN
        }
        mapRefreshHandler.postDelayed(mapRefreshRunnable, delayMs)
    }

    private fun refreshVisibleMapMarkers(force: Boolean = false) {
        if (binding.viewMap.visibility != View.VISIBLE) return
        val cameras = repository.cameras.value
        if (cameras.isEmpty()) return

        val box = binding.osmMap.boundingBox
        val center = binding.osmMap.mapCenter
        val cLat = center.latitude
        val cLon = center.longitude
        val zoom = binding.osmMap.zoomLevelDouble

        if (!force && !lastMarkerQueryLat.isNaN()) {
            val dLat = kotlin.math.abs(cLat - lastMarkerQueryLat)
            val dLon = kotlin.math.abs(cLon - lastMarkerQueryLon)
            val dZoom = kotlin.math.abs(zoom - lastMarkerQueryZoom)
            if (dLat < 0.01 && dLon < 0.01 && dZoom < 0.7) {
                return
            }
        }
        lastMarkerQueryLat = cLat
        lastMarkerQueryLon = cLon
        lastMarkerQueryZoom = zoom

        val latSouth = box?.latSouth ?: (cLat - 0.15)
        val latNorth = box?.latNorth ?: (cLat + 0.15)
        val lonWest = box?.lonWest ?: (cLon - 0.15)
        val lonEast = box?.lonEast ?: (cLon + 0.15)
        val hasBox = box != null && (latNorth - latSouth) > 0.0001
        val latPad = if (hasBox) maxOf((latNorth - latSouth) * 0.25, 0.008) else 0.15
        val lonPad = if (hasBox) maxOf(kotlin.math.abs(lonEast - lonWest) * 0.25, 0.008) else 0.15

        markerRefreshJob?.cancel()
        markerRefreshJob = lifecycleScope.launch {
            val visible = withContext(Dispatchers.Default) {
                cameras.filter { cam ->
                    cam.lat in (latSouth - latPad)..(latNorth + latPad) &&
                        cam.lon in (lonWest - lonPad)..(lonEast + lonPad)
                }.sortedBy { cam ->
                    val dLat = cam.lat - cLat
                    val dLon = cam.lon - cLon
                    dLat * dLat + dLon * dLon
                }.take(85)
            }

            val targetIds = visible.map { it.id }.toHashSet()
            val toRemove = activeMarkers.keys.filter { it !in targetIds }
            if (toRemove.isNotEmpty() || visible.any { it.id !in activeMarkers }) {
                toRemove.forEach { id ->
                    activeMarkers.remove(id)?.let { binding.osmMap.overlays.remove(it) }
                }
                val lang = settings.appLanguage
                visible.forEach { cam ->
                    if (cam.id !in activeMarkers) {
                        val marker = Marker(binding.osmMap).apply {
                            position = GeoPoint(cam.lat, cam.lon)
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            title = "${cam.name} (${cam.speedLimit} km/h)"
                            snippet = "${AppStrings.cameraLabel(cam.type, lang)} • ${if (cam.source == "user") "Shaxsiy" else cam.source.uppercase()}"
                            icon = getCachedMarkerDrawable(cam)
                        }
                        activeMarkers[cam.id] = marker
                        binding.osmMap.overlays.add(marker)
                    }
                }
                binding.osmMap.invalidate()
            }
            lastVisibleMarkerCount = visible.size
            if (RadarStateHolder.state.value.activeAlert == null) {
                binding.tvMapZoomHint.text = AppStrings.mapZoomHint(settings.appLanguage, visible.size)
            }
        }
    }

    private fun getCachedMarkerDrawable(camera: RadarCamera): BitmapDrawable {
        val isUser = camera.source == "user"
        val key = "${camera.speedLimit}_${camera.type.name}_$isUser"
        return markerIconCache.getOrPut(key) { createCameraMarkerDrawable(camera) }
    }

    private fun showRegionPickerDialog() {
        val regions = listOf(
            "Nukus (Qoraqalpog'iston)" to GeoPoint(42.4619, 59.6166),
            "Urganch (Xorazm)" to GeoPoint(41.5500, 60.6333),
            "Toshkent" to GeoPoint(41.2995, 69.2401),
            "Samarqand" to GeoPoint(39.6542, 66.9597),
            "Buxoro" to GeoPoint(39.7747, 64.4286),
            "Andijon" to GeoPoint(40.7821, 72.3442),
            "Farg'ona" to GeoPoint(40.3842, 71.7843),
            "Namangan" to GeoPoint(40.9983, 71.6726),
            "Qarshi (Qashqadaryo)" to GeoPoint(38.8606, 65.7891),
            "Termiz (Surxondaryo)" to GeoPoint(37.2242, 67.2783),
            "Jizzax" to GeoPoint(40.1158, 67.8422),
            "Navoiy" to GeoPoint(40.0844, 65.3792),
            "Guliston (Sirdaryo)" to GeoPoint(40.4897, 68.7842)
        )
        val names = regions.map { it.first }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Hududni tanlang")
            .setItems(names) { _, idx ->
                val (label, point) = regions[idx]
                selectedRegionLabel = label.substringBefore(" ")
                binding.btnPickRegion.text = "$selectedRegionLabel ▾"
                binding.osmMap.mapOrientation = 0f
                binding.osmMap.controller.animateTo(point, 13.0, 500L)
                scheduleMapMarkerRefresh(force = true, delayMs = 480L)
            }
            .show()
    }

    private fun applyThemeMode() {
        val isNight = settings.isNightEffective()
        binding.btnThemeMode.text = AppStrings.themeModeLabel(settings.appLanguage, settings.themeMode)

        val bg = ContextCompat.getColor(this, if (isNight) R.color.bg_dark else R.color.bg_light)
        val surface = ContextCompat.getColor(this, if (isNight) R.color.surface_dark else R.color.surface_light)
        val elevated = ContextCompat.getColor(
            this,
            if (isNight) R.color.surface_elevated else R.color.surface_light_elevated
        )
        val textPrim = ContextCompat.getColor(
            this,
            if (isNight) R.color.text_primary else R.color.text_primary_light
        )
        val textSec = ContextCompat.getColor(
            this,
            if (isNight) R.color.text_secondary else R.color.text_secondary_light
        )

        binding.rootContainer.setBackgroundColor(bg)
        binding.headerBar.setBackgroundColor(surface)
        binding.bottomNav.setBackgroundColor(surface)
        binding.bottomNav.itemIconTintList = ColorStateList.valueOf(textPrim)
        binding.bottomNav.itemTextColor = ColorStateList.valueOf(textPrim)

        binding.tvAppTitle.setTextColor(textPrim)
        binding.tvHeaderStatus.setTextColor(textSec)
        binding.tvSpeedUnit.setTextColor(textSec)
        binding.tvAlertTitle.setTextColor(textPrim)
        binding.tvRadarHint.setTextColor(textSec)
        binding.tvSettingsTitle.setTextColor(textPrim)
        binding.tvCameraListHeader.setTextColor(textSec)
        binding.tvTripDistance.setTextColor(textPrim)
        binding.tvTripMaxSpeed.setTextColor(textSec)
        binding.tvTripAvgSpeed.setTextColor(textSec)

        if (isNight) {
            binding.cardSpeedometer.setBackgroundResource(R.drawable.bg_card_dark)
            binding.cardAlert.setBackgroundResource(R.drawable.bg_card_dark)
            binding.cardTripStats.setBackgroundResource(R.drawable.bg_card_dark)
            binding.cardSettings.setBackgroundResource(R.drawable.bg_card_dark)
            binding.etSearchCamera.setBackgroundResource(R.drawable.bg_card_dark)
        } else {
            binding.cardSpeedometer.setBackgroundColor(surface)
            binding.cardAlert.setBackgroundColor(surface)
            binding.cardTripStats.setBackgroundColor(surface)
            binding.cardSettings.setBackgroundColor(surface)
            binding.etSearchCamera.setBackgroundColor(surface)
        }

        binding.etSearchCamera.setTextColor(textPrim)
        binding.etSearchCamera.setHintTextColor(textSec)
        binding.btnToggleOverlay.backgroundTintList = ColorStateList.valueOf(elevated)
        binding.btnToggleOverlay.setTextColor(textPrim)
        binding.btnHudMirror.backgroundTintList = ColorStateList.valueOf(elevated)
        binding.btnHudMirror.setTextColor(textPrim)
        binding.btnAppLang.setTextColor(textPrim)
        binding.btnThemeMode.setTextColor(textPrim)
        binding.btnSoundMode.setTextColor(textPrim)
        binding.btnDistanceSetting.setTextColor(textPrim)
        binding.btnToleranceSetting.setTextColor(textPrim)
        binding.btnHighwayModeSetting.setTextColor(textPrim)
        binding.btnAudioFocusSetting.setTextColor(textPrim)
        binding.btnKeepScreenSetting.setTextColor(textPrim)
        binding.btnAppLangSetting.setTextColor(textPrim)
        binding.btnVoiceLangSetting.setTextColor(textPrim)

        window.statusBarColor = bg
        window.navigationBarColor = surface
        val insetsCtrl = WindowInsetsControllerCompat(window, window.decorView)
        insetsCtrl.isAppearanceLightStatusBars = !isNight
        insetsCtrl.isAppearanceLightNavigationBars = !isNight

        cameraAdapter.setNightMode(isNight)

        binding.osmMap.overlayManager.tilesOverlay.setColorFilter(
            if (isNight) TilesOverlay.INVERT_COLORS else null
        )
        if (binding.viewMap.visibility == View.VISIBLE) {
            binding.osmMap.invalidate()
        }
    }

    private fun applyKeepScreenOn() {
        if (settings.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun applyHudMirrorMode() {
        val sx = if (settings.hudMirrorMode) -1f else 1f
        binding.cardSpeedometer.scaleX = sx
        binding.cardAlert.scaleX = sx
        binding.cardTripStats.scaleX = sx
        binding.btnHudMirror.text = AppStrings.btnHudMirror(settings.appLanguage, settings.hudMirrorMode)
    }

    private fun showAppLanguageDialog() {
        val langs = AppLanguage.entries.toTypedArray()
        val labels = langs.map { it.displayName }.toTypedArray()
        val currentIdx = langs.indexOf(settings.appLanguage).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(AppStrings.appLangDisplay(settings.appLanguage))
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                settings.appLanguage = langs[which]
                applyLanguage()
                dialog.dismiss()
            }
            .show()
    }

    private fun showVoiceLanguageDialog() {
        val voices = VoiceLanguage.entries.toTypedArray()
        val labels = voices.map { it.displayName }.toTypedArray()
        val currentIdx = voices.indexOf(settings.voiceLanguage).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(AppStrings.voiceLangDisplay(settings.voiceLanguage, settings.appLanguage))
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                settings.voiceLanguage = voices[which]
                updateSettingsButtons()
                dialog.dismiss()
            }
            .show()
    }

    private fun applyLanguage() {
        val lang = settings.appLanguage
        binding.btnAppLang.text = lang.shortCode
        binding.btnThemeMode.text = AppStrings.themeModeLabel(lang, settings.themeMode)
        binding.bottomNav.menu.findItem(R.id.nav_radar).title = AppStrings.tabRadar(lang)
        binding.bottomNav.menu.findItem(R.id.nav_map).title = AppStrings.tabMap(lang)
        binding.bottomNav.menu.findItem(R.id.nav_cameras).title = AppStrings.tabCameras(lang)
        binding.btnAddCameraHere.text = AppStrings.btnAddCamera(lang)
        binding.tvRadarHint.text = AppStrings.hintRadar(lang)
        binding.tvSettingsTitle.text = AppStrings.settingsTitle(lang)
        binding.etSearchCamera.hint = AppStrings.searchHint(lang)
        binding.btnHudMirror.text = AppStrings.btnHudMirror(lang, settings.hudMirrorMode)
        binding.btnSearchPlace.text = AppStrings.searchPlaceHint(lang)
        binding.btnHomePlace.text = AppStrings.homeLabel(lang)
        binding.btnWorkPlace.text = AppStrings.workLabel(lang)
        binding.btnSaveOffline.text = AppStrings.offlineSaveLabel(lang)
        updateSoundButtonLabel()
        updateRotateButtonLabel()
        updateSettingsButtons()
        binding.btnPickRegion.text = "$selectedRegionLabel ▾"
        binding.tvMapZoomHint.text = AppStrings.mapZoomHint(lang, lastVisibleMarkerCount)
        cameraAdapter.setAppLanguage(lang)
        submitFilteredCameras(repository.cameras.value)
        renderRadarUi(RadarStateHolder.state.value)
        renderNavigationUi(ActiveRouteHolder.state.value)
    }

    private fun updateUserMapMarker(lat: Double, lon: Double) {
        if (kotlin.math.abs(lat - lastUserMarkerLat) < 0.00003 &&
            kotlin.math.abs(lon - lastUserMarkerLon) < 0.00003 &&
            userMarker != null
        ) {
            return
        }
        lastUserMarkerLat = lat
        lastUserMarkerLon = lon
        val marker = userMarker ?: Marker(binding.osmMap).apply {
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            title = "Sizning joylashuvingiz"
            icon = createUserDotDrawable()
            userMarker = this
            binding.osmMap.overlays.add(this)
        }
        marker.position = GeoPoint(lat, lon)
        if (binding.viewMap.visibility == View.VISIBLE) {
            binding.osmMap.invalidate()
        }
    }

    private fun showAddCameraDialog(lat: Double, lon: Double, bearing: Double) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }

        val speeds = arrayOf("20", "30", "40", "50", "60", "70", "80", "100")
        val speedSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                speeds.map { "$it km/h" }
            )
            setSelection(4)
        }

        val lang = settings.appLanguage
        val types = CameraType.entries.toTypedArray()
        val typeSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                types.map { AppStrings.cameraLabel(it, lang) }
            )
        }

        val nameInput = EditText(this).apply {
            hint = "Nomi (ixtiyoriy, masalan: Beruniy chorrahasi)"
        }

        container.addView(speedSpinner)
        container.addView(typeSpinner)
        container.addView(nameInput)

        AlertDialog.Builder(this)
            .setTitle("Yangi kamera qo'shish")
            .setMessage(String.format(Locale.US, "Koordinata: %.5f, %.5f", lat, lon))
            .setView(container)
            .setPositiveButton("Saqlash") { _, _ ->
                val speedVal = speeds[speedSpinner.selectedItemPosition].toInt()
                val typeVal = types[typeSpinner.selectedItemPosition]
                val customName = nameInput.text.toString().trim()
                repository.addCamera(
                    lat = lat,
                    lon = lon,
                    speedLimit = speedVal,
                    bearing = bearing,
                    type = typeVal,
                    name = customName.ifBlank { typeVal.labelUz }
                )
                Toast.makeText(this, "Kamera saqlandi!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Bekor qilish", null)
            .show()
    }

    private fun createCameraMarkerDrawable(camera: RadarCamera): BitmapDrawable {
        val size = 54
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cx = size / 2f
        val cy = size / 2f

        val ringHex = when (camera.type) {
            CameraType.SPEED -> "#F85149"
            CameraType.RED_LIGHT, CameraType.LANE_CAM, CameraType.NO_STOP -> "#D29922"
            CameraType.SCHOOL_ZONE -> "#2EA043"
            CameraType.MOBILE_ZONE, CameraType.AVERAGE_ZONE -> "#1F6FEB"
        }

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(ringHex)
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0D1117")
            textSize = 19f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }

        canvas.drawCircle(cx, cy, cx - 5f, fillPaint)
        canvas.drawCircle(cx, cy, cx - 5f, borderPaint)
        val yPos = cy - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(camera.speedLimit.toString(), cx, yPos, textPaint)

        if (camera.source == "user") {
            val userBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#1F6FEB")
                style = Paint.Style.FILL
            }
            canvas.drawCircle(size - 10f, 10f, 7f, userBadgePaint)
        }
        return BitmapDrawable(resources, bmp)
    }

    private fun createUserDotDrawable(): BitmapDrawable {
        val size = 40
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val outer = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1F6FEB") }
        canvas.drawCircle(size / 2f, size / 2f, 16f, outer)
        canvas.drawCircle(size / 2f, size / 2f, 11f, inner)
        return BitmapDrawable(resources, bmp)
    }

    private fun updateSoundButtonLabel() {
        binding.btnSoundMode.text = AppStrings.soundModeLabel(settings.appLanguage, settings.soundMode)
    }

    private fun updateRotateButtonLabel() {
        binding.btnToggleRotate.text = AppStrings.autoRotateBtn(settings.appLanguage, settings.autoRotateMap)
    }

    private fun updateSettingsButtons() {
        val lang = settings.appLanguage
        binding.btnDistanceSetting.text = AppStrings.distanceSetting(lang, settings.alertDistanceMeters)
        binding.btnToleranceSetting.text = AppStrings.toleranceSetting(lang, settings.speedToleranceKmh)
        binding.btnHighwayModeSetting.text = AppStrings.highwaySetting(lang, settings.highwayModeAuto)
        binding.btnAudioFocusSetting.text = AppStrings.audioFocusSetting(lang, settings.audioFocusEnabled)
        binding.btnKeepScreenSetting.text = AppStrings.keepScreenSetting(lang, settings.keepScreenOn)
        binding.btnExportCameras.text = AppStrings.exportJson(lang)
        binding.btnUpdateOta.text = AppStrings.updateOta(lang, loading = false)
        binding.btnResetCameras.text = AppStrings.resetDb(lang)
        binding.btnAppLangSetting.text = AppStrings.appLangDisplay(lang)
        binding.btnVoiceLangSetting.text = AppStrings.voiceLangDisplay(settings.voiceLanguage, lang)
    }

    private fun renderNavigationUi(nav: ActiveNavState) {
        val route = nav.route
        if (route == null) {
            binding.cardNavBanner.visibility = View.GONE
            if (routePolyline != null) {
                binding.osmMap.overlays.remove(routePolyline)
                routePolyline = null
            }
            if (destinationMarker != null) {
                binding.osmMap.overlays.remove(destinationMarker)
                destinationMarker = null
            }
            if (lastRenderedRouteRef != null) {
                lastRenderedRouteRef = null
                binding.osmMap.invalidate()
            }
            return
        }

        binding.cardNavBanner.visibility = View.VISIBLE
        val lang = settings.appLanguage
        val step = route.steps.getOrNull(nav.currentStepIndex)
        if (step != null) {
            binding.tvNavArrow.text = AppStrings.turnArrow(step.maneuverType, step.modifier)
            binding.tvNavInstruction.text = AppStrings.maneuverAction(step.maneuverType, step.modifier, lang.code)
            binding.tvNavRoad.text = step.roadName.ifBlank { route.destinationName }
        } else {
            binding.tvNavArrow.text = "⬆"
            binding.tvNavInstruction.text = route.destinationName
            binding.tvNavRoad.text = ""
        }
        val distStr = if (nav.distanceToManeuverMeters >= 1000) {
            String.format(Locale.US, "%.1f km", nav.distanceToManeuverMeters / 1000.0)
        } else {
            "${nav.distanceToManeuverMeters} m"
        }
        binding.tvNavStepDist.text = distStr

        val remKm = String.format(Locale.US, "%.1f km", nav.remainingDistanceMeters / 1000.0)
        val minUnit = when (lang) {
            AppLanguage.RU -> "мин"
            AppLanguage.EN -> "min"
            else -> "daq"
        }
        binding.tvNavEta.text = "$remKm • ${nav.remainingMinutes} $minUnit • 📷 ${route.camerasOnRouteCount}"

        if (lastRenderedRouteRef !== route) {
            lastRenderedRouteRef = route
            routePolyline?.let { binding.osmMap.overlays.remove(it) }
            destinationMarker?.let { binding.osmMap.overlays.remove(it) }

            val line = Polyline(binding.osmMap).apply {
                outlinePaint.color = Color.parseColor("#1F6FEB")
                outlinePaint.strokeWidth = 12f
                setPoints(route.points)
            }
            routePolyline = line
            binding.osmMap.overlays.add(0, line)

            val dest = Marker(binding.osmMap).apply {
                position = GeoPoint(route.destLat, route.destLon)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                title = route.destinationName
            }
            destinationMarker = dest
            binding.osmMap.overlays.add(dest)
            binding.osmMap.invalidate()
        }
    }

    private fun showMapPointActionDialog(point: GeoPoint) {
        val actions = arrayOf(
            "🧭 Shu yerga marshrut tuzish",
            "📷 Shu yerga kamera qo'shish",
            "🏠 Uy sifatida saqlash",
            "💼 Ish sifatida saqlash"
        )
        AlertDialog.Builder(this)
            .setTitle(String.format(Locale.US, "%.5f, %.5f", point.latitude, point.longitude))
            .setItems(actions) { _, which ->
                val place = PlaceResult(
                    name = "Tanlangan nuqta",
                    subtitle = String.format(Locale.US, "%.5f, %.5f", point.latitude, point.longitude),
                    lat = point.latitude,
                    lon = point.longitude
                )
                when (which) {
                    0 -> startNavigationTo(place)
                    1 -> showAddCameraDialog(point.latitude, point.longitude, -1.0)
                    2 -> {
                        savedPlaces.setHome(place.copy(name = AppStrings.homeLabel(settings.appLanguage)))
                        Toast.makeText(this, "Uy manzili saqlandi", Toast.LENGTH_SHORT).show()
                    }
                    3 -> {
                        savedPlaces.setWork(place.copy(name = AppStrings.workLabel(settings.appLanguage)))
                        Toast.makeText(this, "Ish manzili saqlandi", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .show()
    }

    private fun showPlaceSearchDialog(assignMode: String?) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 8)
        }
        val queryInput = EditText(this).apply {
            hint = when (assignMode) {
                "HOME" -> "Uy manzilini qidiring (masalan: Nukus ...)"
                "WORK" -> "Ish manzilini qidiring"
                else -> "Manzil nomi (masalan: Nukus aeroport)"
            }
        }
        val searchBtn = com.google.android.material.button.MaterialButton(this).apply {
            text = "Qidirish"
        }
        val listView = android.widget.ListView(this)
        container.addView(queryInput)
        container.addView(searchBtn)
        container.addView(
            listView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                560
            )
        )

        val currentItems = mutableListOf<PlaceResult>()
        val adapter = ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, mutableListOf())
        listView.adapter = adapter

        fun updateList(items: List<PlaceResult>) {
            currentItems.clear()
            currentItems.addAll(items)
            adapter.clear()
            adapter.addAll(items.map { "${it.name}\n${it.subtitle}" })
            adapter.notifyDataSetChanged()
        }

        val initial = mutableListOf<PlaceResult>()
        savedPlaces.getHome()?.let { initial.add(it.copy(name = "🏠 ${it.name}")) }
        savedPlaces.getWork()?.let { initial.add(it.copy(name = "💼 ${it.name}")) }
        initial.addAll(savedPlaces.getRecents())
        updateList(initial)

        val dialog = AlertDialog.Builder(this)
            .setTitle(
                when (assignMode) {
                    "HOME" -> "Uy manzilini tanlang"
                    "WORK" -> "Ish manzilini tanlang"
                    else -> AppStrings.searchPlaceHint(settings.appLanguage)
                }
            )
            .setView(container)
            .setNegativeButton("Yopish", null)
            .create()

        searchBtn.setOnClickListener {
            val q = queryInput.text.toString().trim()
            if (q.isEmpty()) return@setOnClickListener
            searchBtn.isEnabled = false
            searchBtn.text = "..."
            val state = RadarStateHolder.state.value
            val biasLat = if (state.hasGpsFix) state.latitude else binding.osmMap.mapCenter.latitude
            val biasLon = if (state.hasGpsFix) state.longitude else binding.osmMap.mapCenter.longitude
            lifecycleScope.launch {
                val res = RouteEngine.searchPlaces(q, biasLat, biasLon)
                searchBtn.isEnabled = true
                searchBtn.text = "Qidirish"
                res.onSuccess { list ->
                    if (list.isEmpty()) {
                        Toast.makeText(this@MainActivity, "Joy topilmadi", Toast.LENGTH_SHORT).show()
                    } else {
                        updateList(list)
                    }
                }.onFailure { err ->
                    Toast.makeText(this@MainActivity, "Internet xatosi: ${err.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }

        listView.setOnItemClickListener { _, _, pos, _ ->
            val picked = currentItems.getOrNull(pos) ?: return@setOnItemClickListener
            val clean = picked.copy(name = picked.name.removePrefix("🏠 ").removePrefix("💼 "))
            when (assignMode) {
                "HOME" -> {
                    savedPlaces.setHome(clean)
                    Toast.makeText(this, "Uy saqlandi: ${clean.name}", Toast.LENGTH_SHORT).show()
                }
                "WORK" -> {
                    savedPlaces.setWork(clean)
                    Toast.makeText(this, "Ish saqlandi: ${clean.name}", Toast.LENGTH_SHORT).show()
                }
                else -> startNavigationTo(clean)
            }
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun startNavigationTo(place: PlaceResult) {
        savedPlaces.addRecent(place)
        val state = RadarStateHolder.state.value
        val fromLat = if (state.hasGpsFix) state.latitude else binding.osmMap.mapCenter.latitude
        val fromLon = if (state.hasGpsFix) state.longitude else binding.osmMap.mapCenter.longitude

        Toast.makeText(this, "Marshrut tuzilmoqda...", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val res = RouteEngine.fetchDrivingRoute(
                fromLat = fromLat,
                fromLon = fromLon,
                toLat = place.lat,
                toLon = place.lon,
                destName = place.name,
                cameras = repository.cameras.value
            )
            res.onSuccess { route ->
                val progress = RouteEngine.evaluateProgress(route, 0, fromLat, fromLon)
                ActiveRouteHolder.update { progress }
                binding.bottomNav.selectedItemId = R.id.nav_map
                binding.osmMap.controller.animateTo(GeoPoint(fromLat, fromLon), 14.5, 500L)
                if (!state.isRunning && hasLocationPermission()) {
                    startRadarService()
                }
            }.onFailure { err ->
                Toast.makeText(this@MainActivity, "Marshrut xatosi: ${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun openInYandex(lat: Double, lon: Double) {
        val yandexUri = Uri.parse("yandexnavi://build_route_on_map?lat_to=$lat&lon_to=$lon")
        val yandexIntent = Intent(Intent.ACTION_VIEW, yandexUri)
        val geoIntent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lon?q=$lat,$lon"))
        runCatching {
            if (yandexIntent.resolveActivity(packageManager) != null) {
                startActivity(yandexIntent)
            } else {
                startActivity(geoIntent)
            }
        }.onFailure {
            Toast.makeText(this, "Yandex Navigator topilmadi", Toast.LENGTH_SHORT).show()
        }
    }

    private fun downloadVisibleAreaOffline() {
        val box = binding.osmMap.boundingBox
        if (box == null) {
            Toast.makeText(this, "Avval xaritani oching", Toast.LENGTH_SHORT).show()
            return
        }
        val minZoom = 12
        val maxZoom = 15
        val cacheManager = CacheManager(binding.osmMap)
        val count = cacheManager.possibleTilesInArea(box, minZoom, maxZoom)
        if (count > 800) {
            Toast.makeText(
                this,
                "Hudud juda katta ($count ta kafel). Biroz yaqinlashtiring.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        binding.btnSaveOffline.isEnabled = false
        binding.btnSaveOffline.text = "0%"
        cacheManager.downloadAreaAsync(
            this,
            box,
            minZoom,
            maxZoom,
            object : CacheManager.CacheManagerCallback {
                override fun onTaskComplete() {
                    runOnUiThread {
                        binding.btnSaveOffline.isEnabled = true
                        binding.btnSaveOffline.text = AppStrings.offlineSaveLabel(settings.appLanguage)
                        Toast.makeText(this@MainActivity, "Hudud oflayn saqlandi!", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun updateProgress(progress: Int, currentZoomLevel: Int, zoomMin: Int, zoomMax: Int) {
                    runOnUiThread {
                        val pct = if (count > 0) (progress * 100 / count).coerceIn(0, 100) else 0
                        binding.btnSaveOffline.text = "$pct%"
                    }
                }

                override fun downloadStarted() = Unit
                override fun setPossibleTilesInArea(total: Int) = Unit

                override fun onTaskFailed(errors: Int) {
                    runOnUiThread {
                        binding.btnSaveOffline.isEnabled = true
                        binding.btnSaveOffline.text = AppStrings.offlineSaveLabel(settings.appLanguage)
                        Toast.makeText(this@MainActivity, "Oflayn yuklashda $errors xato", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )
    }

    private fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestPermissionsAndStart() {
        val perms = mutableListOf<String>()
        if (!hasLocationPermission()) {
            perms.add(Manifest.permission.ACCESS_FINE_LOCATION)
            perms.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (perms.isEmpty()) {
            startRadarService()
        } else {
            permissionLauncher.launch(perms.toTypedArray())
        }
    }

    private fun startRadarService() {
        val intent = Intent(this, RadarService::class.java).apply {
            action = RadarService.ACTION_START
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun sendServiceAction(actionName: String) {
        val intent = Intent(this, RadarService::class.java).apply {
            action = actionName
        }
        startService(intent)
    }

    override fun onResume() {
        super.onResume()
        binding.osmMap.onResume()
    }

    override fun onPause() {
        binding.osmMap.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        mapRefreshHandler.removeCallbacks(mapRefreshRunnable)
        super.onDestroy()
    }

    companion object {
        private const val NUKUS_LAT = 42.4619
        private const val NUKUS_LON = 59.6166
    }
}
