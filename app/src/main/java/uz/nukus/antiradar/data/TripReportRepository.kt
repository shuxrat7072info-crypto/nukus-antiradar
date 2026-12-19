package uz.nukus.antiradar.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import uz.nukus.antiradar.model.RadarCamera
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DailyBreakdown(
    val dayKey: String,
    val distanceKm: Double,
    val durationMinutes: Int,
    val trips: Int,
    val maxSpeedKmh: Int,
    val camerasPassed: Int,
    val overspeeds: Int
)

data class TrackPoint(
    val timestampMs: Long,
    val lat: Double,
    val lon: Double,
    val speedKmh: Int
)

data class LoggedRadarEvent(
    val lat: Double,
    val lon: Double,
    val speedLimit: Int,
    val driverSpeedKmh: Int,
    val isOverspeed: Boolean,
    val cameraName: String
)

data class PeriodReportSummary(
    val fromMs: Long,
    val toMs: Long,
    val tripCount: Int,
    val totalDistanceKm: Double,
    val totalDurationMinutes: Int,
    val maxSpeedKmh: Int,
    val avgSpeedKmh: Int,
    val totalCamerasPassed: Int,
    val totalOverspeeds: Int,
    val safetyScore: Int,
    val topRegion: String,
    val dailyBreakdown: List<DailyBreakdown>,
    val overspeedCameraNames: List<String>
)

class TripReportRepository private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE trip_sessions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                started_at INTEGER NOT NULL,
                ended_at INTEGER NOT NULL,
                day_key TEXT NOT NULL,
                distance_meters REAL NOT NULL DEFAULT 0,
                duration_sec INTEGER NOT NULL DEFAULT 0,
                max_speed_kmh INTEGER NOT NULL DEFAULT 0,
                avg_speed_kmh INTEGER NOT NULL DEFAULT 0,
                cameras_passed INTEGER NOT NULL DEFAULT 0,
                overspeed_count INTEGER NOT NULL DEFAULT 0,
                region_name TEXT NOT NULL DEFAULT 'O''zbekiston'
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE radar_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp_ms INTEGER NOT NULL,
                day_key TEXT NOT NULL,
                camera_id TEXT NOT NULL,
                camera_name TEXT NOT NULL,
                camera_type TEXT NOT NULL,
                speed_limit INTEGER NOT NULL,
                driver_speed_kmh INTEGER NOT NULL,
                is_overspeed INTEGER NOT NULL,
                lat REAL NOT NULL,
                lon REAL NOT NULL,
                region_name TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_trips_started ON trip_sessions(started_at)")
        db.execSQL("CREATE INDEX idx_events_ts ON radar_events(timestamp_ms)")
        createTrackPointsTable(db)
    }

    private fun createTrackPointsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS trip_points (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp_ms INTEGER NOT NULL,
                lat REAL NOT NULL,
                lon REAL NOT NULL,
                speed_kmh INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_points_ts ON trip_points(timestamp_ms)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createTrackPointsTable(db)
        }
    }

    @Synchronized
    fun startSession(regionName: String, nowMs: Long = System.currentTimeMillis()): Long {
        val cv = ContentValues().apply {
            put("started_at", nowMs)
            put("ended_at", nowMs)
            put("day_key", dayFmt.format(Date(nowMs)))
            put("distance_meters", 0.0)
            put("duration_sec", 0)
            put("max_speed_kmh", 0)
            put("avg_speed_kmh", 0)
            put("cameras_passed", 0)
            put("overspeed_count", 0)
            put("region_name", regionName)
        }
        return writableDatabase.insert("trip_sessions", null, cv)
    }

    @Synchronized
    fun updateSession(
        sessionId: Long,
        distanceMeters: Double,
        durationSec: Long,
        maxSpeedKmh: Int,
        avgSpeedKmh: Int,
        camerasPassed: Int,
        overspeedCount: Int,
        regionName: String,
        endedAt: Long = System.currentTimeMillis()
    ) {
        if (sessionId <= 0L) return
        val cv = ContentValues().apply {
            put("ended_at", endedAt)
            put("distance_meters", distanceMeters)
            put("duration_sec", durationSec.coerceAtLeast(0L))
            put("max_speed_kmh", maxSpeedKmh)
            put("avg_speed_kmh", avgSpeedKmh)
            put("cameras_passed", camerasPassed)
            put("overspeed_count", overspeedCount)
            put("region_name", regionName)
        }
        writableDatabase.update("trip_sessions", cv, "id = ?", arrayOf(sessionId.toString()))
    }

    @Synchronized
    fun logRadarEvent(
        camera: RadarCamera,
        driverSpeedKmh: Int,
        isOverspeed: Boolean,
        lat: Double,
        lon: Double,
        regionName: String,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val cv = ContentValues().apply {
            put("timestamp_ms", nowMs)
            put("day_key", dayFmt.format(Date(nowMs)))
            put("camera_id", camera.id)
            put("camera_name", camera.name)
            put("camera_type", camera.type.name)
            put("speed_limit", camera.speedLimit)
            put("driver_speed_kmh", driverSpeedKmh)
            put("is_overspeed", if (isOverspeed) 1 else 0)
            put("lat", lat)
            put("lon", lon)
            put("region_name", regionName)
        }
        writableDatabase.insert("radar_events", null, cv)
    }

    @Synchronized
    fun getPeriodReport(fromMs: Long, toMs: Long): PeriodReportSummary {
        val db = readableDatabase
        var tripCount = 0
        var totalMeters = 0.0
        var totalDurSec = 0L
        var maxSpeed = 0
        var weightedAvgSum = 0.0
        var weightedDurSum = 0L
        var totalCameras = 0
        var totalOverspeeds = 0
        val regionCounts = HashMap<String, Int>()
        val dayMap = LinkedHashMap<String, DailyBreakdown>()
        val dayDurSecMap = HashMap<String, Long>()

        db.rawQuery(
            """
            SELECT day_key, distance_meters, duration_sec, max_speed_kmh, avg_speed_kmh,
                   cameras_passed, overspeed_count, region_name
            FROM trip_sessions
            WHERE started_at >= ? AND started_at <= ?
              AND (distance_meters >= 50 OR max_speed_kmh >= 6 OR overspeed_count > 0)
            ORDER BY started_at DESC
            """.trimIndent(),
            arrayOf(fromMs.toString(), toMs.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val day = c.getString(0)
                val distM = c.getDouble(1)
                val durS = c.getLong(2).coerceAtLeast(0L)
                val maxSp = c.getInt(3).coerceIn(0, 260)
                val avgSp = c.getInt(4).coerceIn(0, 260)
                val cams = c.getInt(5).coerceAtLeast(0)
                val overs = c.getInt(6).coerceAtLeast(0)
                val reg = c.getString(7)

                tripCount++
                totalMeters += distM
                totalDurSec += durS
                if (maxSp > maxSpeed) maxSpeed = maxSp
                if (avgSp > 0) {
                    val weight = durS.coerceAtLeast(1L)
                    weightedAvgSum += avgSp * weight
                    weightedDurSum += weight
                }
                totalCameras += cams
                totalOverspeeds += overs
                regionCounts[reg] = (regionCounts[reg] ?: 0) + 1
                dayDurSecMap[day] = (dayDurSecMap[day] ?: 0L) + durS

                val existing = dayMap[day]
                dayMap[day] = if (existing == null) {
                    DailyBreakdown(
                        dayKey = day,
                        distanceKm = distM / 1000.0,
                        durationMinutes = 0,
                        trips = 1,
                        maxSpeedKmh = maxSp,
                        camerasPassed = cams,
                        overspeeds = overs
                    )
                } else {
                    existing.copy(
                        distanceKm = existing.distanceKm + distM / 1000.0,
                        trips = existing.trips + 1,
                        maxSpeedKmh = maxOf(existing.maxSpeedKmh, maxSp),
                        camerasPassed = existing.camerasPassed + cams,
                        overspeeds = existing.overspeeds + overs
                    )
                }
            }
        }

        val finalizedDays = dayMap.values.map { d ->
            val sec = dayDurSecMap[d.dayKey] ?: 0L
            val mins = if (sec in 10..59) 1 else (sec / 60L).toInt()
            d.copy(durationMinutes = mins)
        }

        var eventTotal = 0
        var eventOverspeeds = 0
        db.rawQuery(
            """
            SELECT COUNT(*), COALESCE(SUM(CASE WHEN is_overspeed = 1 THEN 1 ELSE 0 END), 0)
            FROM radar_events
            WHERE timestamp_ms >= ? AND timestamp_ms <= ?
            """.trimIndent(),
            arrayOf(fromMs.toString(), toMs.toString())
        ).use { c ->
            if (c.moveToFirst()) {
                eventTotal = c.getInt(0)
                eventOverspeeds = c.getInt(1)
            }
        }
        if (tripCount > 0) {
            totalCameras = maxOf(totalCameras, eventTotal)
            totalOverspeeds = maxOf(totalOverspeeds, eventOverspeeds)
        } else {
            totalCameras = 0
            totalOverspeeds = 0
        }

        val overspeedList = ArrayList<String>()
        db.rawQuery(
            """
            SELECT camera_name, driver_speed_kmh, speed_limit
            FROM radar_events
            WHERE timestamp_ms >= ? AND timestamp_ms <= ? AND is_overspeed = 1
            ORDER BY timestamp_ms DESC
            LIMIT 8
            """.trimIndent(),
            arrayOf(fromMs.toString(), toMs.toString())
        ).use { c ->
            while (c.moveToNext()) {
                overspeedList.add("${c.getString(0)} (${c.getInt(1)}/${c.getInt(2)} km/h)")
            }
        }

        val avgSpeed = if (weightedDurSum > 0) (weightedAvgSum / weightedDurSum).toInt() else 0
        val topRegion = regionCounts.maxByOrNull { it.value }?.key ?: "O'zbekiston"
        val penalty = (totalOverspeeds * 8) + if (maxSpeed > 130) 10 else 0
        val score = (100 - penalty).coerceIn(15, 100)
        val totalMinutes = if (totalDurSec in 10..59) 1 else (totalDurSec / 60L).toInt()

        return PeriodReportSummary(
            fromMs = fromMs,
            toMs = toMs,
            tripCount = tripCount,
            totalDistanceKm = totalMeters / 1000.0,
            totalDurationMinutes = totalMinutes,
            maxSpeedKmh = maxSpeed,
            avgSpeedKmh = avgSpeed,
            totalCamerasPassed = totalCameras,
            totalOverspeeds = totalOverspeeds,
            safetyScore = score,
            topRegion = topRegion,
            dailyBreakdown = finalizedDays,
            overspeedCameraNames = overspeedList
        )
    }

    @Synchronized
    fun logTrackPoint(lat: Double, lon: Double, speedKmh: Int, nowMs: Long = System.currentTimeMillis()) {
        val cv = ContentValues().apply {
            put("timestamp_ms", nowMs)
            put("lat", lat)
            put("lon", lon)
            put("speed_kmh", speedKmh)
        }
        writableDatabase.insert("trip_points", null, cv)
    }

    @Synchronized
    fun getTrackPoints(fromMs: Long, toMs: Long, maxPoints: Int = 600): List<TrackPoint> {
        val all = ArrayList<TrackPoint>()
        readableDatabase.rawQuery(
            """
            SELECT timestamp_ms, lat, lon, speed_kmh
            FROM trip_points
            WHERE timestamp_ms BETWEEN ? AND ?
            ORDER BY timestamp_ms ASC, id ASC
            """.trimIndent(),
            arrayOf(fromMs.toString(), toMs.toString())
        ).use { c ->
            while (c.moveToNext()) {
                all.add(TrackPoint(c.getLong(0), c.getDouble(1), c.getDouble(2), c.getInt(3)))
            }
        }
        if (all.size <= maxPoints) return all
        val sampled = ArrayList<TrackPoint>(maxPoints)
        val step = (all.size - 1).toDouble() / (maxPoints - 1).toDouble()
        for (i in 0 until maxPoints) {
            sampled.add(all[(i * step).toInt().coerceIn(0, all.lastIndex)])
        }
        return sampled
    }

    @Synchronized
    fun getRadarEvents(fromMs: Long, toMs: Long, limit: Int = 120): List<LoggedRadarEvent> {
        val list = ArrayList<LoggedRadarEvent>()
        readableDatabase.rawQuery(
            """
            SELECT lat, lon, speed_limit, driver_speed_kmh, is_overspeed, camera_name
            FROM radar_events
            WHERE timestamp_ms BETWEEN ? AND ?
            ORDER BY timestamp_ms DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(fromMs.toString(), toMs.toString(), limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    LoggedRadarEvent(
                        lat = c.getDouble(0),
                        lon = c.getDouble(1),
                        speedLimit = c.getInt(2),
                        driverSpeedKmh = c.getInt(3),
                        isOverspeed = c.getInt(4) != 0,
                        cameraName = c.getString(5)
                    )
                )
            }
        }
        return list
    }

    @Synchronized
    fun clearAll() {
        writableDatabase.delete("trip_points", null, null)
        writableDatabase.delete("radar_events", null, null)
        writableDatabase.delete("trip_sessions", null, null)
    }

    companion object {
        private const val DB_NAME = "uz_antiradar_stats.db"
        private const val DB_VERSION = 2

        @Volatile
        private var instance: TripReportRepository? = null

        fun getInstance(context: Context): TripReportRepository {
            return instance ?: synchronized(this) {
                instance ?: TripReportRepository(context).also { instance = it }
            }
        }
    }
}
