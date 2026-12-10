package uz.nukus.antiradar.audio

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import uz.nukus.antiradar.data.SoundMode
import uz.nukus.antiradar.engine.AlertStage
import uz.nukus.antiradar.engine.RadarAlert
import java.util.Locale

class AlertAudioManager(context: Context) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var ttsReady = false
    private var useRussianFallback = false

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
        }
    }

    fun playAlert(alert: RadarAlert, soundMode: SoundMode) {
        if (soundMode == SoundMode.MUTE) return

        vibrateForStage(alert.stage)

        val (tone, durationMs) = when (alert.stage) {
            AlertStage.OVERSPEED -> ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD to 380
            AlertStage.NEAR -> ToneGenerator.TONE_PROP_ACK to 240
            AlertStage.FAR -> ToneGenerator.TONE_PROP_BEEP2 to 180
        }
        toneGenerator?.startTone(tone, durationMs)

        if (soundMode == SoundMode.VOICE_AND_BEEP && ttsReady) {
            val text = buildSpeechText(alert)
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "${alert.camera.id}_${alert.stage.name}")
        }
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
        tts?.stop()
        tts?.shutdown()
        tts = null
        toneGenerator?.release()
    }
}
