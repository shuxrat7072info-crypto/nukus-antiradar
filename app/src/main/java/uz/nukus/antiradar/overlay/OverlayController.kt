package uz.nukus.antiradar.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import uz.nukus.antiradar.MainActivity
import uz.nukus.antiradar.R
import uz.nukus.antiradar.data.SoundMode
import uz.nukus.antiradar.engine.RadarUiState

class OverlayController(
    private val context: Context,
    private val onAddFixedCamera: () -> Unit,
    private val onAddPolicePost: () -> Unit,
    private val onAddMobileTripod: () -> Unit,
    private val onToggleMute: () -> Unit,
    private val onPowerOff: () -> Unit,
    private val onToggleVehicleProfile: () -> Unit,
    private val keepScreenOn: () -> Boolean = { true },
    private val initialPos: () -> Pair<Int, Int> = { 24 to 180 },
    private val onPosSaved: (Int, Int) -> Unit = { _, _ -> }
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var rootView: View? = null
    private var cardRoot: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var tvProfile: TextView? = null
    private var tvSpeed: TextView? = null
    private var tvRoadLimit: TextView? = null
    private var alertBox: LinearLayout? = null
    private var tvLimit: TextView? = null
    private var tvDistance: TextView? = null
    private var tvLabel: TextView? = null
    private var pbDistance: ProgressBar? = null
    private var quickMenu: LinearLayout? = null
    private var tvMuteIcon: TextView? = null
    private var tvMuteLabel: TextView? = null
    private var flashToggle = false
    private var menuExpanded = false

    fun canDraw(): Boolean = Settings.canDrawOverlays(context)

    fun isShowing(): Boolean = rootView != null

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    fun show() {
        if (rootView != null || !canDraw()) return

        val view = LayoutInflater.from(context).inflate(R.layout.overlay_radar_widget, null)
        val dm = context.resources.displayMetrics
        val (savedX, savedY) = initialPos()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                (if (keepScreenOn()) WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON else 0),
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedX.coerceIn(0, (dm.widthPixels - 180).coerceAtLeast(0))
            y = savedY.coerceIn(0, (dm.heightPixels - 180).coerceAtLeast(0))
        }

        val card = view.findViewById<LinearLayout>(R.id.overlayRoot)
        cardRoot = card
        tvProfile = view.findViewById(R.id.tvOverlayProfile)
        tvSpeed = view.findViewById(R.id.tvOverlaySpeed)
        tvRoadLimit = view.findViewById(R.id.tvOverlayRoadLimit)
        alertBox = view.findViewById(R.id.overlayAlertBox)
        tvLimit = view.findViewById(R.id.tvOverlayLimit)
        tvDistance = view.findViewById(R.id.tvOverlayDistance)
        tvLabel = view.findViewById(R.id.tvOverlayLabel)
        pbDistance = view.findViewById(R.id.pbOverlayDistance)
        quickMenu = view.findViewById(R.id.overlayQuickMenu)
        tvMuteIcon = view.findViewById(R.id.tvQuickMuteIcon)
        tvMuteLabel = view.findViewById(R.id.tvQuickMuteLabel)

        val toggleMenu = {
            menuExpanded = !menuExpanded
            quickMenu?.visibility = if (menuExpanded) View.VISIBLE else View.GONE
        }

        view.findViewById<TextView>(R.id.btnOverlayMenuToggle).setOnClickListener {
            toggleMenu()
        }

        view.findViewById<TextView>(R.id.btnOverlayOpenApp).setOnClickListener {
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            context.startActivity(openIntent)
        }

        tvProfile?.setOnClickListener {
            onToggleVehicleProfile()
        }

        view.findViewById<LinearLayout>(R.id.btnQuickFixedCam).setOnClickListener {
            onAddFixedCamera()
            collapseMenu()
        }
        view.findViewById<LinearLayout>(R.id.btnQuickPolice).setOnClickListener {
            onAddPolicePost()
            collapseMenu()
        }
        view.findViewById<LinearLayout>(R.id.btnQuickTripod).setOnClickListener {
            onAddMobileTripod()
            collapseMenu()
        }
        view.findViewById<LinearLayout>(R.id.btnQuickMute).setOnClickListener {
            onToggleMute()
        }
        view.findViewById<LinearLayout>(R.id.btnQuickPowerOff).setOnClickListener {
            collapseMenu()
            onPowerOff()
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        card.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (kotlin.math.abs(dx) > 6 || kotlin.math.abs(dy) > 6) {
                        moved = true
                        // Read again: the screen may have been rotated since the window was opened
                        val screen = context.resources.displayMetrics
                        val maxX = (screen.widthPixels - view.width).coerceAtLeast(100)
                        val maxY = (screen.heightPixels - view.height).coerceAtLeast(100)
                        params.x = (initialX + dx).coerceIn(0, maxX)
                        params.y = (initialY + dy).coerceIn(0, maxY)
                        runCatching { windowManager.updateViewLayout(view, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        toggleMenu()
                    } else {
                        onPosSaved(params.x, params.y)
                    }
                    true
                }
                else -> false
            }
        }

        runCatching {
            windowManager.addView(view, params)
            rootView = view
            layoutParams = params
            menuExpanded = false
        }
    }

    private fun collapseMenu() {
        menuExpanded = false
        quickMenu?.visibility = View.GONE
    }

    fun update(state: RadarUiState) {
        if (rootView == null) return
        val card = cardRoot ?: return

        tvProfile?.text = if (state.isTruckMode) "🚛" else "🚗"
        tvSpeed?.text = state.speedKmh.toString()

        val isMuted = state.soundMode == SoundMode.MUTE
        tvMuteIcon?.text = if (isMuted) "🔇" else "🔊"
        tvMuteLabel?.text = if (isMuted) "Yoqish" else "Jim"

        val alert = state.activeAlert
        if (alert != null) {
            tvRoadLimit?.visibility = View.GONE
            alertBox?.visibility = View.VISIBLE
            tvLimit?.text = alert.effectiveSpeedLimit.toString()
            tvDistance?.text = if (alert.isRearPostPass) "+${alert.distanceMeters} m" else "${alert.distanceMeters} m"
            tvLabel?.text = if (alert.avgZoneSpeedKmh > 0) {
                "O'RT: ${alert.avgZoneSpeedKmh} km/h"
            } else if (alert.isRearPostPass) {
                "ORQADAN"
            } else {
                alert.camera.type.shortBadge
            }
            pbDistance?.progress = alert.progressPercent

            val isWarningBand = !alert.isOverspeed && state.speedKmh >= (alert.effectiveSpeedLimit - 4)
            val accentColor = ContextCompat.getColor(
                context,
                when {
                    alert.isOverspeed -> R.color.accent_red
                    isWarningBand -> R.color.accent_amber
                    else -> R.color.accent_green
                }
            )
            val speedColor = ContextCompat.getColor(
                context,
                when {
                    alert.isOverspeed -> R.color.accent_red
                    isWarningBand -> R.color.accent_amber
                    else -> R.color.text_primary
                }
            )
            tvSpeed?.setTextColor(speedColor)
            tvDistance?.setTextColor(accentColor)
            pbDistance?.progressTintList = ColorStateList.valueOf(accentColor)

            when {
                alert.isOverspeed -> {
                    flashToggle = !flashToggle
                    card.setBackgroundResource(
                        if (flashToggle) R.drawable.bg_overlay_card_alert else R.drawable.bg_overlay_card_warning
                    )
                }
                isWarningBand -> card.setBackgroundResource(R.drawable.bg_overlay_card_warning)
                else -> card.setBackgroundResource(R.drawable.bg_overlay_card_safe)
            }
        } else {
            alertBox?.visibility = View.GONE
            val roadLim = state.roadSpeedLimit
            if (roadLim != null) {
                tvRoadLimit?.visibility = View.VISIBLE
                tvRoadLimit?.text = roadLim.toString()
            } else {
                tvRoadLimit?.visibility = View.GONE
            }
            card.setBackgroundResource(R.drawable.bg_overlay_card_safe)
            tvSpeed?.setTextColor(ContextCompat.getColor(context, R.color.text_primary))
        }
    }

    fun hide() {
        val view = rootView ?: return
        runCatching { windowManager.removeView(view) }
        rootView = null
        cardRoot = null
        layoutParams = null
        tvProfile = null
        tvSpeed = null
        tvRoadLimit = null
        alertBox = null
        tvLimit = null
        tvDistance = null
        tvLabel = null
        pbDistance = null
        quickMenu = null
        tvMuteIcon = null
        tvMuteLabel = null
        menuExpanded = false
    }
}
