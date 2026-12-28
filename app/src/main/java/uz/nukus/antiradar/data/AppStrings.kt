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

    fun tabReports(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Hisobot"
        AppLanguage.KAA -> "Esabat"
        AppLanguage.RU -> "Отчёты"
        AppLanguage.EN -> "Reports"
    }

    fun statusHeader(l: AppLanguage, running: Boolean, total: Int, region: String = "O'zbekiston") = when (l) {
        AppLanguage.UZ -> if (running) "Faol • $region ($total)" else "O'chiq • $region ($total)"
        AppLanguage.KAA -> if (running) "Aktiv • $region ($total)" else "Óshirilgen • $region ($total)"
        AppLanguage.RU -> if (running) "Активен • $region ($total)" else "Выключен • $region ($total)"
        AppLanguage.EN -> if (running) "Active • $region ($total)" else "Stopped • $region ($total)"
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

    fun themeModeLabel(l: AppLanguage, mode: ThemeMode) = when (l) {
        AppLanguage.UZ -> when (mode) {
            ThemeMode.AUTO -> "Avto"
            ThemeMode.NIGHT -> "Tun"
            ThemeMode.DAY -> "Kun"
        }
        AppLanguage.KAA -> when (mode) {
            ThemeMode.AUTO -> "Avto"
            ThemeMode.NIGHT -> "Tún"
            ThemeMode.DAY -> "Kún"
        }
        AppLanguage.RU -> when (mode) {
            ThemeMode.AUTO -> "Авто"
            ThemeMode.NIGHT -> "Ночь"
            ThemeMode.DAY -> "День"
        }
        AppLanguage.EN -> when (mode) {
            ThemeMode.AUTO -> "Auto"
            ThemeMode.NIGHT -> "Night"
            ThemeMode.DAY -> "Day"
        }
    }

    fun searchPlaceHint(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Qayerga?"
        AppLanguage.KAA -> "Qayaqqa?"
        AppLanguage.RU -> "Куда?"
        AppLanguage.EN -> "Where to?"
    }

    fun homeLabel(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Uy"
        AppLanguage.KAA -> "Úy"
        AppLanguage.RU -> "Дом"
        AppLanguage.EN -> "Home"
    }

    fun workLabel(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Ish"
        AppLanguage.KAA -> "Jumıs"
        AppLanguage.RU -> "Работа"
        AppLanguage.EN -> "Work"
    }

    fun offlineSaveLabel(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Oflayn"
        AppLanguage.KAA -> "Oflayn"
        AppLanguage.RU -> "Офлайн"
        AppLanguage.EN -> "Offline"
    }

    fun arrivedMessage(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Manzilga yetib keldingiz"
        AppLanguage.KAA -> "Mánzilge jetip keldińiz"
        AppLanguage.RU -> "Вы прибыли в пункт назначения"
        AppLanguage.EN -> "You have arrived at your destination"
    }

    fun turnArrow(type: String, modifier: String): String {
        if (type == "arrive") return "🏁"
        if (type == "roundabout" || type == "rotary") return "↻"
        return when {
            modifier.contains("uturn") -> "↶"
            modifier.contains("sharp left") -> "↙"
            modifier.contains("slight left") -> "↖"
            modifier.contains("left") -> "⬅"
            modifier.contains("sharp right") -> "↘"
            modifier.contains("slight right") -> "↗"
            modifier.contains("right") -> "➡"
            else -> "⬆"
        }
    }

    fun maneuverAction(type: String, modifier: String, langCode: String): String {
        if (type == "arrive") {
            return when (langCode) {
                "ru" -> "Вы прибыли"
                "en" -> "Arrive at destination"
                "kaa" -> "Mánzilge jetesiz"
                else -> "Manzilga yetasiz"
            }
        }
        if (type == "roundabout" || type == "rotary") {
            return when (langCode) {
                "ru" -> "Круговое движение"
                "en" -> "Enter roundabout"
                "kaa" -> "Aylanba jol"
                else -> "Aylanma yo'l"
            }
        }
        return when {
            modifier.contains("uturn") -> when (langCode) {
                "ru" -> "Разворот"
                "en" -> "Make a U-turn"
                "kaa" -> "Kerige burılıń"
                else -> "Orqaga qayriling"
            }
            modifier.contains("left") -> when (langCode) {
                "ru" -> "Поверните налево"
                "en" -> "Turn left"
                "kaa" -> "Shepke burılıń"
                else -> "Chapga buriling"
            }
            modifier.contains("right") -> when (langCode) {
                "ru" -> "Поверните направо"
                "en" -> "Turn right"
                "kaa" -> "Ońǵa burılıń"
                else -> "O'ngga buriling"
            }
            else -> when (langCode) {
                "ru" -> "Двигайтесь прямо"
                "en" -> "Continue straight"
                "kaa" -> "Tuwrı júriń"
                else -> "To'g'riga yuring"
            }
        }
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

    fun distanceSetting(l: AppLanguage, meters: Int) = when (l) {
        AppLanguage.UZ -> "Masofa: $meters m"
        AppLanguage.KAA -> "Aralıq: $meters m"
        AppLanguage.RU -> "Дистанция: $meters м"
        AppLanguage.EN -> "Distance: $meters m"
    }

    fun toleranceSetting(l: AppLanguage, kmh: Int) = when (l) {
        AppLanguage.UZ -> "Chegara: +$kmh km/h"
        AppLanguage.KAA -> "Sheklew: +$kmh km/h"
        AppLanguage.RU -> "Порог: +$kmh км/ч"
        AppLanguage.EN -> "Tolerance: +$kmh km/h"
    }

    fun highwaySetting(l: AppLanguage, auto: Boolean) = when (l) {
        AppLanguage.UZ -> if (auto) "Trassa: Avto (950m)" else "Trassa: Oddiy"
        AppLanguage.KAA -> if (auto) "Trassa: Avto (950m)" else "Trassa: Ápiwayı"
        AppLanguage.RU -> if (auto) "Трасса: Авто (950м)" else "Трасса: Обычн."
        AppLanguage.EN -> if (auto) "Highway: Auto (950m)" else "Highway: Normal"
    }

    fun audioFocusSetting(l: AppLanguage, on: Boolean) = when (l) {
        AppLanguage.UZ -> if (on) "Musiqa pasaytirish: ON" else "Musiqa pasaytirish: OFF"
        AppLanguage.KAA -> if (on) "Muzıkanı páseytiw: ON" else "Muzıkanı páseytiw: OFF"
        AppLanguage.RU -> if (on) "Приглушать музыку: ВКЛ" else "Приглушать музыку: ВЫКЛ"
        AppLanguage.EN -> if (on) "Duck Music: ON" else "Duck Music: OFF"
    }

    fun keepScreenSetting(l: AppLanguage, on: Boolean) = when (l) {
        AppLanguage.UZ -> if (on) "Ekran: Yoniq" else "Ekran: Oddiy"
        AppLanguage.KAA -> if (on) "Ekran: Janıq" else "Ekran: Ápiwayı"
        AppLanguage.RU -> if (on) "Экран: Не гаснет" else "Экран: Обычн."
        AppLanguage.EN -> if (on) "Screen: Always On" else "Screen: Normal"
    }

    fun exportJson(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "JSON ulashish"
        AppLanguage.KAA -> "JSON bólisiw"
        AppLanguage.RU -> "Экспорт JSON"
        AppLanguage.EN -> "Share JSON"
    }

    fun updateOta(l: AppLanguage, loading: Boolean = false) = when (l) {
        AppLanguage.UZ -> if (loading) "Yuklanmoqda..." else "OTA yangilash"
        AppLanguage.KAA -> if (loading) "Júklenbekte..." else "OTA jańalaw"
        AppLanguage.RU -> if (loading) "Загрузка..." else "Обновить OTA"
        AppLanguage.EN -> if (loading) "Updating..." else "Update OTA"
    }

    fun resetDb(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Tiklash"
        AppLanguage.KAA -> "Tiklew"
        AppLanguage.RU -> "Сбросить"
        AppLanguage.EN -> "Reset DB"
    }

    fun nearestCamerasHeader(l: AppLanguage, shown: Int, total: Int) = when (l) {
        AppLanguage.UZ -> "Eng yaqin kameralar ($shown / $total ta)"
        AppLanguage.KAA -> "Eń jaqın kameralar ($shown / $total)"
        AppLanguage.RU -> "Ближайшие камеры ($shown / $total)"
        AppLanguage.EN -> "Nearest cameras ($shown / $total)"
    }

    fun foundCamerasHeader(l: AppLanguage, shown: Int, total: Int) = when (l) {
        AppLanguage.UZ -> "Topildi: $shown ta (jami $total)"
        AppLanguage.KAA -> "Tabıldı: $shown (bári $total)"
        AppLanguage.RU -> "Найдено: $shown (всего $total)"
        AppLanguage.EN -> "Found: $shown (total $total)"
    }

    fun autoRotateBtn(l: AppLanguage, on: Boolean) = when (l) {
        AppLanguage.UZ -> if (on) "Avto-kuzatuv: ON" else "Avto-kuzatuv: OFF"
        AppLanguage.KAA -> if (on) "Avto-baqlaw: ON" else "Avto-baqlaw: OFF"
        AppLanguage.RU -> if (on) "Авто-слежение: ВКЛ" else "Авто-слежение: ВЫКЛ"
        AppLanguage.EN -> if (on) "Auto-Follow: ON" else "Auto-Follow: OFF"
    }

    fun autoStartSetting(l: AppLanguage, on: Boolean) = when (l) {
        AppLanguage.UZ -> if (on) "Telefon yonganda start: ON" else "Telefon yonganda start: OFF"
        AppLanguage.KAA -> if (on) "Telefon yonganda start: ON" else "Telefon yonganda start: OFF"
        AppLanguage.RU -> if (on) "Старт при включении: ВКЛ" else "Старт при включении: ВЫКЛ"
        AppLanguage.EN -> if (on) "Start on boot: ON" else "Start on boot: OFF"
    }

    fun autoStopSetting(l: AppLanguage, on: Boolean) = when (l) {
        AppLanguage.UZ -> if (on) "Zaryadsiz o'chish: ON" else "Zaryadsiz o'chish: OFF"
        AppLanguage.KAA -> if (on) "Zaryadsız óshiw: ON" else "Zaryadsız óshiw: OFF"
        AppLanguage.RU -> if (on) "Стоп без заряда: ВКЛ" else "Стоп без заряда: ВЫКЛ"
        AppLanguage.EN -> if (on) "Power-off stop: ON" else "Power-off stop: OFF"
    }

    fun quietCitySetting(l: AppLanguage, on: Boolean) = when (l) {
        AppLanguage.UZ -> if (on) "Sokin shahar: ON" else "Sokin shahar: OFF"
        AppLanguage.KAA -> if (on) "Tınısh qala: ON" else "Tınısh qala: OFF"
        AppLanguage.RU -> if (on) "Тихий город: ВКЛ" else "Тихий город: ВЫКЛ"
        AppLanguage.EN -> if (on) "Quiet city: ON" else "Quiet city: OFF"
    }

    fun muteCallSetting(l: AppLanguage, on: Boolean) = when (l) {
        AppLanguage.UZ -> if (on) "Qo'ng'iroqda jim: ON" else "Qo'ng'iroqda jim: OFF"
        AppLanguage.KAA -> if (on) "Qońırawda tınısh: ON" else "Qońırawda tınısh: OFF"
        AppLanguage.RU -> if (on) "Тихо при звонке: ВКЛ" else "Тихо при звонке: ВЫКЛ"
        AppLanguage.EN -> if (on) "Mute in call: ON" else "Mute in call: OFF"
    }

    fun flashOverspeedSetting(l: AppLanguage, on: Boolean) = when (l) {
        AppLanguage.UZ -> if (on) "Ekran miltillashi: ON" else "Ekran miltillashi: OFF"
        AppLanguage.KAA -> if (on) "Ekran jıltırawı: ON" else "Ekran jıltırawı: OFF"
        AppLanguage.RU -> if (on) "Мигание экрана: ВКЛ" else "Мигание экрана: ВЫКЛ"
        AppLanguage.EN -> if (on) "Flash alert: ON" else "Flash alert: OFF"
    }

    fun vehicleProfileSetting(l: AppLanguage, truck: Boolean) = when (l) {
        AppLanguage.UZ -> if (truck) "Profil: 🚛 Yuk (max 70)" else "Profil: 🚗 Yengil"
        AppLanguage.KAA -> if (truck) "Profil: 🚛 Júk (max 70)" else "Profil: 🚗 Jeńil"
        AppLanguage.RU -> if (truck) "Профиль: 🚛 Грузовой" else "Профиль: 🚗 Легковой"
        AppLanguage.EN -> if (truck) "Profile: 🚛 Truck (70)" else "Profile: 🚗 Car"
    }

    fun permissionWizardSetting(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Fon ruxsatnomalari"
        AppLanguage.KAA -> "Fon ruxsatları"
        AppLanguage.RU -> "Фон и батарея"
        AppLanguage.EN -> "Background Setup"
    }

    fun bgBannerTitle(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Fonda ishlash uchun ruxsat kerak"
        AppLanguage.KAA -> "Fonda islew ushın ruxsat kerek"
        AppLanguage.RU -> "Нужно разрешение для работы в фоне"
        AppLanguage.EN -> "Background Permissions Required"
    }

    fun bgBannerBody(l: AppLanguage, needBg: Boolean, needBat: Boolean) = when (l) {
        AppLanguage.UZ -> when {
            needBg -> "Ilova uchun fonda geolokatsiya o'chirilgan. Fonda radarlarni aniqlash uchun «Har doim ruxsat berish» rejimini yoqing."
            needBat -> "Samsung / Android uyqu rejimida GPS uzilmasligi uchun «Batareya cheklovisiz» ruxsatini bering."
            else -> ""
        }
        AppLanguage.KAA -> when {
            needBg -> "Fonda geolokaciya óshirilgen. Fonda radarlardı tabıw ushın «Hár dayım ruxsat beriw» rejimin qosıń."
            needBat -> "GPS úzilmewi ushın batareya sheklewin óshiriń."
            else -> ""
        }
        AppLanguage.RU -> when {
            needBg -> "Фоновая геолокация отключена. Включите режим «Разрешить в любом режиме» для работы поверх навигатора."
            needBat -> "Отключите оптимизацию батареи, чтобы система не закрывала радар в фоне."
            else -> ""
        }
        AppLanguage.EN -> when {
            needBg -> "Background location is off. Enable \"Allow all the time\" for radar detection in background."
            needBat -> "Disable battery optimization so Android keeps GPS tracking active."
            else -> ""
        }
    }

    fun btnBgLocationGrant(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Geolokatsiyaga ruxsatnoma"
        AppLanguage.KAA -> "Geolokaciyaǵa ruxsat"
        AppLanguage.RU -> "Разрешить геолокацию"
        AppLanguage.EN -> "Location Permission"
    }

    fun btnBatteryOptGrant(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Batareya cheklovisiz"
        AppLanguage.KAA -> "Batareya sheklewsiz"
        AppLanguage.RU -> "Без экономии батареи"
        AppLanguage.EN -> "Unrestricted Battery"
    }

    fun safetyRemindersSetting(l: AppLanguage, on: Boolean) = when (l) {
        AppLanguage.UZ -> if (on) "Kamar / 2s charchoq: ON" else "Kamar / 2s charchoq: OFF"
        AppLanguage.KAA -> if (on) "Qayıs / 2s sharshaw: ON" else "Qayıs / 2s sharshaw: OFF"
        AppLanguage.RU -> if (on) "Ремень / 2ч отдых: ВКЛ" else "Ремень / 2ч отдых: ВЫКЛ"
        AppLanguage.EN -> if (on) "Seatbelt / 2h rest: ON" else "Seatbelt / 2h rest: OFF"
    }

    fun tripMaxLabel(l: AppLanguage, speed: Int) = when (l) {
        AppLanguage.UZ -> "Maks: $speed"
        AppLanguage.KAA -> "Maks: $speed"
        AppLanguage.RU -> "Макс: $speed"
        AppLanguage.EN -> "Max: $speed"
    }

    fun tripAvgLabel(l: AppLanguage, speed: Int) = when (l) {
        AppLanguage.UZ -> "O'rt: $speed"
        AppLanguage.KAA -> "Ort: $speed"
        AppLanguage.RU -> "Сред: $speed"
        AppLanguage.EN -> "Avg: $speed"
    }

    fun tripCamLabel(l: AppLanguage, count: Int) = when (l) {
        AppLanguage.UZ -> "Kam: $count"
        AppLanguage.KAA -> "Kam: $count"
        AppLanguage.RU -> "Кам: $count"
        AppLanguage.EN -> "Cam: $count"
    }

    fun profileCityLabel(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Shahar"
        AppLanguage.KAA -> "Qala"
        AppLanguage.RU -> "Город"
        AppLanguage.EN -> "City"
    }

    fun profileHighwayLabel(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Trassa"
        AppLanguage.KAA -> "Trassa"
        AppLanguage.RU -> "Трасса"
        AppLanguage.EN -> "Highway"
    }

    fun profileQuietLabel(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Sokin"
        AppLanguage.KAA -> "Tınısh"
        AppLanguage.RU -> "Тихий"
        AppLanguage.EN -> "Quiet"
    }

    fun btnMapQuickAddLabel(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "+ Kamera"
        AppLanguage.KAA -> "+ Kamera"
        AppLanguage.RU -> "+ Камера"
        AppLanguage.EN -> "+ Camera"
    }

    fun periodDailyLabel(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Kunlik"
        AppLanguage.KAA -> "Kúnlik"
        AppLanguage.RU -> "День"
        AppLanguage.EN -> "Daily"
    }

    fun periodWeeklyLabel(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Haftalik"
        AppLanguage.KAA -> "Háptelik"
        AppLanguage.RU -> "Неделя"
        AppLanguage.EN -> "Weekly"
    }

    fun periodMonthlyLabel(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Oylik"
        AppLanguage.KAA -> "Aylıq"
        AppLanguage.RU -> "Месяц"
        AppLanguage.EN -> "Monthly"
    }

    fun periodCustomLabel(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Davr ▾"
        AppLanguage.KAA -> "Dáwir ▾"
        AppLanguage.RU -> "Период ▾"
        AppLanguage.EN -> "Range ▾"
    }

    fun flagDragHint(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Bayroqchani surish mumkin"
        AppLanguage.KAA -> "Jalańdı jıljıtıw múmkin"
        AppLanguage.RU -> "Флажок можно двигать"
        AppLanguage.EN -> "Drag flag to move point"
    }

    fun scoreLabel(l: AppLanguage, score: Int) = when (l) {
        AppLanguage.UZ -> "Reyting: $score/100"
        AppLanguage.KAA -> "Reyting: $score/100"
        AppLanguage.RU -> "Рейтинг: $score/100"
        AppLanguage.EN -> "Score: $score/100"
    }

    fun chartTitleLabel(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Marshrut xaritasi (.PNG)"
        AppLanguage.KAA -> "Jol kartası (.PNG)"
        AppLanguage.RU -> "Карта маршрута (.PNG)"
        AppLanguage.EN -> "Route Map (.PNG)"
    }

    fun savePngLabel(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "🖼 PNG saqlash"
        AppLanguage.KAA -> "🖼 PNG saqlaw"
        AppLanguage.RU -> "🖼 Сохранить PNG"
        AppLanguage.EN -> "🖼 Save PNG"
    }

    fun dailyTitleLabel(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Kunlar kesimi"
        AppLanguage.KAA -> "Kúnler kesimi"
        AppLanguage.RU -> "По дням"
        AppLanguage.EN -> "Daily breakdown"
    }

    fun sendTelegramLabel(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Telegram guruhga yuborish"
        AppLanguage.KAA -> "Telegram toparǵa jiberiw"
        AppLanguage.RU -> "Отправить в Telegram"
        AppLanguage.EN -> "Send to Telegram"
    }

    fun configBtnLabel(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Sozlash"
        AppLanguage.KAA -> "Sazlaw"
        AppLanguage.RU -> "Настр."
        AppLanguage.EN -> "Setup"
    }

    fun telegramSetting(l: AppLanguage, configured: Boolean) = when (l) {
        AppLanguage.UZ -> if (configured) "Telegram guruh: Ulangan" else "Telegram guruh: Sozlash"
        AppLanguage.KAA -> if (configured) "Telegram topar: Qosılǵan" else "Telegram topar: Sazlaw"
        AppLanguage.RU -> if (configured) "Telegram группа: Вкл" else "Telegram группа: Настр."
        AppLanguage.EN -> if (configured) "Telegram Group: Ready" else "Telegram Group: Setup"
    }

    fun geminiSetting(l: AppLanguage, configured: Boolean) = when (l) {
        AppLanguage.UZ -> if (configured) "Gemini AI: Ulangan" else "Gemini AI: Kalit kiritish"
        AppLanguage.KAA -> if (configured) "Gemini AI: Qosılǵan" else "Gemini AI: Gilt kiritiw"
        AppLanguage.RU -> if (configured) "Gemini AI: Подключен" else "Gemini AI: Указать ключ"
        AppLanguage.EN -> if (configured) "Gemini AI: Connected" else "Gemini AI: Set API Key"
    }

    fun mapZoomHint(l: AppLanguage, totalCameras: Int) = when (l) {
        AppLanguage.UZ -> "Bazada: $totalCameras ta • Uzoq bosing → qo'shish"
        AppLanguage.KAA -> "Bazada: $totalCameras • Uzaq basıń → qosıw"
        AppLanguage.RU -> "В базе: $totalCameras • Удержание → добавить"
        AppLanguage.EN -> "Database: $totalCameras • Long press → add"
    }

    fun autoBluetoothSetting(l: AppLanguage, on: Boolean) = when (l) {
        AppLanguage.UZ -> if (on) "Bluetooth avto-start: ON" else "Bluetooth avto-start: OFF"
        AppLanguage.KAA -> if (on) "Bluetooth avto-start: ON" else "Bluetooth avto-start: OFF"
        AppLanguage.RU -> if (on) "Bluetooth авто-старт: ВКЛ" else "Bluetooth авто-старт: ВЫКЛ"
        AppLanguage.EN -> if (on) "Bluetooth auto-start: ON" else "Bluetooth auto-start: OFF"
    }

    fun notifActive(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "UZ Antiradar faol"
        AppLanguage.KAA -> "UZ Antiradar aktiv"
        AppLanguage.RU -> "UZ Antiradar активен"
        AppLanguage.EN -> "UZ Antiradar active"
    }

    fun dialogSave(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Saqlash"
        AppLanguage.KAA -> "Saqlaw"
        AppLanguage.RU -> "Сохранить"
        AppLanguage.EN -> "Save"
    }

    fun dialogCancel(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Bekor qilish"
        AppLanguage.KAA -> "Biykarlaw"
        AppLanguage.RU -> "Отмена"
        AppLanguage.EN -> "Cancel"
    }

    fun dialogClose(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Yopish"
        AppLanguage.KAA -> "Jabıw"
        AppLanguage.RU -> "Закрыть"
        AppLanguage.EN -> "Close"
    }

    fun dialogYes(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Ha"
        AppLanguage.KAA -> "Awa"
        AppLanguage.RU -> "Да"
        AppLanguage.EN -> "Yes"
    }

    fun addCameraTitle(l: AppLanguage, region: String) = when (l) {
        AppLanguage.UZ -> "Yangi kamera qo'shish ($region)"
        AppLanguage.KAA -> "Jańa kamera qosıw ($region)"
        AppLanguage.RU -> "Добавить камеру ($region)"
        AppLanguage.EN -> "Add Camera ($region)"
    }

    fun beamFrontLabel(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Oldidan nazorat (bir nur)"
        AppLanguage.KAA -> "Aldınan baqlaw (bir nur)"
        AppLanguage.RU -> "В лоб (одно направление)"
        AppLanguage.EN -> "Front beam (single)"
    }

    fun beamBothLabel(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Ikki tomonlama nazorat"
        AppLanguage.KAA -> "Eki tárepleme baqlaw"
        AppLanguage.RU -> "В оба направления"
        AppLanguage.EN -> "Both directions"
    }

    fun beamRearLabel(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Orqadan nazorat (+100m)"
        AppLanguage.KAA -> "Arqadan baqlaw (+100m)"
        AppLanguage.RU -> "В спину (+100м)"
        AppLanguage.EN -> "Rear beam (+100m)"
    }

    fun roadSpeedTag(l: AppLanguage, limit: Int) = when (l) {
        AppLanguage.UZ -> "Yo'l limiti: $limit km/h"
        AppLanguage.KAA -> "Jol limiti: $limit km/h"
        AppLanguage.RU -> "Лимит дороги: $limit км/ч"
        AppLanguage.EN -> "Road limit: $limit km/h"
    }

    fun altRouteChip(idx: Int, mins: Int, cams: Int, l: AppLanguage): String {
        val minUnit = when (l) {
            AppLanguage.RU -> "м"
            AppLanguage.EN -> "m"
            else -> "daq"
        }
        return "#${idx + 1}: $mins$minUnit • 📷$cams"
    }

    fun clearReportsTitle(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Hisobotlarni tozalash"
        AppLanguage.KAA -> "Esabatlardı tazalaw"
        AppLanguage.RU -> "Очистить отчёты"
        AppLanguage.EN -> "Clear Reports"
    }

    fun clearReportsMsg(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Barcha oldingi safarlar va radar hodisalari bazadan o'chirilsinmi?"
        AppLanguage.KAA -> "Barlıq burınǵı saparlar hám radar waqıyaları bazadan óshirilsin be?"
        AppLanguage.RU -> "Удалить все сохранённые поездки и события радаров?"
        AppLanguage.EN -> "Delete all recorded trips and radar events?"
    }

    fun resetDbTitle(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Bazani tiklash"
        AppLanguage.KAA -> "Bazanı tiklew"
        AppLanguage.RU -> "Сброс базы"
        AppLanguage.EN -> "Reset Database"
    }

    fun resetDbMsg(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Barcha kameralar ilova ichidagi standart O'zbekiston bazasiga qaytarilsinmi? O'zingiz qo'shgan kameralar o'chib ketadi."
        AppLanguage.KAA -> "Barlıq kameralar qosımsha ishindegi standart Ózbekstan bazasına qaytarılsın ba? Ózińiz qosqan kameralar óshedi."
        AppLanguage.RU -> "Восстановить встроенную базу камер Узбекистана? Добавленные вами камеры будут удалены."
        AppLanguage.EN -> "Restore the built-in Uzbekistan camera database? Cameras you added will be deleted."
    }

    fun notifStopAction(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "To'xtatish"
        AppLanguage.KAA -> "Toqtatıw"
        AppLanguage.RU -> "Стоп"
        AppLanguage.EN -> "Stop"
    }

    fun toastNoGps(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "GPS hali topilmadi. Biroz kuting."
        AppLanguage.KAA -> "GPS ele tabılmadı. Azıraq kútiń."
        AppLanguage.RU -> "GPS ещё не найден. Подождите немного."
        AppLanguage.EN -> "No GPS fix yet. Please wait."
    }

    fun toastCameraAdded(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Kamera saqlandi!"
        AppLanguage.KAA -> "Kamera saqlandı!"
        AppLanguage.RU -> "Камера сохранена!"
        AppLanguage.EN -> "Camera saved!"
    }

    fun toastSoundState(l: AppLanguage, muted: Boolean) = when (l) {
        AppLanguage.UZ -> if (muted) "Ovoz o'chirildi" else "Ovoz yoqildi"
        AppLanguage.KAA -> if (muted) "Dawıs óshirildi" else "Dawıs qosıldı"
        AppLanguage.RU -> if (muted) "Звук выключен" else "Звук включён"
        AppLanguage.EN -> if (muted) "Sound muted" else "Sound enabled"
    }

    fun emptyReportsHint(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "Tanlangan davrda safarlar qayd etilmagan. Radarni yoqib harakatlaning."
        AppLanguage.KAA -> "Tańlanǵan dáwirde saparlar jazılmaǵan. Radardı qosıp háreketleniń."
        AppLanguage.RU -> "За выбранный период поездок нет. Включите радар в дороге."
        AppLanguage.EN -> "No trips recorded for this period. Start Radar while driving."
    }

    fun reportDetailsText(
        l: AppLanguage,
        region: String,
        trips: Int,
        mins: Int,
        maxSpd: Int,
        avgSpd: Int,
        cams: Int,
        overs: Int
    ) = when (l) {
        AppLanguage.RU -> "Регион: $region\nПоездки: $trips • Время: $mins мин\nМакс: $maxSpd км/ч • Сред: $avgSpd км/ч\nКамер: $cams • Превышений: $overs"
        AppLanguage.EN -> "Region: $region\nTrips: $trips • Time: $mins min\nMax: $maxSpd km/h • Avg: $avgSpd km/h\nCameras: $cams • Overspeeds: $overs"
        AppLanguage.KAA -> "Aymaq: $region\nSaparlar: $trips • Waqıt: $mins min\nMaks: $maxSpd km/h • Ort: $avgSpd km/h\nKamera: $cams • Asıw: $overs"
        AppLanguage.UZ -> "Hudud: $region\nSafarlar: $trips ta • Vaqt: $mins daqiqa\nMaks tezlik: $maxSpd km/h • O'rtacha: $avgSpd km/h\nKameralar: $cams ta • Tezlik oshishi: $overs marta"
    }

    fun navigateBtnLabel(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "🧭 Borish"
        AppLanguage.KAA -> "🧭 Barıw"
        AppLanguage.RU -> "🧭 Маршрут"
        AppLanguage.EN -> "🧭 Navigate"
    }

    fun deleteBtnLabel(l: AppLanguage) = when (l) {
        AppLanguage.UZ -> "O'chirish"
        AppLanguage.KAA -> "Óshiriw"
        AppLanguage.RU -> "Удалить"
        AppLanguage.EN -> "Delete"
    }
}
