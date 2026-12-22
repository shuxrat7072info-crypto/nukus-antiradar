package uz.nukus.antiradar.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import uz.nukus.antiradar.data.AppLanguage
import uz.nukus.antiradar.data.PeriodReportSummary
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

object GeminiAdvisor {

    suspend fun analyzeReport(
        apiKey: String,
        model: String,
        report: PeriodReportSummary,
        periodTitle: String,
        lang: AppLanguage
    ): Result<String> {
        val key = apiKey.trim()
        if (key.isEmpty()) {
            return Result.success(buildOfflineInsight(report, periodTitle, lang))
        }
        val langLabel = when (lang) {
            AppLanguage.RU -> "Russian"
            AppLanguage.EN -> "English"
            AppLanguage.KAA -> "Karakalpak or Uzbek"
            AppLanguage.UZ -> "Uzbek (Latin)"
        }
        val prompt = """
            You are an experienced driving safety and radar-prevention assistant in Uzbekistan.
            Respond concisely (4-6 bullet points, no markdown headings clutter) in $langLabel.
            Analyze this driver report ($periodTitle):
            - Region: ${report.topRegion}
            - Trips: ${report.tripCount}
            - Total distance: ${String.format(Locale.US, "%.1f", report.totalDistanceKm)} km
            - Driving duration: ${report.totalDurationMinutes} min
            - Max speed: ${report.maxSpeedKmh} km/h, Average speed: ${report.avgSpeedKmh} km/h
            - Cameras encountered: ${report.totalCamerasPassed}
            - Overspeed events near cameras: ${report.totalOverspeeds}
            - Safety score: ${report.safetyScore}/100
            - Recent overspeed cameras: ${report.overspeedCameraNames.joinToString("; ").ifBlank { "None" }}
            Give actionable, friendly safety & fine-avoidance advice.
        """.trimIndent()
        return callGemini(key, model, prompt)
    }

    suspend fun askAssistant(
        apiKey: String,
        model: String,
        question: String,
        contextSummary: String,
        lang: AppLanguage
    ): Result<String> {
        val key = apiKey.trim()
        if (key.isEmpty()) {
            return Result.success(buildOfflineChatReply(question, contextSummary, lang))
        }
        val langLabel = when (lang) {
            AppLanguage.RU -> "Russian"
            AppLanguage.EN -> "English"
            AppLanguage.KAA -> "Karakalpak or Uzbek"
            AppLanguage.UZ -> "Uzbek (Latin)"
        }
        val prompt = """
            You are UZ Antiradar AI Assistant for drivers in Uzbekistan. Answer concisely in $langLabel.
            Current live context:
            $contextSummary

            User question: $question
        """.trimIndent()
        return callGemini(key, model, prompt)
    }

    private suspend fun callGemini(apiKey: String, model: String, prompt: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val primary = model.ifBlank { "gemini-3.5-flash-lite" }
                val candidatesToTry = listOf(primary, "gemini-3.5-flash-lite", "gemini-2.5-flash-lite")
                    .distinct()
                var lastErr: Throwable? = null
                for (cleanModel in candidatesToTry) {
                    val endpoint =
                        "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent"
                    val body = JSONObject().apply {
                        put(
                            "contents",
                            JSONArray().put(
                                JSONObject().put(
                                    "parts",
                                    JSONArray().put(JSONObject().put("text", prompt))
                                )
                            )
                        )
                    }
                    val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 15000
                        readTimeout = 25000
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                        setRequestProperty("x-goog-api-key", apiKey)
                    }
                    conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                    val code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    conn.disconnect()
                    if (code !in 200..299) {
                        val errMsg = runCatching {
                            JSONObject(raw).getJSONObject("error").optString("message")
                        }.getOrNull()
                        val ex = IllegalStateException("Gemini HTTP $code: ${errMsg?.ifBlank { raw } ?: raw}")
                        lastErr = ex
                        if (code == 404) continue
                        throw ex
                    }
                    val json = JSONObject(raw)
                    val candidates = json.optJSONArray("candidates") ?: error("Bo'sh AI javobi")
                    val parts = candidates.getJSONObject(0).getJSONObject("content").getJSONArray("parts")
                    return@runCatching parts.getJSONObject(0).optString("text", "").trim()
                        .ifBlank { error("AI matn qaytarmadi") }
                }
                throw (lastErr ?: IllegalStateException("Gemini model topilmadi"))
            }
        }

    fun buildOfflineInsight(report: PeriodReportSummary, periodTitle: String, lang: AppLanguage): String {
        val distStr = String.format(Locale.US, "%.1f", report.totalDistanceKm)
        return if (lang == AppLanguage.RU) {
            buildString {
                append("🤖 Локальный AI-анализ ($periodTitle):\n")
                append("• Пробег: $distStr км (${report.tripCount} поездок), рейтинг: ${report.safetyScore}/100.\n")
                if (report.totalOverspeeds == 0) {
                    append("• Отлично: нарушений у камер не зафиксировано.\n")
                } else {
                    append("• Внимание: ${report.totalOverspeeds} превышений у камер. Снижайте скорость за 500м до знака.\n")
                }
                if (report.maxSpeedKmh > 110) {
                    append("• Макс. скорость (${report.maxSpeedKmh} км/ч) высокая — учитывайте лимит трассы 100 км/ч.\n")
                }
                append("💡 Совет: добавьте бесплатный Gemini API ключ в Настройках для полного AI-ассистента.")
            }
        } else {
            buildString {
                append("🤖 Oflayn aqlli tahlil ($periodTitle):\n")
                append("• Masofa: $distStr km (${report.tripCount} safar), xavfsizlik bali: ${report.safetyScore}/100.\n")
                if (report.totalOverspeeds == 0) {
                    append("• A'lo: kameralar oldida tezlik oshish holatlari qayd etilmadi.\n")
                } else {
                    append("• Diqqat: ${report.totalOverspeeds} marta kamera zonasida tezlik oshdi. Shaharda 60 (+5) km/h me'yorni saqlang.\n")
                }
                if (report.maxSpeedKmh > 110) {
                    append("• Maksimal tezlik (${report.maxSpeedKmh} km/h) yuqori — trassada 100 km/h limitini unutmang.\n")
                }
                append("💡 To'liq Gemini AI suhbat va chuqur tahlil uchun Sozlamalar → Gemini API kalitini kiriting.")
            }
        }
    }

    private fun buildOfflineChatReply(question: String, contextSummary: String, lang: AppLanguage): String {
        val q = question.lowercase(Locale.getDefault())
        return if (lang == AppLanguage.RU) {
            when {
                "штраф" in q || "превыш" in q || "jarima" in q ->
                    "В Узбекистане действует порог +5 км/ч. Держите 60 км/ч в городе (70 км/ч на отдельных магистралях Ташкента) и 100 км/ч на трассе.\n\n$contextSummary"
                else ->
                    "Офлайн-режим: сейчас активен локальный помощник.\n$contextSummary\n\nДля живого диалога с Gemini AI укажите API ключ в Настройках → Gemini AI."
            }
        } else {
            when {
                "jarima" in q || "tezlik" in q || "limit" in q ->
                    "O'zbekistonda shahar ichida odatda 60 km/h (ba'zi ko'chalarda 50 yoki 70 km/h, maktablarda 30 km/h) va trassada 100 km/h amal qiladi (+5 km/h texnik chegara).\n\n$contextSummary"
                else ->
                    "Hozir oflayn yordamchi ishlamoqda.\n$contextSummary\n\nTo'liq Gemini AI bilan suhbatlashish uchun Sozlamalar → Gemini AI bo'limiga bepul API kalitingizni kiriting."
            }
        }
    }
}
