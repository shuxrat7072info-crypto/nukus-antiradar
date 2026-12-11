package uz.nukus.antiradar.engine

import android.annotation.SuppressLint
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build

object LocationHelper {

    fun isBetterLocation(candidate: Location, currentBest: Location?): Boolean {
        if (currentBest == null) return true

        val timeDelta = candidate.time - currentBest.time
        val isSignificantlyNewer = timeDelta > 30_000L
        val isSignificantlyOlder = timeDelta < -30_000L
        val isNewer = timeDelta > 0L

        if (isSignificantlyNewer) {
            // Avoid jumping from accurate 20m fix to coarse 800m cell tower unless very stale (>2 min)
            if (candidate.accuracy > 250f && currentBest.accuracy < 60f && timeDelta < 120_000L) {
                return false
            }
            return true
        }
        if (isSignificantlyOlder) return false

        val accDelta = (candidate.accuracy - currentBest.accuracy).toInt()
        val isMoreAccurate = accDelta < 0
        val isLessAccurate = accDelta > 0
        val isSignificantlyLessAccurate = accDelta > 150
        val isSameProvider = candidate.provider == currentBest.provider

        return when {
            isMoreAccurate -> true
            isNewer && !isLessAccurate -> true
            isNewer && !isSignificantlyLessAccurate && isSameProvider -> true
            isNewer && candidate.provider == LocationManager.GPS_PROVIDER && candidate.accuracy <= 40f -> true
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

    @SuppressLint("MissingPermission")
    fun requestAllUpdates(lm: LocationManager, listener: LocationListener) {
        runCatching { lm.removeUpdates(listener) }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                if (lm.isProviderEnabled(LocationManager.FUSED_PROVIDER)) {
                    lm.requestLocationUpdates(LocationManager.FUSED_PROVIDER, 1500L, 0f, listener)
                }
            }
        }
        runCatching {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener)
            }
        }
        runCatching {
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 3000L, 0f, listener)
            }
        }
    }
}
