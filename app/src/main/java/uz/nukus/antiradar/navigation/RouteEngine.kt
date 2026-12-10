package uz.nukus.antiradar.navigation

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.osmdroid.util.GeoPoint
import uz.nukus.antiradar.engine.GeoUtils
import uz.nukus.antiradar.model.RadarCamera
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.min

data class PlaceResult(
    val name: String,
    val subtitle: String,
    val lat: Double,
    val lon: Double
)

data class NavStep(
    val maneuverType: String,
    val modifier: String,
    val roadName: String,
    val lat: Double,
    val lon: Double,
    val distanceMeters: Double
)

data class NavRoute(
    val destinationName: String,
    val destLat: Double,
    val destLon: Double,
    val points: List<GeoPoint>,
    val steps: List<NavStep>,
    val totalDistanceMeters: Double,
    val totalDurationSeconds: Double,
    val camerasOnRouteCount: Int
)

data class ActiveNavState(
    val route: NavRoute? = null,
    val currentStepIndex: Int = 0,
    val distanceToManeuverMeters: Int = 0,
    val remainingDistanceMeters: Int = 0,
    val remainingMinutes: Int = 0,
    val needsReroute: Boolean = false,
    val arrived: Boolean = false
)

object ActiveRouteHolder {
    private val _state = MutableStateFlow(ActiveNavState())
    val state: StateFlow<ActiveNavState> = _state.asStateFlow()

    fun update(transform: (ActiveNavState) -> ActiveNavState) {
        _state.value = transform(_state.value)
    }

    fun clear() {
        _state.value = ActiveNavState()
    }
}

object RouteEngine {

    suspend fun searchPlaces(query: String, biasLat: Double, biasLon: Double): Result<List<PlaceResult>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val trimmed = query.trim()
                if (trimmed.isEmpty()) return@runCatching emptyList()

                val variants = buildQueryVariants(trimmed)
                val collected = ArrayList<PlaceResult>()

                for (v in variants) {
                    runCatching { searchPhoton(v, biasLat, biasLon) }.getOrNull()?.let {
                        collected.addAll(it)
                    }
                    if (collected.size < 6) {
                        runCatching { searchNominatim(v, biasLat, biasLon) }.getOrNull()?.let {
                            collected.addAll(it)
                        }
                    }
                    if (collected.size >= 10) break
                }

                // Deduplicate within ~80m and rank closest to user's area first
                val unique = ArrayList<PlaceResult>()
                for (item in collected) {
                    val dup = unique.any {
                        GeoUtils.distanceMeters(it.lat, it.lon, item.lat, item.lon) < 80.0 &&
                            it.name.equals(item.name, ignoreCase = true)
                    }
                    if (!dup) unique.add(item)
                }

                unique.sortedBy { GeoUtils.distanceMeters(biasLat, biasLon, it.lat, it.lon) }
                    .take(12)
            }
        }

    private fun buildQueryVariants(raw: String): List<String> {
        val list = linkedSetOf(raw)
        val normalized = normalizeLatin(raw)
        list.add(normalized)
        // If Latin input, also add Cyrillic approximation for OSM Russian/Karakalpak Cyrillic POIs
        if (raw.any { it in 'a'..'z' || it in 'A'..'Z' }) {
            list.add(latinToCyrillic(normalized))
        }
        return list.toList()
    }

    private fun normalizeLatin(input: String): String {
        return input
            .replace("o'", "o").replace("O'", "O")
            .replace("g'", "g").replace("G'", "G")
            .replace("'", "").replace("‘", "").replace("’", "").replace("`", "").replace("ʻ", "")
            .replace('ó', 'o').replace('Ó', 'O')
            .replace('ú', 'u').replace('Ú', 'U')
            .replace('á', 'a').replace('Á', 'A')
            .replace('ǵ', 'g').replace('Ǵ', 'G')
            .replace('ń', 'n').replace('Ń', 'N')
            .replace('ı', 'i').replace('İ', 'I')
            .replace('ş', 's').replace('Ş', 'S')
    }

    private fun latinToCyrillic(s: String): String {
        var res = s.lowercase()
        val digraphs = listOf("sh" to "ш", "ch" to "ч", "yo" to "ё", "yu" to "ю", "ya" to "я", "ng" to "нг")
        for ((a, b) in digraphs) res = res.replace(a, b)
        val map = mapOf(
            'a' to 'а', 'b' to 'б', 'v' to 'в', 'g' to 'г', 'd' to 'д', 'e' to 'е',
            'j' to 'ж', 'z' to 'з', 'i' to 'и', 'y' to 'й', 'k' to 'к', 'q' to 'қ',
            'l' to 'л', 'm' to 'м', 'n' to 'н', 'o' to 'о', 'p' to 'п', 'r' to 'р',
            's' to 'с', 't' to 'т', 'u' to 'у', 'f' to 'ф', 'x' to 'х', 'h' to 'ҳ',
            'c' to 'ц', 'w' to 'в'
        )
        return res.map { map[it] ?: it }.joinToString("")
    }

    private fun searchPhoton(query: String, biasLat: Double, biasLon: Double): List<PlaceResult> {
        val enc = URLEncoder.encode(query, "UTF-8")
        val url = "https://photon.komoot.io/api/?q=$enc&lat=$biasLat&lon=$biasLon&limit=10"
        val json = JSONObject(httpGet(url))
        val features = json.optJSONArray("features") ?: return emptyList()
        val results = ArrayList<PlaceResult>()
        for (i in 0 until features.length()) {
            val f = features.getJSONObject(i)
            val coords = f.getJSONObject("geometry").getJSONArray("coordinates")
            val lon = coords.getDouble(0)
            val lat = coords.getDouble(1)
            if (lat !in 36.5..46.5 || lon !in 55.0..74.5) continue
            val props = f.getJSONObject("properties")
            val name = props.optString("name").ifBlank { props.optString("street") }
                .ifBlank { query }
            val parts = listOfNotNull(
                props.optString("street").takeIf { it.isNotBlank() && it != name },
                props.optString("city").takeIf { it.isNotBlank() },
                props.optString("state").takeIf { it.isNotBlank() }
            )
            results.add(
                PlaceResult(
                    name = name,
                    subtitle = parts.joinToString(", ").ifBlank { "O'zbekiston" },
                    lat = lat,
                    lon = lon
                )
            )
        }
        return results
    }

    private fun searchNominatim(query: String, biasLat: Double, biasLon: Double): List<PlaceResult> {
        val enc = URLEncoder.encode(query, "UTF-8")
        val left = biasLon - 0.8
        val right = biasLon + 0.8
        val top = biasLat + 0.8
        val bottom = biasLat - 0.8
        val url =
            "https://nominatim.openstreetmap.org/search?format=jsonv2&countrycodes=uz&limit=8" +
                "&viewbox=$left,$top,$right,$bottom&accept-language=uz,kaa,ru&q=$enc"
        val body = httpGet(url)
        val arr = org.json.JSONArray(body)
        val results = ArrayList<PlaceResult>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val display = obj.optString("display_name", query)
            val parts = display.split(",").map { it.trim() }
            results.add(
                PlaceResult(
                    name = parts.firstOrNull().orEmpty().ifBlank { query },
                    subtitle = parts.drop(1).take(3).joinToString(", "),
                    lat = obj.getDouble("lat"),
                    lon = obj.getDouble("lon")
                )
            )
        }
        return results
    }

    suspend fun fetchDrivingRoute(
        fromLat: Double,
        fromLon: Double,
        toLat: Double,
        toLon: Double,
        destName: String,
        cameras: List<RadarCamera>
    ): Result<NavRoute> = withContext(Dispatchers.IO) {
        runCatching {
            val url =
                "https://router.project-osrm.org/route/v1/driving/$fromLon,$fromLat;$toLon,$toLat" +
                    "?overview=full&geometries=geojson&steps=true"
            val root = JSONObject(httpGet(url))
            if (root.optString("code") != "Ok") {
                error(root.optString("message", "Marshrut topilmadi"))
            }
            val routeObj = root.getJSONArray("routes").getJSONObject(0)
            val totalDist = routeObj.getDouble("distance")
            val totalDur = routeObj.getDouble("duration")

            val coordsArr = routeObj.getJSONObject("geometry").getJSONArray("coordinates")
            val points = ArrayList<GeoPoint>(coordsArr.length())
            for (i in 0 until coordsArr.length()) {
                val pt = coordsArr.getJSONArray(i)
                points.add(GeoPoint(pt.getDouble(1), pt.getDouble(0)))
            }

            val steps = ArrayList<NavStep>()
            val legs = routeObj.optJSONArray("legs")
            if (legs != null && legs.length() > 0) {
                val stepsArr = legs.getJSONObject(0).optJSONArray("steps")
                if (stepsArr != null) {
                    for (i in 0 until stepsArr.length()) {
                        val s = stepsArr.getJSONObject(i)
                        val man = s.getJSONObject("maneuver")
                        val loc = man.getJSONArray("location")
                        steps.add(
                            NavStep(
                                maneuverType = man.optString("type", "turn"),
                                modifier = man.optString("modifier", "straight"),
                                roadName = s.optString("name", ""),
                                lat = loc.getDouble(1),
                                lon = loc.getDouble(0),
                                distanceMeters = s.optDouble("distance", 0.0)
                            )
                        )
                    }
                }
            }

            val camCount = countCamerasAlongRoute(points, cameras)
            NavRoute(
                destinationName = destName,
                destLat = toLat,
                destLon = toLon,
                points = points,
                steps = steps,
                totalDistanceMeters = totalDist,
                totalDurationSeconds = totalDur,
                camerasOnRouteCount = camCount
            )
        }
    }

    private fun countCamerasAlongRoute(points: List<GeoPoint>, cameras: List<RadarCamera>): Int {
        if (points.isEmpty() || cameras.isEmpty()) return 0
        // Sample polyline every ~60m for fast O(N) check
        val sampled = ArrayList<GeoPoint>()
        var lastPt: GeoPoint? = null
        for (pt in points) {
            val prev = lastPt
            if (prev == null || GeoUtils.distanceMeters(prev.latitude, prev.longitude, pt.latitude, pt.longitude) >= 50.0) {
                sampled.add(pt)
                lastPt = pt
            }
        }
        var count = 0
        for (cam in cameras) {
            for (pt in sampled) {
                if (kotlin.math.abs(cam.lat - pt.latitude) > 0.001 || kotlin.math.abs(cam.lon - pt.longitude) > 0.001) {
                    continue
                }
                if (GeoUtils.distanceMeters(cam.lat, cam.lon, pt.latitude, pt.longitude) <= 45.0) {
                    count++
                    break
                }
            }
        }
        return count
    }

    fun evaluateProgress(route: NavRoute, currentIdx: Int, lat: Double, lon: Double): ActiveNavState {
        val distToDest = GeoUtils.distanceMeters(lat, lon, route.destLat, route.destLon)
        if (distToDest <= 45.0) {
            return ActiveNavState(
                route = route,
                currentStepIndex = (route.steps.size - 1).coerceAtLeast(0),
                distanceToManeuverMeters = 0,
                remainingDistanceMeters = 0,
                remainingMinutes = 0,
                needsReroute = false,
                arrived = true
            )
        }

        // Advance step index when passing maneuver point
        var stepIdx = currentIdx.coerceIn(0, (route.steps.size - 1).coerceAtLeast(0))
        while (stepIdx < route.steps.size - 1) {
            val curStep = route.steps[stepIdx]
            val dCur = GeoUtils.distanceMeters(lat, lon, curStep.lat, curStep.lon)
            val nextStep = route.steps[stepIdx + 1]
            val dNext = GeoUtils.distanceMeters(lat, lon, nextStep.lat, nextStep.lon)
            if (dCur <= 35.0 || dNext < dCur * 0.75) {
                stepIdx++
            } else {
                break
            }
        }

        val targetStep = route.steps.getOrNull(stepIdx)
        val distToManeuver = if (targetStep != null) {
            GeoUtils.distanceMeters(lat, lon, targetStep.lat, targetStep.lon).toInt()
        } else {
            distToDest.toInt()
        }

        // Estimate remaining distance from nearest route vertex
        var minRouteDist = Double.MAX_VALUE
        var nearestPtIdx = 0
        for (i in route.points.indices) {
            val p = route.points[i]
            val d = GeoUtils.distanceMeters(lat, lon, p.latitude, p.longitude)
            if (d < minRouteDist) {
                minRouteDist = d
                nearestPtIdx = i
            }
        }

        var remainingM = 0.0
        for (i in nearestPtIdx until (route.points.size - 1)) {
            val a = route.points[i]
            val b = route.points[i + 1]
            remainingM += GeoUtils.distanceMeters(a.latitude, a.longitude, b.latitude, b.longitude)
        }
        val remRatio = if (route.totalDistanceMeters > 1.0) {
            min(1.0, remainingM / route.totalDistanceMeters)
        } else 0.0
        val remMin = ((route.totalDurationSeconds * remRatio) / 60.0).toInt().coerceAtLeast(1)

        return ActiveNavState(
            route = route,
            currentStepIndex = stepIdx,
            distanceToManeuverMeters = distToManeuver,
            remainingDistanceMeters = remainingM.toInt(),
            remainingMinutes = remMin,
            needsReroute = minRouteDist > 70.0,
            arrived = false
        )
    }

    private fun httpGet(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12000
            readTimeout = 15000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "UZAntiradar/1.4 (Android)")
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            conn.disconnect()
            error("HTTP $code")
        }
        return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }.also {
            conn.disconnect()
        }
    }
}
