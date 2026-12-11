package uz.nukus.antiradar.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import uz.nukus.antiradar.data.AppLanguage
import uz.nukus.antiradar.data.SoundMode
import uz.nukus.antiradar.data.VoiceLanguage
import uz.nukus.antiradar.engine.AlertStage
import uz.nukus.antiradar.engine.RadarAlert
import java.util.Locale

class AlertAudioManager(context: Context) : TextToSpeech.OnInitListener {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var ttsReady = false
    private var hasUzTts = false
    private var hasRuTts = false
    private var hasEnTts = false
    private var activeVoiceCode: String? = null
    private var currentFocusRequest: AudioFocusRequest? = null

    private val toneGenerator = runCatching {
        ToneGenerator(AudioManager.STREAM_ALARM, 95)
    }.getOrNull()

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        vm?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            hasUzTts = isLangSupported(Locale("uz", "UZ"))
            hasRuTts = isLangSupported(Locale("ru", "RU"))
            hasEnTts = isLangSupported(Locale.US)
            ttsReady = hasUzTts || hasRuTts || hasEnTts
            tts?.setSpeechRate(1.08f)
            tts?.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) {
                    mainHandler.post { abandonAudioFocus() }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    mainHandler.post { abandonAudioFocus() }
                }
            })
        }
    }

    private fun isInPhoneCall(): Boolean {
        val m = audioManager.mode
        return m == AudioManager.MODE_IN_CALL || m == AudioManager.MODE_IN_COMMUNICATION
    }

    private fun isLangSupported(locale: Locale): Boolean {
        val res = tts?.isLanguageAvailable(locale) ?: return false
        return res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
    }

    fun playAlert(
        alert: RadarAlert,
        soundMode: SoundMode,
        useAudioFocus: Boolean,
        appLanguage: AppLanguage,
        voiceLanguage: VoiceLanguage,
        muteDuringCall: Boolean = true
    ) {
        if (soundMode == SoundMode.MUTE) return
        if (muteDuringCall && isInPhoneCall()) return

        vibrateForStage(alert.stage)
        if (useAudioFocus) {
            requestDuckFocus()
        }

        val (tone, durationMs) = when (alert.stage) {
            AlertStage.OVERSPEED -> ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD to 380
            AlertStage.NEAR -> ToneGenerator.TONE_PROP_ACK to 240
            AlertStage.FAR -> ToneGenerator.TONE_PROP_BEEP2 to 180
        }
        toneGenerator?.startTone(tone, durationMs)

        if (soundMode == SoundMode.VOICE_AND_BEEP && ttsReady) {
            val chosenCode = resolveVoiceCode(appLanguage, voiceLanguage)
            if (chosenCode != null) {
                if (chosenCode != activeVoiceCode) {
                    val locale = when (chosenCode) {
                        "uz" -> Locale("uz", "UZ")
                        "ru" -> Locale("ru", "RU")
                        else -> Locale.US
                    }
                    tts?.setLanguage(locale)
                    activeVoiceCode = chosenCode
                }
                val text = buildSpeechText(alert, chosenCode)
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "${alert.camera.id}_${alert.stage.name}")
                mainHandler.removeCallbacks(releaseFocusRunnable)
                mainHandler.postDelayed(releaseFocusRunnable, 4500L)
                return
            }
        }

        if (useAudioFocus) {
            mainHandler.removeCallbacks(releaseFocusRunnable)
            mainHandler.postDelayed(releaseFocusRunnable, 600L)
        }
    }

    fun speakNavigation(
        text: String,
        useAudioFocus: Boolean,
        appLanguage: AppLanguage,
        voiceLanguage: VoiceLanguage
    ) {
        if (!ttsReady || text.isBlank()) return
        val chosenCode = resolveVoiceCode(appLanguage, voiceLanguage) ?: return
        if (useAudioFocus) {
            requestDuckFocus()
        }
        if (chosenCode != activeVoiceCode) {
            val locale = when (chosenCode) {
                "uz" -> Locale("uz", "UZ")
                "ru" -> Locale("ru", "RU")
                else -> Locale.US
            }
            tts?.setLanguage(locale)
            activeVoiceCode = chosenCode
        }
        tts?.speak(text, TextToSpeech.QUEUE_ADD, null, "nav_${System.currentTimeMillis()}")
        if (useAudioFocus) {
            mainHandler.removeCallbacks(releaseFocusRunnable)
            mainHandler.postDelayed(releaseFocusRunnable, 4500L)
        }
    }

    fun resolveVoiceCode(appLang: AppLanguage, voiceLang: VoiceLanguage): String? {
        val preferred = when (voiceLang) {
            VoiceLanguage.UZ -> "uz"
            VoiceLanguage.RU -> "ru"
            VoiceLanguage.EN -> "en"
            VoiceLanguage.AUTO -> when (appLang) {
                AppLanguage.UZ, AppLanguage.KAA -> "uz"
                AppLanguage.RU -> "ru"
                AppLanguage.EN -> "en"
            }
        }
        return when (preferred) {
            "uz" -> when {
                hasUzTts -> "uz"
                hasRuTts -> "ru"
                hasEnTts -> "en"
                else -> null
            }
            "ru" -> when {
                hasRuTts -> "ru"
                hasEnTts -> "en"
                hasUzTts -> "uz"
                else -> null
            }
            else -> when {
                hasEnTts -> "en"
                hasRuTts -> "ru"
                hasUzTts -> "uz"
                else -> null
            }
        }
    }

    private val releaseFocusRunnable = Runnable { abandonAudioFocus() }

    private fun requestDuckFocus() {
        if (currentFocusRequest != null) return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs)
            .setAcceptsDelayedFocusGain(false)
            .build()
        val res = audioManager.requestAudioFocus(req)
        if (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            currentFocusRequest = req
        }
    }

    private fun abandonAudioFocus() {
        val req = currentFocusRequest ?: return
        runCatching { audioManager.abandonAudioFocusRequest(req) }
        currentFocusRequest = null
    }

    private fun buildSpeechText(alert: RadarAlert, code: String): String {
        val limit = alert.effectiveSpeedLimit
        val dist = alert.distanceMeters
        val rearSuffix = if (alert.isRearPostPass) {
            when (code) {
                "ru" -> ", контроль в спину"
                "en" -> ", rear camera"
                else -> ", orqadan nazorat"
            }
        } else {
            ""
        }
        val avgSuffix = if (alert.avgZoneSpeedKmh > 0) {
            when (code) {
                "ru" -> ", средняя скорость ${alert.avgZoneSpeedKmh}"
                "en" -> ", average speed ${alert.avgZoneSpeedKmh}"
                else -> ", o'rtacha tezlik ${alert.avgZoneSpeedKmh}"
            }
        } else {
            ""
        }
        return when (code) {
            "ru" -> when (alert.stage) {
                AlertStage.OVERSPEED -> "Снизьте скорость! Ограничение $limit$avgSuffix"
                AlertStage.NEAR -> "Внимание! ${alert.camera.type.labelRu}, $dist метров, лимит $limit$rearSuffix$avgSuffix"
                AlertStage.FAR -> "Впереди ${alert.camera.type.labelRu}, $dist метров, ограничение $limit$rearSuffix$avgSuffix"
            }
            "en" -> when (alert.stage) {
                AlertStage.OVERSPEED -> "Slow down! Speed limit $limit$avgSuffix"
                AlertStage.NEAR -> "Attention! ${alert.camera.type.labelEn}, $dist meters, limit $limit$rearSuffix$avgSuffix"
                AlertStage.FAR -> "Ahead ${alert.camera.type.labelEn}, $dist meters, speed limit $limit$rearSuffix$avgSuffix"
            }
            else -> when (alert.stage) {
                AlertStage.OVERSPEED -> "Diqqat! Tezlikni pasaytiring, cheklov $limit$avgSuffix"
                AlertStage.NEAR -> "Yaqinlashdi! ${alert.camera.type.labelUz}, $dist metr, cheklov $limit$rearSuffix$avgSuffix"
                AlertStage.FAR -> "Oldinda ${alert.camera.type.labelUz}, $dist metr, cheklov $limit$rearSuffix$avgSuffix"
            }
        }
    }

    private fun vibrateForStage(stage: AlertStage) {
        val vib = vibrator ?: return
        val duration = when (stage) {
            AlertStage.OVERSPEED -> 320L
            AlertStage.NEAR -> 200L
            AlertStage.FAR -> 120L
        }
        vib.vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    fun release() {
        mainHandler.removeCallbacks(releaseFocusRunnable)
        abandonAudioFocus()
        tts?.stop()
        tts?.shutdown()
        tts = null
        toneGenerator?.release()
    }
}
