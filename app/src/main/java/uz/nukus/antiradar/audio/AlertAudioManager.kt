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
import uz.nukus.antiradar.data.SoundMode
import uz.nukus.antiradar.engine.AlertStage
import uz.nukus.antiradar.engine.RadarAlert
import java.util.Locale

class AlertAudioManager(context: Context) : TextToSpeech.OnInitListener {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var ttsReady = false
    private var useRussianFallback = false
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
            val uzResult = tts?.setLanguage(Locale("uz", "UZ"))
            if (uzResult == TextToSpeech.LANG_MISSING_DATA || uzResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                val ruResult = tts?.setLanguage(Locale("ru", "RU"))
                useRussianFallback =
                    ruResult != TextToSpeech.LANG_MISSING_DATA && ruResult != TextToSpeech.LANG_NOT_SUPPORTED
                ttsReady = useRussianFallback
            } else {
                useRussianFallback = false
                ttsReady = true
            }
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

    fun playAlert(alert: RadarAlert, soundMode: SoundMode, useAudioFocus: Boolean) {
        if (soundMode == SoundMode.MUTE) return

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
            val text = buildSpeechText(alert)
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "${alert.camera.id}_${alert.stage.name}")
            mainHandler.removeCallbacks(releaseFocusRunnable)
            mainHandler.postDelayed(releaseFocusRunnable, 4500L)
        } else if (useAudioFocus) {
            mainHandler.removeCallbacks(releaseFocusRunnable)
            mainHandler.postDelayed(releaseFocusRunnable, 600L)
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

    private fun buildSpeechText(alert: RadarAlert): String {
        val limit = alert.camera.speedLimit
        val dist = alert.distanceMeters
        return if (useRussianFallback) {
            when (alert.stage) {
                AlertStage.OVERSPEED -> "Снизьте скорость! Ограничение $limit"
                AlertStage.NEAR -> "Внимание! ${alert.camera.type.labelRu}, $dist метров, лимит $limit"
                AlertStage.FAR -> "Впереди ${alert.camera.type.labelRu}, $dist метров, ограничение $limit"
            }
        } else {
            when (alert.stage) {
                AlertStage.OVERSPEED -> "Diqqat! Tezlikni pasaytiring, cheklov $limit"
                AlertStage.NEAR -> "Yaqinlashdi! ${alert.camera.type.labelUz}, $dist metr, cheklov $limit"
                AlertStage.FAR -> "Oldinda ${alert.camera.type.labelUz}, $dist metr, cheklov $limit"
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
