package uz.nukus.antiradar.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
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
import uz.nukus.antiradar.model.CameraType
import java.util.ArrayDeque
import java.util.Locale

class AlertAudioManager(context: Context) : TextToSpeech.OnInitListener {

    private val appCtx = context.applicationContext
    private val audioManager = appCtx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = TextToSpeech(appCtx, this)
    private var ttsReady = false
    private var hasUzTts = false
    private var hasRuTts = false
    private var hasEnTts = false
    private var activeVoiceCode: String? = null
    private var currentFocusRequest: AudioFocusRequest? = null

    private val assetQueue = ArrayDeque<String>()
    private var activePlayer: MediaPlayer? = null
    private var isPlayingAsset = false
    private var activeIsRadarAlert = false

    private val availableAssetClips: Set<String> = runCatching {
        val set = HashSet<String>()
        fun isAudio(n: String) = n.endsWith(".mp3") || n.endsWith(".wav") || n.endsWith(".ogg")
        appCtx.assets.list("voice")?.forEach { name ->
            if (isAudio(name)) set.add("voice/$name")
        }
        for (langDir in listOf("uz", "ru")) {
            appCtx.assets.list("voice/$langDir")?.forEach { name ->
                if (isAudio(name)) set.add("voice/$langDir/$name")
            }
        }
        set
    }.getOrDefault(emptySet())

    private fun resolveToneAsset(baseName: String): String? {
        for (ext in listOf("wav", "mp3", "ogg")) {
            val candidate = "voice/$baseName.$ext"
            if (candidate in availableAssetClips) return candidate
        }
        return null
    }

    @Volatile
    private var released = false

    private val toneGenerator = runCatching {
        ToneGenerator(AudioManager.STREAM_ALARM, 95)
    }.getOrNull()

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val vm = appCtx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        vm?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        appCtx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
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
                    mainHandler.post { if (!isPlayingAsset) abandonAudioFocus() }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    mainHandler.post { if (!isPlayingAsset) abandonAudioFocus() }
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

        mainHandler.post {
            if (released) return@post
            vibrateForStage(alert.stage)
            if (useAudioFocus) {
                requestDuckFocus()
            }

            if (soundMode == SoundMode.BEEP_ONLY) {
                val beepClip = resolveToneAsset(if (alert.isOverspeed) "beep" else "chime")
                if (beepClip != null) {
                    playAssetSequence(listOf(beepClip), useAudioFocus, isRadarAlert = true)
                } else {
                    val (tone, dur) = when (alert.stage) {
                        AlertStage.OVERSPEED -> ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD to 360
                        AlertStage.NEAR -> ToneGenerator.TONE_PROP_ACK to 220
                        AlertStage.FAR -> ToneGenerator.TONE_PROP_BEEP2 to 180
                    }
                    toneGenerator?.startTone(tone, dur)
                    if (useAudioFocus) scheduleFocusRelease(650L)
                }
                return@post
            }

            val packLang = resolvePackLang(appLanguage, voiceLanguage)
            if (packLang != null) {
                val clips = buildRadarAssetQueue(alert, packLang)
                if (clips.isNotEmpty()) {
                    playAssetSequence(clips, useAudioFocus, isRadarAlert = true)
                    return@post
                }
            }

            val (tone, durationMs) = when (alert.stage) {
                AlertStage.OVERSPEED -> ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD to 380
                AlertStage.NEAR -> ToneGenerator.TONE_PROP_ACK to 240
                AlertStage.FAR -> ToneGenerator.TONE_PROP_BEEP2 to 180
            }
            toneGenerator?.startTone(tone, durationMs)

            if (ttsReady) {
                val chosenCode = resolveVoiceCode(appLanguage, voiceLanguage)
                if (chosenCode != null) {
                    applyTtsLocale(chosenCode)
                    val text = buildSpeechText(alert, chosenCode)
                    tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "${alert.camera.id}_${alert.stage.name}")
                    scheduleFocusRelease(4500L)
                    return@post
                }
            }

            if (useAudioFocus) scheduleFocusRelease(650L)
        }
    }

    fun playSafetyReminder(
        clipName: String,
        fallbackTextUz: String,
        fallbackTextRu: String,
        fallbackTextEn: String,
        soundMode: SoundMode,
        useAudioFocus: Boolean,
        appLanguage: AppLanguage,
        voiceLanguage: VoiceLanguage,
        muteDuringCall: Boolean = true
    ) {
        if (soundMode != SoundMode.VOICE_AND_BEEP) return
        if (muteDuringCall && isInPhoneCall()) return
        mainHandler.post {
            if (released) return@post
            if (isPlayingAsset && activeIsRadarAlert) {
                mainHandler.postDelayed({
                    playSafetyReminder(
                        clipName, fallbackTextUz, fallbackTextRu, fallbackTextEn, soundMode,
                        useAudioFocus, appLanguage, voiceLanguage, muteDuringCall
                    )
                }, 6_000L)
                return@post
            }
            val packLang = resolvePackLang(appLanguage, voiceLanguage)
            val path = if (packLang != null) "voice/$packLang/$clipName.mp3" else ""
            if (path in availableAssetClips) {
                if (useAudioFocus) requestDuckFocus()
                val clips = listOfNotNull(resolveToneAsset("chime"), path)
                playAssetSequence(clips, useAudioFocus)
            } else if (ttsReady) {
                if (useAudioFocus) requestDuckFocus()
                val code = resolveVoiceCode(appLanguage, voiceLanguage) ?: "uz"
                applyTtsLocale(code)
                val msg = when (code) {
                    "ru" -> fallbackTextRu
                    "en" -> fallbackTextEn
                    else -> fallbackTextUz
                }
                tts?.speak(msg, TextToSpeech.QUEUE_ADD, null, "safety_${System.currentTimeMillis()}")
                if (useAudioFocus) scheduleFocusRelease(4500L)
            }
        }
    }

    fun speakNavigation(
        text: String,
        useAudioFocus: Boolean,
        appLanguage: AppLanguage,
        voiceLanguage: VoiceLanguage,
        maneuverType: String? = null,
        modifier: String? = null,
        distanceBucketMeters: Int = 0,
        muteDuringCall: Boolean = true,
        retriesLeft: Int = 4
    ) {
        if (text.isBlank()) return
        if (muteDuringCall && isInPhoneCall()) return
        mainHandler.post {
            if (released) return@post
            if (isPlayingAsset && activeIsRadarAlert) {
                // Say the turn right after the radar warning; its distance is out of date by then
                if (retriesLeft > 0) {
                    mainHandler.postDelayed({
                        speakNavigation(
                            text, useAudioFocus, appLanguage, voiceLanguage, maneuverType, modifier,
                            0, muteDuringCall, retriesLeft - 1
                        )
                    }, 1_200L)
                }
                return@post
            }
            val packLang = resolvePackLang(appLanguage, voiceLanguage)
            if (packLang != null && maneuverType != null) {
                val navClip = resolveNavAssetClip(packLang, maneuverType, modifier.orEmpty())
                if (navClip != null && navClip in availableAssetClips) {
                    val seq = if (distanceBucketMeters > 0) {
                        val distPath = "voice/$packLang/cam_$distanceBucketMeters.mp3"
                        if (distPath in availableAssetClips) listOf(distPath, navClip) else listOf(navClip)
                    } else {
                        listOf(navClip)
                    }
                    if (useAudioFocus) requestDuckFocus()
                    playAssetSequence(seq, useAudioFocus, isRadarAlert = false)
                    return@post
                }
            }

            if (!ttsReady) return@post
            val chosenCode = resolveVoiceCode(appLanguage, voiceLanguage) ?: return@post
            if (useAudioFocus) requestDuckFocus()
            applyTtsLocale(chosenCode)
            tts?.speak(text, TextToSpeech.QUEUE_ADD, null, "nav_${System.currentTimeMillis()}")
            if (useAudioFocus) scheduleFocusRelease(4500L)
        }
    }

    private fun resolvePackLang(appLang: AppLanguage, voiceLang: VoiceLanguage): String? {
        val wanted = when (voiceLang) {
            VoiceLanguage.UZ -> "uz"
            VoiceLanguage.RU -> "ru"
            VoiceLanguage.EN -> return null
            VoiceLanguage.AUTO -> when (appLang) {
                AppLanguage.UZ, AppLanguage.KAA -> "uz"
                AppLanguage.RU -> "ru"
                AppLanguage.EN -> return null
            }
        }
        return if ("voice/$wanted/attention.mp3" in availableAssetClips) wanted else null
    }

    private fun buildRadarAssetQueue(alert: RadarAlert, lang: String): List<String> {
        val list = ArrayList<String>(4)
        val beep = resolveToneAsset(if (alert.isOverspeed) "beep" else "chime")
        if (beep != null) list.add(beep)

        if (alert.isOverspeed) {
            val ov = if (alert.avgZoneSpeedKmh > 0) {
                "voice/$lang/zone_overspeed.mp3"
            } else {
                "voice/$lang/overspeed.mp3"
            }
            val slow = "voice/$lang/slow_down.mp3"
            if (ov in availableAssetClips) list.add(ov)
            if (slow in availableAssetClips) list.add(slow)
            return list
        }

        val typeClip = when (alert.camera.type) {
            CameraType.SPEED -> "stationary.mp3"
            CameraType.RED_LIGHT -> "light_cam.mp3"
            CameraType.LANE_CAM -> "lane_cam.mp3"
            CameraType.NO_STOP -> "no_stop.mp3"
            CameraType.SCHOOL_ZONE -> "school.mp3"
            CameraType.MOBILE_ZONE, CameraType.POLICE_POST -> "mobile.mp3"
            CameraType.AVERAGE_ZONE -> "zone_enter.mp3"
            CameraType.DUMMY_RADAR -> "dummy.mp3"
            CameraType.SPEED_BUMP -> "bump.mp3"
            CameraType.PEDESTRIAN_CROSS -> "crosswalk.mp3"
            CameraType.RAILWAY_CROSS -> "railway.mp3"
            CameraType.DANGER_TURN -> "danger.mp3"
        }
        val fullType = "voice/$lang/$typeClip"
        if (fullType in availableAssetClips) list.add(fullType)

        if (alert.stage == AlertStage.FAR && !alert.isRearPostPass) {
            val bucket = (((alert.distanceMeters + 25) / 50) * 50).coerceIn(50, 1000)
            val distPath = "voice/$lang/cam_$bucket.mp3"
            if (distPath in availableAssetClips) list.add(distPath)
        }

        if (!alert.camera.type.isHazardOnly) {
            val limRounded = ((alert.effectiveSpeedLimit + 5) / 10) * 10
            val limitPath = "voice/$lang/limit_$limRounded.mp3"
            if (limitPath in availableAssetClips) list.add(limitPath)
        }

        return list
    }

    private fun resolveNavAssetClip(lang: String, type: String, mod: String): String? {
        val name = when {
            type == "arrive_soon" -> "arrive_soon.mp3"
            type == "arrive" -> "arrived.mp3"
            type == "roundabout" || type == "rotary" -> "roundabout.mp3"
            mod.contains("uturn") -> "uturn.mp3"
            mod.contains("sharp left") -> "sharp_left.mp3"
            mod.contains("slight left") -> "keep_left.mp3"
            mod.contains("left") -> "turn_left.mp3"
            mod.contains("sharp right") -> "sharp_right.mp3"
            mod.contains("slight right") -> "keep_right.mp3"
            mod.contains("right") -> "turn_right.mp3"
            else -> "straight.mp3"
        }
        return "voice/$lang/$name"
    }

    private fun playAssetSequence(
        paths: List<String>,
        releaseFocusWhenDone: Boolean,
        isRadarAlert: Boolean = false
    ) {
        if (paths.isEmpty()) return
        stopActiveAssetPlayer()
        runCatching { tts?.stop() } // never two voices at once
        activeIsRadarAlert = isRadarAlert
        assetQueue.clear()
        assetQueue.addAll(paths)
        playNextAssetInQueue(releaseFocusWhenDone)
    }

    private fun playNextAssetInQueue(releaseFocusWhenDone: Boolean) {
        val next = assetQueue.pollFirst()
        if (next == null) {
            isPlayingAsset = false
            activeIsRadarAlert = false
            if (releaseFocusWhenDone) scheduleFocusRelease(250L)
            return
        }
        isPlayingAsset = true
        var createdMp: MediaPlayer? = null
        runCatching {
            val afd = appCtx.assets.openFd(next)
            val mp = MediaPlayer().also { createdMp = it }.apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                afd.use { fd ->
                    setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
                }
                setOnCompletionListener { finished ->
                    runCatching { finished.release() }
                    if (activePlayer === finished) activePlayer = null
                    playNextAssetInQueue(releaseFocusWhenDone)
                }
                setOnErrorListener { failed, _, _ ->
                    runCatching { failed.release() }
                    if (activePlayer === failed) activePlayer = null
                    playNextAssetInQueue(releaseFocusWhenDone)
                    true
                }
                prepare()
                start()
            }
            activePlayer = mp
        }.onFailure {
            runCatching { createdMp?.release() }
            playNextAssetInQueue(releaseFocusWhenDone)
        }
    }

    private fun stopActiveAssetPlayer() {
        runCatching {
            activePlayer?.stop()
            activePlayer?.release()
        }
        activePlayer = null
        isPlayingAsset = false
        activeIsRadarAlert = false
    }

    private fun applyTtsLocale(code: String) {
        if (code != activeVoiceCode) {
            val locale = when (code) {
                "uz" -> Locale("uz", "UZ")
                "ru" -> Locale("ru", "RU")
                else -> Locale.US
            }
            tts?.setLanguage(locale)
            activeVoiceCode = code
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

    private fun scheduleFocusRelease(delayMs: Long) {
        mainHandler.removeCallbacks(releaseFocusRunnable)
        mainHandler.postDelayed(releaseFocusRunnable, delayMs)
    }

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
        released = true
        mainHandler.removeCallbacks(releaseFocusRunnable)
        mainHandler.post {
            stopActiveAssetPlayer()
            assetQueue.clear()
        }
        abandonAudioFocus()
        tts?.stop()
        tts?.shutdown()
        tts = null
        toneGenerator?.release()
    }
}
