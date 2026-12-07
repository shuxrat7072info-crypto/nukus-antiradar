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
import uz.nukus.antiradar.engine.RadarAlert
import java.util.Locale

class AlertAudioManager(context: Context) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var ttsReady = false
    private val toneGenerator = runCatching {
        ToneGenerator(AudioManager.STREAM_ALARM, 90)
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
                tts?.setLanguage(Locale("ru", "RU"))
            }
            tts?.setSpeechRate(1.08f)
            ttsReady = true
        }
    }

    fun playAlert(alert: RadarAlert, soundMode: SoundMode) {
        if (soundMode == SoundMode.MUTE) return

        vibrateShort(alert.isOverspeed)

        val tone = if (alert.isOverspeed) ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD else ToneGenerator.TONE_PROP_BEEP2
        val duration = if (alert.isOverspeed) 350 else 180
        toneGenerator?.startTone(tone, duration)

        if (soundMode == SoundMode.VOICE_AND_BEEP && ttsReady) {
            val text = if (alert.isOverspeed) {
                "Diqqat! Oldinda radar, cheklov ${alert.camera.speedLimit}. Tezlikni pasaytiring"
            } else {
                "Oldinda kamera, ${alert.distanceMeters} metr, cheklov ${alert.camera.speedLimit}"
            }
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, alert.camera.id)
        }
    }

    private fun vibrateShort(urgent: Boolean) {
        val vib = vibrator ?: return
        val duration = if (urgent) 300L else 140L
        vib.vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    fun release() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        toneGenerator?.release()
    }
}
