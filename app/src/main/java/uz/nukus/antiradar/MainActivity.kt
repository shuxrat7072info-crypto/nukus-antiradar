package uz.nukus.antiradar

import android.Manifest
import android.annotation.SuppressLint
import android.app.DatePickerDialog
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.BackgroundLayer
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import uz.nukus.antiradar.ai.GeminiAdvisor
import uz.nukus.antiradar.data.AppLanguage
import uz.nukus.antiradar.data.AppStrings
import uz.nukus.antiradar.data.CameraRepository
import uz.nukus.antiradar.data.PeriodReportSummary
import uz.nukus.antiradar.data.RadarSettings
import uz.nukus.antiradar.data.SoundMode
import uz.nukus.antiradar.data.ThemeMode
import uz.nukus.antiradar.data.TripReportRepository
import uz.nukus.antiradar.data.VoiceLanguage
import uz.nukus.antiradar.databinding.ActivityMainBinding
import uz.nukus.antiradar.engine.AlertStage
import uz.nukus.antiradar.engine.GeoUtils
import uz.nukus.antiradar.engine.LocationHelper
import uz.nukus.antiradar.engine.RadarStateHolder
import uz.nukus.antiradar.engine.RadarUiState
import uz.nukus.antiradar.integration.ReportImageGenerator
import uz.nukus.antiradar.integration.TelegramReporter
import uz.nukus.antiradar.model.BeamDirection
import uz.nukus.antiradar.model.CameraType
import uz.nukus.antiradar.model.RadarCamera
import uz.nukus.antiradar.navigation.ActiveNavState
import uz.nukus.antiradar.navigation.ActiveRouteHolder
import uz.nukus.antiradar.navigation.LatLon
import uz.nukus.antiradar.navigation.NavRoute
import uz.nukus.antiradar.navigation.PlaceResult
import uz.nukus.antiradar.navigation.RouteEngine
import uz.nukus.antiradar.navigation.SavedPlacesRepository
import uz.nukus.antiradar.navigation.TravelMode
import uz.nukus.antiradar.service.RadarService
import uz.nukus.antiradar.ui.CameraAdapter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.hypot

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: CameraRepository
    private lateinit var reportRepo: TripReportRepository
    private lateinit var settings: RadarSettings
    private lateinit var savedPlaces: SavedPlacesRepository
    private lateinit var cameraAdapter: CameraAdapter
    private lateinit var locationManager: LocationManager

    private var mapLibreMap: MapLibreMap? = null
    private var loadedStyleUrl: String? = null
    private val registeredIcons = HashSet<String>()
    private var lastRenderedRouteRef: NavRoute? = null
    private var lastMapCenterInitialized = false
    private var lastCameraMoveMs = 0L
    private var lastUserLat = NUKUS_LAT
    private var lastUserLon = NUKUS_LON
    private var lastUserBearing = 0f
    private var lastPreviewLocation: Location? = null
    private var settingsExpanded = true

    private lateinit var previewTracker: LocationHelper.DualLocationTracker

    private var currentSearchQuery = ""
    private var selectedReportMode = ReportPeriodMode.DAILY
    private var customFromMs = 0L
    private var customToMs = 0L
    private var latestReport: PeriodReportSummary? = null
    private var latestAiText: String? = null
    private var isDownloadingOffline = false
    private var selectedTravelMode = TravelMode.DRIVING
    private var currentAltRoutes: List<NavRoute> = emptyList()
    private var selectedAltRouteIdx = 0
    private var isDraggingDestFlag = false
    private var destFlagMoved = false
    private var destFlagDownX = 0f
    private var destFlagDownY = 0f
    private var manualPanPaused = false
    private var permissionBannerDismissed = false
    private var lastSyncedCameraKey: String? = null
    private var cameraFilterJob: Job? = null
    private var reportJob: Job? = null
    private var previewResumed = false
    private var lastRunning: Boolean? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val fineGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            hasLocationPermission()
        refreshPermissionBanner()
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

    // Android 8-9 only: saving to the gallery needs this permission there
    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            saveReportPngToGallery()
        } else {
            Toast.makeText(this, "Rasmni saqlash uchun xotira ruxsati kerak", Toast.LENGTH_LONG).show()
        }
    }

    private val bgLocationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        refreshPermissionBanner()
        if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            openAppSettingsForBgLocation()
        }
    }

    private val btPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            settings.autoStartOnBluetooth = true
            updateSettingsButtons()
        } else {
            Toast.makeText(
                this,
                "Bluetooth avto-start uchun ruxsat berilmadi",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private val batteryOptLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        refreshPermissionBanner()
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

        MapLibre.getInstance(this)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.mapView.onCreate(savedInstanceState)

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
        reportRepo = TripReportRepository.getInstance(this)
        settings = RadarSettings(this)
        savedPlaces = SavedPlacesRepository(this)
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        previewTracker = LocationHelper.DualLocationTracker(this, 1500L) { location ->
            applyPreviewLocation(location)
        }

        seedInitialLocationIfPermitted()
        initDefaultCustomRange()
        setupNavigation()
        setupRadarControls()
        setupMap()
        setupReportsAndAi()
        setupCameraListAndSettings()
        applyThemeMode()
        applyKeepScreenOn()
        applyHudMirrorMode()
        applyLanguage()
        observeState()
    }

    private fun initDefaultCustomRange() {
        val now = Calendar.getInstance()
        customToMs = now.timeInMillis
        val start = (now.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, -6)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
        }
        customFromMs = start.timeInMillis
    }

    private fun setupNavigation() {
        binding.bottomNav.setOnItemSelectedListener { item ->
            val showRadar = item.itemId == R.id.nav_radar
            val showMap = item.itemId == R.id.nav_map
            val showReports = item.itemId == R.id.nav_reports
            val showCameras = item.itemId == R.id.nav_cameras

            binding.viewRadar.visibility = if (showRadar) View.VISIBLE else View.GONE
            binding.viewMap.visibility = if (showMap) View.VISIBLE else View.GONE
            binding.viewReports.visibility = if (showReports) View.VISIBLE else View.GONE
            binding.viewCameras.visibility = if (showCameras) View.VISIBLE else View.GONE

            if (showMap) {
                binding.mapView.onResume()
                syncCameraSourceToMap()
                seedInitialLocationIfPermitted()
                val st = RadarStateHolder.state.value
                if (st.hasGpsFix && !lastMapCenterInitialized) {
                    lastMapCenterInitialized = true
                    mapLibreMap?.animateCamera(
                        CameraUpdateFactory.newCameraPosition(
                            CameraPosition.Builder()
                                .target(LatLng(st.latitude, st.longitude))
                                .zoom(15.2)
                                .tilt(if (settings.mapTilt3d) 42.0 else 0.0)
                                .build()
                        ),
                        400
                    )
                }
            } else if (showReports) {
                if (RadarStateHolder.state.value.isRunning) {
                    sendServiceAction(RadarService.ACTION_FLUSH_REPORT)
                    Handler(Looper.getMainLooper()).postDelayed({ refreshReportsView() }, 200L)
                } else {
                    refreshReportsView()
                }
            }
            true
        }
    }

    private fun setupRadarControls() {
        refreshPermissionBanner()
        binding.btnDismissBanner.setOnClickListener {
            permissionBannerDismissed = true
            binding.cardPermissionBanner.visibility = View.GONE
        }
        binding.btnGrantBgLocation.setOnClickListener {
            requestBackgroundLocationFlow()
        }
        binding.btnIgnoreBatteryOpt.setOnClickListener {
            requestIgnoreBatteryOptimization()
        }

        updateSoundButtonLabel()
        updateRadarProfileButtons()
        val cycleSoundMode = {
            val next = when (settings.soundMode) {
                SoundMode.VOICE_AND_BEEP -> SoundMode.BEEP_ONLY
                SoundMode.BEEP_ONLY -> SoundMode.MUTE
                SoundMode.MUTE -> SoundMode.VOICE_AND_BEEP
            }
            settings.soundMode = next
            RadarStateHolder.update { it.copy(soundMode = next) }
            updateSoundButtonLabel()
        }
        binding.btnSoundMode.setOnClickListener { cycleSoundMode() }
        binding.btnMapMute.setOnClickListener {
            val next = if (settings.soundMode == SoundMode.MUTE) SoundMode.VOICE_AND_BEEP else SoundMode.MUTE
            settings.soundMode = next
            RadarStateHolder.update { it.copy(soundMode = next) }
            updateSoundButtonLabel()
        }

        binding.btnProfileCity.setOnClickListener {
            settings.alertDistanceMeters = RadarSettings.CITY_ALERT_DISTANCE_M
            settings.highwayModeAuto = true
            settings.quietCityMode = false
            updateRadarProfileButtons()
            updateSettingsButtons()
            renderRadarUi(RadarStateHolder.state.value)
        }
        binding.btnProfileHighway.setOnClickListener {
            settings.alertDistanceMeters = 800
            settings.highwayModeAuto = true
            settings.quietCityMode = false
            updateRadarProfileButtons()
            updateSettingsButtons()
            renderRadarUi(RadarStateHolder.state.value)
        }
        binding.btnProfileQuiet.setOnClickListener {
            settings.quietCityMode = true
            updateRadarProfileButtons()
            updateSettingsButtons()
            renderRadarUi(RadarStateHolder.state.value)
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
            } else if (Settings.canDrawOverlays(this)) {
                sendServiceAction(RadarService.ACTION_SHOW_OVERLAY)
            } else {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                overlayPermissionLauncher.launch(intent)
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
                    it.copy(
                        tripDistanceMeters = 0.0,
                        maxSpeedKmh = 0,
                        avgSpeedKmh = 0,
                        camerasAlertedCount = 0,
                        overspeedEventsCount = 0
                    )
                }
            }
            Toast.makeText(this, "Safar statistikasi nollandi", Toast.LENGTH_SHORT).show()
        }

        binding.btnAddCameraHere.setOnClickListener {
            val state = RadarStateHolder.state.value
            if (!state.hasGpsFix) {
                Toast.makeText(this, AppStrings.toastNoGps(settings.appLanguage), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val bearing = if (state.bearing >= 0f) state.bearing.toDouble() else -1.0
            showAddCameraDialog(state.latitude, state.longitude, bearing)
        }
    }

    private fun setupMap() {
        binding.mapView.getMapAsync { map ->
            mapLibreMap = map
            map.uiSettings.isCompassEnabled = true
            map.uiSettings.isLogoEnabled = false
            map.uiSettings.isAttributionEnabled = false

            val stInit = RadarStateHolder.state.value
            val startLat = if (stInit.hasGpsFix) stInit.latitude else lastUserLat
            val startLon = if (stInit.hasGpsFix) stInit.longitude else lastUserLon
            val startPos = CameraPosition.Builder()
                .target(LatLng(startLat, startLon))
                .zoom(if (stInit.hasGpsFix) 15.0 else 13.5)
                .tilt(if (settings.mapTilt3d) 42.0 else 0.0)
                .build()
            map.cameraPosition = startPos
            if (stInit.hasGpsFix) {
                lastMapCenterInitialized = true
            }

            loadMapStyleForTheme(map)

            map.addOnMapClickListener { latLng ->
                val screenPt = map.projection.toScreenLocation(latLng)
                val features = map.queryRenderedFeatures(screenPt, LAYER_CAM_ICONS, LAYER_CAM_DOTS)
                val tapped = features.firstOrNull()
                if (tapped != null) {
                    val camId = tapped.getStringProperty("id")
                    val cam = repository.cameras.value.firstOrNull { it.id == camId }
                    if (cam != null) {
                        showCameraDetailsDialog(cam)
                        return@addOnMapClickListener true
                    }
                }
                false
            }

            map.addOnMapLongClickListener { latLng ->
                showMapPointActionDialog(LatLon(latLng.latitude, latLng.longitude))
                true
            }
            map.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                    manualPanPaused = true
                }
            }
        }

        setupDestinationFlagDrag()
        updateRotateButtonLabel()
        updateTilt3dButtonLabel()

        binding.btnToggleRotate.setOnClickListener {
            settings.autoRotateMap = !settings.autoRotateMap
            updateRotateButtonLabel()
            if (!settings.autoRotateMap) {
                val cur = mapLibreMap?.cameraPosition ?: return@setOnClickListener
                mapLibreMap?.animateCamera(
                    CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder(cur).bearing(0.0).tilt(0.0).build()
                    ),
                    350
                )
            }
        }

        binding.btnMapTilt3d.setOnClickListener {
            settings.mapTilt3d = !settings.mapTilt3d
            updateTilt3dButtonLabel()
            val cur = mapLibreMap?.cameraPosition ?: return@setOnClickListener
            mapLibreMap?.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder(cur)
                        .tilt(if (settings.mapTilt3d) 42.0 else 0.0)
                        .build()
                ),
                350
            )
        }

        binding.btnMapZoomIn.setOnClickListener {
            mapLibreMap?.animateCamera(CameraUpdateFactory.zoomIn(), 280)
        }
        binding.btnMapZoomOut.setOnClickListener {
            mapLibreMap?.animateCamera(CameraUpdateFactory.zoomOut(), 280)
        }

        binding.btnMapQuickAdd.setOnClickListener {
            val state = RadarStateHolder.state.value
            val pos = mapLibreMap?.cameraPosition?.target
            val lat = if (state.hasGpsFix) state.latitude else (pos?.latitude ?: NUKUS_LAT)
            val lon = if (state.hasGpsFix) state.longitude else (pos?.longitude ?: NUKUS_LON)
            val brg = if (state.bearing >= 0f) state.bearing.toDouble() else -1.0
            showAddCameraDialog(lat, lon, brg)
        }

        binding.btnSearchPlace.setOnClickListener { showPlaceSearchDialog(assignMode = null) }
        binding.btnHomePlace.setOnClickListener {
            val home = savedPlaces.getHome()
            if (home != null) startNavigationTo(home) else showPlaceSearchDialog(assignMode = "HOME")
        }
        binding.btnWorkPlace.setOnClickListener {
            val work = savedPlaces.getWork()
            if (work != null) startNavigationTo(work) else showPlaceSearchDialog(assignMode = "WORK")
        }
        binding.btnStopRoute.setOnClickListener {
            currentAltRoutes = emptyList()
            selectedAltRouteIdx = 0
            binding.altRoutesBar.visibility = View.GONE
            ActiveRouteHolder.clear()
        }
        listOf(binding.btnAltRoute0, binding.btnAltRoute1, binding.btnAltRoute2).forEachIndexed { idx, btn ->
            btn.setOnClickListener {
                selectAlternativeRoute(idx)
            }
        }
        binding.btnNavTravelMode.setOnClickListener {
            val modes = TravelMode.entries
            val nextIdx = (modes.indexOf(selectedTravelMode) + 1) % modes.size
            selectedTravelMode = modes[nextIdx]
            val route = ActiveRouteHolder.state.value.route ?: return@setOnClickListener
            val place = PlaceResult(
                name = route.destinationName,
                subtitle = String.format(Locale.US, "%.5f, %.5f", route.destLat, route.destLon),
                lat = route.destLat,
                lon = route.destLon
            )
            startNavigationTo(place, selectedTravelMode)
        }
        binding.btnOpenYandex.setOnClickListener {
            val route = ActiveRouteHolder.state.value.route
            val target = mapLibreMap?.cameraPosition?.target
            val lat = route?.destLat ?: target?.latitude ?: NUKUS_LAT
            val lon = route?.destLon ?: target?.longitude ?: NUKUS_LON
            openInYandex(lat, lon)
        }
        binding.btnSaveOffline.setOnClickListener {
            downloadVisibleAreaOffline()
        }

        binding.fabCenterGps.setOnClickListener {
            manualPanPaused = false
            if (!hasLocationPermission()) {
                requestPermissionsAndStart()
                return@setOnClickListener
            }
            seedInitialLocationIfPermitted()
            startPreviewLocationUpdates()
            val state = RadarStateHolder.state.value
            val lat = if (state.hasGpsFix) state.latitude else lastUserLat
            val lon = if (state.hasGpsFix) state.longitude else lastUserLon
            val brg = if (settings.autoRotateMap && state.hasBearing) state.bearing.toDouble() else 0.0
            mapLibreMap?.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(lat, lon))
                        .zoom(15.5)
                        .bearing(brg)
                        .tilt(if (settings.mapTilt3d) 42.0 else 0.0)
                        .build()
                ),
                450
            )
            if (!state.hasGpsFix) {
                Toast.makeText(this, "Joylashuv aniqlanmoqda...", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun currentMapStyleUrl(): String {
        return if (settings.isNightEffective()) STYLE_DARK else STYLE_DAY
    }

    private fun loadMapStyleForTheme(map: MapLibreMap) {
        val styleUrl = currentMapStyleUrl()
        if (loadedStyleUrl == styleUrl && map.style != null) return
        loadedStyleUrl = styleUrl
        lastSyncedCameraKey = null
        registeredIcons.clear()

        map.setStyle(Style.Builder().fromUri(styleUrl)) { style ->
            ensureStyleLayers(style)
            applyMapLanguageAndHouseNumbers(style)
            syncCameraSourceToMap()
            updateUserCursorOnMap(lastUserLat, lastUserLon, lastUserBearing)
            lastRenderedRouteRef = null
            renderNavigationUi(ActiveRouteHolder.state.value)
        }
    }

    private fun applyMapLanguageAndHouseNumbers(style: Style) {
        val lang = settings.appLanguage
        val isNight = settings.isNightEffective()

        val labelExpr = when (lang) {
            AppLanguage.UZ -> Expression.coalesce(
                Expression.get("name:uz"),
                Expression.get("name:latin"),
                Expression.get("name"),
                Expression.get("name_en"),
                Expression.get("name:nonlatin")
            )
            AppLanguage.KAA -> Expression.coalesce(
                Expression.get("name:kaa"),
                Expression.get("name:kk"),
                Expression.get("name:latin"),
                Expression.get("name"),
                Expression.get("name:nonlatin")
            )
            AppLanguage.RU -> Expression.coalesce(
                Expression.get("name:ru"),
                Expression.get("name:nonlatin"),
                Expression.get("name"),
                Expression.get("name_en"),
                Expression.get("name:latin")
            )
            AppLanguage.EN -> Expression.coalesce(
                Expression.get("name_en"),
                Expression.get("name:en"),
                Expression.get("name:latin"),
                Expression.get("name"),
                Expression.get("name:nonlatin")
            )
        }

        val customIds = setOf(
            LAYER_CAM_ICONS,
            LAYER_USER_CURSOR,
            LAYER_DEST_FLAG,
            LAYER_HOUSE_NUMBERS,
            LAYER_MAJOR_ROAD_NAMES
        )
        val translatableSourceLayers = setOf(
            "place",
            "poi",
            "transportation_name",
            "water_name",
            "waterway",
            "aerodrome_label",
            "mountain_peak",
            "park"
        )

        var foundHouseLayer = false
        for (layer in style.layers) {
            val idLow = layer.id.lowercase(Locale.US)
            if (isNight && layer is BackgroundLayer) {
                layer.setProperties(PropertyFactory.backgroundColor(Color.parseColor("#0B1018")))
                continue
            }
            if (layer is FillLayer && idLow.contains("building")) {
                // Keep 2D building footprints visible at all close zoom levels (liberty cuts off at 14)
                layer.maxZoom = 24.0f
                layer.setProperties(
                    PropertyFactory.fillColor(if (isNight) Color.parseColor("#1D2636") else Color.parseColor("#E3DDD5")),
                    PropertyFactory.fillOutlineColor(if (isNight) Color.parseColor("#2B384E") else Color.parseColor("#B8AFA4"))
                )
                continue
            }
            if (isNight && layer is LineLayer && layer.id !in customIds) {
                val isCasing = idLow.contains("casing")
                val nightRoadColor = when {
                    idLow.contains("motorway") ->
                        if (isCasing) "#7C2D12" else "#F59E0B"
                    idLow.contains("trunk") ->
                        if (isCasing) "#78350F" else "#FBBF24"
                    idLow.contains("major") || idLow.contains("primary") || idLow.contains("secondary") || idLow.contains("tertiary") ->
                        if (isCasing) "#1E293B" else "#6489BA"
                    idLow.contains("minor") || idLow.contains("residential") || idLow.contains("service") ->
                        if (isCasing) "#162030" else "#3F5373"
                    idLow.contains("path") -> "#2B394F"
                    else -> null
                }
                if (nightRoadColor != null) {
                    layer.setProperties(PropertyFactory.lineColor(Color.parseColor(nightRoadColor)))
                    continue
                }
            }

            val sl = layer as? SymbolLayer ?: continue
            if (sl.id in customIds) continue
            val srcLayer = runCatching { sl.sourceLayer }.getOrNull().orEmpty()

            if (srcLayer == "housenumber" || idLow.contains("house")) {
                foundHouseLayer = true
                sl.minZoom = 14.0f
                sl.setProperties(
                    PropertyFactory.visibility(Property.VISIBLE),
                    PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
                    PropertyFactory.textColor(if (isNight) Color.parseColor("#F3F4F6") else Color.parseColor("#374151")),
                    PropertyFactory.textHaloColor(if (isNight) Color.parseColor("#111827") else Color.WHITE),
                    PropertyFactory.textHaloWidth(2.0f)
                )
                continue
            }

            if (idLow.contains("shield")) {
                sl.setProperties(PropertyFactory.symbolSpacing(480f))
                continue
            }
            if (idLow.contains("ref") ||
                idLow.contains("number") ||
                idLow.contains("motorway") ||
                idLow.contains("arrow") ||
                idLow.contains("one_way") ||
                idLow.contains("oneway")
            ) {
                continue
            }
            if (sl.id == "highway-name-major") {
                // Rendered via higher-priority LAYER_MAJOR_ROAD_NAMES above shields/POIs
                sl.setProperties(PropertyFactory.visibility(Property.NONE))
                continue
            }
            if (sl.id == "highway-name-minor" || sl.id == "highway_name_other") {
                sl.minZoom = 14.0f
                sl.setProperties(
                    PropertyFactory.textField(labelExpr),
                    PropertyFactory.textColor(if (isNight) Color.parseColor("#CBD5E1") else Color.parseColor("#374151")),
                    PropertyFactory.textHaloColor(if (isNight) Color.parseColor("#0D1117") else Color.WHITE),
                    PropertyFactory.textHaloWidth(1.8f),
                    PropertyFactory.textMaxAngle(45f)
                )
                continue
            }
            if (srcLayer in translatableSourceLayers) {
                sl.setProperties(PropertyFactory.textField(labelExpr))
            }
        }

        val vectorSourceId = style.sources.filterIsInstance<VectorSource>().firstOrNull()?.id
        if (!foundHouseLayer && vectorSourceId != null) {
            val existing = style.getLayer(LAYER_HOUSE_NUMBERS) as? SymbolLayer
            if (existing == null) {
                val houseLayer = SymbolLayer(LAYER_HOUSE_NUMBERS, vectorSourceId).apply {
                    sourceLayer = "housenumber"
                    minZoom = 14.0f
                    setProperties(
                        PropertyFactory.textField(Expression.get("housenumber")),
                        PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
                        PropertyFactory.textSize(
                            Expression.interpolate(
                                Expression.linear(),
                                Expression.zoom(),
                                Expression.stop(14, 9.5f),
                                Expression.stop(16, 11.5f),
                                Expression.stop(18, 13.0f)
                            )
                        ),
                        PropertyFactory.textColor(if (isNight) Color.parseColor("#F3F4F6") else Color.parseColor("#374151")),
                        PropertyFactory.textHaloColor(if (isNight) Color.parseColor("#111827") else Color.WHITE),
                        PropertyFactory.textHaloWidth(2.0f),
                        PropertyFactory.textAllowOverlap(false),
                        PropertyFactory.textIgnorePlacement(false),
                        PropertyFactory.textPadding(3f)
                    )
                }
                if (style.getLayer(LAYER_CAM_DOTS) != null) {
                    style.addLayerBelow(houseLayer, LAYER_CAM_DOTS)
                } else {
                    style.addLayer(houseLayer)
                }
            } else {
                existing.setProperties(
                    PropertyFactory.textColor(if (isNight) Color.parseColor("#F3F4F6") else Color.parseColor("#374151")),
                    PropertyFactory.textHaloColor(if (isNight) Color.parseColor("#111827") else Color.WHITE)
                )
            }
        }

        if (vectorSourceId != null) {
            val existingMajor = style.getLayer(LAYER_MAJOR_ROAD_NAMES) as? SymbolLayer
            if (existingMajor == null) {
                val majorLayer = SymbolLayer(LAYER_MAJOR_ROAD_NAMES, vectorSourceId).apply {
                    sourceLayer = "transportation_name"
                    minZoom = 11.5f
                    setFilter(
                        Expression.any(
                            Expression.eq(Expression.get("class"), Expression.literal("motorway")),
                            Expression.eq(Expression.get("class"), Expression.literal("trunk")),
                            Expression.eq(Expression.get("class"), Expression.literal("primary")),
                            Expression.eq(Expression.get("class"), Expression.literal("secondary")),
                            Expression.eq(Expression.get("class"), Expression.literal("tertiary"))
                        )
                    )
                    setProperties(
                        PropertyFactory.symbolPlacement(Property.SYMBOL_PLACEMENT_LINE),
                        PropertyFactory.symbolSpacing(220f),
                        PropertyFactory.textField(labelExpr),
                        PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
                        PropertyFactory.textRotationAlignment(Property.TEXT_ROTATION_ALIGNMENT_MAP),
                        PropertyFactory.textMaxAngle(45f),
                        PropertyFactory.textSize(
                            Expression.interpolate(
                                Expression.linear(),
                                Expression.zoom(),
                                Expression.stop(12, 12.0f),
                                Expression.stop(15, 14.5f),
                                Expression.stop(17, 16.0f)
                            )
                        ),
                        PropertyFactory.textColor(if (isNight) Color.parseColor("#F9FAFB") else Color.parseColor("#111827")),
                        PropertyFactory.textHaloColor(if (isNight) Color.parseColor("#0D1117") else Color.WHITE),
                        PropertyFactory.textHaloWidth(2.2f),
                        PropertyFactory.textPadding(2f)
                    )
                }
                if (style.getLayer(LAYER_CAM_DOTS) != null) {
                    style.addLayerBelow(majorLayer, LAYER_CAM_DOTS)
                } else {
                    style.addLayer(majorLayer)
                }
            } else {
                existingMajor.setProperties(
                    PropertyFactory.textField(labelExpr),
                    PropertyFactory.textColor(if (isNight) Color.parseColor("#F9FAFB") else Color.parseColor("#111827")),
                    PropertyFactory.textHaloColor(if (isNight) Color.parseColor("#0D1117") else Color.WHITE)
                )
            }
        }
    }

    private fun ensureStyleLayers(style: Style) {
        if (style.getImage(ICON_USER_CURSOR) == null) {
            style.addImage(ICON_USER_CURSOR, createUserCursorBitmap())
        }
        if (style.getSource(SRC_CAMERAS) == null) {
            style.addSource(GeoJsonSource(SRC_CAMERAS))
        }
        if (style.getLayer(LAYER_CAM_DOTS) == null) {
            style.addLayer(
                CircleLayer(LAYER_CAM_DOTS, SRC_CAMERAS).withProperties(
                    PropertyFactory.circleRadius(5.5f),
                    PropertyFactory.circleColor(Expression.get("color")),
                    PropertyFactory.circleStrokeColor(Color.WHITE),
                    PropertyFactory.circleStrokeWidth(1.5f)
                ).apply {
                    maxZoom = 12.2f
                }
            )
        }
        if (style.getLayer(LAYER_CAM_ICONS) == null) {
            style.addLayer(
                SymbolLayer(LAYER_CAM_ICONS, SRC_CAMERAS).withProperties(
                    PropertyFactory.iconImage(Expression.get("icon")),
                    PropertyFactory.iconSize(
                        Expression.interpolate(
                            Expression.linear(),
                            Expression.zoom(),
                            Expression.stop(12, 0.72f),
                            Expression.stop(15, 0.85f),
                            Expression.stop(18, 0.95f)
                        )
                    ),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true)
                ).apply {
                    minZoom = 12.2f
                }
            )
        }
        if (style.getSource(SRC_ROUTE_ALT) == null) {
            style.addSource(GeoJsonSource(SRC_ROUTE_ALT))
        }
        if (style.getLayer(LAYER_ROUTE_ALT) == null) {
            style.addLayerBelow(
                LineLayer(LAYER_ROUTE_ALT, SRC_ROUTE_ALT).withProperties(
                    PropertyFactory.lineColor(Color.parseColor("#6E7681")),
                    PropertyFactory.lineWidth(4.5f),
                    PropertyFactory.lineOpacity(0.75f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                ),
                LAYER_CAM_DOTS
            )
        }
        if (style.getSource(SRC_ROUTE) == null) {
            style.addSource(GeoJsonSource(SRC_ROUTE))
        }
        if (style.getLayer(LAYER_ROUTE) == null) {
            style.addLayerBelow(
                LineLayer(LAYER_ROUTE, SRC_ROUTE).withProperties(
                    PropertyFactory.lineColor(Color.parseColor("#1F6FEB")),
                    PropertyFactory.lineWidth(6.5f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                ),
                LAYER_CAM_DOTS
            )
        }
        if (style.getSource(SRC_USER_CURSOR) == null) {
            style.addSource(GeoJsonSource(SRC_USER_CURSOR))
        }
        if (style.getLayer(LAYER_USER_CURSOR) == null) {
            style.addLayer(
                SymbolLayer(LAYER_USER_CURSOR, SRC_USER_CURSOR).withProperties(
                    PropertyFactory.iconImage(ICON_USER_CURSOR),
                    PropertyFactory.iconSize(1.0f),
                    PropertyFactory.iconRotate(Expression.get("bearing")),
                    PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true)
                )
            )
        }
        if (style.getImage(ICON_DEST_FLAG) == null) {
            style.addImage(ICON_DEST_FLAG, createDestFlagBitmap())
        }
        if (style.getSource(SRC_DEST_FLAG) == null) {
            style.addSource(GeoJsonSource(SRC_DEST_FLAG))
        }
        if (style.getLayer(LAYER_DEST_FLAG) == null) {
            style.addLayer(
                SymbolLayer(LAYER_DEST_FLAG, SRC_DEST_FLAG).withProperties(
                    PropertyFactory.iconImage(ICON_DEST_FLAG),
                    PropertyFactory.iconSize(1.05f),
                    PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true)
                )
            )
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupDestinationFlagDrag() {
        binding.mapView.setOnTouchListener { v, event ->
            val route = ActiveRouteHolder.state.value.route ?: return@setOnTouchListener false
            val map = mapLibreMap ?: return@setOnTouchListener false
            if (event.pointerCount > 1) {
                if (isDraggingDestFlag) {
                    isDraggingDestFlag = false
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    updateDestFlagOnMap(route.destLat, route.destLon)
                }
                return@setOnTouchListener false
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val destScreen = map.projection.toScreenLocation(LatLng(route.destLat, route.destLon))
                    val distPx = hypot(event.x - destScreen.x, event.y - destScreen.y)
                    if (distPx <= 90f) {
                        isDraggingDestFlag = true
                        destFlagMoved = false
                        destFlagDownX = event.x
                        destFlagDownY = event.y
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        true
                    } else {
                        false
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!isDraggingDestFlag) return@setOnTouchListener false
                    val slopPx = 12f * resources.displayMetrics.density
                    if (!destFlagMoved &&
                        hypot(event.x - destFlagDownX, event.y - destFlagDownY) < slopPx
                    ) {
                        return@setOnTouchListener true
                    }
                    destFlagMoved = true
                    val newLatLng = map.projection.fromScreenLocation(PointF(event.x, event.y))
                    updateDestFlagOnMap(newLatLng.latitude, newLatLng.longitude)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!isDraggingDestFlag) return@setOnTouchListener false
                    isDraggingDestFlag = false
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    if (!destFlagMoved || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                        // Just a tap: keep the destination where it was
                        updateDestFlagOnMap(route.destLat, route.destLon)
                        return@setOnTouchListener true
                    }
                    val finalLatLng = map.projection.fromScreenLocation(PointF(event.x, event.y))
                    val reg = GeoUtils.detectRegionName(
                        finalLatLng.latitude,
                        finalLatLng.longitude,
                        settings.appLanguage.code
                    )
                    val place = PlaceResult(
                        name = "Belgilangan nuqta ($reg)",
                        subtitle = String.format(
                            Locale.US,
                            "%.5f, %.5f",
                            finalLatLng.latitude,
                            finalLatLng.longitude
                        ),
                        lat = finalLatLng.latitude,
                        lon = finalLatLng.longitude
                    )
                    startNavigationTo(place, route.travelMode, recenterCamera = false)
                    true
                }
                else -> false
            }
        }
    }

    private fun updateDestFlagOnMap(lat: Double?, lon: Double?) {
        val style = mapLibreMap?.style ?: return
        val src = style.getSourceAs<GeoJsonSource>(SRC_DEST_FLAG) ?: return
        if (lat == null || lon == null) {
            src.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
        } else {
            val feature = Feature.fromGeometry(Point.fromLngLat(lon, lat))
            src.setGeoJson(FeatureCollection.fromFeature(feature))
        }
    }

    private fun syncCameraSourceToMap() {
        val style = mapLibreMap?.style ?: return
        val cameras = repository.cameras.value
        val key = "${System.identityHashCode(cameras)}_${cameras.size}_${loadedStyleUrl}"
        if (lastSyncedCameraKey == key) return
        lifecycleScope.launch {
            val (fc, neededIcons) = withContext(Dispatchers.Default) {
                val features = ArrayList<Feature>(cameras.size)
                val iconSpecs = HashMap<String, Triple<Int, CameraType, Boolean>>()
                // Visually collapse opposite-direction/duplicate cameras within 30m so rings don't overlap on the map
                // while preserving every directional entry in CameraRepository for alerts.
                val placedGrid = HashMap<Long, MutableList<RadarCamera>>()
                for (cam in cameras) {
                    val cy = kotlin.math.floor(cam.lat / 0.00030).toLong()
                    val cx = kotlin.math.floor(cam.lon / 0.00038).toLong()
                    var visuallyDuplicate = false
                    if (cam.source != "user") {
                        outer@ for (dy in -1L..1L) {
                            for (dx in -1L..1L) {
                                val cellKey = ((cy + dy) shl 32) xor ((cx + dx) and 0xffffffffL)
                                val bucket = placedGrid[cellKey] ?: continue
                                for (existing in bucket) {
                                    if (existing.speedLimit == cam.speedLimit &&
                                        existing.type == cam.type &&
                                        GeoUtils.distanceMeters(cam.lat, cam.lon, existing.lat, existing.lon) <= 30.0
                                    ) {
                                        visuallyDuplicate = true
                                        break@outer
                                    }
                                }
                            }
                        }
                    }
                    if (visuallyDuplicate) continue
                    val ownKey = (cy shl 32) xor (cx and 0xffffffffL)
                    placedGrid.getOrPut(ownKey) { ArrayList(2) }.add(cam)

                    val isUser = cam.source == "user"
                    val iconKey = "cam_${cam.speedLimit}_${cam.type.name}_$isUser"
                    iconSpecs.putIfAbsent(iconKey, Triple(cam.speedLimit, cam.type, isUser))
                    val f = Feature.fromGeometry(Point.fromLngLat(cam.lon, cam.lat)).apply {
                        addStringProperty("id", cam.id)
                        addStringProperty("icon", iconKey)
                        addStringProperty("color", cameraColorHex(cam.type))
                    }
                    features.add(f)
                }
                FeatureCollection.fromFeatures(features) to iconSpecs
            }

            if (mapLibreMap?.style !== style) return@launch
            for ((iconKey, spec) in neededIcons) {
                if (iconKey !in registeredIcons) {
                    val bmp = createCameraMarkerBitmap(spec.first, spec.second, spec.third)
                    style.addImage(iconKey, bmp)
                    registeredIcons.add(iconKey)
                }
            }
            style.getSourceAs<GeoJsonSource>(SRC_CAMERAS)?.setGeoJson(fc)
            lastSyncedCameraKey = key
        }
    }

    private fun updateUserCursorOnMap(lat: Double, lon: Double, bearing: Float) {
        lastUserLat = lat
        lastUserLon = lon
        if (bearing >= 0f) lastUserBearing = bearing
        val map = mapLibreMap ?: return
        val style = map.style ?: return
        val feature = Feature.fromGeometry(Point.fromLngLat(lon, lat)).apply {
            addNumberProperty("bearing", lastUserBearing)
        }
        style.getSourceAs<GeoJsonSource>(SRC_USER_CURSOR)?.setGeoJson(
            FeatureCollection.fromFeature(feature)
        )
        val screenPt = runCatching { map.projection.toScreenLocation(LatLng(lat, lon)) }.getOrNull()
        val streetName = if (screenPt != null) {
            val appLang = settings.appLanguage
            runCatching {
                val rendered = map.queryRenderedFeatures(screenPt)
                rendered.firstNotNullOfOrNull { f ->
                    val cls = f.getStringProperty("class").orEmpty()
                    val nm = when (appLang) {
                        AppLanguage.RU -> f.getStringProperty("name:ru")?.takeIf { it.isNotBlank() }
                            ?: f.getStringProperty("name:nonlatin")?.takeIf { it.isNotBlank() }
                            ?: f.getStringProperty("name")?.takeIf { it.isNotBlank() }
                            ?: f.getStringProperty("name:latin")?.takeIf { it.isNotBlank() }
                        AppLanguage.KAA -> f.getStringProperty("name:kaa")?.takeIf { it.isNotBlank() }
                            ?: f.getStringProperty("name:kk")?.takeIf { it.isNotBlank() }
                            ?: f.getStringProperty("name:latin")?.takeIf { it.isNotBlank() }
                            ?: f.getStringProperty("name")?.takeIf { it.isNotBlank() }
                        AppLanguage.EN -> f.getStringProperty("name:en")?.takeIf { it.isNotBlank() }
                            ?: f.getStringProperty("name_en")?.takeIf { it.isNotBlank() }
                            ?: f.getStringProperty("name:latin")?.takeIf { it.isNotBlank() }
                            ?: f.getStringProperty("name")?.takeIf { it.isNotBlank() }
                        AppLanguage.UZ -> f.getStringProperty("name:uz")?.takeIf { it.isNotBlank() }
                            ?: f.getStringProperty("name:latin")?.takeIf { it.isNotBlank() }
                            ?: f.getStringProperty("name")?.takeIf { it.isNotBlank() }
                            ?: f.getStringProperty("name_en")?.takeIf { it.isNotBlank() }
                    }
                    if (nm != null && (cls.contains("road") || cls.contains("street") || f.hasProperty("ref") || f.hasProperty("oneway"))) {
                        nm
                    } else null
                }
            }.getOrNull()
        } else null
        binding.tvMapStreetPill.text = streetName ?: GeoUtils.detectRegionName(lat, lon, settings.appLanguage.code)
    }

    private fun setupReportsAndAi() {
        binding.btnPeriodDaily.setOnClickListener {
            selectedReportMode = ReportPeriodMode.DAILY
            refreshReportsView()
        }
        binding.btnPeriodWeekly.setOnClickListener {
            selectedReportMode = ReportPeriodMode.WEEKLY
            refreshReportsView()
        }
        binding.btnPeriodMonthly.setOnClickListener {
            selectedReportMode = ReportPeriodMode.MONTHLY
            refreshReportsView()
        }
        binding.btnPeriodCustom.setOnClickListener {
            pickCustomReportDates()
        }
        binding.btnClearReports.setOnClickListener {
            val lang = settings.appLanguage
            AlertDialog.Builder(this)
                .setTitle(AppStrings.clearReportsTitle(lang))
                .setMessage(AppStrings.clearReportsMsg(lang))
                .setPositiveButton(AppStrings.dialogYes(lang)) { _, _ ->
                    lifecycleScope.launch {
                        withContext(Dispatchers.IO) { reportRepo.clearAll() }
                        refreshReportsView()
                    }
                }
                .setNegativeButton(AppStrings.dialogCancel(lang), null)
                .show()
        }

        binding.btnConfigTelegram.setOnClickListener { showTelegramSetupDialog() }
        binding.btnSaveReportPng.setOnClickListener {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED
            ) {
                storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            } else {
                saveReportPngToGallery()
            }
        }
        binding.btnSendTelegram.setOnClickListener {
            val report = latestReport ?: buildCurrentReport().first
            val title = periodTitle(selectedReportMode)
            if (settings.telegramBotToken.isBlank() || settings.telegramChatId.isBlank()) {
                showTelegramSetupDialog()
                return@setOnClickListener
            }
            binding.btnSendTelegram.isEnabled = false
            lifecycleScope.launch {
                val pngFile = withContext(Dispatchers.IO) {
                    runCatching { writeReportPng(report, title) }.getOrNull()
                }
                if (pngFile == null) {
                    binding.btnSendTelegram.isEnabled = true
                    Toast.makeText(this@MainActivity, "Hisobot rasmini tayyorlab bo'lmadi", Toast.LENGTH_LONG).show()
                    return@launch
                }
                val html = TelegramReporter.formatPeriodReport(
                    report = report,
                    periodTitle = title,
                    aiNote = latestAiText,
                    lang = settings.appLanguage
                )
                val res = TelegramReporter.sendPhoto(
                    settings.telegramBotToken,
                    settings.telegramChatId,
                    pngFile,
                    html
                )
                if (res.isSuccess && html.length > 1024) {
                    TelegramReporter.sendMessage(
                        settings.telegramBotToken,
                        settings.telegramChatId,
                        html
                    )
                }
                binding.btnSendTelegram.isEnabled = true
                res.onSuccess {
                    Toast.makeText(this@MainActivity, "Telegram guruhga PNG hisobot yuborildi!", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    Toast.makeText(this@MainActivity, "${err.message}", Toast.LENGTH_LONG).show()
                }
            }
        }

        binding.btnAiConfigInline.setOnClickListener { showGeminiSetupDialog() }
        binding.btnAiAnalyzeReport.setOnClickListener {
            val report = latestReport ?: buildCurrentReport().first
            val title = periodTitle(selectedReportMode)
            binding.btnAiAnalyzeReport.isEnabled = false
            binding.tvAiResponse.text = "AI tahlil qilmoqda..."
            lifecycleScope.launch {
                val res = GeminiAdvisor.analyzeReport(
                    apiKey = settings.geminiApiKey,
                    model = settings.geminiModel,
                    report = report,
                    periodTitle = title,
                    lang = settings.appLanguage
                )
                binding.btnAiAnalyzeReport.isEnabled = true
                res.onSuccess { txt ->
                    latestAiText = txt
                    binding.tvAiResponse.text = txt
                }.onFailure { err ->
                    binding.tvAiResponse.text = "AI xatosi: ${err.message}"
                }
            }
        }

        binding.btnAiAsk.setOnClickListener {
            val q = binding.etAiQuestion.text.toString().trim()
            if (q.isEmpty()) return@setOnClickListener
            val state = RadarStateHolder.state.value
            val rep = latestReport ?: buildCurrentReport().first
            val ctx = "Hudud: ${state.detectedRegion}, Bazada kameralar: ${repository.cameras.value.size}, " +
                "Davr masofasi: ${String.format(Locale.US, "%.1f", rep.totalDistanceKm)} km, " +
                "Maks tezlik: ${rep.maxSpeedKmh} km/h, Tezlik oshishi: ${rep.totalOverspeeds}"
            binding.btnAiAsk.isEnabled = false
            binding.tvAiResponse.text = "AI javob yozmoqda..."
            lifecycleScope.launch {
                val res = GeminiAdvisor.askAssistant(
                    apiKey = settings.geminiApiKey,
                    model = settings.geminiModel,
                    question = q,
                    contextSummary = ctx,
                    lang = settings.appLanguage
                )
                binding.btnAiAsk.isEnabled = true
                res.onSuccess { txt ->
                    binding.tvAiResponse.text = txt
                }.onFailure { err ->
                    binding.tvAiResponse.text = "AI xatosi: ${err.message}"
                }
            }
        }
    }

    private fun saveReportPngToGallery() {
        val rep = latestReport ?: buildCurrentReport().first
        val title = periodTitle(selectedReportMode)
        lifecycleScope.launch {
            val saveRes = withContext(Dispatchers.IO) {
                runCatching {
                    val file = writeReportPng(rep, title)
                    ReportImageGenerator.savePngToGallery(this@MainActivity, file).getOrThrow()
                }
            }
            saveRes.onSuccess {
                Toast.makeText(
                    this@MainActivity,
                    "Hisobot rasmi Pictures/UZAntiradar papkasiga PNG sifatida saqlandi!",
                    Toast.LENGTH_LONG
                ).show()
            }.onFailure { err ->
                Toast.makeText(this@MainActivity, "Saqlash xatosi: ${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun pickCustomReportDates() {
        val cal = Calendar.getInstance()
        DatePickerDialog(
            this,
            { _, y1, m1, d1 ->
                val startCal = Calendar.getInstance().apply {
                    set(y1, m1, d1, 0, 0, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                DatePickerDialog(
                    this,
                    { _, y2, m2, d2 ->
                        val endCal = Calendar.getInstance().apply {
                            set(y2, m2, d2, 23, 59, 59)
                            set(Calendar.MILLISECOND, 999)
                        }
                        customFromMs = minOf(startCal.timeInMillis, endCal.timeInMillis)
                        customToMs = maxOf(startCal.timeInMillis, endCal.timeInMillis)
                        selectedReportMode = ReportPeriodMode.CUSTOM
                        refreshReportsView()
                    },
                    cal.get(Calendar.YEAR),
                    cal.get(Calendar.MONTH),
                    cal.get(Calendar.DAY_OF_MONTH)
                ).show()
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    private fun buildCurrentReport(): Pair<PeriodReportSummary, String> {
        val cal = Calendar.getInstance()
        val endMs = when (selectedReportMode) {
            ReportPeriodMode.CUSTOM -> customToMs
            else -> System.currentTimeMillis()
        }
        val startMs = when (selectedReportMode) {
            ReportPeriodMode.DAILY -> {
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                cal.timeInMillis
            }
            ReportPeriodMode.WEEKLY -> {
                cal.add(Calendar.DAY_OF_YEAR, -6)
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                cal.timeInMillis
            }
            ReportPeriodMode.MONTHLY -> {
                cal.add(Calendar.DAY_OF_YEAR, -29)
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                cal.timeInMillis
            }
            ReportPeriodMode.CUSTOM -> customFromMs
        }
        val df = SimpleDateFormat("dd.MM.yyyy", Locale.US)
        val rangeLabel = "${periodTitle(selectedReportMode)}: ${df.format(Date(startMs))} — ${df.format(Date(endMs))}"
        return reportRepo.getPeriodReport(startMs, endMs) to rangeLabel
    }

    private fun writeReportPng(rep: PeriodReportSummary, title: String): java.io.File {
        val tracks = reportRepo.getTrackPoints(rep.fromMs, rep.toMs)
        val events = reportRepo.getRadarEvents(rep.fromMs, rep.toMs)
        val fbLat = lastUserLat.takeIf { it != 0.0 } ?: 42.4619
        val fbLon = lastUserLon.takeIf { it != 0.0 } ?: 59.6166
        return ReportImageGenerator.writeReportPngToCache(
            context = this,
            report = rep,
            periodTitle = title,
            lang = settings.appLanguage,
            trackPoints = tracks,
            radarEvents = events,
            fallbackLat = fbLat,
            fallbackLon = fbLon
        )
    }

    private fun periodTitle(mode: ReportPeriodMode): String {
        val l = settings.appLanguage
        return when (mode) {
            ReportPeriodMode.DAILY -> AppStrings.periodDailyLabel(l)
            ReportPeriodMode.WEEKLY -> AppStrings.periodWeeklyLabel(l)
            ReportPeriodMode.MONTHLY -> AppStrings.periodMonthlyLabel(l)
            ReportPeriodMode.CUSTOM -> AppStrings.periodCustomLabel(l).replace(" ▾", "")
        }
    }

    private fun refreshReportsView() {
        val isNight = settings.isNightEffective()
        val inactiveTextColor = ContextCompat.getColor(
            this,
            if (isNight) R.color.text_primary else R.color.text_primary_light
        )
        val activeColor = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.accent_blue))
        val inactiveColor = ColorStateList.valueOf(Color.TRANSPARENT)
        val periodPairs = listOf(
            binding.btnPeriodDaily to ReportPeriodMode.DAILY,
            binding.btnPeriodWeekly to ReportPeriodMode.WEEKLY,
            binding.btnPeriodMonthly to ReportPeriodMode.MONTHLY,
            binding.btnPeriodCustom to ReportPeriodMode.CUSTOM
        )
        periodPairs.forEach { (btn, mode) ->
            val active = selectedReportMode == mode
            btn.backgroundTintList = if (active) activeColor else inactiveColor
            btn.setTextColor(if (active) Color.WHITE else inactiveTextColor)
        }

        // Only the last chosen period may fill the screen
        reportJob?.cancel()
        reportJob = lifecycleScope.launch {
            val (rep, label) = withContext(Dispatchers.IO) { buildCurrentReport() }
            latestReport = rep
            binding.tvReportDateRange.text = label
            binding.tvRepDistance.text = String.format(Locale.US, "%.1f km", rep.totalDistanceKm)
            binding.tvRepScore.text = AppStrings.scoreLabel(settings.appLanguage, rep.safetyScore)
            binding.tvRepScore.setTextColor(
                ContextCompat.getColor(
                    this@MainActivity,
                    when {
                        rep.safetyScore >= 85 -> R.color.accent_green
                        rep.safetyScore >= 60 -> R.color.accent_amber
                        else -> R.color.accent_red
                    }
                )
            )
            val lang = settings.appLanguage
            binding.tvRepDetails.text = AppStrings.reportDetailsText(
                l = lang,
                region = rep.topRegion,
                trips = rep.tripCount,
                mins = rep.totalDurationMinutes,
                maxSpd = rep.maxSpeedKmh,
                avgSpd = rep.avgSpeedKmh,
                cams = rep.totalCamerasPassed,
                overs = rep.totalOverspeeds
            )
            binding.tvRepDailyList.text = if (rep.dailyBreakdown.isEmpty()) {
                AppStrings.emptyReportsHint(lang)
            } else {
                rep.dailyBreakdown.joinToString("\n") { d ->
                    "• ${d.dayKey}: ${String.format(Locale.US, "%.1f", d.distanceKm)} km | ${d.durationMinutes} min | max ${d.maxSpeedKmh} | 📷${d.camerasPassed} | 🚨${d.overspeeds}"
                }
            }
            val title = periodTitle(selectedReportMode)
            val pngFile = withContext(Dispatchers.IO) {
                runCatching { writeReportPng(rep, title) }.getOrNull()
            } ?: return@launch
            val chartBmp = withContext(Dispatchers.Default) {
                BitmapFactory.decodeFile(pngFile.absolutePath)
            }
            if (chartBmp != null) {
                binding.ivReportChart.setImageBitmap(chartBmp)
            }
        }
    }

    private fun showTelegramSetupDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(42, 20, 42, 8)
        }
        val info = TextView(this).apply {
            text = "1) @BotFather dan bot yaratib Token oling.\n2) Botni yopiq guruhingizga admin qilib qo'shing.\n3) Guruh ID sini kiriting (masalan: -1001234567890)."
            textSize = 12f
        }
        val tokenInput = EditText(this).apply {
            hint = "Bot Token (123456:ABC-DEF...)"
            setText(settings.telegramBotToken)
            inputType = InputType.TYPE_CLASS_TEXT
        }
        val chatInput = EditText(this).apply {
            hint = "Yopiq guruh Chat ID (-100...)"
            setText(settings.telegramChatId)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val autoCheck = CheckBox(this).apply {
            text = "Har safar tugaganda avtomatik Telegramga yuborish"
            isChecked = settings.telegramAutoSendTrip
        }
        box.addView(info)
        box.addView(tokenInput)
        box.addView(chatInput)
        box.addView(autoCheck)

        AlertDialog.Builder(this)
            .setTitle("Telegram Yopiq Guruh")
            .setView(box)
            .setPositiveButton("Saqlash") { _, _ ->
                settings.telegramBotToken = tokenInput.text.toString()
                settings.telegramChatId = chatInput.text.toString()
                settings.telegramAutoSendTrip = autoCheck.isChecked
                updateSettingsButtons()
                Toast.makeText(this, "Telegram sozlamalari saqlandi", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Test xabar") { _, _ ->
                val tok = tokenInput.text.toString().trim()
                val cid = chatInput.text.toString().trim()
                settings.telegramBotToken = tok
                settings.telegramChatId = cid
                settings.telegramAutoSendTrip = autoCheck.isChecked
                updateSettingsButtons()
                lifecycleScope.launch {
                    val res = TelegramReporter.sendMessage(
                        tok,
                        cid,
                        "✅ <b>UZ Antiradar</b> yopiq guruhga muvaffaqiyatli ulandi!"
                    )
                    res.onSuccess {
                        Toast.makeText(this@MainActivity, "Test xabar yuborildi!", Toast.LENGTH_SHORT).show()
                    }.onFailure { err ->
                        Toast.makeText(this@MainActivity, "${err.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNegativeButton("Bekor", null)
            .show()
    }

    private fun showGeminiSetupDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(42, 20, 42, 8)
        }
        val info = TextView(this).apply {
            text = "aistudio.google.com saytidan bepul Gemini API kalit olib shu yerga qo'ying. Kalitsiz ham oflayn tahlil ishlaydi."
            textSize = 12f
        }
        val keyInput = EditText(this).apply {
            hint = "Gemini API Key (AIzaSy...)"
            setText(settings.geminiApiKey)
            inputType = InputType.TYPE_CLASS_TEXT
        }
        val modelInput = EditText(this).apply {
            hint = "Model (masalan: gemini-3.5-flash-lite)"
            setText(settings.geminiModel)
        }
        box.addView(info)
        box.addView(keyInput)
        box.addView(modelInput)

        AlertDialog.Builder(this)
            .setTitle("Google Gemini AI Sozlash")
            .setView(box)
            .setPositiveButton("Saqlash") { _, _ ->
                settings.geminiApiKey = keyInput.text.toString()
                settings.geminiModel = modelInput.text.toString()
                updateSettingsButtons()
                Toast.makeText(this, "Gemini AI saqlandi", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Bekor", null)
            .show()
    }

    private fun setupCameraListAndSettings() {
        cameraAdapter = CameraAdapter(
            onCameraClick = { camera ->
                binding.bottomNav.selectedItemId = R.id.nav_map
                manualPanPaused = true
                lastMapCenterInitialized = true
                mapLibreMap?.animateCamera(
                    CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder()
                            .target(LatLng(camera.lat, camera.lon))
                            .zoom(16.0)
                            .tilt(if (settings.mapTilt3d) 42.0 else 0.0)
                            .build()
                    ),
                    450
                )
            },
            onDeleteClick = { camera ->
                confirmDeleteCamera(camera)
            }
        )
        binding.rvCameras.layoutManager = LinearLayoutManager(this)
        binding.rvCameras.adapter = cameraAdapter

        binding.tvSettingsTitle.setOnClickListener {
            settingsExpanded = !settingsExpanded
            binding.settingsBody.visibility = if (settingsExpanded) View.VISIBLE else View.GONE
            binding.tvSettingsTitle.text = if (settingsExpanded) {
                "${AppStrings.settingsTitle(settings.appLanguage)} ▾"
            } else {
                "${AppStrings.settingsTitle(settings.appLanguage)} ▸"
            }
        }

        binding.btnClearCameraSearch.setOnClickListener {
            binding.etSearchCamera.setText("")
        }

        binding.etSearchCamera.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentSearchQuery = s?.toString()?.trim().orEmpty()
                if (currentSearchQuery.isNotEmpty() && settingsExpanded) {
                    settingsExpanded = false
                    binding.settingsBody.visibility = View.GONE
                    binding.tvSettingsTitle.text = "${AppStrings.settingsTitle(settings.appLanguage)} ▸"
                }
                submitFilteredCameras(repository.cameras.value)
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        updateSettingsButtons()

        binding.btnDistanceSetting.setOnClickListener {
            settings.alertDistanceMeters = when (settings.alertDistanceMeters) {
                200 -> 250
                250 -> 300
                300 -> 400
                400 -> 550
                550 -> 800
                else -> 200
            }
            updateSettingsButtons()
            updateRadarProfileButtons()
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

        binding.btnAutoStartSetting.setOnClickListener {
            settings.autoStartOnPower = !settings.autoStartOnPower
            updateSettingsButtons()
        }

        binding.btnAutoStopSetting.setOnClickListener {
            settings.autoStopOnPower = !settings.autoStopOnPower
            updateSettingsButtons()
        }

        binding.btnQuietCitySetting.setOnClickListener {
            settings.quietCityMode = !settings.quietCityMode
            updateSettingsButtons()
            updateRadarProfileButtons()
        }

        binding.btnMuteCallSetting.setOnClickListener {
            settings.muteDuringCall = !settings.muteDuringCall
            updateSettingsButtons()
        }

        binding.btnFlashOverspeedSetting.setOnClickListener {
            settings.flashOnOverspeed = !settings.flashOnOverspeed
            updateSettingsButtons()
        }

        binding.btnVehicleProfileSetting.setOnClickListener {
            settings.truckMode = !settings.truckMode
            RadarStateHolder.update { it.copy(isTruckMode = settings.truckMode) }
            updateSettingsButtons()
            renderRadarUi(RadarStateHolder.state.value)
        }

        binding.btnPermissionWizardSetting.setOnClickListener {
            showPermissionWizardDialog()
        }

        binding.btnSafetyRemindersSetting.setOnClickListener {
            settings.safetyRemindersEnabled = !settings.safetyRemindersEnabled
            updateSettingsButtons()
        }

        binding.btnAutoBluetoothSetting.setOnClickListener {
            if (!settings.autoStartOnBluetooth) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    btPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                    return@setOnClickListener
                }
                settings.autoStartOnBluetooth = true
            } else {
                settings.autoStartOnBluetooth = false
            }
            updateSettingsButtons()
        }

        binding.btnTelegramSetting.setOnClickListener { showTelegramSetupDialog() }
        binding.btnGeminiSetting.setOnClickListener { showGeminiSetupDialog() }
        binding.btnAppLangSetting.setOnClickListener { showAppLanguageDialog() }
        binding.btnVoiceLangSetting.setOnClickListener { showVoiceLanguageDialog() }

        binding.btnExportCameras.setOnClickListener {
            shareCameraDatabase()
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
            val lang = settings.appLanguage
            AlertDialog.Builder(this)
                .setTitle(AppStrings.resetDbTitle(lang))
                .setMessage(AppStrings.resetDbMsg(lang))
                .setPositiveButton(AppStrings.resetDb(lang)) { _, _ ->
                    repository.resetToDefault()
                }
                .setNegativeButton(AppStrings.dialogCancel(lang), null)
                .show()
        }
    }

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    RadarStateHolder.state.collect { state ->
                        if (lastRunning != state.isRunning) {
                            lastRunning = state.isRunning
                            // The service has its own GPS updates; without it the map needs ours again
                            if (state.isRunning) stopPreviewLocationUpdates()
                            else if (previewResumed) startPreviewLocationUpdates()
                        }
                        renderRadarUi(state)
                    }
                }
                launch {
                    repository.cameras.collect { cameras ->
                        submitFilteredCameras(cameras)
                        syncCameraSourceToMap()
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
        val lang = settings.appLanguage
        cameraFilterJob?.cancel()
        cameraFilterJob = lifecycleScope.launch {
            val baseList = withContext(Dispatchers.Default) {
                if (q.isBlank()) {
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
                    }.sortedBy {
                        GeoUtils.distanceMeters(state.latitude, state.longitude, it.lat, it.lon)
                    }.take(250)
                }
            }
            cameraAdapter.submitList(baseList)
            binding.tvCameraListHeader.text = if (q.isBlank()) {
                AppStrings.nearestCamerasHeader(lang, baseList.size, allCameras.size)
            } else {
                AppStrings.foundCamerasHeader(lang, baseList.size, allCameras.size)
            }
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
        val region = GeoUtils.detectRegionName(state.latitude, state.longitude, lang.code)
        binding.tvHeaderStatus.text = AppStrings.statusHeader(lang, state.isRunning, total, region)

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
            binding.tvAlertLimit.text = alert.effectiveSpeedLimit.toString()
            val stageTag = when (alert.stage) {
                AlertStage.OVERSPEED -> AppStrings.overspeedTag(lang)
                AlertStage.NEAR -> AppStrings.nearTag(lang)
                AlertStage.FAR -> AppStrings.farTag(lang)
            }
            binding.tvAlertBadge.text = when {
                alert.avgZoneSpeedKmh > 0 -> "$stageTag • ${alert.camera.type.shortBadge} • O'rt: ${alert.avgZoneSpeedKmh} km/h"
                alert.isRearPostPass -> "$stageTag • ORQADAN"
                else -> "$stageTag • ${alert.camera.type.shortBadge}"
            }
            binding.tvAlertBadge.setTextColor(accentColor)
            binding.tvAlertTitle.text = "${alert.camera.name} • ${AppStrings.cameraLabel(alert.camera.type, lang)}"
            binding.tvAlertDistance.text = when {
                alert.isOverspeed -> AppStrings.slowDownText(lang, alert.distanceMeters)
                alert.isRearPostPass -> "Orqadan nazorat: +${alert.distanceMeters} m"
                else -> AppStrings.approachText(lang, alert.distanceMeters, alert.effectiveSpeedLimit)
            }
            binding.tvAlertDistance.setTextColor(accentColor)
            binding.pbAlertDistance.visibility = View.VISIBLE
            binding.pbAlertDistance.progress = alert.progressPercent
            binding.pbAlertDistance.progressTintList = ColorStateList.valueOf(accentColor)
            binding.tvSpeedKmh.setTextColor(
                if (alert.isOverspeed) ContextCompat.getColor(this, R.color.accent_red) else primaryTextColor
            )
            val shouldFlash = alert.isOverspeed && settings.flashOnOverspeed &&
                ((System.currentTimeMillis() / 350L) % 2L == 0L)
            if (shouldFlash) {
                binding.cardAlert.setBackgroundColor(Color.parseColor("#66EF4444"))
                binding.cardMapHud.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#CC7F1D1D"))
            } else {
                if (isNight) {
                    binding.cardAlert.setBackgroundResource(R.drawable.bg_card_dark)
                } else {
                    binding.cardAlert.setBackgroundColor(ContextCompat.getColor(this, R.color.surface_light))
                }
                binding.cardMapHud.backgroundTintList = null
            }
        } else {
            val roadLimit = state.roadSpeedLimit
            binding.tvAlertLimit.text = (roadLimit ?: 60).toString()
            binding.tvAlertBadge.text = AppStrings.safeBadge(lang)
            binding.tvAlertBadge.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
            binding.tvAlertTitle.text = AppStrings.noCameraTitle(lang)
            binding.tvAlertDistance.text = if (roadLimit != null) {
                AppStrings.roadSpeedTag(lang, roadLimit)
            } else {
                AppStrings.noCameraSubtitle(lang)
            }
            binding.tvAlertDistance.setTextColor(secondaryTextColor)
            binding.pbAlertDistance.visibility = View.GONE
            binding.tvSpeedKmh.setTextColor(primaryTextColor)
            if (isNight) {
                binding.cardAlert.setBackgroundResource(R.drawable.bg_card_dark)
            } else {
                binding.cardAlert.setBackgroundColor(ContextCompat.getColor(this, R.color.surface_light))
            }
            binding.cardMapHud.backgroundTintList = null
        }

        binding.tvTripDistance.text = String.format(Locale.US, "%.1f km", state.tripDistanceMeters / 1000.0)
        binding.tvTripMaxSpeed.text = AppStrings.tripMaxLabel(lang, state.maxSpeedKmh)
        binding.tvTripAvgSpeed.text = AppStrings.tripAvgLabel(lang, state.avgSpeedKmh)
        binding.tvTripCameras.text = AppStrings.tripCamLabel(lang, state.camerasAlertedCount)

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

        binding.tvMapHudSpeed.text = state.speedKmh.toString()
        if (alert != null) {
            binding.tvMapHudLimit.visibility = View.VISIBLE
            binding.tvMapHudLimit.text = alert.effectiveSpeedLimit.toString()
            val hudColor = ContextCompat.getColor(
                this,
                if (alert.isOverspeed) R.color.accent_red else R.color.accent_amber
            )
            binding.tvMapHudSpeed.setTextColor(hudColor)
            binding.tvMapZoomHint.text = when {
                alert.avgZoneSpeedKmh > 0 -> "O'rt: ${alert.avgZoneSpeedKmh} km/h • ${alert.camera.type.shortBadge}"
                alert.isRearPostPass -> "Orqadan +${alert.distanceMeters} m • ${alert.camera.type.shortBadge}"
                else -> "${alert.distanceMeters} m • ${alert.camera.type.shortBadge}"
            }
            binding.tvMapZoomHint.setTextColor(hudColor)
        } else {
            val roadLimit = state.roadSpeedLimit
            if (roadLimit != null) {
                binding.tvMapHudLimit.visibility = View.VISIBLE
                binding.tvMapHudLimit.text = roadLimit.toString()
                binding.tvMapZoomHint.text = AppStrings.roadSpeedTag(lang, roadLimit)
            } else {
                binding.tvMapHudLimit.visibility = View.GONE
                binding.tvMapZoomHint.text = AppStrings.mapZoomHint(lang, total)
            }
            binding.tvMapHudSpeed.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
            binding.tvMapZoomHint.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
        }

        if (state.hasGpsFix) {
            updateUserCursorOnMap(state.latitude, state.longitude, state.bearing)
            if (binding.viewMap.visibility == View.VISIBLE) {
                val map = mapLibreMap
                if (map != null) {
                    val nowMs = System.currentTimeMillis()
                    if (!lastMapCenterInitialized) {
                        lastMapCenterInitialized = true
                        map.animateCamera(
                            CameraUpdateFactory.newCameraPosition(
                                CameraPosition.Builder()
                                    .target(LatLng(state.latitude, state.longitude))
                                    .zoom(15.0)
                                    .tilt(if (settings.mapTilt3d) 42.0 else 0.0)
                                    .build()
                            ),
                            450
                        )
                    } else if (!manualPanPaused && nowMs - lastCameraMoveMs >= 750L) {
                        lastCameraMoveMs = nowMs
                        val cur = map.cameraPosition
                        val targetBearing = if (settings.autoRotateMap && state.hasBearing && state.speedKmh >= 6) {
                            state.bearing.toDouble()
                        } else {
                            cur.bearing
                        }
                        map.animateCamera(
                            CameraUpdateFactory.newCameraPosition(
                                CameraPosition.Builder(cur)
                                    .target(LatLng(state.latitude, state.longitude))
                                    .bearing(targetBearing)
                                    .tilt(if (!settings.autoRotateMap) cur.tilt else if (settings.mapTilt3d) 42.0 else 0.0)
                                    .build()
                            ),
                            650
                        )
                    }
                }
            }
        }
    }

    /** Shares the database as a file: it is too large to fit into an Intent extra. */
    private fun shareCameraDatabase() {
        lifecycleScope.launch {
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(cacheDir, "export").apply { mkdirs() }
                    val file = File(dir, "uz_antiradar_cameras.json")
                    file.writeText(repository.exportJsonString())
                    FileProvider.getUriForFile(this@MainActivity, "$packageName.files", file)
                }.getOrNull()
            }
            if (uri == null) {
                Toast.makeText(this@MainActivity, "Eksport qilib bo'lmadi", Toast.LENGTH_LONG).show()
                return@launch
            }
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_SUBJECT, "UZ Antiradar kameralari")
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri("cameras", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(sendIntent, "Bazani ulashish"))
        }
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
        binding.tvRepDistance.setTextColor(textPrim)
        binding.tvRepDetails.setTextColor(textSec)
        binding.tvRepDailyTitle.setTextColor(textPrim)
        binding.tvRepDailyList.setTextColor(textSec)
        binding.tvRepChartTitle.setTextColor(textPrim)
        binding.tvAiTitle.setTextColor(textPrim)
        binding.tvAiResponse.setTextColor(textSec)

        val cards = listOf(
            binding.cardSpeedometer,
            binding.cardAlert,
            binding.cardTripStats,
            binding.cardSettings,
            binding.cardCameraSearch,
            binding.cardReportSummary,
            binding.cardReportChart,
            binding.cardReportDaily,
            binding.cardTelegram,
            binding.cardAi
        )
        cards.forEach { card ->
            if (isNight) card.setBackgroundResource(R.drawable.bg_card_dark) else card.setBackgroundColor(surface)
        }

        binding.etSearchCamera.setTextColor(textPrim)
        binding.etSearchCamera.setHintTextColor(textSec)
        binding.btnClearCameraSearch.setTextColor(textSec)
        binding.etAiQuestion.setBackgroundColor(elevated)
        binding.etAiQuestion.setTextColor(textPrim)
        binding.etAiQuestion.setHintTextColor(textSec)

        binding.btnToggleOverlay.backgroundTintList = ColorStateList.valueOf(elevated)
        binding.btnToggleOverlay.setTextColor(textPrim)
        binding.btnHudMirror.backgroundTintList = ColorStateList.valueOf(elevated)
        binding.btnHudMirror.setTextColor(textPrim)
        binding.btnAppLang.setTextColor(textPrim)
        binding.btnThemeMode.setTextColor(textPrim)
        binding.btnSoundMode.setTextColor(textPrim)

        val settingBtns = listOf(
            binding.btnDistanceSetting,
            binding.btnToleranceSetting,
            binding.btnHighwayModeSetting,
            binding.btnAudioFocusSetting,
            binding.btnKeepScreenSetting,
            binding.btnAutoStartSetting,
            binding.btnAutoStopSetting,
            binding.btnQuietCitySetting,
            binding.btnMuteCallSetting,
            binding.btnFlashOverspeedSetting,
            binding.btnVehicleProfileSetting,
            binding.btnPermissionWizardSetting,
            binding.btnSafetyRemindersSetting,
            binding.btnAutoBluetoothSetting,
            binding.btnAppLangSetting,
            binding.btnVoiceLangSetting,
            binding.btnConfigTelegram
        )
        settingBtns.forEach { it.setTextColor(textPrim) }
        updateRadarProfileButtons()

        window.statusBarColor = bg
        window.navigationBarColor = surface
        val insetsCtrl = WindowInsetsControllerCompat(window, window.decorView)
        insetsCtrl.isAppearanceLightStatusBars = !isNight
        insetsCtrl.isAppearanceLightNavigationBars = !isNight

        cameraAdapter.setNightMode(isNight)
        mapLibreMap?.let { loadMapStyleForTheme(it) }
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
        binding.bottomNav.menu.findItem(R.id.nav_reports).title = AppStrings.tabReports(lang)
        binding.bottomNav.menu.findItem(R.id.nav_cameras).title = AppStrings.tabCameras(lang)
        binding.btnAddCameraHere.text = AppStrings.btnAddCamera(lang)
        binding.tvRadarHint.text = AppStrings.hintRadar(lang)
        binding.tvSettingsTitle.text = if (settingsExpanded) {
            "${AppStrings.settingsTitle(lang)} ▾"
        } else {
            "${AppStrings.settingsTitle(lang)} ▸"
        }
        binding.etSearchCamera.hint = AppStrings.searchHint(lang)
        binding.btnHudMirror.text = AppStrings.btnHudMirror(lang, settings.hudMirrorMode)
        binding.btnSearchPlace.text = AppStrings.searchPlaceHint(lang)
        binding.btnHomePlace.text = AppStrings.homeLabel(lang)
        binding.btnWorkPlace.text = AppStrings.workLabel(lang)
        binding.btnSaveOffline.text = AppStrings.offlineSaveLabel(lang)
        binding.btnMapQuickAdd.text = AppStrings.btnMapQuickAddLabel(lang)
        binding.btnProfileCity.text = AppStrings.profileCityLabel(lang)
        binding.btnProfileHighway.text = AppStrings.profileHighwayLabel(lang)
        binding.btnProfileQuiet.text = AppStrings.profileQuietLabel(lang)
        binding.btnPeriodDaily.text = AppStrings.periodDailyLabel(lang)
        binding.btnPeriodWeekly.text = AppStrings.periodWeeklyLabel(lang)
        binding.btnPeriodMonthly.text = AppStrings.periodMonthlyLabel(lang)
        binding.btnPeriodCustom.text = AppStrings.periodCustomLabel(lang)
        binding.tvRepChartTitle.text = AppStrings.chartTitleLabel(lang)
        binding.btnSaveReportPng.text = AppStrings.savePngLabel(lang)
        binding.tvRepDailyTitle.text = AppStrings.dailyTitleLabel(lang)
        binding.btnSendTelegram.text = AppStrings.sendTelegramLabel(lang)
        binding.btnConfigTelegram.text = AppStrings.configBtnLabel(lang)
        updateSoundButtonLabel()
        updateRotateButtonLabel()
        updateTilt3dButtonLabel()
        updateSettingsButtons()
        refreshPermissionBanner()
        binding.tvMapZoomHint.text = AppStrings.mapZoomHint(lang, repository.cameras.value.size)
        cameraAdapter.setAppLanguage(lang)
        submitFilteredCameras(repository.cameras.value)
        renderRadarUi(RadarStateHolder.state.value)
        renderNavigationUi(ActiveRouteHolder.state.value)
        mapLibreMap?.style?.let { applyMapLanguageAndHouseNumbers(it) }
    }

    private fun confirmDeleteCamera(cam: RadarCamera) {
        val lang = settings.appLanguage
        AlertDialog.Builder(this)
            .setTitle("${AppStrings.deleteBtnLabel(lang)}?")
            .setMessage("${cam.name} (${cam.speedLimit} km/h)")
            .setPositiveButton(AppStrings.dialogYes(lang)) { _, _ -> repository.deleteCamera(cam.id) }
            .setNegativeButton(AppStrings.dialogCancel(lang), null)
            .show()
    }

    private fun showCameraDetailsDialog(cam: RadarCamera) {
        val lang = settings.appLanguage
        val label = AppStrings.cameraLabel(cam.type, lang)
        val brgTxt = if (cam.bearing >= 0) "${cam.bearing.toInt()}°" else "360°"
        AlertDialog.Builder(this)
            .setTitle("${cam.speedLimit} km/h • $label")
            .setMessage(
                "${cam.name}\n${String.format(Locale.US, "%.5f, %.5f", cam.lat, cam.lon)}\n" +
                    "$brgTxt • ${cam.source}"
            )
            .setPositiveButton(AppStrings.navigateBtnLabel(lang)) { _, _ ->
                startNavigationTo(PlaceResult(cam.name, label, cam.lat, cam.lon))
            }
            .setNeutralButton(AppStrings.deleteBtnLabel(lang)) { _, _ -> confirmDeleteCamera(cam) }
            .setNegativeButton(AppStrings.dialogClose(lang), null)
            .show()
    }

    private fun showAddCameraDialog(lat: Double, lon: Double, bearing: Double) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }

        val speeds = arrayOf("20", "30", "40", "50", "60", "70", "80", "90", "100", "110", "120")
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

        val beams = arrayOf(
            BeamDirection.FRONT to AppStrings.beamFrontLabel(lang),
            BeamDirection.BOTH to AppStrings.beamBothLabel(lang),
            BeamDirection.REAR to AppStrings.beamRearLabel(lang)
        )
        val beamSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                beams.map { it.second }
            )
        }

        val region = GeoUtils.detectRegionName(lat, lon, lang.code)
        val nameInput = EditText(this).apply {
            hint = region
        }

        container.addView(speedSpinner)
        container.addView(typeSpinner)
        container.addView(beamSpinner)
        container.addView(nameInput)

        AlertDialog.Builder(this)
            .setTitle(AppStrings.addCameraTitle(lang, region))
            .setMessage(String.format(Locale.US, "%.5f, %.5f", lat, lon))
            .setView(container)
            .setPositiveButton(AppStrings.dialogSave(lang)) { _, _ ->
                val speedVal = speeds[speedSpinner.selectedItemPosition].toInt()
                val typeVal = types[typeSpinner.selectedItemPosition]
                val beamVal = beams[beamSpinner.selectedItemPosition].first
                val customName = nameInput.text.toString().trim()
                repository.addCamera(
                    lat = lat,
                    lon = lon,
                    speedLimit = speedVal,
                    bearing = bearing,
                    type = typeVal,
                    name = customName.ifBlank { "$region • ${AppStrings.cameraLabel(typeVal, lang)}" },
                    beamDirection = beamVal
                )
            }
            .setNegativeButton(AppStrings.dialogCancel(lang), null)
            .show()
    }

    private fun cameraColorHex(type: CameraType): String = when (type) {
        CameraType.SPEED -> "#F85149"
        CameraType.RED_LIGHT, CameraType.LANE_CAM, CameraType.NO_STOP -> "#D29922"
        CameraType.SCHOOL_ZONE -> "#2EA043"
        CameraType.MOBILE_ZONE, CameraType.AVERAGE_ZONE -> "#1F6FEB"
        CameraType.POLICE_POST -> "#7C3AED"
        CameraType.DUMMY_RADAR -> "#6B7280"
        CameraType.SPEED_BUMP -> "#F59E0B"
        CameraType.PEDESTRIAN_CROSS -> "#06B6D4"
        CameraType.RAILWAY_CROSS -> "#EC4899"
        CameraType.DANGER_TURN -> "#EA580C"
    }

    private fun createCameraMarkerBitmap(speedLimit: Int, type: CameraType, isUser: Boolean): Bitmap {
        val size = 56
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cx = size / 2f
        val cy = size / 2f

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(cameraColorHex(type))
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0D1117")
            textSize = 20f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }

        canvas.drawCircle(cx, cy, cx - 5f, fillPaint)
        canvas.drawCircle(cx, cy, cx - 5f, borderPaint)
        val yPos = cy - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(speedLimit.toString(), cx, yPos, textPaint)

        if (isUser) {
            val userBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#1F6FEB")
                style = Paint.Style.FILL
            }
            canvas.drawCircle(size - 10f, 10f, 7f, userBadgePaint)
        }
        return bmp
    }

    private fun createUserCursorBitmap(): Bitmap {
        val size = 96
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cx = size / 2f
        val cy = size / 2f

        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#441F6FEB")
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, cy, 42f, glowPaint)

        val arrowPath = Path().apply {
            moveTo(cx, 12f)
            lineTo(size - 20f, size - 18f)
            lineTo(cx, size - 32f)
            lineTo(20f, size - 18f)
            close()
        }
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#66000000")
            style = Paint.Style.FILL
        }
        canvas.save()
        canvas.translate(0f, 4f)
        canvas.drawPath(arrowPath, shadowPaint)
        canvas.restore()

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F5B82E")
            style = Paint.Style.FILL
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 5f
            strokeJoin = Paint.Join.ROUND
        }
        canvas.drawPath(arrowPath, fillPaint)
        canvas.drawPath(arrowPath, strokePaint)
        return bmp
    }

    private fun createDestFlagBitmap(): Bitmap {
        val size = 104
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val poleX = size * 0.34f
        val topY = 12f
        val bottomY = size - 8f

        // Ground shadow ring (grab target hint)
        val targetRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#55EF4444")
            style = Paint.Style.FILL
        }
        canvas.drawCircle(poleX, bottomY - 4f, 16f, targetRing)

        // Flagpole
        val polePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            strokeWidth = 6f
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(poleX, topY, poleX, bottomY - 4f, polePaint)
        val poleInner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1F2937")
            strokeWidth = 3f
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(poleX, topY + 1f, poleX, bottomY - 4f, poleInner)

        // Waving red pennant flag
        val flagPath = Path().apply {
            moveTo(poleX + 2f, topY + 2f)
            lineTo(size - 12f, topY + 20f)
            lineTo(poleX + 2f, topY + 42f)
            close()
        }
        val flagFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#EF4444")
            style = Paint.Style.FILL
        }
        val flagStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 3.5f
            strokeJoin = Paint.Join.ROUND
        }
        canvas.drawPath(flagPath, flagFill)
        canvas.drawPath(flagPath, flagStroke)
        return bmp
    }

    private fun updateSoundButtonLabel() {
        binding.btnSoundMode.text = AppStrings.soundModeLabel(settings.appLanguage, settings.soundMode)
        binding.btnMapMute.text = if (settings.soundMode == SoundMode.MUTE) "🔇" else "🔊"
    }

    private fun updateRadarProfileButtons() {
        val isNight = settings.isNightEffective()
        val textPrim = ContextCompat.getColor(
            this,
            if (isNight) R.color.text_primary else R.color.text_primary_light
        )
        val activeBg = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.accent_blue))
        val clearBg = ColorStateList.valueOf(Color.TRANSPARENT)
        val activeIdx = when {
            settings.quietCityMode -> 2
            settings.alertDistanceMeters >= 750 -> 1
            else -> 0
        }
        listOf(binding.btnProfileCity, binding.btnProfileHighway, binding.btnProfileQuiet)
            .forEachIndexed { idx, btn ->
                val on = idx == activeIdx
                btn.backgroundTintList = if (on) activeBg else clearBg
                btn.setTextColor(if (on) Color.WHITE else textPrim)
            }
    }

    private fun updateRotateButtonLabel() {
        binding.btnToggleRotate.text = AppStrings.autoRotateBtn(settings.appLanguage, settings.autoRotateMap)
    }

    private fun updateTilt3dButtonLabel() {
        binding.btnMapTilt3d.text = if (settings.mapTilt3d) "3D: ON" else "3D: OFF"
    }

    private fun updateSettingsButtons() {
        val lang = settings.appLanguage
        binding.btnDistanceSetting.text = AppStrings.distanceSetting(lang, settings.alertDistanceMeters)
        binding.btnToleranceSetting.text = AppStrings.toleranceSetting(lang, settings.speedToleranceKmh)
        binding.btnHighwayModeSetting.text = AppStrings.highwaySetting(lang, settings.highwayModeAuto)
        binding.btnAudioFocusSetting.text = AppStrings.audioFocusSetting(lang, settings.audioFocusEnabled)
        binding.btnKeepScreenSetting.text = AppStrings.keepScreenSetting(lang, settings.keepScreenOn)
        binding.btnAutoStartSetting.text = AppStrings.autoStartSetting(lang, settings.autoStartOnPower)
        binding.btnAutoStopSetting.text = AppStrings.autoStopSetting(lang, settings.autoStopOnPower)
        binding.btnQuietCitySetting.text = AppStrings.quietCitySetting(lang, settings.quietCityMode)
        binding.btnMuteCallSetting.text = AppStrings.muteCallSetting(lang, settings.muteDuringCall)
        binding.btnFlashOverspeedSetting.text = AppStrings.flashOverspeedSetting(lang, settings.flashOnOverspeed)
        binding.btnVehicleProfileSetting.text = AppStrings.vehicleProfileSetting(lang, settings.truckMode)
        binding.btnPermissionWizardSetting.text = AppStrings.permissionWizardSetting(lang)
        binding.btnSafetyRemindersSetting.text = AppStrings.safetyRemindersSetting(lang, settings.safetyRemindersEnabled)
        binding.btnAutoBluetoothSetting.text = AppStrings.autoBluetoothSetting(lang, settings.autoStartOnBluetooth)
        binding.btnTelegramSetting.text = AppStrings.telegramSetting(
            lang,
            settings.telegramBotToken.isNotBlank() && settings.telegramChatId.isNotBlank()
        )
        binding.btnGeminiSetting.text = AppStrings.geminiSetting(lang, settings.geminiApiKey.isNotBlank())
        binding.btnExportCameras.text = AppStrings.exportJson(lang)
        binding.btnUpdateOta.text = AppStrings.updateOta(lang, loading = false)
        binding.btnResetCameras.text = AppStrings.resetDb(lang)
        binding.btnAppLangSetting.text = AppStrings.appLangDisplay(lang)
        binding.btnVoiceLangSetting.text = AppStrings.voiceLangDisplay(settings.voiceLanguage, lang)
    }

    private fun renderNavigationUi(nav: ActiveNavState) {
        val route = nav.route
        val style = mapLibreMap?.style
        if (route == null) {
            binding.cardNavBanner.visibility = View.GONE
            binding.altRoutesBar.visibility = View.GONE
            if (lastRenderedRouteRef != null) {
                lastRenderedRouteRef = null
                style?.getSourceAs<GeoJsonSource>(SRC_ROUTE)?.setGeoJson(
                    FeatureCollection.fromFeatures(emptyArray())
                )
                style?.getSourceAs<GeoJsonSource>(SRC_ROUTE_ALT)?.setGeoJson(
                    FeatureCollection.fromFeatures(emptyArray())
                )
                updateDestFlagOnMap(null, null)
            }
            return
        }

        if (currentAltRoutes.isNotEmpty() && currentAltRoutes.none { it === route }) {
            currentAltRoutes = emptyList()
            selectedAltRouteIdx = 0
        }

        binding.cardNavBanner.visibility = View.VISIBLE
        binding.btnNavTravelMode.text = route.travelMode.emoji
        val lang = settings.appLanguage
        val step = route.steps.getOrNull(nav.currentStepIndex)
        if (step != null) {
            binding.tvNavArrow.text = AppStrings.turnArrow(step.maneuverType, step.modifier)
            binding.tvNavInstruction.text = AppStrings.maneuverAction(step.maneuverType, step.modifier, lang.code)
            binding.tvNavRoad.text = "${step.roadName.ifBlank { route.destinationName }} • ${AppStrings.flagDragHint(lang)}"
        } else {
            binding.tvNavArrow.text = "⬆"
            binding.tvNavInstruction.text = route.destinationName
            binding.tvNavRoad.text = AppStrings.flagDragHint(lang)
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
        binding.tvNavEta.text = "${route.travelMode.emoji} $remKm • ${nav.remainingMinutes} $minUnit • 📷 ${route.camerasOnRouteCount}"

        if (lastRenderedRouteRef !== route && style != null) {
            lastRenderedRouteRef = route
            val pts = route.points.map { Point.fromLngLat(it.longitude, it.latitude) }
            val line = LineString.fromLngLats(pts)
            val routeColor = when (route.travelMode) {
                TravelMode.WALKING -> Color.parseColor("#2EA043")
                TravelMode.TRANSIT -> Color.parseColor("#A855F7")
                TravelMode.DRIVING -> Color.parseColor("#1F6FEB")
            }
            (style.getLayer(LAYER_ROUTE) as? LineLayer)?.setProperties(
                PropertyFactory.lineColor(routeColor)
            )
            style.getSourceAs<GeoJsonSource>(SRC_ROUTE)?.setGeoJson(
                FeatureCollection.fromFeature(Feature.fromGeometry(line))
            )
            val altFeatures = currentAltRoutes.mapIndexedNotNull { idx, alt ->
                if (idx == selectedAltRouteIdx) null
                else Feature.fromGeometry(LineString.fromLngLats(alt.points.map { Point.fromLngLat(it.longitude, it.latitude) }))
            }
            style.getSourceAs<GeoJsonSource>(SRC_ROUTE_ALT)?.setGeoJson(
                FeatureCollection.fromFeatures(altFeatures)
            )
            updateDestFlagOnMap(route.destLat, route.destLon)
        }
        renderAltRoutesBar(lang)
    }

    private fun renderAltRoutesBar(lang: AppLanguage) {
        if (currentAltRoutes.size <= 1) {
            binding.altRoutesBar.visibility = View.GONE
            return
        }
        binding.altRoutesBar.visibility = View.VISIBLE
        val btns = listOf(binding.btnAltRoute0, binding.btnAltRoute1, binding.btnAltRoute2)
        val activeBg = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.accent_blue))
        val inactiveBg = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.surface_dark))
        btns.forEachIndexed { idx, btn ->
            val alt = currentAltRoutes.getOrNull(idx)
            if (alt == null) {
                btn.visibility = View.GONE
            } else {
                btn.visibility = View.VISIBLE
                val mins = (alt.totalDurationSeconds / 60.0).toInt().coerceAtLeast(1)
                btn.text = AppStrings.altRouteChip(idx, mins, alt.camerasOnRouteCount, lang)
                btn.backgroundTintList = if (idx == selectedAltRouteIdx) activeBg else inactiveBg
            }
        }
    }

    private fun selectAlternativeRoute(idx: Int) {
        val route = currentAltRoutes.getOrNull(idx) ?: return
        selectedAltRouteIdx = idx
        lastRenderedRouteRef = null
        val state = RadarStateHolder.state.value
        // Without a fix start from the last known position (the cursor), not from where the map was dragged
        val fromLat = if (state.hasGpsFix) state.latitude else lastUserLat
        val fromLon = if (state.hasGpsFix) state.longitude else lastUserLon
        val progress = RouteEngine.evaluateProgress(route, 0, fromLat, fromLon)
        ActiveRouteHolder.update { progress }
    }

    private fun showMapPointActionDialog(point: LatLon) {
        val actions = arrayOf(
            "🚗 Avtomobilda marshrut tuzish",
            "🚶 Piyoda marshrut tuzish",
            "🚌 Transportda marshrut tuzish",
            "📷 Shu yerga kamera qo'shish",
            "🏠 Uy sifatida saqlash",
            "💼 Ish sifatida saqlash"
        )
        val reg = GeoUtils.detectRegionName(point.latitude, point.longitude, settings.appLanguage.code)
        AlertDialog.Builder(this)
            .setTitle("$reg (${String.format(Locale.US, "%.5f, %.5f", point.latitude, point.longitude)})")
            .setItems(actions) { _, which ->
                val place = PlaceResult(
                    name = "Tanlangan nuqta ($reg)",
                    subtitle = String.format(Locale.US, "%.5f, %.5f", point.latitude, point.longitude),
                    lat = point.latitude,
                    lon = point.longitude
                )
                when (which) {
                    0 -> {
                        selectedTravelMode = TravelMode.DRIVING
                        startNavigationTo(place, TravelMode.DRIVING)
                    }
                    1 -> {
                        selectedTravelMode = TravelMode.WALKING
                        startNavigationTo(place, TravelMode.WALKING)
                    }
                    2 -> {
                        selectedTravelMode = TravelMode.TRANSIT
                        startNavigationTo(place, TravelMode.TRANSIT)
                    }
                    3 -> showAddCameraDialog(point.latitude, point.longitude, -1.0)
                    4 -> {
                        savedPlaces.setHome(place.copy(name = AppStrings.homeLabel(settings.appLanguage)))
                        Toast.makeText(this, "Uy manzili saqlandi", Toast.LENGTH_SHORT).show()
                    }
                    5 -> {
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
            setPadding(36, 16, 36, 8)
        }

        val stateNow = RadarStateHolder.state.value
        val mapTarget = mapLibreMap?.cameraPosition?.target
        val refLat = if (stateNow.hasGpsFix) stateNow.latitude else (mapTarget?.latitude ?: NUKUS_LAT)
        val refLon = if (stateNow.hasGpsFix) stateNow.longitude else (mapTarget?.longitude ?: NUKUS_LON)
        val autoRegion = GeoUtils.detectRegionName(refLat, refLon, settings.appLanguage.code)

        val regionInfoTv = TextView(this).apply {
            text = "📍 Avto-hudud (GPS): $autoRegion"
            textSize = 12f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_blue))
            setPadding(4, 0, 4, 8)
        }

        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = if (assignMode == null) View.VISIBLE else View.GONE
            setPadding(0, 0, 0, 8)
        }
        val modeButtons = TravelMode.entries.map { mode ->
            com.google.android.material.button.MaterialButton(
                this,
                null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle
            ).apply {
                text = "${mode.emoji} ${mode.label(settings.appLanguage.code)}"
                textSize = 11f
                maxLines = 1
                setPadding(6, 0, 6, 0)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = 4
                }
            } to mode
        }
        fun refreshModeButtons() {
            val activeBg = ColorStateList.valueOf(ContextCompat.getColor(this@MainActivity, R.color.accent_blue))
            val clearBg = ColorStateList.valueOf(Color.TRANSPARENT)
            modeButtons.forEach { (btn, m) ->
                btn.backgroundTintList = if (selectedTravelMode == m) activeBg else clearBg
            }
        }
        modeButtons.forEach { (btn, m) ->
            btn.setOnClickListener {
                selectedTravelMode = m
                refreshModeButtons()
            }
            modeRow.addView(btn)
        }
        refreshModeButtons()

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val queryInput = EditText(this).apply {
            hint = when (assignMode) {
                "HOME" -> "Uy manzilini qidiring ($autoRegion)"
                "WORK" -> "Ish manzilini qidiring ($autoRegion)"
                else -> "Manzil (masalan: Aeroport, Orayliq bazar)"
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val clearInputBtn = TextView(this).apply {
            text = "✕"
            textSize = 18f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_red))
            setPadding(20, 12, 16, 12)
        }
        inputRow.addView(queryInput)
        inputRow.addView(clearInputBtn)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val searchBtn = com.google.android.material.button.MaterialButton(this).apply {
            text = "Qidirish"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f).apply {
                marginEnd = 8
            }
        }
        val clearHistoryBtn = com.google.android.material.button.MaterialButton(
            this,
            null,
            com.google.android.material.R.attr.materialButtonOutlinedStyle
        ).apply {
            text = "✕ Tarixni tozalash"
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        btnRow.addView(searchBtn)
        btnRow.addView(clearHistoryBtn)

        val listView = android.widget.ListView(this)
        val listHeightPx = (240f * resources.displayMetrics.density).toInt()
        container.addView(regionInfoTv)
        container.addView(modeRow)
        container.addView(inputRow)
        container.addView(btnRow)
        container.addView(
            listView,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, listHeightPx)
        )

        data class SearchRow(val place: PlaceResult, val tag: String)
        val rows = mutableListOf<SearchRow>()
        lateinit var rowAdapter: BaseAdapter

        fun reloadSavedRows() {
            rows.clear()
            savedPlaces.getHome()?.let { rows.add(SearchRow(it, "HOME")) }
            savedPlaces.getWork()?.let { rows.add(SearchRow(it, "WORK")) }
            savedPlaces.getRecents().forEach { rows.add(SearchRow(it, "RECENT")) }
            rowAdapter.notifyDataSetChanged()
        }

        rowAdapter = object : BaseAdapter() {
            override fun getCount(): Int = rows.size
            override fun getItem(position: Int): Any = rows[position]
            override fun getItemId(position: Int): Long = position.toLong()

            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = convertView ?: LayoutInflater.from(this@MainActivity)
                    .inflate(R.layout.item_place_result, parent, false)
                val item = rows[position]
                val tvTitle = view.findViewById<TextView>(R.id.tvPlaceTitle)
                val tvSub = view.findViewById<TextView>(R.id.tvPlaceSubtitle)
                val btnRemove = view.findViewById<TextView>(R.id.btnPlaceRemove)

                val prefix = when (item.tag) {
                    "HOME" -> "🏠 "
                    "WORK" -> "💼 "
                    "RECENT" -> "🕒 "
                    else -> "📍 "
                }
                tvTitle.text = "$prefix${item.place.name}"

                val distM = GeoUtils.distanceMeters(refLat, refLon, item.place.lat, item.place.lon)
                val distLabel = if (distM >= 1000.0) {
                    String.format(Locale.US, "%.1f km", distM / 1000.0)
                } else {
                    "${distM.toInt()} m"
                }
                tvSub.text = "$distLabel • ${item.place.subtitle}"

                if (item.tag == "HOME" || item.tag == "WORK" || item.tag == "RECENT") {
                    btnRemove.visibility = View.VISIBLE
                    btnRemove.setOnClickListener {
                        when (item.tag) {
                            "HOME" -> savedPlaces.clearHome()
                            "WORK" -> savedPlaces.clearWork()
                            "RECENT" -> savedPlaces.removeRecent(item.place)
                        }
                        reloadSavedRows()
                    }
                } else {
                    btnRemove.visibility = View.GONE
                    btnRemove.setOnClickListener(null)
                }
                return view
            }
        }
        listView.adapter = rowAdapter
        reloadSavedRows()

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

        var searchJob: Job? = null
        val autoHandler = Handler(Looper.getMainLooper())
        var autoRunnable: Runnable? = null

        fun runPlaceSearch(q: String, showEmptyToast: Boolean) {
            searchJob?.cancel()
            searchBtn.isEnabled = false
            searchBtn.text = "..."
            searchJob = lifecycleScope.launch {
                val res = RouteEngine.searchPlaces(q, refLat, refLon, useNominatim = showEmptyToast)
                searchBtn.isEnabled = true
                searchBtn.text = "Qidirish"
                res.onSuccess { list ->
                    if (list.isEmpty()) {
                        if (showEmptyToast) {
                            Toast.makeText(this@MainActivity, "Joy topilmadi", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        rows.clear()
                        list.forEach { rows.add(SearchRow(it, "RESULT")) }
                        rowAdapter.notifyDataSetChanged()
                    }
                }.onFailure { err ->
                    if (showEmptyToast) {
                        Toast.makeText(this@MainActivity, "Internet xatosi: ${err.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        clearInputBtn.setOnClickListener {
            queryInput.setText("")
            reloadSavedRows()
        }

        clearHistoryBtn.setOnClickListener {
            savedPlaces.clearRecents()
            reloadSavedRows()
            Toast.makeText(this, "Qidiruv tarixi tozalandi", Toast.LENGTH_SHORT).show()
        }

        queryInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                autoRunnable?.let { autoHandler.removeCallbacks(it) }
                val q = s?.toString()?.trim().orEmpty()
                if (q.isEmpty()) {
                    searchJob?.cancel()
                    searchBtn.isEnabled = true
                    searchBtn.text = "Qidirish"
                    reloadSavedRows()
                } else if (q.length >= 2) {
                    val task = Runnable { runPlaceSearch(q, showEmptyToast = false) }
                    autoRunnable = task
                    autoHandler.postDelayed(task, 420L)
                }
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        searchBtn.setOnClickListener {
            val q = queryInput.text.toString().trim()
            if (q.isNotEmpty()) {
                autoRunnable?.let { autoHandler.removeCallbacks(it) }
                runPlaceSearch(q, showEmptyToast = true)
            }
        }

        listView.setOnItemClickListener { _, _, pos, _ ->
            val picked = rows.getOrNull(pos)?.place ?: return@setOnItemClickListener
            when (assignMode) {
                "HOME" -> {
                    savedPlaces.setHome(picked)
                    Toast.makeText(this, "Uy saqlandi: ${picked.name}", Toast.LENGTH_SHORT).show()
                }
                "WORK" -> {
                    savedPlaces.setWork(picked)
                    Toast.makeText(this, "Ish saqlandi: ${picked.name}", Toast.LENGTH_SHORT).show()
                }
                else -> startNavigationTo(picked, selectedTravelMode)
            }
            dialog.dismiss()
        }

        dialog.setOnDismissListener {
            autoRunnable?.let { autoHandler.removeCallbacks(it) }
            searchJob?.cancel()
        }

        dialog.show()
    }

    private fun startNavigationTo(
        place: PlaceResult,
        travelMode: TravelMode = selectedTravelMode,
        recenterCamera: Boolean = true
    ) {
        selectedTravelMode = travelMode
        savedPlaces.addRecent(place)
        val state = RadarStateHolder.state.value
        // Without a fix start from the last known position (the cursor), not from where the map was dragged
        val fromLat = if (state.hasGpsFix) state.latitude else lastUserLat
        val fromLon = if (state.hasGpsFix) state.longitude else lastUserLon

        Toast.makeText(
            this,
            "${travelMode.emoji} ${travelMode.label(settings.appLanguage.code)} marshruti tuzilmoqda...",
            Toast.LENGTH_SHORT
        ).show()
        lifecycleScope.launch {
            val res = RouteEngine.fetchRouteAlternatives(
                fromLat = fromLat,
                fromLon = fromLon,
                toLat = place.lat,
                toLon = place.lon,
                destName = place.name,
                cameras = repository.cameras.value,
                travelMode = travelMode
            )
            res.onSuccess { routes ->
                currentAltRoutes = routes
                selectedAltRouteIdx = 0
                val primary = routes.first()
                lastRenderedRouteRef = null
                val progress = RouteEngine.evaluateProgress(primary, 0, fromLat, fromLon)
                ActiveRouteHolder.update { progress }
                binding.bottomNav.selectedItemId = R.id.nav_map
                if (recenterCamera) {
                    manualPanPaused = false
                    mapLibreMap?.animateCamera(
                        CameraUpdateFactory.newCameraPosition(
                            CameraPosition.Builder()
                                .target(LatLng(fromLat, fromLon))
                                .zoom(15.0)
                                .tilt(if (settings.mapTilt3d) 42.0 else 0.0)
                                .build()
                        ),
                        500
                    )
                }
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
        if (isDownloadingOffline) return
        val map = mapLibreMap
        val styleUrl = map?.style?.uri
        val bounds = runCatching { map?.projection?.visibleRegion?.latLngBounds }.getOrNull()
        if (map == null || styleUrl.isNullOrBlank() || bounds == null) {
            Toast.makeText(this, "Avval xarita yuklanishini kuting", Toast.LENGTH_SHORT).show()
            return
        }
        val span = maxOf(bounds.latitudeSpan, bounds.longitudeSpan)
        if (span > 1.2) {
            Toast.makeText(this, "Hudud juda katta, biroz yaqinlashtiring", Toast.LENGTH_LONG).show()
            return
        }

        isDownloadingOffline = true
        binding.btnSaveOffline.isEnabled = false
        binding.btnSaveOffline.text = "0%"

        runCatching {
            val offlineManager = OfflineManager.getInstance(this)
            val definition = OfflineTilePyramidRegionDefinition(
                styleUrl,
                bounds,
                10.0,
                14.0,
                resources.displayMetrics.density
            )
            val regionName = GeoUtils.detectRegionName(bounds.center.latitude, bounds.center.longitude)
            val metadata = "UZAntiradar_$regionName".toByteArray(Charsets.UTF_8)

            offlineManager.createOfflineRegion(
                definition,
                metadata,
                object : OfflineManager.CreateOfflineRegionCallback {
                    override fun onCreate(offlineRegion: OfflineRegion) {
                        offlineRegion.setObserver(object : OfflineRegion.OfflineRegionObserver {
                            override fun onStatusChanged(status: OfflineRegionStatus) {
                                val required = status.requiredResourceCount
                                val pct = if (required > 0) {
                                    ((status.completedResourceCount * 100L) / required).toInt().coerceIn(0, 100)
                                } else 0
                                runOnUiThread {
                                    binding.btnSaveOffline.text = "$pct%"
                                    if (status.isComplete) {
                                        isDownloadingOffline = false
                                        binding.btnSaveOffline.isEnabled = true
                                        binding.btnSaveOffline.text = AppStrings.offlineSaveLabel(settings.appLanguage)
                                        offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                                        Toast.makeText(
                                            this@MainActivity,
                                            "$regionName oflayn saqlandi!",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }

                            override fun onError(error: OfflineRegionError) {
                                runOnUiThread {
                                    isDownloadingOffline = false
                                    binding.btnSaveOffline.isEnabled = true
                                    binding.btnSaveOffline.text = AppStrings.offlineSaveLabel(settings.appLanguage)
                                    Toast.makeText(
                                        this@MainActivity,
                                        "Oflayn xatosi: ${error.message}",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }

                            override fun mapboxTileCountLimitExceeded(limit: Long) {
                                runOnUiThread {
                                    isDownloadingOffline = false
                                    binding.btnSaveOffline.isEnabled = true
                                    binding.btnSaveOffline.text = AppStrings.offlineSaveLabel(settings.appLanguage)
                                    Toast.makeText(this@MainActivity, "Kafel limiti: $limit", Toast.LENGTH_SHORT).show()
                                }
                            }
                        })
                        offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE)
                    }

                    override fun onError(error: String) {
                        runOnUiThread {
                            isDownloadingOffline = false
                            binding.btnSaveOffline.isEnabled = true
                            binding.btnSaveOffline.text = AppStrings.offlineSaveLabel(settings.appLanguage)
                            Toast.makeText(this@MainActivity, "Oflayn xatosi: $error", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            )
        }.onFailure { err ->
            isDownloadingOffline = false
            binding.btnSaveOffline.isEnabled = true
            binding.btnSaveOffline.text = AppStrings.offlineSaveLabel(settings.appLanguage)
            Toast.makeText(this, "Oflayn xatosi: ${err.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasBackgroundLocationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun isBatteryOptimizationIgnored(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun refreshPermissionBanner() {
        if (permissionBannerDismissed) {
            binding.cardPermissionBanner.visibility = View.GONE
            return
        }
        val needFg = !hasLocationPermission()
        val needBg = !hasBackgroundLocationPermission()
        val needBat = !isBatteryOptimizationIgnored()
        val lang = settings.appLanguage

        if (!needFg && !needBg && !needBat) {
            binding.cardPermissionBanner.visibility = View.GONE
            return
        }

        binding.cardPermissionBanner.visibility = View.VISIBLE
        binding.tvPermissionBannerTitle.text = AppStrings.bgBannerTitle(lang)
        binding.tvPermissionBannerBody.text = AppStrings.bgBannerBody(lang, needFg || needBg, needBat)
        binding.btnGrantBgLocation.text = AppStrings.btnBgLocationGrant(lang)
        binding.btnIgnoreBatteryOpt.text = AppStrings.btnBatteryOptGrant(lang)
        binding.btnGrantBgLocation.visibility = if (needFg || needBg) View.VISIBLE else View.GONE
        binding.btnIgnoreBatteryOpt.visibility = if (needBat) View.VISIBLE else View.GONE
    }

    private fun requestBackgroundLocationFlow() {
        if (!hasLocationPermission()) {
            requestPermissionsAndStart()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            openAppSettingsForBgLocation()
        } else if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
            bgLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        } else {
            refreshPermissionBanner()
        }
    }

    private fun openAppSettingsForBgLocation() {
        Toast.makeText(
            this,
            "«Ruxsatlar → Joylashuv → Har doim ruxsat berish» ni tanlang",
            Toast.LENGTH_LONG
        ).show()
        runCatching {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }
    }

    private fun requestIgnoreBatteryOptimization() {
        runCatching {
            val intent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:$packageName")
            )
            batteryOptLauncher.launch(intent)
        }.onFailure {
            runCatching {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
    }

    private fun showPermissionWizardDialog() {
        val fgOk = hasLocationPermission()
        val bgOk = hasBackgroundLocationPermission()
        val batOk = isBatteryOptimizationIgnored()
        val ovOk = Settings.canDrawOverlays(this)
        val msg = buildString {
            appendLine("1. Oldingi fon GPS: ${if (fgOk) "✅ Ruxsat berilgan" else "❌ Ruxsat yo'q"}")
            appendLine("2. Fonda geolokatsiya («Har doim»): ${if (bgOk) "✅ Yoqilgan" else "⚠️ O'chirilgan"}")
            appendLine("3. Batareya cheklovisiz (One UI): ${if (batOk) "✅ Yoqilgan" else "⚠️ Cheklangan"}")
            append("4. Boshqa ilovalar ustida ko'rsatish: ${if (ovOk) "✅ Ruxsat berilgan" else "⚠️ Ruxsat yo'q"}")
        }
        AlertDialog.Builder(this)
            .setTitle(AppStrings.permissionWizardSetting(settings.appLanguage))
            .setMessage(msg)
            .setPositiveButton("Geolokatsiya") { _, _ -> requestBackgroundLocationFlow() }
            .setNeutralButton("Batareya") { _, _ -> requestIgnoreBatteryOptimization() }
            .setNegativeButton("Yopish", null)
            .show()
    }

    private fun requestPermissionsAndStart() {
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val canNotify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (hasLocationPermission() && canNotify) {
            startRadarService()
        } else {
            // The radar starts from the result as soon as location is granted; notifications are optional
            permissionLauncher.launch(perms.toTypedArray())
        }
    }

    private fun startRadarService() {
        sendServiceAction(RadarService.ACTION_START)
    }

    private fun sendServiceAction(action: String) {
        val intent = Intent(this, RadarService::class.java).apply { this.action = action }
        runCatching {
            if (action == RadarService.ACTION_START) {
                ContextCompat.startForegroundService(this, intent)
            } else {
                startService(intent)
            }
        }
    }

    private fun seedInitialLocationIfPermitted() {
        if (!hasLocationPermission()) return
        val best = LocationHelper.getBestLastKnownLocation(locationManager) ?: return
        applyPreviewLocation(best)
    }

    private fun startPreviewLocationUpdates() {
        if (!hasLocationPermission()) return
        if (RadarStateHolder.state.value.isRunning) return
        previewTracker.start()
    }

    private fun stopPreviewLocationUpdates() {
        previewTracker.stop()
    }

    private fun applyPreviewLocation(location: Location) {
        if (!LocationHelper.isBetterLocation(location, lastPreviewLocation)) return
        lastPreviewLocation = location
        lastUserLat = location.latitude
        lastUserLon = location.longitude
        if (location.hasBearing()) lastUserBearing = location.bearing
        updateUserCursorOnMap(location.latitude, location.longitude, lastUserBearing)
        if (!RadarStateHolder.state.value.isRunning) {
            // A remembered position is fine for centring the map, but not for adding a camera "here"
            val fresh = LocationHelper.isFresh(location, 60_000L)
            val region = GeoUtils.detectRegionName(
                location.latitude,
                location.longitude,
                settings.appLanguage.code
            )
            RadarStateHolder.update {
                it.copy(
                    hasGpsFix = fresh,
                    latitude = location.latitude,
                    longitude = location.longitude,
                    bearing = if (location.hasBearing()) location.bearing else it.bearing,
                    hasBearing = location.hasBearing(),
                    detectedRegion = region
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        binding.mapView.onStart()
    }

    override fun onResume() {
        super.onResume()
        binding.mapView.onResume()
        applyThemeMode()
        refreshPermissionBanner()
        previewResumed = true
        seedInitialLocationIfPermitted()
        startPreviewLocationUpdates()
    }

    override fun onPause() {
        previewResumed = false
        stopPreviewLocationUpdates()
        binding.mapView.onPause()
        super.onPause()
    }

    override fun onStop() {
        binding.mapView.onStop()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        binding.mapView.onSaveInstanceState(outState)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        binding.mapView.onLowMemory()
    }

    override fun onDestroy() {
        previewTracker.stop()
        binding.mapView.onDestroy()
        super.onDestroy()
    }

    private enum class ReportPeriodMode {
        DAILY, WEEKLY, MONTHLY, CUSTOM
    }

    companion object {
        private const val NUKUS_LAT = 42.4619
        private const val NUKUS_LON = 59.6166
        private const val STYLE_DAY = "https://tiles.openfreemap.org/styles/liberty"
        private const val STYLE_DARK = "https://tiles.openfreemap.org/styles/dark"
        private const val SRC_CAMERAS = "uz-cameras-source"
        private const val LAYER_CAM_DOTS = "uz-cameras-dots"
        private const val LAYER_CAM_ICONS = "uz-cameras-icons"
        private const val SRC_ROUTE_ALT = "uz-route-alt-source"
        private const val LAYER_ROUTE_ALT = "uz-route-alt-layer"
        private const val SRC_ROUTE = "uz-route-source"
        private const val LAYER_ROUTE = "uz-route-layer"
        private const val SRC_USER_CURSOR = "uz-user-cursor-source"
        private const val LAYER_USER_CURSOR = "uz-user-cursor-layer"
        private const val ICON_USER_CURSOR = "uz-user-cursor-icon"
        private const val SRC_DEST_FLAG = "uz-dest-flag-source"
        private const val LAYER_DEST_FLAG = "uz-dest-flag-layer"
        private const val ICON_DEST_FLAG = "uz-dest-flag-icon"
        private const val LAYER_HOUSE_NUMBERS = "uz-house-numbers-layer"
        private const val LAYER_MAJOR_ROAD_NAMES = "uz-major-road-names"
    }
}
