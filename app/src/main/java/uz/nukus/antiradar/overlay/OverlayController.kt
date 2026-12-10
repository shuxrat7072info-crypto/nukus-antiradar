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
import uz.nukus.antiradar.engine.RadarUiState

class OverlayController(
    private val context: Context,
    private val onQuickAddClick: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var rootView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var tvSpeed: TextView? = null
    private var alertBox: LinearLayout? = null
    private var tvLimit: TextView? = null
    private var tvDistance: TextView? = null
    private var tvLabel: TextView? = null
    private var pbDistance: ProgressBar? = null
    private var flashToggle = false

    fun canDraw(): Boolean = Settings.canDrawOverlays(context)

    fun isShowing(): Boolean = rootView != null

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    fun show() {
        if (rootView != null || !canDraw()) return

        val view = LayoutInflater.from(context).inflate(R.layout.overlay_radar_widget, null)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 180
        }

        tvSpeed = view.findViewById(R.id.tvOverlaySpeed)
        alertBox = view.findViewById(R.id.overlayAlertBox)
        tvLimit = view.findViewById(R.id.tvOverlayLimit)
        tvDistance = view.findViewById(R.id.tvOverlayDistance)
        tvLabel = view.findViewById(R.id.tvOverlayLabel)
        pbDistance = view.findViewById(R.id.pbOverlayDistance)

        val btnAdd = view.findViewById<TextView>(R.id.btnOverlayAddCam)
        btnAdd.setOnClickListener { onQuickAddClick() }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        view.setOnTouchListener { _, event ->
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
                        params.x = initialX + dx
                        params.y = initialY + dy
                        runCatching { windowManager.updateViewLayout(view, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        val openIntent = Intent(context, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        }
                        context.startActivity(openIntent)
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
        }
    }

    fun update(state: RadarUiState) {
        val root = rootView ?: return
        tvSpeed?.text = state.speedKmh.toString()

        val alert = state.activeAlert
        if (alert != null) {
            alertBox?.visibility = View.VISIBLE
            tvLimit?.text = alert.camera.speedLimit.toString()
            tvDistance?.text = "${alert.distanceMeters} m"
            tvLabel?.text = alert.camera.type.shortBadge
            pbDistance?.progress = alert.progressPercent

            val accentColor = ContextCompat.getColor(
                context,
                if (alert.isOverspeed) R.color.accent_red else R.color.accent_amber
            )
            val speedColor = ContextCompat.getColor(
                context,
                if (alert.isOverspeed) R.color.accent_red else R.color.text_primary
            )
            tvSpeed?.setTextColor(speedColor)
            tvDistance?.setTextColor(accentColor)
            pbDistance?.progressTintList = ColorStateList.valueOf(accentColor)

            if (alert.isOverspeed) {
                flashToggle = !flashToggle
                root.setBackgroundResource(
                    if (flashToggle) R.drawable.bg_overlay_card_alert else R.drawable.bg_overlay_card
                )
            } else {
                root.setBackgroundResource(R.drawable.bg_overlay_card)
            }
        } else {
            alertBox?.visibility = View.GONE
            root.setBackgroundResource(R.drawable.bg_overlay_card)
            tvSpeed?.setTextColor(ContextCompat.getColor(context, R.color.text_primary))
        }
    }

    fun hide() {
        val view = rootView ?: return
        runCatching { windowManager.removeView(view) }
        rootView = null
        layoutParams = null
        tvSpeed = null
        alertBox = null
        tvLimit = null
        tvDistance = null
        tvLabel = null
        pbDistance = null
    }
}
