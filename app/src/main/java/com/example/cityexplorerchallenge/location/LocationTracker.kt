package com.example.cityexplorerchallenge.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.os.Looper
import androidx.core.content.ContextCompat
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Wraps the Fused Location Provider.
 *
 * What changed compared to the first version of the app:
 *  - continuous updates ([locationUpdates]) instead of a single reading, so the distance
 *    and the map follow the user while walking;
 *  - every reading carries its accuracy, used by [CompletionRules];
 *  - a one-shot reading ([getBestLocation]) tries a fresh fix, then a recent cached one,
 *    and only returns null if neither exists (the caller then decides on demo mode).
 */
class LocationTracker(context: Context) {
    private val appContext = context.applicationContext
    private val client = LocationServices.getFusedLocationProviderClient(appContext)

    fun hasPermission(): Boolean = hasPreciseLocation() || isGranted(Manifest.permission.ACCESS_COARSE_LOCATION)

    /** On Android 12+ the user may grant only "approximate" location (accuracy ~ 1-3 km). */
    fun hasPreciseLocation(): Boolean = isGranted(Manifest.permission.ACCESS_FINE_LOCATION)

    private fun isGranted(permission: String) =
        ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED

    /** Live location stream. Collect it with repeatOnLifecycle(STARTED) so GPS stops in background. */
    @SuppressLint("MissingPermission")
    fun locationUpdates(intervalMillis: Long = UPDATE_INTERVAL_MILLIS): Flow<LocationFix> = callbackFlow {
        if (!hasPermission()) {
            close(SecurityException("Location permission missing"))
            return@callbackFlow
        }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMillis)
            .setMinUpdateIntervalMillis(intervalMillis / 2)
            .setMinUpdateDistanceMeters(2f)
            .setWaitForAccurateLocation(false)
            .build()
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { trySend(it.toFix()) }
            }
        }
        client.requestLocationUpdates(request, callback, Looper.getMainLooper())
            .addOnFailureListener { close(it) }
        awaitClose { client.removeLocationUpdates(callback) }
    }

    /** Best single reading: fresh fix (max 12 s) -> cached fix younger than 2 min -> null. */
    @SuppressLint("MissingPermission")
    suspend fun getBestLocation(): LocationFix? {
        if (!hasPermission()) return null

        val tokenSource = CancellationTokenSource()
        val fresh = try {
            withTimeoutOrNull(FRESH_FIX_TIMEOUT_MILLIS) {
                val request = CurrentLocationRequest.Builder()
                    .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
                    .setMaxUpdateAgeMillis(MAX_CACHED_AGE_MILLIS)
                    .setDurationMillis(FRESH_FIX_TIMEOUT_MILLIS)
                    .build()
                client.getCurrentLocation(request, tokenSource.token).awaitOrNull()
            }
        } catch (e: Exception) {
            null
        } finally {
            tokenSource.cancel()
        }
        if (fresh != null) return fresh.toFix()

        val cached = runCatching { client.lastLocation.awaitOrNull() }.getOrNull()
        return cached
            ?.takeIf { System.currentTimeMillis() - it.time <= MAX_CACHED_AGE_MILLIS * 2 }
            ?.toFix()
    }

    private fun Location.toFix() = LocationFix(
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = if (hasAccuracy()) accuracy else Float.MAX_VALUE,
        isDemo = false,
        timeMillis = time
    )

    companion object {
        const val UPDATE_INTERVAL_MILLIS = 3_000L
        private const val FRESH_FIX_TIMEOUT_MILLIS = 12_000L
        private const val MAX_CACHED_AGE_MILLIS = 60_000L
    }
}

/** Minimal Task -> coroutine bridge (avoids an extra dependency). */
suspend fun <T> Task<T>.awaitOrNull(): T? = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { result -> if (continuation.isActive) continuation.resume(result) }
    addOnFailureListener { error -> if (continuation.isActive) continuation.resumeWithException(error) }
    addOnCanceledListener { continuation.cancel() }
}
