package uz.nukus.antiradar.engine

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.HandlerThread
import android.os.Looper
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority

object LocationHelper {

    fun isBetterLocation(candidate: Location, currentBest: Location?): Boolean {
        if (currentBest == null) return true

        val timeDelta = candidate.time - currentBest.time
        val isSignificantlyNewer = timeDelta > 20_000L
        val isSignificantlyOlder = timeDelta < -20_000L
        val isNewer = timeDelta > 0L

        if (isSignificantlyNewer) {
            if (candidate.accuracy > 250f && currentBest.accuracy < 60f && timeDelta < 90_000L) {
                return false
            }
            return true
        }
        if (isSignificantlyOlder) return false

        // Do not let coarse cellular/Wi-Fi network fixes overwrite a sharp GPS/Fused fix
        if (candidate.provider == LocationManager.NETWORK_PROVIDER &&
            currentBest.provider != LocationManager.NETWORK_PROVIDER &&
            timeDelta < 45_000L &&
            currentBest.accuracy <= 65f
        ) {
            return false
        }
        // Prevent cross-provider alternation from causing sub-second accuracy jitter
        if (isNewer &&
            candidate.provider != currentBest.provider &&
            timeDelta < 10_000L &&
            candidate.accuracy > currentBest.accuracy + 8f
        ) {
            return false
        }

        val accDelta = (candidate.accuracy - currentBest.accuracy).toInt()
        val isMoreAccurate = accDelta < 0
        val isLessAccurate = accDelta > 0
        val isSignificantlyLessAccurate = accDelta > 150
        val isSameProvider = candidate.provider == currentBest.provider

        return when {
            isMoreAccurate -> true
            isNewer && !isLessAccurate -> true
            isNewer && !isSignificantlyLessAccurate && isSameProvider -> true
            isNewer && (candidate.provider == "fused" || candidate.provider == LocationManager.GPS_PROVIDER) &&
                candidate.accuracy <= 40f -> true
            else -> false
        }
    }

    @SuppressLint("MissingPermission")
    fun getBestLastKnownLocation(lm: LocationManager): Location? {
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }
        var best: Location? = null
        for (p in providers) {
            val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
            if (isBetterLocation(loc, best)) {
                best = loc
            }
        }
        return best
    }

    class DualLocationTracker(
        context: Context,
        private val intervalMs: Long,
        private val useBackgroundThread: Boolean = false,
        private val onFix: (Location) -> Unit
    ) {
        private val appCtx = context.applicationContext
        private val lm = appCtx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        private val fusedClient: FusedLocationProviderClient =
            LocationServices.getFusedLocationProviderClient(appCtx)

        private var bgThread: HandlerThread? = null
        private var bestLoc: Location? = null
        private var started = false

        private val gmsCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { handleFix(it) }
            }
        }

        private val lmListener = LocationListener { loc -> handleFix(loc) }

        private fun handleFix(loc: Location) {
            synchronized(this) {
                if (!started) return
                if (isBetterLocation(loc, bestLoc)) {
                    bestLoc = loc
                    onFix(loc)
                }
            }
        }

        @SuppressLint("MissingPermission")
        fun start() {
            if (started) return
            started = true

            val targetLooper = if (useBackgroundThread) {
                val ht = HandlerThread("UZAntiradarLocation").apply { start() }
                bgThread = ht
                ht.looper
            } else {
                Looper.getMainLooper()
            }

            // 1. Seed immediately from Google Play Fused lastLocation & currentLocation (Wi-Fi + GPS)
            runCatching {
                fusedClient.lastLocation.addOnSuccessListener { loc ->
                    if (loc != null) handleFix(loc)
                }
                fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                    .addOnSuccessListener { loc ->
                        if (loc != null) handleFix(loc)
                    }
                val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
                    .setMinUpdateIntervalMillis((intervalMs / 2).coerceAtLeast(500L))
                    .setMinUpdateDistanceMeters(0f)
                    .build()
                fusedClient.requestLocationUpdates(req, gmsCallback, targetLooper)
            }

            // 2. Fallback & hardware GPS backup (skip NETWORK_PROVIDER updates to prevent indoor drift spikes)
            getBestLastKnownLocation(lm)?.let { handleFix(it) }
            runCatching {
                if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, intervalMs, 0f, lmListener, targetLooper)
                }
            }
        }

        fun stop() {
            synchronized(this) {
                if (!started) return
                started = false
                bestLoc = null
            }
            runCatching { fusedClient.removeLocationUpdates(gmsCallback) }
            runCatching { lm.removeUpdates(lmListener) }
            runCatching { bgThread?.quitSafely() }
            bgThread = null
        }
    }
}
