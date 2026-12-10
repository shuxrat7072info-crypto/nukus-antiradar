package uz.nukus.antiradar.data

import android.content.Context
import java.util.Calendar

enum class SoundMode {
    VOICE_AND_BEEP,
    BEEP_ONLY,
    MUTE
}

enum class ThemeMode {
    AUTO,
    NIGHT,
    DAY
}

class RadarSettings(context: Context) {
    private val prefs = context.getSharedPreferences("nukus_antiradar_prefs", Context.MODE_PRIVATE)

    var alertDistanceMeters: Int
        get() = prefs.getInt(KEY_ALERT_DISTANCE, 550)
        set(value) = prefs.edit().putInt(KEY_ALERT_DISTANCE, value).apply()

    var speedToleranceKmh: Int
        get() = prefs.getInt(KEY_SPEED_TOLERANCE, 5)
        set(value) = prefs.edit().putInt(KEY_SPEED_TOLERANCE, value).apply()

    var soundMode: SoundMode
        get() {
            val name = prefs.getString(KEY_SOUND_MODE, SoundMode.VOICE_AND_BEEP.name)
            return runCatching { SoundMode.valueOf(name ?: SoundMode.VOICE_AND_BEEP.name) }
                .getOrDefault(SoundMode.VOICE_AND_BEEP)
        }
        set(value) = prefs.edit().putString(KEY_SOUND_MODE, value.name).apply()

    var overlayEnabled: Boolean
        get() = prefs.getBoolean(KEY_OVERLAY_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_OVERLAY_ENABLED, value).apply()

    var themeMode: ThemeMode
        get() {
            val raw = prefs.getString(KEY_THEME_MODE, null)
            if (raw != null) {
                return runCatching { ThemeMode.valueOf(raw) }.getOrDefault(ThemeMode.AUTO)
            }
            return if (prefs.contains(KEY_NIGHT_MODE)) {
                if (prefs.getBoolean(KEY_NIGHT_MODE, true)) ThemeMode.NIGHT else ThemeMode.DAY
            } else {
                ThemeMode.AUTO
            }
        }
        set(value) = prefs.edit().putString(KEY_THEME_MODE, value.name).apply()

    fun isNightEffective(): Boolean {
        return when (themeMode) {
            ThemeMode.NIGHT -> true
            ThemeMode.DAY -> false
            ThemeMode.AUTO -> {
                val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                hour < 6 || hour >= 19
            }
        }
    }

    var autoRotateMap: Boolean
        get() = prefs.getBoolean(KEY_AUTO_ROTATE_MAP, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_ROTATE_MAP, value).apply()

    var keepScreenOn: Boolean
        get() = prefs.getBoolean(KEY_KEEP_SCREEN_ON, true)
        set(value) = prefs.edit().putBoolean(KEY_KEEP_SCREEN_ON, value).apply()

    var highwayModeAuto: Boolean
        get() = prefs.getBoolean(KEY_HIGHWAY_MODE_AUTO, true)
        set(value) = prefs.edit().putBoolean(KEY_HIGHWAY_MODE_AUTO, value).apply()

    var hudMirrorMode: Boolean
        get() = prefs.getBoolean(KEY_HUD_MIRROR_MODE, false)
        set(value) = prefs.edit().putBoolean(KEY_HUD_MIRROR_MODE, value).apply()

    var audioFocusEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUDIO_FOCUS, true)
        set(value) = prefs.edit().putBoolean(KEY_AUDIO_FOCUS, value).apply()

    var appLanguage: AppLanguage
        get() = AppLanguage.fromCode(prefs.getString(KEY_APP_LANG, AppLanguage.UZ.code))
        set(value) = prefs.edit().putString(KEY_APP_LANG, value.code).apply()

    var voiceLanguage: VoiceLanguage
        get() = VoiceLanguage.fromCode(prefs.getString(KEY_VOICE_LANG, VoiceLanguage.AUTO.code))
        set(value) = prefs.edit().putString(KEY_VOICE_LANG, value.code).apply()

    companion object {
        private const val KEY_ALERT_DISTANCE = "alert_distance_m"
        private const val KEY_SPEED_TOLERANCE = "speed_tolerance_kmh"
        private const val KEY_SOUND_MODE = "sound_mode"
        private const val KEY_OVERLAY_ENABLED = "overlay_enabled"
        private const val KEY_NIGHT_MODE = "night_mode"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_AUTO_ROTATE_MAP = "auto_rotate_map"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        private const val KEY_HIGHWAY_MODE_AUTO = "highway_mode_auto"
        private const val KEY_HUD_MIRROR_MODE = "hud_mirror_mode"
        private const val KEY_AUDIO_FOCUS = "audio_focus_enabled"
        private const val KEY_APP_LANG = "app_language"
        private const val KEY_VOICE_LANG = "voice_language"
    }
}
