package uz.nukus.antiradar.integration

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import uz.nukus.antiradar.data.AppLanguage
import uz.nukus.antiradar.data.PeriodReportSummary
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ReportImageGenerator {

    fun generatePngBitmap(
        report: PeriodReportSummary,
        periodTitle: String,
        lang: AppLanguage
    ): Bitmap {
        val w = 1080
        val h = 1360
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val df = SimpleDateFormat("dd.MM.yyyy", Locale.US)
        val rangeStr = "${df.format(Date(report.fromMs))} — ${df.format(Date(report.toMs))}"

        // Background
        canvas.drawColor(Color.parseColor("#0D1117"))

        // Top Header Band
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#161B22")
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(40f, 36f, w - 40f, 220f, 28f, 28f, headerPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F0F6FC")
            textSize = 44f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8B949E")
            textSize = 28f
        }
        val headerLabel = if (lang == AppLanguage.RU) {
            "UZ Antiradar • Отчёт ($periodTitle)"
        } else {
            "UZ Antiradar • Hisobot ($periodTitle)"
        }
        canvas.drawText(headerLabel, 74f, 108f, titlePaint)
        canvas.drawText("$rangeStr  •  ${report.topRegion}", 74f, 162f, subPaint)

        // Score circle badge on right of header
        val scoreColor = when {
            report.safetyScore >= 85 -> Color.parseColor("#2EA043")
            report.safetyScore >= 60 -> Color.parseColor("#D29922")
            else -> Color.parseColor("#F85149")
        }
        val scoreRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = scoreColor
            style = Paint.Style.STROKE
            strokeWidth = 10f
        }
        val scoreFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0D1117")
            style = Paint.Style.FILL
        }
        val scx = w - 135f
        val scy = 128f
        canvas.drawCircle(scx, scy, 64f, scoreFillPaint)
        canvas.drawCircle(scx, scy, 64f, scoreRingPaint)
        val scoreTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = scoreColor
            textSize = 38f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("${report.safetyScore}", scx, scy + 10f, scoreTextPaint)
        val scoreCapPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8B949E")
            textSize = 18f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("/100", scx, scy + 34f, scoreCapPaint)

        // 4 KPI Cards (2x2 Grid)
        val kpiCardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#161B22")
            style = Paint.Style.FILL
        }
        val kpiBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#30363D")
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        val kpiLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8B949E")
            textSize = 26f
        }
        val kpiValPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F0F6FC")
            textSize = 46f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        val kpis = listOf(
            Triple(
                if (lang == AppLanguage.RU) "Пробег" else "Bosilgan masofa",
                "${String.format(Locale.US, "%.1f", report.totalDistanceKm)} km",
                "#58A6FF"
            ),
            Triple(
                if (lang == AppLanguage.RU) "Поездки / Время" else "Safarlar / Vaqt",
                "${report.tripCount} ta • ${report.totalDurationMinutes} daq",
                "#2EA043"
            ),
            Triple(
                if (lang == AppLanguage.RU) "Макс / Средн." else "Maks / O'rtacha",
                "${report.maxSpeedKmh} / ${report.avgSpeedKmh} km/h",
                "#D29922"
            ),
            Triple(
                if (lang == AppLanguage.RU) "Камеры / Штраф-риск" else "Kameralar / Oshish",
                "${report.totalCamerasPassed} ta • 🚨 ${report.totalOverspeeds}",
                if (report.totalOverspeeds > 0) "#F85149" else "#2EA043"
            )
        )

        val cardW = (w - 104f) / 2f
        val cardH = 152f
        kpis.forEachIndexed { idx, (label, value, colorHex) ->
            val col = idx % 2
            val row = idx / 2
            val left = 40f + col * (cardW + 24f)
            val top = 248f + row * (cardH + 20f)
            val right = left + cardW
            val bottom = top + cardH
            canvas.drawRoundRect(left, top, right, bottom, 24f, 24f, kpiCardPaint)
            canvas.drawRoundRect(left, top, right, bottom, 24f, 24f, kpiBorderPaint)
            canvas.drawText(label, left + 28f, top + 54f, kpiLabelPaint)
            kpiValPaint.color = Color.parseColor(colorHex)
            canvas.drawText(value, left + 28f, top + 114f, kpiValPaint)
        }

        // Daily Distance Bar Chart Box
        val chartTop = 598f
        val chartBottom = 1095f
        val chartLeft = 40f
        val chartRight = w - 40f
        canvas.drawRoundRect(chartLeft, chartTop, chartRight, chartBottom, 28f, 28f, kpiCardPaint)
        canvas.drawRoundRect(chartLeft, chartTop, chartRight, chartBottom, 28f, 28f, kpiBorderPaint)

        val chartTitle = if (lang == AppLanguage.RU) {
            "График пробега по дням (км)"
        } else {
            "Kunlar bo'yicha masofa grafigi (km)"
        }
        titlePaint.textSize = 32f
        canvas.drawText(chartTitle, chartLeft + 30f, chartTop + 54f, titlePaint)

        val days = report.dailyBreakdown.take(7).reversed()
        val plotLeft = chartLeft + 60f
        val plotRight = chartRight - 40f
        val plotTop = chartTop + 98f
        val plotBottom = chartBottom - 76f
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#21262D")
            strokeWidth = 2f
        }
        for (g in 0..3) {
            val gy = plotBottom - (plotBottom - plotTop) * (g / 3f)
            canvas.drawLine(plotLeft, gy, plotRight, gy, gridPaint)
        }

        if (days.isEmpty()) {
            val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#8B949E")
                textSize = 30f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(
                "Tanlangan davrda qayd etilgan safarlar yo'q",
                (plotLeft + plotRight) / 2f,
                (plotTop + plotBottom) / 2f,
                emptyPaint
            )
        } else {
            val maxKm = days.maxOf { it.distanceKm }.coerceAtLeast(1.0)
            val slotW = (plotRight - plotLeft) / days.size
            val barW = (slotW * 0.56f).coerceAtMost(90f)
            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
            val barLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#F0F6FC")
                textSize = 23f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val dayAxisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#8B949E")
                textSize = 22f
                textAlign = Paint.Align.CENTER
            }

            days.forEachIndexed { idx, d ->
                val bx = plotLeft + idx * slotW + slotW / 2f
                val ratio = (d.distanceKm / maxKm).toFloat().coerceIn(0.06f, 1f)
                val barH = (plotBottom - plotTop - 24f) * ratio
                val barTop = plotBottom - barH
                barPaint.color = if (d.overspeeds > 0) {
                    Color.parseColor("#D29922")
                } else {
                    Color.parseColor("#1F6FEB")
                }
                canvas.drawRoundRect(
                    bx - barW / 2f,
                    barTop,
                    bx + barW / 2f,
                    plotBottom,
                    12f,
                    12f,
                    barPaint
                )
                val kmTxt = String.format(Locale.US, "%.1f", d.distanceKm)
                canvas.drawText(kmTxt, bx, barTop - 10f, barLabelPaint)
                val shortDay = if (d.dayKey.length >= 10) d.dayKey.substring(5) else d.dayKey
                canvas.drawText(shortDay, bx, plotBottom + 34f, dayAxisPaint)
            }
        }

        // Bottom Overspeeds / Footer Card
        val footTop = 1122f
        val footBottom = h - 36f
        canvas.drawRoundRect(40f, footTop, w - 40f, footBottom, 24f, 24f, kpiCardPaint)
        canvas.drawRoundRect(40f, footTop, w - 40f, footBottom, 24f, 24f, kpiBorderPaint)
        val footTitle = if (report.overspeedCameraNames.isEmpty()) {
            "✅ Tezlik me'yoridan oshish qayd etilmadi"
        } else {
            "🚨 Tezlik oshirilgan kameralar: ${report.overspeedCameraNames.take(3).joinToString(" • ")}"
        }
        val footPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (report.overspeedCameraNames.isEmpty()) Color.parseColor("#2EA043") else Color.parseColor("#F85149")
            textSize = 24f
        }
        val maxFootW = w - 140f
        var measuredTitle = footTitle
        while (footPaint.measureText(measuredTitle) > maxFootW && measuredTitle.length > 10) {
            measuredTitle = measuredTitle.dropLast(4) + "..."
        }
        canvas.drawText(measuredTitle, 70f, footTop + 68f, footPaint)

        val genTime = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.US).format(Date())
        canvas.drawText("Yaratildi: $genTime • UZ Antiradar", 70f, footTop + 126f, subPaint)

        return bmp
    }

    fun writeReportPngToCache(
        context: Context,
        report: PeriodReportSummary,
        periodTitle: String,
        lang: AppLanguage
    ): File {
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val file = File(dir, "uz_antiradar_hisobot.png")
        val bmp = generatePngBitmap(report, periodTitle, lang)
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()
        return file
    }

    fun savePngToGallery(context: Context, sourcePng: File): Result<Uri> = runCatching {
        val name = "UZAntiradar_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.png"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val cv = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/UZAntiradar")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)
                ?: error("Galereyaga rasm saqlab bo'lmadi")
            resolver.openOutputStream(uri)?.use { out ->
                sourcePng.inputStream().use { inp -> inp.copyTo(out) }
            } ?: error("Rasm oqimini ochib bo'lmadi")
            cv.clear()
            cv.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, cv, null, null)
            uri
        } else {
            val pics = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
            val appDir = File(pics, "UZAntiradar").apply { mkdirs() }
            val dst = File(appDir, name)
            sourcePng.copyTo(dst, overwrite = true)
            Uri.fromFile(dst)
        }
    }
}
