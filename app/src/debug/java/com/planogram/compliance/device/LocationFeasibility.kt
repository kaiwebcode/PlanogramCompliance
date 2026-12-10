package com.planogram.compliance.device

import android.annotation.SuppressLint
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import androidx.core.location.LocationManagerCompat
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

internal data class DevelopmentLocationRules(
    val radiusMeters: Float = 100f,
    val maxUncertaintyMeters: Float = 50f,
    val maxAgeMillis: Long = 30_000,
    val timeoutMillis: Long = 30_000,
) {
    fun problem(accuracy: Float, ageMillis: Long): String? = when {
        ageMillis !in 0..maxAgeMillis -> "Stale location fix"
        !accuracy.isFinite() || accuracy < 0 || accuracy > maxUncertaintyMeters -> "Location uncertainty exceeds ${maxUncertaintyMeters.toInt()} m"
        else -> null
    }

    fun withinRadius(distance: Float) = distance.isFinite() && distance in 0f..radiusMeters
}

internal data class FixOutcome(val fix: Location?, val message: String)

@SuppressLint("MissingPermission")
internal suspend fun currentFix(manager: LocationManager, rules: DevelopmentLocationRules): FixOutcome {
    if (!LocationManagerCompat.isLocationEnabled(manager)) return FixOutcome(null, "Location services are disabled.")
    if (!manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) return FixOutcome(null, "GPS is unavailable or disabled.")
    var issue = "No usable GPS fix"
    return try {
        withTimeoutOrNull(rules.timeoutMillis) {
            suspendCancellableCoroutine { continuation ->
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        if (!continuation.isActive) return
                        val age = (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000
                        val problem = rules.problem(if (location.hasAccuracy()) location.accuracy else Float.NaN, age)
                        if (problem != null) issue = problem
                        else {
                            manager.removeUpdates(this)
                            continuation.resume(FixOutcome(location, "GPS fix available · ±${location.accuracy.toInt()} m · ${age / 1000} s old"))
                        }
                    }
                    override fun onProviderDisabled(provider: String) {
                        manager.removeUpdates(this)
                        if (continuation.isActive) continuation.resume(FixOutcome(null, "GPS was disabled."))
                    }
                    override fun onProviderEnabled(provider: String) = Unit
                    @Suppress("DEPRECATION")
                    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
                }
                manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, listener, Looper.getMainLooper())
                continuation.invokeOnCancellation { manager.removeUpdates(listener) }
            }
        } ?: FixOutcome(null, "Timed out after ${rules.timeoutMillis / 1000} s. $issue.")
    } catch (_: SecurityException) {
        FixOutcome(null, "Precise location permission is required for this test.")
    } catch (_: IllegalArgumentException) {
        FixOutcome(null, "GPS is unavailable on this device.")
    }
}
