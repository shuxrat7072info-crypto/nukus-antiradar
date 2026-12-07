package uz.nukus.antiradar

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import uz.nukus.antiradar.data.CameraRepository
import uz.nukus.antiradar.data.RadarSettings
import uz.nukus.antiradar.data.SoundMode
import uz.nukus.antiradar.databinding.ActivityMainBinding
import uz.nukus.antiradar.engine.RadarStateHolder
import uz.nukus.antiradar.engine.RadarUiState
import uz.nukus.antiradar.model.CameraType
import uz.nukus.antiradar.model.RadarCamera
import uz.nukus.antiradar.service.RadarService
import uz.nukus.antiradar.ui.CameraAdapter

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: CameraRepository
    private lateinit var settings: RadarSettings
    private lateinit var cameraAdapter: CameraAdapter

    private val cameraMarkers = mutableListOf<Marker>()
    private var userMarker: Marker? = null
    private var lastMapCenterInitialized = false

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

        Configuration.getInstance().userAgentValue = packageName
        Configuration.getInstance().load(
            applicationContext,
            getSharedPreferences("osmdroid_prefs", MODE_PRIVATE)
        )

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = CameraRepository.getInstance(this)
        settings = RadarSettings(this)

        setupNavigation()
        setupRadarControls()
        setupMap()
        setupCameraListAndSettings()
        observeState()
    }

    private fun setupNavigation() {
        binding.bottomNav.setOnItemSelectedListener { item ->
            binding.viewRadar.visibility = if (item.itemId == R.id.nav_radar) View.VISIBLE else View.GONE
            binding.viewMap.visibility = if (item.itemId == R.id.nav_map) View.VISIBLE else View.GONE
            binding.viewCameras.visibility = if (item.itemId == R.id.nav_cameras) View.VISIBLE else View.GONE
            if (item.itemId == R.id.nav_map) {
                binding.osmMap.onResume()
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

        binding.btnAddCameraHere.setOnClickListener {
            val state = RadarStateHolder.state.value
            val bearing = if (state.bearing >= 0f) state.bearing.toDouble() else -1.0
            showAddCameraDialog(state.latitude, state.longitude, bearing)
        }
    }

    private fun setupMap() {
        binding.osmMap.setTileSource(TileSourceFactory.MAPNIK)
        binding.osmMap.setMultiTouchControls(true)
        binding.osmMap.controller.setZoom(13.5)
        binding.osmMap.controller.setCenter(GeoPoint(NUKUS_LAT, NUKUS_LON))

        val eventsOverlay = MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean = false

            override fun longPressHelper(p: GeoPoint?): Boolean {
                p ?: return false
                showAddCameraDialog(p.latitude, p.longitude, -1.0)
                return true
            }
        })
        binding.osmMap.overlays.add(eventsOverlay)

        binding.fabCenterGps.setOnClickListener {
            val state = RadarStateHolder.state.value
            val target = if (state.hasGpsFix) {
                GeoPoint(state.latitude, state.longitude)
            } else {
                GeoPoint(NUKUS_LAT, NUKUS_LON)
            }
            binding.osmMap.controller.animateTo(target, 15.0, 600L)
        }
    }

    private fun setupCameraListAndSettings() {
        cameraAdapter = CameraAdapter(
            onCameraClick = { camera ->
                binding.bottomNav.selectedItemId = R.id.nav_map
                binding.osmMap.controller.animateTo(GeoPoint(camera.lat, camera.lon), 16.5, 600L)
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

        binding.btnExportCameras.setOnClickListener {
            val json = repository.exportJsonString()
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Nukus Antiradar kameralari")
                putExtra(Intent.EXTRA_TEXT, json)
            }
            startActivity(Intent.createChooser(sendIntent, "Bazani ulashish"))
        }

        binding.btnResetCameras.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Bazani tiklash")
                .setMessage("Barcha kameralar boshlang'ich Nukus OpenStreetMap bazasiga qaytarilsinmi?")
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
                        cameraAdapter.submitList(cameras)
                        binding.tvCameraListHeader.text = "Nukus kameralari (${cameras.size} ta)"
                        refreshMapMarkers(cameras)
                        RadarStateHolder.update { it.copy(cameraCount = cameras.size) }
                    }
                }
            }
        }
    }

    private fun renderRadarUi(state: RadarUiState) {
        val total = repository.cameras.value.size
        binding.tvHeaderStatus.text = if (state.isRunning) {
            "Faol • Nukus ($total ta kamera)"
        } else {
            "O'chiq • Nukus ($total ta kamera)"
        }

        binding.tvSpeedKmh.text = state.speedKmh.toString()

        if (!state.isRunning) {
            binding.tvGpsBadge.text = "RADAR O'CHIQ"
            binding.tvGpsBadge.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
        } else if (state.hasGpsFix) {
            binding.tvGpsBadge.text = "GPS FAOL"
            binding.tvGpsBadge.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
        } else {
            binding.tvGpsBadge.text = "GPS QIDIRILMOQDA..."
            binding.tvGpsBadge.setTextColor(ContextCompat.getColor(this, R.color.accent_amber))
        }

        val alert = state.activeAlert
        if (alert != null) {
            binding.tvAlertLimit.text = alert.camera.speedLimit.toString()
            binding.tvAlertTitle.text = "${alert.camera.name} • ${alert.camera.type.labelUz}"
            binding.tvAlertDistance.text = if (alert.isOverspeed) {
                "TEZLIKNI PASAYTIRING! Masofa: ${alert.distanceMeters} m"
            } else {
                "Masofa: ${alert.distanceMeters} m • Cheklov: ${alert.camera.speedLimit} km/h"
            }
            val colorRes = if (alert.isOverspeed) R.color.accent_red else R.color.accent_amber
            binding.tvAlertDistance.setTextColor(ContextCompat.getColor(this, colorRes))
            binding.tvSpeedKmh.setTextColor(
                ContextCompat.getColor(this, if (alert.isOverspeed) R.color.accent_red else R.color.text_primary)
            )
        } else {
            binding.tvAlertLimit.text = "60"
            binding.tvAlertTitle.text = "Yaqin orada kamera yo'q"
            binding.tvAlertDistance.text = "Nukus shahri bo'ylab xavfsiz harakat"
            binding.tvAlertDistance.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            binding.tvSpeedKmh.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
        }

        if (state.isRunning) {
            binding.btnToggleRadar.text = getString(R.string.btn_stop_radar)
            binding.btnToggleRadar.backgroundTintList = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.accent_red)
            )
        } else {
            binding.btnToggleRadar.text = getString(R.string.btn_start_radar)
            binding.btnToggleRadar.backgroundTintList = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.accent_green)
            )
        }

        binding.btnToggleOverlay.text = if (state.isOverlayActive) {
            getString(R.string.btn_overlay_on)
        } else {
            getString(R.string.btn_overlay_off)
        }

        if (state.hasGpsFix) {
            updateUserMapMarker(state.latitude, state.longitude)
            if (!lastMapCenterInitialized) {
                binding.osmMap.controller.setCenter(GeoPoint(state.latitude, state.longitude))
                lastMapCenterInitialized = true
            }
        }
    }

    private fun refreshMapMarkers(cameras: List<RadarCamera>) {
        cameraMarkers.forEach { binding.osmMap.overlays.remove(it) }
        cameraMarkers.clear()

        cameras.forEach { cam ->
            val marker = Marker(binding.osmMap).apply {
                position = GeoPoint(cam.lat, cam.lon)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                title = "${cam.name} (${cam.speedLimit} km/h)"
                snippet = "${cam.type.labelUz} • ${if (cam.source == "user") "Shaxsiy" else "OSM"}"
                icon = createSpeedSignDrawable(cam.speedLimit, cam.source == "user")
            }
            cameraMarkers.add(marker)
            binding.osmMap.overlays.add(marker)
        }
        binding.osmMap.invalidate()
    }

    private fun updateUserMapMarker(lat: Double, lon: Double) {
        val marker = userMarker ?: Marker(binding.osmMap).apply {
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            title = "Sizning joylashuvingiz"
            icon = createUserDotDrawable()
            userMarker = this
            binding.osmMap.overlays.add(this)
        }
        marker.position = GeoPoint(lat, lon)
        binding.osmMap.invalidate()
    }

    private fun showAddCameraDialog(lat: Double, lon: Double, bearing: Double) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }

        val speeds = arrayOf("30", "40", "50", "60", "70", "80")
        val speedSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                speeds.map { "$it km/h" }
            )
            setSelection(3) // 60 km/h default
        }

        val types = CameraType.entries.toTypedArray()
        val typeSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                types.map { it.labelUz }
            )
        }

        val nameInput = EditText(this).apply {
            hint = "Nomi (ixtiyoriy, masalan: Beruniy ko'chasi)"
        }

        container.addView(speedSpinner)
        container.addView(typeSpinner)
        container.addView(nameInput)

        AlertDialog.Builder(this)
            .setTitle("Yangi kamera qo'shish")
            .setMessage(String.format("Koordinata: %.5f, %.5f", lat, lon))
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

    private fun createSpeedSignDrawable(speedLimit: Int, isUserAdded: Boolean): BitmapDrawable {
        val size = 64
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cx = size / 2f
        val cy = size / 2f

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isUserAdded) Color.parseColor("#1F6FEB") else Color.parseColor("#F85149")
            style = Paint.Style.STROKE
            strokeWidth = 7f
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0D1117")
            textSize = 24f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }

        canvas.drawCircle(cx, cy, cx - 5f, fillPaint)
        canvas.drawCircle(cx, cy, cx - 5f, borderPaint)
        val yPos = cy - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(speedLimit.toString(), cx, yPos, textPaint)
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
        binding.btnSoundMode.text = when (settings.soundMode) {
            SoundMode.VOICE_AND_BEEP -> "Ovoz + Signal"
            SoundMode.BEEP_ONLY -> "Faqat Signal"
            SoundMode.MUTE -> "Ovoz o'chiq"
        }
    }

    private fun updateSettingsButtons() {
        binding.btnDistanceSetting.text = "Masofa: ${settings.alertDistanceMeters} m"
        binding.btnToleranceSetting.text = "Chegara: +${settings.speedToleranceKmh} km/h"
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

    companion object {
        private const val NUKUS_LAT = 42.4619
        private const val NUKUS_LON = 59.6166
    }
}
