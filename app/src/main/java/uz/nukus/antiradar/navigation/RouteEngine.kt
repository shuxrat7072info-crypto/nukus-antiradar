package uz.nukus.antiradar.navigation

import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import uz.nukus.antiradar.engine.GeoUtils
import uz.nukus.antiradar.model.RadarCamera
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.min

data class LatLon(
    val latitude: Double,
    val longitude: Double
)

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

enum class TravelMode(
    val osrmProfile: String,
    val emoji: String,
    val labelUz: String,
    val labelRu: String,
    val labelEn: String
) {
    DRIVING("driving", "🚗", "Avtomobil", "Автомобиль", "Car"),
    WALKING("foot", "🚶", "Piyoda", "Пешком", "Walking"),
    TRANSIT("transit", "🚌", "Transport", "Транспорт", "Transit");

    fun label(langCode: String): String = when (langCode) {
        "ru" -> labelRu
        "en" -> labelEn
        else -> labelUz
    }
}

data class NavRoute(
    val destinationName: String,
    val destLat: Double,
    val destLon: Double,
    val points: List<LatLon>,
    val steps: List<NavStep>,
    val totalDistanceMeters: Double,
    val totalDurationSeconds: Double,
    val camerasOnRouteCount: Int,
    val travelMode: TravelMode = TravelMode.DRIVING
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
        _state.update(transform)
    }

    fun clear() {
        _state.value = ActiveNavState()
    }
}

object RouteEngine {

    private data class LocalGazetteerEntry(
        val name: String,
        val subtitle: String,
        val keywords: String,
        val lat: Double,
        val lon: Double
    )

    // Built-in offline Uzbekistan gazetteer (cities & key Nukus/Tashkent landmarks)
    private val OFFLINE_GAZETTEER = listOf(
        LocalGazetteerEntry("Nukus Markaziy Bozor (Orayliq bazar)", "Nukus, Qoraqalpog'iston", "nukus orayliq bazar bozor markaziy", 42.4608, 59.6176),
        LocalGazetteerEntry("Nukus Xalqaro Aeroporti", "Aeroport ko'chasi, Nukus", "nukus aeroport airport аеропорт", 42.4889, 59.6233),
        LocalGazetteerEntry("Nukus Temir Yo'l Vokzali", "Vokzal, Nukus", "nukus vokzal temir yol вокзал", 42.4445, 59.6442),
        LocalGazetteerEntry("Góne Qala Bazarı", "Nukus", "nukus gone qala eski shahar bazar", 42.4535, 59.5895),
        LocalGazetteerEntry("Savitskiy Muzeyi", "Nukus, Rzayev ko'chasi", "nukus savitskiy muzey museum", 42.4660, 59.6126),
        LocalGazetteerEntry("QMU (Berdaq nomidagi universitet)", "Nukus, Ch.Abdirov", "nukus qmu berdaq universitet", 42.4562, 59.6050),
        LocalGazetteerEntry("Mega Nukus / Markaz", "Nukus, Do'stlik guzari", "nukus mega dostlik markaz", 42.4648, 59.6161),
        LocalGazetteerEntry("Xo'jayli markazi", "Xo'jayli, Qoraqalpog'iston", "xojayli xodjeyli хожейли", 42.3982, 59.4480),
        LocalGazetteerEntry("Taxiatosh", "Taxiatosh, Qoraqalpog'iston", "taxiatosh takhiatash тахиаташ", 42.3270, 59.5750),
        LocalGazetteerEntry("Beruniy", "Beruniy, Qoraqalpog'iston", "beruniy beruyni беруний", 41.6911, 60.7525),
        LocalGazetteerEntry("To'rtko'l", "To'rtko'l, Qoraqalpog'iston", "tortkol to'rtko'l турткуль", 41.5517, 61.0003),
        LocalGazetteerEntry("Qo'ng'irot", "Qo'ng'irot, Qoraqalpog'iston", "qongirot kungrad кунград", 43.0714, 58.9042),
        LocalGazetteerEntry("Chimboy", "Chimboy, Qoraqalpog'iston", "chimboy chimbay чимбай", 42.9367, 59.7764),
        LocalGazetteerEntry("Mo'ynoq", "Mo'ynoq, Qoraqalpog'iston", "moynoq muynak муйнак", 43.7683, 59.0214),
        LocalGazetteerEntry("Urganch", "Xorazm viloyati", "urgench urganch ургенч", 41.5500, 60.6333),
        LocalGazetteerEntry("Xiva (Ichan Qal'a)", "Xiva, Xorazm", "xiva khiva хива ichan qala", 41.3783, 60.3639),
        LocalGazetteerEntry("Toshkent (Amir Temur maydoni)", "Toshkent shahri", "toshkent tashkent ташкент markaz", 41.3111, 69.2797),
        LocalGazetteerEntry("Toshkent Xalqaro Aeroporti", "Toshkent", "toshkent aeroport аеропорт", 41.2579, 69.2812),
        LocalGazetteerEntry("Chorsu Bozori", "Toshkent", "chorsu bozor чорсу", 41.3267, 69.2351),
        LocalGazetteerEntry("Samarqand (Registon)", "Samarqand", "samarqand samarkand самарканд registon", 39.6548, 66.9757),
        LocalGazetteerEntry("Buxoro", "Buxoro viloyati", "buxoro bukhara бухара", 39.7747, 64.4286),
        LocalGazetteerEntry("Navoiy", "Navoiy viloyati", "navoiy navoi навои", 40.0844, 65.3792),
        LocalGazetteerEntry("Qarshi", "Qashqadaryo", "qarshi karshi карши", 38.8606, 65.7891),
        LocalGazetteerEntry("Termiz", "Surxondaryo", "termiz termez термез", 37.2242, 67.2783),
        LocalGazetteerEntry("Jizzax", "Jizzax viloyati", "jizzax jizzakh джизак", 40.1158, 67.8422),
        LocalGazetteerEntry("Guliston", "Sirdaryo", "guliston gulistan гулистан", 40.4897, 68.7842),
        LocalGazetteerEntry("Qo'qon", "Farg'ona viloyati", "qoqon kokand коканд", 40.5286, 70.9425),
        LocalGazetteerEntry("Farg'ona", "Farg'ona viloyati", "fargona fergana фергана", 40.3842, 71.7843),
        LocalGazetteerEntry("Namangan", "Namangan viloyati", "namangan наманган", 40.9983, 71.6726),
        LocalGazetteerEntry("Andijon", "Andijon viloyati", "andijon andijan андижан", 40.7821, 72.3442)
    )

    suspend fun searchPlaces(
        query: String,
        biasLat: Double,
        biasLon: Double,
        useNominatim: Boolean = true
    ): Result<List<PlaceResult>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val trimmed = query.trim()
                if (trimmed.isEmpty()) return@runCatching emptyList()

                val regionHint = GeoUtils.detectRegionName(biasLat, biasLon, "uz")
                val collected = ArrayList<PlaceResult>()

                // 1. Offline local Uzbekistan gazetteer matches first (works offline too!)
                val qLow = normalizeLatin(trimmed).lowercase()
                val qTokens = qLow.split(Regex("\\s+")).filter { it.isNotBlank() }
                for (entry in OFFLINE_GAZETTEER) {
                    val haystack = "${entry.keywords} ${normalizeLatin(entry.name).lowercase()}"
                    if (haystack.contains(qLow) ||
                        (qTokens.isNotEmpty() && qTokens.all { haystack.contains(it) })
                    ) {
                        collected.add(PlaceResult(entry.name, entry.subtitle, entry.lat, entry.lon))
                    }
                }

                // 2. Online region-biased queries (Photon + Nominatim with region context)
                val variants = buildQueryVariants(trimmed, regionHint)
                for (v in variants) {
                    runCatching { searchPhoton(v, biasLat, biasLon) }.getOrNull()?.let {
                        collected.addAll(it)
                    }
                    if (useNominatim && collected.size < 8) {
                        runCatching { searchNominatim(v, biasLat, biasLon) }.getOrNull()?.let {
                            collected.addAll(it)
                        }
                    }
                    if (collected.size >= 14) break
                }

                // Deduplicate within ~80m and score by distance + name match quality
                val unique = ArrayList<PlaceResult>()
                for (item in collected) {
                    val dup = unique.any {
                        GeoUtils.distanceMeters(it.lat, it.lon, item.lat, item.lon) < 80.0 &&
                            it.name.equals(item.name, ignoreCase = true)
                    }
                    if (!dup) unique.add(item)
                }

                unique.sortedWith(
                    compareBy<PlaceResult> {
                        val distKm = GeoUtils.distanceMeters(biasLat, biasLon, it.lat, it.lon) / 1000.0
                        val sameRegion = it.subtitle.contains(regionHint, ignoreCase = true)
                        val exactStart = normalizeLatin(it.name).lowercase().startsWith(qLow)
                        var score = distKm
                        if (sameRegion) score -= 40.0
                        if (exactStart) score -= 15.0
                        score
                    }
                ).take(15)
            }
        }

    private fun buildQueryVariants(raw: String, regionHint: String): List<String> {
        val list = linkedSetOf<String>()
        val normalized = normalizeLatin(raw)
        // Prefer user's detected region first so local streets match the map!
        if (!normalized.contains(regionHint, ignoreCase = true) && regionHint != "O'zbekiston") {
            list.add("$raw, $regionHint")
        }
        list.add(raw)
        list.add(normalized)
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
                props.optString("district").takeIf { it.isNotBlank() },
                props.optString("city").takeIf { it.isNotBlank() },
                props.optString("state").takeIf { it.isNotBlank() }
            )
            results.add(
                PlaceResult(
                    name = name,
                    subtitle = parts.joinToString(", ").ifBlank { GeoUtils.detectRegionName(lat, lon) },
                    lat = lat,
                    lon = lon
                )
            )
        }
        return results
    }

    private fun searchNominatim(query: String, biasLat: Double, biasLon: Double): List<PlaceResult> {
        val enc = URLEncoder.encode(query, "UTF-8")
        val left = biasLon - 0.55
        val right = biasLon + 0.55
        val top = biasLat + 0.55
        val bottom = biasLat - 0.55
        val url =
            "https://nominatim.openstreetmap.org/search?format=jsonv2&countrycodes=uz&limit=10" +
                "&viewbox=$left,$top,$right,$bottom&accept-language=uz,kaa,ru&q=$enc"
        val body = httpGet(url)
        val arr = JSONArray(body)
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
    ): Result<NavRoute> = fetchRoute(
        fromLat = fromLat,
        fromLon = fromLon,
        toLat = toLat,
        toLon = toLon,
        destName = destName,
        cameras = cameras,
        travelMode = TravelMode.DRIVING
    )

    suspend fun fetchRoute(
        fromLat: Double,
        fromLon: Double,
        toLat: Double,
        toLon: Double,
        destName: String,
        cameras: List<RadarCamera>,
        travelMode: TravelMode = TravelMode.DRIVING
    ): Result<NavRoute> = fetchRouteAlternatives(
        fromLat = fromLat,
        fromLon = fromLon,
        toLat = toLat,
        toLon = toLon,
        destName = destName,
        cameras = cameras,
        travelMode = travelMode
    ).map { it.first() }

    suspend fun fetchRouteAlternatives(
        fromLat: Double,
        fromLon: Double,
        toLat: Double,
        toLon: Double,
        destName: String,
        cameras: List<RadarCamera>,
        travelMode: TravelMode = TravelMode.DRIVING
    ): Result<List<NavRoute>> = withContext(Dispatchers.IO) {
        runCatching {
            val urls = when (travelMode) {
                TravelMode.WALKING -> listOf(
                    "https://routing.openstreetmap.de/routed-foot/route/v1/driving/$fromLon,$fromLat;$toLon,$toLat?overview=full&geometries=geojson&steps=true&alternatives=false",
                    "https://router.project-osrm.org/route/v1/driving/$fromLon,$fromLat;$toLon,$toLat?overview=full&geometries=geojson&steps=true&alternatives=false"
                )
                TravelMode.DRIVING, TravelMode.TRANSIT -> listOf(
                    "https://router.project-osrm.org/route/v1/driving/$fromLon,$fromLat;$toLon,$toLat?overview=full&geometries=geojson&steps=true&alternatives=true"
                )
            }

            var root: JSONObject? = null
            var usedFootServer = false
            var lastError: Throwable? = null
            for (u in urls) {
                try {
                    val candidate = JSONObject(httpGet(u))
                    if (candidate.optString("code") == "Ok") {
                        root = candidate
                        usedFootServer = u.contains("routed-foot")
                        break
                    }
                } catch (t: Throwable) {
                    lastError = t
                }
            }
            val validRoot = root ?: throw (lastError ?: IllegalStateException("Marshrut topilmadi"))
            val routesArr = validRoot.getJSONArray("routes")
            val parsedRoutes = ArrayList<NavRoute>(routesArr.length().coerceAtMost(3))
            for (rIdx in 0 until routesArr.length().coerceAtMost(3)) {
                val routeObj = routesArr.getJSONObject(rIdx)
                val totalDist = routeObj.getDouble("distance")
                val rawDur = routeObj.getDouble("duration")
                val totalDur = when (travelMode) {
                    TravelMode.WALKING -> if (usedFootServer) rawDur else (totalDist / 1.35).coerceAtLeast(30.0)
                    TravelMode.TRANSIT -> (totalDist / 5.8) + 180.0
                    TravelMode.DRIVING -> rawDur
                }

                val coordsArr = routeObj.getJSONObject("geometry").getJSONArray("coordinates")
                val points = ArrayList<LatLon>(coordsArr.length())
                for (i in 0 until coordsArr.length()) {
                    val pt = coordsArr.getJSONArray(i)
                    points.add(LatLon(pt.getDouble(1), pt.getDouble(0)))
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

                val camCount = if (travelMode == TravelMode.WALKING) 0 else countCamerasAlongRoute(points, cameras)
                parsedRoutes.add(
                    NavRoute(
                        destinationName = destName,
                        destLat = toLat,
                        destLon = toLon,
                        points = points,
                        steps = steps,
                        totalDistanceMeters = totalDist,
                        totalDurationSeconds = totalDur,
                        camerasOnRouteCount = camCount,
                        travelMode = travelMode
                    )
                )
            }
            if (parsedRoutes.isEmpty()) error("Marshrut topilmadi")
            parsedRoutes
        }
    }

    private val roadLimitCache = object : LinkedHashMap<String, Int>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?): Boolean = size > 80
    }

    fun inferHighwayFallbackLimit(highwayClass: String): Int? = when (highwayClass) {
        "motorway" -> 100
        "trunk" -> 90
        "primary", "secondary", "tertiary", "residential", "unclassified" -> 60
        "living_street", "service" -> 20
        else -> null
    }

    suspend fun fetchRoadSpeedLimit(lat: Double, lon: Double): Int? = withContext(Dispatchers.IO) {
        val cellKey = "${(lat * 800).toInt()}_${(lon * 800).toInt()}"
        synchronized(roadLimitCache) {
            roadLimitCache[cellKey]?.let { return@withContext it }
        }
        runCatching {
            val q = "[out:json][timeout:6];way(around:28,$lat,$lon)[\"highway\"];out tags 4;"
            val encoded = URLEncoder.encode(q, "UTF-8")
            val endpoints = listOf(
                "https://overpass-api.de/api/interpreter?data=$encoded",
                "https://overpass.kumi.systems/api/interpreter?data=$encoded"
            )
            var json: JSONObject? = null
            for (ep in endpoints) {
                val res = runCatching { JSONObject(httpGet(ep)) }.getOrNull()
                if (res != null && res.has("elements")) {
                    json = res
                    break
                }
            }
            val elems = json?.optJSONArray("elements") ?: return@runCatching null
            var explicitLimit: Int? = null
            var classFallback: Int? = null
            val allWays = (0 until elems.length())
                .mapNotNull { elems.getJSONObject(it).optJSONObject("tags") }
            // Yard and service roads count only when there is no real road nearby
            val mainWays = allWays.filter {
                it.optString("highway") != "living_street" && inferHighwayFallbackLimit(it.optString("highway")) != null &&
                    it.optString("highway") != "service"
            }
            for (tags in mainWays.ifEmpty { allWays }) {
                val maxStr = tags.optString("maxspeed", "").trim()
                val parsed = maxStr.takeWhile { it.isDigit() }.toIntOrNull()
                if (parsed != null && parsed in 10..130) {
                    explicitLimit = parsed
                    break
                }
                if (classFallback == null) {
                    classFallback = inferHighwayFallbackLimit(tags.optString("highway", ""))
                }
            }
            val result = explicitLimit ?: classFallback
            if (result != null) {
                synchronized(roadLimitCache) { roadLimitCache[cellKey] = result }
            }
            result
        }.getOrNull()
    }

    private fun countCamerasAlongRoute(points: List<LatLon>, cameras: List<RadarCamera>): Int {
        if (points.isEmpty() || cameras.isEmpty()) return 0
        val sampled = ArrayList<LatLon>()
        var lastPt: LatLon? = null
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

        // Off-route check uses segments: vertices can be far apart on straight roads
        var offRouteDist = minRouteDist
        for (i in 0 until route.points.size - 1) {
            val a = route.points[i]
            val b = route.points[i + 1]
            val d = GeoUtils.distanceToSegmentMeters(lat, lon, a.latitude, a.longitude, b.latitude, b.longitude)
            if (d < offRouteDist) offRouteDist = d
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
            needsReroute = offRouteDist > 70.0,
            arrived = false
        )
    }

    private fun httpGet(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12000
            readTimeout = 15000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "UZAntiradar/1.5 (Android)")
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
