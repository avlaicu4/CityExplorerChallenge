package com.example.cityexplorerchallenge.location

import android.Manifest
import android.app.Activity
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority

/**
 * Makes sure the app can actually read the GPS before a screen needs it:
 *  1. asks for FINE + COARSE location (and ACTIVITY_RECOGNITION for the step counter);
 *  2. if location services are off, shows the system "Turn on location" dialog
 *     (SettingsClient + ResolvableApiException) instead of silently using fake coordinates.
 *
 * Must be created in onCreate (activity result launchers have to be registered early).
 */
class PermissionGate(
    private val activity: AppCompatActivity,
    private val tracker: LocationTracker
) {
    private var callback: ((LocationAccess) -> Unit)? = null

    private val permissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (!tracker.hasPermission()) {
            deliver(LocationAccess.DENIED)
            return@registerForActivityResult
        }
        if (!tracker.hasPreciseLocation()) {
            Toast.makeText(
                activity,
                "Only approximate location was allowed. Distances will be imprecise and " +
                    "challenges cannot be completed until you allow precise location.",
                Toast.LENGTH_LONG
            ).show()
        }
        checkLocationSettings()
    }

    private val settingsLauncher = activity.registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        deliver(if (result.resultCode == Activity.RESULT_OK) LocationAccess.READY else LocationAccess.SERVICES_OFF)
    }

    fun request(onResult: (LocationAccess) -> Unit) {
        callback = onResult
        if (tracker.hasPermission()) {
            checkLocationSettings()
        } else {
            // [GPS] Cerem permisiunile: locație precisă/aproximativă + activitate fizică (pași)
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACTIVITY_RECOGNITION
                )
            )
        }
    }

    private fun checkLocationSettings() {
        val locationRequest = LocationRequest.Builder(
            Priority.PRIORITY_HIGH_ACCURACY,
            LocationTracker.UPDATE_INTERVAL_MILLIS
        ).build()
        val settingsRequest = LocationSettingsRequest.Builder()
            .addLocationRequest(locationRequest)
            .setAlwaysShow(true)
            .build()

        // [GPS] Verificăm dacă locația e pornită; dacă nu, apare dialogul de sistem
        LocationServices.getSettingsClient(activity)
            .checkLocationSettings(settingsRequest)
            .addOnSuccessListener { deliver(LocationAccess.READY) }
            .addOnFailureListener { error ->
                if (error is ResolvableApiException) {
                    runCatching {
                        settingsLauncher.launch(IntentSenderRequest.Builder(error.resolution).build())
                    }.onFailure { deliver(LocationAccess.SERVICES_OFF) }
                } else {
                    deliver(LocationAccess.SERVICES_OFF)
                }
            }
    }

    private fun deliver(access: LocationAccess) {
        val pending = callback
        callback = null
        pending?.invoke(access)
    }
}
