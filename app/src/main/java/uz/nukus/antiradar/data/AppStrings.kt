package uz.nukus.antiradar.data

import uz.nukus.antiradar.model.CameraType

enum class AppLanguage(val code: String, val shortCode: String, val displayName: String) {
    UZ("uz", "UZ", "O'zbekcha"),
    KAA("kaa", "QQ", "Qoraqalpoqsha"),
    RU("ru", "RU", "Русский"),
    EN("en", "EN", "English");

    companion object {
        fun fromCode(code: String?): AppLanguage {
            return entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: UZ
        }
    }
}

enum class VoiceLanguage(val code: String, val displayName: String) {
    AUTO("auto", "Avto"),
    UZ("uz", "O'zbekcha"),
    RU("ru", "Русский"),
    EN("en", "English");

    companion object {
        fun fromCode(code: String?): VoiceLanguage {
            return entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: AUTO
        }
    }
}

object AppStrings {

    fun tabRadar(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Radar"
        AppLanguage.KAA -> "Radar"
        AppLanguage.RU -> "Радар"
        AppLanguage.EN -> "Radar"
    }

    fun tabMap(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Xarita"
        AppLanguage.KAA -> "Karta"
        AppLanguage.RU -> "Карта"
        AppLanguage.EN -> "Map"
    }

    fun tabCameras(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Kameralar"
        AppLanguage.KAA -> "Kameralar"
        AppLanguage.RU -> "Камеры"
        AppLanguage.EN -> "Cameras"
    }

    fun statusHeader(l: AppLanguage, running: Boolean, total: Int) = when (l) {
        AppLanguage.UZ -> if (running) "Faol • O'zbekiston ($total ta)" else "O'chiq • O'zbekiston ($total ta)"
        AppLanguage.KAA -> if (running) "Aktiv • Ózbekstan ($total)" else "Óshirilgen • Ózbekstan ($total)"
        AppLanguage.RU -> if (running) "Активен • Узбекистан ($total)" else "Выключен • Узбекистан ($total)"
        AppLanguage.EN -> if (running) "Active • Uzbekistan ($total)" else "Stopped • Uzbekistan ($total)"
    }

    fun gpsOff(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "RADAR O'CHIQ"
        AppLanguage.KAA -> "RADAR ÓSHIK"
        AppLanguage.RU -> "РАДАР ВЫКЛЮЧЕН"
        AppLanguage.EN -> "RADAR OFF"
    }

    fun gpsActive(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "GPS FAOL"
        AppLanguage.KAA -> "GPS AKTIV"
        AppLanguage.RU -> "GPS АКТИВЕН"
        AppLanguage.EN -> "GPS ACTIVE"
    }

    fun gpsSearching(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "GPS QIDIRILMOQDA..."
        AppLanguage.KAA -> "GPS IZLENBEKTE..."
        AppLanguage.RU -> "ПОИСК GPS..."
        AppLanguage.EN -> "SEARCHING GPS..."
    }

    fun speedUnit(l: AppLanguage, isHighway: Boolean, rangeM: Int) = when (l) {
        AppLanguage.UZ -> "km/soat • ${if (isHighway) "Trassa" else "Shahar"} (${rangeM}m)"
        AppLanguage.KAA -> "km/saat • ${if (isHighway) "Trassa" else "Qala"} (${rangeM}m)"
        AppLanguage.RU -> "км/ч • ${if (isHighway) "Трасса" else "Город"} (${rangeM}м)"
        AppLanguage.EN -> "km/h • ${if (isHighway) "Highway" else "City"} (${rangeM}m)"
    }

    fun safeBadge(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "XAVFSIZ"
        AppLanguage.KAA -> "QÁWIPSIZ"
        AppLanguage.RU -> "БЕЗОПАСНО"
        AppLanguage.EN -> "CLEAR"
    }

    fun noCameraTitle(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Yaqin orada kamera yo'q"
        AppLanguage.KAA -> "Jaqın jerde kamera joq"
        AppLanguage.RU -> "Камер поблизости нет"
        AppLanguage.EN -> "No cameras nearby"
    }

    fun noCameraSubtitle(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "O'zbekiston bo'ylab xavfsiz harakat"
        AppLanguage.KAA -> "Ózbekstan boylap qáwipsiz háreket"
        AppLanguage.RU -> "Безопасного пути по Узбекистану"
        AppLanguage.EN -> "Drive safely across Uzbekistan"
    }

    fun overspeedTag(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "TEZLIK OSHDI!"
        AppLanguage.KAA -> "TEZLIK ASTI!"
        AppLanguage.RU -> "ПРЕВЫШЕНИЕ!"
        AppLanguage.EN -> "OVERSPEED!"
    }

    fun nearTag(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "JUDA YAQIN"
        AppLanguage.KAA -> "JÚDÁ JAQIN"
        AppLanguage.RU -> "ОЧЕНЬ БЛИЗКО"
        AppLanguage.EN -> "VERY CLOSE"
    }

    fun farTag(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "OLDINDA"
        AppLanguage.KAA -> "ALDINDA"
        AppLanguage.RU -> "ВПЕРЕДИ"
        AppLanguage.EN -> "AHEAD"
    }

    fun slowDownText(l: AppLanguage, dist: Int) = when (l) {
        AppLanguage.UZ -> "TEZLIKNI PASAYTIRING! Masofa: $dist m"
        AppLanguage.KAA -> "TEZLIKTI PÁSEYTIŃ! Aralıq: $dist m"
        AppLanguage.RU -> "СНИЗЬТЕ СКОРОСТЬ! Дистанция: $dist м"
        AppLanguage.EN -> "SLOW DOWN! Distance: $dist m"
    }

    fun approachText(l: AppLanguage, dist: Int, limit: Int) = when (l) {
        AppLanguage.UZ -> "Masofa: $dist m • Cheklov: $limit km/h"
        AppLanguage.KAA -> "Aralıq: $dist m • Sheklew: $limit km/h"
        AppLanguage.RU -> "Дистанция: $dist м • Лимит: $limit км/ч"
        AppLanguage.EN -> "Distance: $dist m • Limit: $limit km/h"
    }

    fun btnStartRadar(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Radarni yoqish"
        AppLanguage.KAA -> "Radardı qosıw"
        AppLanguage.RU -> "Включить радар"
        AppLanguage.EN -> "Start Radar"
    }

    fun btnStopRadar(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Radarni o'chirish"
        AppLanguage.KAA -> "Radardı óshiriw"
        AppLanguage.RU -> "Выключить радар"
        AppLanguage.EN -> "Stop Radar"
    }

    fun btnOverlay(l: AppLanguage, active: Boolean) = when (l) {
        AppLanguage.UZ -> if (active) "Suzuvchi oyna: YOQILGAN" else "Suzuvchi oyna: O'CHIQ"
        AppLanguage.KAA -> if (active) "Qalqıwshı áynegi: QOSILǴAN" else "Qalqıwshı áynegi: ÓSHIK"
        AppLanguage.RU -> if (active) "Мини-окно: ВКЛ" else "Мини-окно: ВЫКЛ"
        AppLanguage.EN -> if (active) "Overlay: ON" else "Overlay: OFF"
    }

    fun btnHudMirror(l: AppLanguage, on: Boolean) = when (l) {
        AppLanguage.UZ -> if (on) "HUD Ko'zgu: ON" else "HUD Ko'zgu: OFF"
        AppLanguage.KAA -> if (on) "HUD Aynası: ON" else "HUD Aynası: OFF"
        AppLanguage.RU -> if (on) "HUD Зеркало: ВКЛ" else "HUD Зеркало: ВЫКЛ"
        AppLanguage.EN -> if (on) "HUD Mirror: ON" else "HUD Mirror: OFF"
    }

    fun btnAddCamera(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Shu yerga kamera qo'shish"
        AppLanguage.KAA -> "Usı jerge kamera qosıw"
        AppLanguage.RU -> "Добавить камеру здесь"
        AppLanguage.EN -> "Add Camera Here"
    }

    fun hintRadar(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Maslahat: Kechasi 'HUD Ko'zgu'ni yoqib telefonni old oyna tagiga qo'yishingiz mumkin."
        AppLanguage.KAA -> "Keńes: Túnde 'HUD Aynası'n qosıp telefondı aldıńǵı áynektiń túbine qoyıwıńız múmkin."
        AppLanguage.RU -> "Совет: Ночью включите «HUD Зеркало» для проекции скорости на лобовое стекло."
        AppLanguage.EN -> "Tip: At night, turn on HUD Mirror to project speed onto the windshield."
    }

    fun settingsTitle(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Sozlamalar"
        AppLanguage.KAA -> "Sazlawlar"
        AppLanguage.RU -> "Настройки"
        AppLanguage.EN -> "Settings"
    }

    fun themeLabel(l: AppLanguage, night: Boolean) = when (l) {
        AppLanguage.UZ -> if (night) "Tun" else "Kun"
        AppLanguage.KAA -> if (night) "Tún" else "Kún"
        AppLanguage.RU -> if (night) "Ночь" else "День"
        AppLanguage.EN -> if (night) "Night" else "Day"
    }

    fun soundModeLabel(l: AppLanguage, mode: SoundMode) = when (l) {
        AppLanguage.UZ -> when (mode) {
            SoundMode.VOICE_AND_BEEP -> "Ovoz + Signal"
            SoundMode.BEEP_ONLY -> "Faqat Signal"
            SoundMode.MUTE -> "Ovoz o'chiq"
        }
        AppLanguage.KAA -> when (mode) {
            SoundMode.VOICE_AND_BEEP -> "Dawıs + Signal"
            SoundMode.BEEP_ONLY -> "Tek Signal"
            SoundMode.MUTE -> "Dawıssız"
        }
        AppLanguage.RU -> when (mode) {
            SoundMode.VOICE_AND_BEEP -> "Голос + Звук"
            SoundMode.BEEP_ONLY -> "Только звук"
            SoundMode.MUTE -> "Без звука"
        }
        AppLanguage.EN -> when (mode) {
            SoundMode.VOICE_AND_BEEP -> "Voice + Beep"
            SoundMode.BEEP_ONLY -> "Beep Only"
            SoundMode.MUTE -> "Muted"
        }
    }

    fun searchHint(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Qidiruv: shahar, ko'cha, turi yoki tezlik (masalan Nukus)"
        AppLanguage.KAA -> "Izlew: qala, kóshe, túri yamasa tezlik (mısalı Nókis)"
        AppLanguage.RU -> "Поиск: город, улица, тип или лимит (напр. Нукус)"
        AppLanguage.EN -> "Search: city, street, type, or limit (e.g. Nukus)"
    }

    fun cameraLabel(type: CameraType, l: AppLanguage): String = when (l) {
        AppLanguage.UZ -> type.labelUz
        AppLanguage.KAA -> type.labelKaa
        AppLanguage.RU -> type.labelRu
        AppLanguage.EN -> type.labelEn
    }

    fun voiceLangDisplay(v: VoiceLanguage, l: AppLanguage): String = when (v) {
        VoiceLanguage.AUTO -> when (l) {
            AppLanguage.UZ -> "Ovoz: Avto"
            AppLanguage.KAA -> "Dawıs: Avto"
            AppLanguage.RU -> "Голос: Авто"
            AppLanguage.EN -> "Voice: Auto"
        }
        VoiceLanguage.UZ -> "Ovoz: O'zbek"
        VoiceLanguage.RU -> "Голос: Русский"
        VoiceLanguage.EN -> "Voice: English"
    }

    fun appLangDisplay(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Til: O'zbekcha"
        AppLanguage.KAA -> "Til: Qoraqalpoqsha"
        AppLanguage.RU -> "Язык: Русский"
        AppLanguage.EN -> "Language: English"
    }
}
