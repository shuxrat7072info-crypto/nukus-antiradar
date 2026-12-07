# Nukus Antiradar (Android APK)

Faqat **Nukus shahri** uchun mo'ljallangan, offline GPS bazasiga ega shaxsiy antiradar ilovasi.

## Imkoniyatlar
- **91 ta Nukus kamera nuqtasi** (`app/src/main/assets/nukus_cameras.json`, OpenStreetMap / `uzbspeedcameradb` asosida)
- **Spidometr va ovozli ogohlantirish:** yo'nalish burchagi (bearing) bo'yicha aqlli filtrlash, tezlik chegarasidan (+5 km/h) oshganda ovozli va tebranishli signal
- **Nukus xaritasi (OpenStreetMap):** xaritada kameralarni ko'rish va xaritani uzoq bosib yangi kamera qo'shish
- **Suzuvchi oyna (Floating Overlay):** Yandex Navigator yoki 2GIS ustida kichik spidometr va tezkor `+` tugmasi
- **Kameralar ro'yxati va JSON ulashish:** shaxsiy kameralarni qo'shish, o'chirish va saqlash

## Kompyuterga SDK o'rnatmasdan APK olish (GitHub Actions)
1. GitHub'da yangi repository oching (masalan, `nukus-antiradar`).
2. Ushbu `d:\Antigravity\Antiradar` papkadagi barcha fayllarni shu repository'ga yuklang (`git push`).
3. GitHub sahifasida **Actions** bo'limiga kiring — `Build Nukus Antiradar APK` workflow avtomatik ishga tushadi (yoki **Run workflow** tugmasini bosing).
4. Jarayon tugagach (~2–3 daqiqa), **Artifacts** bo'limidan `NukusAntiradar-debug-apk` faylini yuklab oling, ichidagi `app-debug.apk` ni telefoningizga o'rnating.

## Telefonda ruxsatlar
- **Joylashuv (GPS):** "Har doim ruxsat berish" yoki "Ilovadan foydalanganda" (fonda ishlash uchun zarur).
- **Boshqa ilovalar ustidan ko'rsatish:** Suzuvchi oyna funksiyasi uchun.
- **Bildirishnomalar:** Android 13+ da fon xizmati ishlashi uchun.
