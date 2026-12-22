package uz.nukus.antiradar.integration

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import uz.nukus.antiradar.data.AppLanguage
import uz.nukus.antiradar.data.LoggedRadarEvent
import uz.nukus.antiradar.data.PeriodReportSummary
import uz.nukus.antiradar.data.TrackPoint
import uz.nukus.antiradar.engine.GeoUtils
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

object ReportImageGenerator {

    internal fun lonToWorldX(lon: Double, zoom: Int): Double {
        val scale = (1 shl zoom) * 256.0
        return ((lon + 180.0) / 360.0) * scale
    }

    internal fun latToWorldY(lat: Double, zoom: Int): Double {
        val clamped = lat.coerceIn(-85.0511, 85.0511)
        val rad = Math.toRadians(clamped)
        val merc = (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0
        val scale = (1 shl zoom) * 256.0
        return merc * scale
    }

    internal fun pickMapZoom(
        minLat: Double,
        maxLat: Double,
        minLon: Double,
        maxLon: Double,
        boxWidthPx: Float,
        boxHeightPx: Float
    ): Int {
        val latSpan = maxLat - minLat
        val lonSpan = maxLon - minLon
        if (latSpan < 0.0025 && lonSpan < 0.003) return 15
        for (z in 16 downTo 7) {
            val dx = lonToWorldX(maxLon, z) - lonToWorldX(minLon, z)
            val dy = latToWorldY(minLat, z) - latToWorldY(maxLat, z)
            if (dx <= boxWidthPx * 0.78 && dy <= boxHeightPx * 0.78) {
                return z
            }
        }
        return 7
    }

    private fun downloadMapTile(zoom: Int, x: Int, y: Int): Bitmap? {
        val n = 1 shl zoom
        if (y < 0 || y >= n) return null
        val wrappedX = ((x % n) + n) % n
        val urls = listOf(
            "https://basemaps.cartocdn.com/dark_all/$zoom/$wrappedX/$y.png",
            "https://tile.openstreetmap.org/$zoom/$wrappedX/$y.png"
        )
        for (rawUrl in urls) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 2500
                    readTimeout = 3000
                    setRequestProperty("User-Agent", "UZAntiradar/1.8 Android")
                }
                if (conn.responseCode in 200..299) {
                    val bmp = conn.inputStream.use { BitmapFactory.decodeStream(it) }
                    if (bmp != null) return bmp
                }
            } catch (_: Exception) {
                // Fallback to next provider or offline grid
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }

    fun generatePngBitmap(
        report: PeriodReportSummary,
        periodTitle: String,
        lang: AppLanguage,
        trackPoints: List<TrackPoint> = emptyList(),
        radarEvents: List<LoggedRadarEvent> = emptyList(),
        fallbackLat: Double = 42.4619,
        fallbackLon: Double = 59.6166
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

        // Route Map Card Box
        val mapCardTop = 598f
        val mapCardBottom = 1095f
        val mapCardLeft = 40f
        val mapCardRight = w - 40f
        canvas.drawRoundRect(mapCardLeft, mapCardTop, mapCardRight, mapCardBottom, 28f, 28f, kpiCardPaint)
        canvas.drawRoundRect(mapCardLeft, mapCardTop, mapCardRight, mapCardBottom, 28f, 28f, kpiBorderPaint)

        val mapTitle = when (lang) {
            AppLanguage.RU -> "Карта маршрута (GPS трек)"
            AppLanguage.EN -> "Route Map (GPS Track)"
            AppLanguage.KAA -> "Jol kartası (GPS trek)"
            AppLanguage.UZ -> "Marshrut xaritasi (GPS trek)"
        }
        titlePaint.textSize = 30f
        canvas.drawText(mapTitle, mapCardLeft + 28f, mapCardTop + 48f, titlePaint)

        val plotRect = RectF(mapCardLeft + 20f, mapCardTop + 68f, mapCardRight - 20f, mapCardBottom - 20f)
        val plotW = plotRect.width()
        val plotH = plotRect.height()

        drawRouteMapContent(
            canvas = canvas,
            plotRect = plotRect,
            plotW = plotW,
            plotH = plotH,
            lang = lang,
            trackPoints = trackPoints,
            radarEvents = radarEvents,
            fallbackLat = fallbackLat,
            fallbackLon = fallbackLon
        )

        // Bottom Overspeeds / Footer Card
        val footTop = 1122f
        val footBottom = h - 36f
        canvas.drawRoundRect(40f, footTop, w - 40f, footBottom, 24f, 24f, kpiCardPaint)
        canvas.drawRoundRect(40f, footTop, w - 40f, footBottom, 24f, 24f, kpiBorderPaint)
        val footTitle = if (report.overspeedCameraNames.isEmpty()) {
            if (lang == AppLanguage.RU) "✅ Превышений скорости не зафиксировано"
            else "✅ Tezlik me'yoridan oshish qayd etilmadi"
        } else {
            val prefix = if (lang == AppLanguage.RU) "🚨 Превышения:" else "🚨 Tezlik oshirilgan kameralar:"
            "$prefix ${report.overspeedCameraNames.take(3).joinToString(" • ")}"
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

    private fun drawRouteMapContent(
        canvas: Canvas,
        plotRect: RectF,
        plotW: Float,
        plotH: Float,
        lang: AppLanguage,
        trackPoints: List<TrackPoint>,
        radarEvents: List<LoggedRadarEvent>,
        fallbackLat: Double,
        fallbackLon: Double
    ) {
        val validCoords = ArrayList<Pair<Double, Double>>(trackPoints.size + radarEvents.size)
        for (tp in trackPoints) {
            if (tp.lat != 0.0 || tp.lon != 0.0) validCoords.add(tp.lat to tp.lon)
        }
        for (ev in radarEvents) {
            if (ev.lat != 0.0 || ev.lon != 0.0) validCoords.add(ev.lat to ev.lon)
        }

        val hasData = validCoords.isNotEmpty()
        val minLat = if (hasData) validCoords.minOf { it.first } else fallbackLat
        val maxLat = if (hasData) validCoords.maxOf { it.first } else fallbackLat
        val minLon = if (hasData) validCoords.minOf { it.second } else fallbackLon
        val maxLon = if (hasData) validCoords.maxOf { it.second } else fallbackLon

        val centerLat = (minLat + maxLat) / 2.0
        val centerLon = (minLon + maxLon) / 2.0
        val zoom = if (hasData) {
            pickMapZoom(minLat, maxLat, minLon, maxLon, plotW, plotH)
        } else {
            14
        }

        val centerWorldX = lonToWorldX(centerLon, zoom)
        val centerWorldY = latToWorldY(centerLat, zoom)
        val boxCenterX = plotRect.centerX()
        val boxCenterY = plotRect.centerY()

        fun toScreenX(lon: Double): Float =
            (boxCenterX + (lonToWorldX(lon, zoom) - centerWorldX)).toFloat()

        fun toScreenY(lat: Double): Float =
            (boxCenterY + (latToWorldY(lat, zoom) - centerWorldY)).toFloat()

        val clipPath = Path().apply { addRoundRect(plotRect, 20f, 20f, Path.Direction.CW) }
        val saveCount = canvas.save()
        canvas.clipPath(clipPath)

        // Base map ocean/land dark fill
        canvas.drawColor(Color.parseColor("#0B1018"))

        // Fetch & draw Web Mercator raster tiles covering plotRect
        val topLeftWorldX = centerWorldX - plotW / 2.0
        val topLeftWorldY = centerWorldY - plotH / 2.0
        val botRightWorldX = centerWorldX + plotW / 2.0
        val botRightWorldY = centerWorldY + plotH / 2.0

        val minTx = floor(topLeftWorldX / 256.0).toInt()
        val maxTx = floor(botRightWorldX / 256.0).toInt()
        val minTy = floor(topLeftWorldY / 256.0).toInt()
        val maxTy = floor(botRightWorldY / 256.0).toInt()

        var tilesDrawn = 0
        val tilePaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            // Boost dark_all road/label contrast cleanly on the dark report card
            colorFilter = ColorMatrixColorFilter(
                ColorMatrix(
                    floatArrayOf(
                        1.35f, 0f, 0f, 0f, 10f,
                        0f, 1.35f, 0f, 0f, 14f,
                        0f, 0f, 1.45f, 0f, 22f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }
        val totalTiles = (maxTx - minTx + 1) * (maxTy - minTy + 1)
        if (totalTiles in 1..25) {
            for (tx in minTx..maxTx) {
                for (ty in minTy..maxTy) {
                    val tileBmp = downloadMapTile(zoom, tx, ty)
                    if (tileBmp != null) {
                        val sx = (boxCenterX + (tx * 256.0 - centerWorldX)).toFloat()
                        val sy = (boxCenterY + (ty * 256.0 - centerWorldY)).toFloat()
                        val dst = RectF(sx, sy, sx + 256f, sy + 256f)
                        canvas.drawBitmap(tileBmp, null, dst, tilePaint)
                        tileBmp.recycle()
                        tilesDrawn++
                    }
                }
            }
        }

        // Offline vector-grid fallback if tiles were unavailable
        if (tilesDrawn == 0) {
            val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#1D283A")
                strokeWidth = 2f
            }
            var gx = plotRect.left + 64f
            while (gx < plotRect.right) {
                canvas.drawLine(gx, plotRect.top, gx, plotRect.bottom, gridPaint)
                gx += 64f
            }
            var gy = plotRect.top + 64f
            while (gy < plotRect.bottom) {
                canvas.drawLine(plotRect.left, gy, plotRect.right, gy, gridPaint)
                gy += 64f
            }
        }

        // Draw GPS Route Polyline
        if (trackPoints.size >= 2) {
            val casingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0A0E14")
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = 13f
                alpha = 225
            }
            val segPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = 7.5f
            }

            // First pass: dark outline casing
            val fullPath = Path()
            var penDown = false
            for (i in trackPoints.indices) {
                val p = trackPoints[i]
                val x = toScreenX(p.lon)
                val y = toScreenY(p.lat)
                val splitBreak = if (i > 0) {
                    val prev = trackPoints[i - 1]
                    val distM = GeoUtils.distanceMeters(prev.lat, prev.lon, p.lat, p.lon)
                    val dtMs = (p.timestampMs - prev.timestampMs).coerceAtLeast(0L)
                    distM > 900.0 || dtMs > 15 * 60_000L
                } else {
                    false
                }
                if (!penDown || splitBreak) {
                    fullPath.moveTo(x, y)
                    penDown = true
                } else {
                    fullPath.lineTo(x, y)
                }
            }
            canvas.drawPath(fullPath, casingPaint)

            // Second pass: speed-colored segments
            for (i in 1 until trackPoints.size) {
                val prev = trackPoints[i - 1]
                val cur = trackPoints[i]
                val distM = GeoUtils.distanceMeters(prev.lat, prev.lon, cur.lat, cur.lon)
                val dtMs = (cur.timestampMs - prev.timestampMs).coerceAtLeast(0L)
                if (distM > 900.0 || dtMs > 15 * 60_000L) continue

                val maxSegSpd = maxOf(prev.speedKmh, cur.speedKmh)
                segPaint.color = when {
                    maxSegSpd > 95 -> Color.parseColor("#F85149")
                    maxSegSpd > 65 -> Color.parseColor("#388BFD")
                    else -> Color.parseColor("#2EA043")
                }
                canvas.drawLine(
                    toScreenX(prev.lon),
                    toScreenY(prev.lat),
                    toScreenX(cur.lon),
                    toScreenY(cur.lat),
                    segPaint
                )
            }

            // Start (A) and Finish (B) markers
            drawEndpointPin(
                canvas,
                toScreenX(trackPoints.first().lon),
                toScreenY(trackPoints.first().lat),
                "A",
                "#2EA043"
            )
            drawEndpointPin(
                canvas,
                toScreenX(trackPoints.last().lon),
                toScreenY(trackPoints.last().lat),
                "B",
                "#F85149"
            )
        } else if (trackPoints.size == 1) {
            drawEndpointPin(
                canvas,
                toScreenX(trackPoints.first().lon),
                toScreenY(trackPoints.first().lat),
                "A",
                "#2EA043"
            )
        }

        // Draw Radar / Overspeed markers along the map
        val pinFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val pinRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        val pinTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 15f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        for (ev in radarEvents.take(35)) {
            val ex = toScreenX(ev.lon)
            val ey = toScreenY(ev.lat)
            if (ex < plotRect.left - 20f || ex > plotRect.right + 20f ||
                ey < plotRect.top - 20f || ey > plotRect.bottom + 20f
            ) {
                continue
            }
            pinFill.color = if (ev.isOverspeed) Color.parseColor("#F85149") else Color.parseColor("#D29922")
            val r = if (ev.isOverspeed) 15f else 12f
            canvas.drawCircle(ex, ey, r, pinFill)
            canvas.drawCircle(ex, ey, r, pinRing)
            val badgeText = if (ev.isOverspeed) "${ev.driverSpeedKmh}" else "${ev.speedLimit}"
            canvas.drawText(badgeText, ex, ey + 5f, pinTxt)
        }

        // Fallback location pulse when no trip exists yet
        if (!hasData) {
            val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#388BFD")
                alpha = 70
            }
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#58A6FF")
            }
            canvas.drawCircle(boxCenterX, boxCenterY, 28f, haloPaint)
            canvas.drawCircle(boxCenterX, boxCenterY, 11f, dotPaint)
            canvas.drawCircle(boxCenterX, boxCenterY, 11f, pinRing)

            val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0D1117")
                alpha = 220
            }
            val msgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#E6EDF3")
                textSize = 23f
                textAlign = Paint.Align.CENTER
            }
            val msg = when (lang) {
                AppLanguage.RU -> "Маршрут появится после поездки с радаром"
                AppLanguage.EN -> "Route will appear on map after your next trip"
                AppLanguage.KAA -> "Jol kartası safardan keyin sızıladı"
                AppLanguage.UZ -> "Safardan so'ng marshrut chiziladi"
            }
            val pillW = msgPaint.measureText(msg) + 56f
            val pillRect = RectF(
                boxCenterX - pillW / 2f,
                plotRect.bottom - 68f,
                boxCenterX + pillW / 2f,
                plotRect.bottom - 20f
            )
            canvas.drawRoundRect(pillRect, 20f, 20f, pillPaint)
            canvas.drawText(msg, boxCenterX, pillRect.centerY() + 8f, msgPaint)
        } else {
            // Speed legend pill at bottom-left
            val legBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0D1117")
                alpha = 215
            }
            val legTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#C9D1D9")
                textSize = 19f
            }
            val legLabel = "🟢 ≤65   🔵 66–95   🔴 >95 km/h"
            val lw = legTxt.measureText(legLabel) + 32f
            val legRect = RectF(
                plotRect.left + 14f,
                plotRect.bottom - 48f,
                plotRect.left + 14f + lw,
                plotRect.bottom - 12f
            )
            canvas.drawRoundRect(legRect, 14f, 14f, legBg)
            canvas.drawText(legLabel, legRect.left + 16f, legRect.centerY() + 7f, legTxt)
        }

        canvas.restoreToCount(saveCount)

        // Subtle inner border around clipped map area
        val mapFramePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#30363D")
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        canvas.drawRoundRect(plotRect, 20f, 20f, mapFramePaint)
    }

    private fun drawEndpointPin(canvas: Canvas, x: Float, y: Float, label: String, colorHex: String) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(colorHex)
            style = Paint.Style.FILL
        }
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 3.5f
        }
        val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 19f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawCircle(x, y, 16f, fill)
        canvas.drawCircle(x, y, 16f, ring)
        canvas.drawText(label, x, y + 6.5f, txt)
    }

    fun writeReportPngToCache(
        context: Context,
        report: PeriodReportSummary,
        periodTitle: String,
        lang: AppLanguage,
        trackPoints: List<TrackPoint> = emptyList(),
        radarEvents: List<LoggedRadarEvent> = emptyList(),
        fallbackLat: Double = 42.4619,
        fallbackLon: Double = 59.6166
    ): File {
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val now = System.currentTimeMillis()
        dir.listFiles()?.filter { now - it.lastModified() > 600_000L }?.forEach { it.delete() }
        val file = File(dir, "uz_antiradar_hisobot_${System.nanoTime()}.png")
        val bmp = generatePngBitmap(
            report = report,
            periodTitle = periodTitle,
            lang = lang,
            trackPoints = trackPoints,
            radarEvents = radarEvents,
            fallbackLat = fallbackLat,
            fallbackLon = fallbackLon
        )
        runCatching {
            FileOutputStream(file).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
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
