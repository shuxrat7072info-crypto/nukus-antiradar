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
        get() = prefs.getInt(KEY_ALERT_DISTANCE, CITY_ALERT_DISTANCE_M)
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

    var mapTilt3d: Boolean
        get() = prefs.getBoolean(KEY_MAP_TILT_3D, true)
        set(value) = prefs.edit().putBoolean(KEY_MAP_TILT_3D, value).apply()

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

    var autoStartOnPower: Boolean
        get() = prefs.getBoolean(KEY_AUTO_START_POWER, false)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_START_POWER, value).apply()

    var autoStopOnPower: Boolean
        get() = prefs.getBoolean(KEY_AUTO_STOP_POWER, false)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_STOP_POWER, value).apply()

    var autoStartOnBluetooth: Boolean
        get() = prefs.getBoolean(KEY_AUTO_START_BT, false)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_START_BT, value).apply()

    var btStartedDevice: String
        get() = prefs.getString("bt_started_device", "").orEmpty()
        set(value) = prefs.edit().putString("bt_started_device", value).apply()

    var overlayPosX: Int
        get() = prefs.getInt(KEY_OVERLAY_X, 24)
        set(value) = prefs.edit().putInt(KEY_OVERLAY_X, value).apply()

    var overlayPosY: Int
        get() = prefs.getInt(KEY_OVERLAY_Y, 180)
        set(value) = prefs.edit().putInt(KEY_OVERLAY_Y, value).apply()

    var quietCityMode: Boolean
        get() = prefs.getBoolean(KEY_QUIET_CITY, false)
        set(value) = prefs.edit().putBoolean(KEY_QUIET_CITY, value).apply()

    var muteDuringCall: Boolean
        get() = prefs.getBoolean(KEY_MUTE_CALL, true)
        set(value) = prefs.edit().putBoolean(KEY_MUTE_CALL, value).apply()

    var flashOnOverspeed: Boolean
        get() = prefs.getBoolean(KEY_FLASH_OVERSPEED, true)
        set(value) = prefs.edit().putBoolean(KEY_FLASH_OVERSPEED, value).apply()

    var truckMode: Boolean
        get() = prefs.getBoolean(KEY_TRUCK_MODE, false)
        set(value) = prefs.edit().putBoolean(KEY_TRUCK_MODE, value).apply()

    var safetyRemindersEnabled: Boolean
        get() = prefs.getBoolean(KEY_SAFETY_REMINDERS, true)
        set(value) = prefs.edit().putBoolean(KEY_SAFETY_REMINDERS, value).apply()

    var appLanguage: AppLanguage
        get() = AppLanguage.fromCode(prefs.getString(KEY_APP_LANG, AppLanguage.UZ.code))
        set(value) = prefs.edit().putString(KEY_APP_LANG, value.code).apply()

    var voiceLanguage: VoiceLanguage
        get() = VoiceLanguage.fromCode(prefs.getString(KEY_VOICE_LANG, VoiceLanguage.AUTO.code))
        set(value) = prefs.edit().putString(KEY_VOICE_LANG, value.code).apply()

    var telegramBotToken: String
        get() = prefs.getString(KEY_TG_BOT_TOKEN, "")?.trim().orEmpty()
        set(value) = prefs.edit().putString(KEY_TG_BOT_TOKEN, value.trim()).apply()

    var telegramChatId: String
        get() = prefs.getString(KEY_TG_CHAT_ID, "")?.trim().orEmpty()
        set(value) = prefs.edit().putString(KEY_TG_CHAT_ID, value.trim()).apply()

    var telegramAutoSendTrip: Boolean
        get() = prefs.getBoolean(KEY_TG_AUTO_TRIP, false)
        set(value) = prefs.edit().putBoolean(KEY_TG_AUTO_TRIP, value).apply()

    var geminiApiKey: String
        get() = prefs.getString(KEY_GEMINI_API_KEY, "")?.trim().orEmpty()
        set(value) = prefs.edit().putString(KEY_GEMINI_API_KEY, value.trim()).apply()

    var geminiModel: String
        get() {
            val saved = prefs.getString(KEY_GEMINI_MODEL, "gemini-3.5-flash-lite")?.trim().orEmpty()
            return when {
                saved.isBlank() ||
                    saved == "gemini-2.5-flash" ||
                    saved == "gemini-2.0-flash" ||
                    saved == "gemini-1.5-flash" -> "gemini-3.5-flash-lite"
                else -> saved
            }
        }
        set(value) = prefs.edit().putString(KEY_GEMINI_MODEL, value.trim()).apply()

    companion object {
        const val CITY_ALERT_DISTANCE_M = 300

        private const val KEY_ALERT_DISTANCE = "alert_distance_m"
        private const val KEY_SPEED_TOLERANCE = "speed_tolerance_kmh"
        private const val KEY_SOUND_MODE = "sound_mode"
        private const val KEY_OVERLAY_ENABLED = "overlay_enabled"
        private const val KEY_NIGHT_MODE = "night_mode"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_AUTO_ROTATE_MAP = "auto_rotate_map"
        private const val KEY_MAP_TILT_3D = "map_tilt_3d"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        private const val KEY_HIGHWAY_MODE_AUTO = "highway_mode_auto"
        private const val KEY_HUD_MIRROR_MODE = "hud_mirror_mode"
        private const val KEY_AUDIO_FOCUS = "audio_focus_enabled"
        private const val KEY_AUTO_START_POWER = "auto_start_on_power"
        private const val KEY_AUTO_STOP_POWER = "auto_stop_on_power"
        private const val KEY_AUTO_START_BT = "auto_start_on_bt"
        private const val KEY_OVERLAY_X = "overlay_pos_x"
        private const val KEY_OVERLAY_Y = "overlay_pos_y"
        private const val KEY_QUIET_CITY = "quiet_city_mode"
        private const val KEY_MUTE_CALL = "mute_during_call"
        private const val KEY_FLASH_OVERSPEED = "flash_on_overspeed"
        private const val KEY_TRUCK_MODE = "truck_mode"
        private const val KEY_SAFETY_REMINDERS = "safety_reminders_enabled"
        private const val KEY_APP_LANG = "app_language"
        private const val KEY_VOICE_LANG = "voice_language"
        private const val KEY_TG_BOT_TOKEN = "tg_bot_token"
        private const val KEY_TG_CHAT_ID = "tg_chat_id"
        private const val KEY_TG_AUTO_TRIP = "tg_auto_send_trip"
        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val KEY_GEMINI_MODEL = "gemini_model"
    }
}
