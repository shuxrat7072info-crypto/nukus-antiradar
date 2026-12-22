package uz.nukus.antiradar.integration

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import uz.nukus.antiradar.data.AppLanguage
import uz.nukus.antiradar.data.PeriodReportSummary
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object TelegramReporter {

    suspend fun sendMessage(botToken: String, chatId: String, htmlText: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val token = botToken.trim()
                val cid = chatId.trim()
                if (token.isEmpty() || cid.isEmpty()) {
                    error("Telegram Bot Token va Chat ID kiritilmagan")
                }
                val url = URL("https://api.telegram.org/bot$token/sendMessage")
                val payload = JSONObject().apply {
                    put("chat_id", cid)
                    put("text", htmlText)
                    put("parse_mode", "HTML")
                    put("disable_web_page_preview", true)
                }
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 12000
                    readTimeout = 15000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                }
                conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val respText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                conn.disconnect()
                if (code !in 200..299) {
                    val desc = runCatching { JSONObject(respText).optString("description") }.getOrNull()
                    error("Telegram xatosi ($code): ${desc?.ifBlank { respText } ?: respText}")
                }
            }
        }

    suspend fun sendPhoto(
        botToken: String,
        chatId: String,
        pngFile: java.io.File,
        captionHtml: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val token = botToken.trim()
            val cid = chatId.trim()
            if (token.isEmpty() || cid.isEmpty()) {
                error("Telegram Bot Token va Chat ID kiritilmagan")
            }
            val boundary = "----UZAntiradarBoundary${System.currentTimeMillis()}"
            val url = URL("https://api.telegram.org/bot$token/sendPhoto")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 25000
                doOutput = true
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            }
            conn.outputStream.use { rawOut ->
                val out = java.io.DataOutputStream(rawOut)
                fun writeField(name: String, value: String) {
                    out.writeBytes("--$boundary\r\n")
                    out.writeBytes("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
                    out.write(value.toByteArray(Charsets.UTF_8))
                    out.writeBytes("\r\n")
                }
                writeField("chat_id", cid)
                writeField("parse_mode", "HTML")
                // Cutting HTML in the middle breaks tags; long reports are sent separately as a message
                val caption = if (captionHtml.length <= 1024) captionHtml else captionHtml.substringBefore('\n')
                writeField("caption", caption)

                out.writeBytes("--$boundary\r\n")
                out.writeBytes("Content-Disposition: form-data; name=\"photo\"; filename=\"${pngFile.name}\"\r\n")
                out.writeBytes("Content-Type: image/png\r\n\r\n")
                pngFile.inputStream().use { it.copyTo(out) }
                out.writeBytes("\r\n--$boundary--\r\n")
                out.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val respText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            conn.disconnect()
            if (code !in 200..299) {
                val desc = runCatching { JSONObject(respText).optString("description") }.getOrNull()
                error("Telegram PNG xatosi ($code): ${desc?.ifBlank { respText } ?: respText}")
            }
        }
    }

    fun formatPeriodReport(
        report: PeriodReportSummary,
        periodTitle: String,
        aiNote: String?,
        lang: AppLanguage
    ): String {
        val df = SimpleDateFormat("dd.MM.yyyy", Locale.US)
        val rangeStr = "${df.format(Date(report.fromMs))} — ${df.format(Date(report.toMs))}"
        val sb = StringBuilder()
        if (lang == AppLanguage.RU) {
            sb.append("🛡 <b>UZ Antiradar • Отчёт ($periodTitle)</b>\n")
            sb.append("📅 Период: <code>$rangeStr</code>\n")
            sb.append("📍 Регион: <b>${escapeHtml(report.topRegion)}</b>\n\n")
            sb.append("🚗 Поездок: <b>${report.tripCount}</b>\n")
            sb.append("🛣 Пробег: <b>${String.format(Locale.US, "%.1f", report.totalDistanceKm)} км</b>\n")
            sb.append("⏱ В пути: <b>${report.totalDurationMinutes} мин</b>\n")
            sb.append("⚡ Макс / Сред: <b>${report.maxSpeedKmh} / ${report.avgSpeedKmh} км/ч</b>\n")
            sb.append("📷 Камер пройдено: <b>${report.totalCamerasPassed}</b>\n")
            sb.append("🚨 Превышений у камер: <b>${report.totalOverspeeds}</b>\n")
            sb.append("⭐ Рейтинг безопасности: <b>${report.safetyScore}/100</b>")
        } else {
            sb.append("🛡 <b>UZ Antiradar • Hisobot ($periodTitle)</b>\n")
            sb.append("📅 Davr: <code>$rangeStr</code>\n")
            sb.append("📍 Hudud: <b>${escapeHtml(report.topRegion)}</b>\n\n")
            sb.append("🚗 Safarlar soni: <b>${report.tripCount} ta</b>\n")
            sb.append("🛣 Bosilgan masofa: <b>${String.format(Locale.US, "%.1f", report.totalDistanceKm)} km</b>\n")
            sb.append("⏱ Yo'ldagi vaqt: <b>${report.totalDurationMinutes} daqiqa</b>\n")
            sb.append("⚡ Maks / O'rtacha tezlik: <b>${report.maxSpeedKmh} / ${report.avgSpeedKmh} km/h</b>\n")
            sb.append("📷 Uchragan kameralar: <b>${report.totalCamerasPassed} ta</b>\n")
            sb.append("🚨 Tezlik oshish holati: <b>${report.totalOverspeeds} ta</b>\n")
            sb.append("⭐ Xavfsizlik reytingi: <b>${report.safetyScore}/100</b>")
        }
        if (report.dailyBreakdown.isNotEmpty()) {
            sb.append("\n\n📊 <b>Kunlar kesimi:</b>")
            report.dailyBreakdown.take(7).forEach { d ->
                sb.append("\n• <code>${d.dayKey}</code>: ${String.format(Locale.US, "%.1f", d.distanceKm)} km, max ${d.maxSpeedKmh} km/h, 📷${d.camerasPassed}, 🚨${d.overspeeds}")
            }
        }
        if (!aiNote.isNullOrBlank()) {
            sb.append("\n\n🤖 <b>AI Tahlil:</b>\n${escapeHtml(aiNote.take(800))}")
        }
        return sb.toString()
    }

    fun formatTripFinished(
        distanceMeters: Double,
        durationSec: Long,
        maxSpeed: Int,
        avgSpeed: Int,
        cameras: Int,
        overspeeds: Int,
        region: String
    ): String {
        val mins = (durationSec / 60L).coerceAtLeast(1L)
        return buildString {
            append("🏁 <b>Safar yakunlandi • UZ Antiradar</b>\n")
            append("📍 Hudud: <b>${escapeHtml(region)}</b>\n")
            append("🛣 Masofa: <b>${String.format(Locale.US, "%.1f", distanceMeters / 1000.0)} km</b> ($mins daq)\n")
            append("⚡ Maks / O'rtacha: <b>$maxSpeed / $avgSpeed km/h</b>\n")
            append("📷 Kameralar: <b>$cameras</b> • 🚨 Oshish: <b>$overspeeds</b>")
        }
    }

    private fun escapeHtml(text: String): String {
        return text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
    }
}
