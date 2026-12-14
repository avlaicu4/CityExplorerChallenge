package com.example.cityexplorerchallenge

import android.app.Dialog
import android.hardware.GeomagneticField
import android.os.Bundle
import android.view.View
import android.view.Window
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.example.cityexplorerchallenge.auth.requireLoggedInUserId
import com.example.cityexplorerchallenge.data.ChallengeRepository
import com.example.cityexplorerchallenge.location.CompletionRules
import com.example.cityexplorerchallenge.location.DemoLocation
import com.example.cityexplorerchallenge.location.LocationAccess
import com.example.cityexplorerchallenge.location.LocationFix
import com.example.cityexplorerchallenge.location.LocationTracker
import com.example.cityexplorerchallenge.location.PermissionGate
import com.example.cityexplorerchallenge.sensors.CompassReading
import com.example.cityexplorerchallenge.sensors.CompassSensor
import com.example.cityexplorerchallenge.sensors.StepCounter
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Live navigation screen:
 *  - GPS: continuous fused-location updates, accuracy circle, auto-completion inside 150 m;
 *  - Sensor 1 (compass): arrow pointing to the target, corrected for magnetic declination;
 *  - Sensor 2 (pedometer): steps walked since the challenge started.
 */
class MapActivity : AppCompatActivity() {
    private lateinit var repository: ChallengeRepository
    private lateinit var tracker: LocationTracker
    private lateinit var permissionGate: PermissionGate
    private lateinit var compass: CompassSensor
    private lateinit var stepCounter: StepCounter

    private lateinit var mapView: WebView
    private lateinit var tvMapDistance: TextView
    private lateinit var tvGpsStatus: TextView
    private lateinit var tvMapCoordinates: TextView
    private lateinit var tvMapSteps: TextView
    private lateinit var tvCompassHeading: TextView
    private lateinit var imgCompassArrow: ImageView

    private var challenge: Challenge? = null
    private var lastFix: LocationFix? = null
    private var mapReady = false
    private var isCompleting = false
    private var locationJob: Job? = null
    private var stepsTracking = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val userId = requireLoggedInUserId() ?: return
        setContentView(R.layout.activity_map)
        applySystemBarInsets()

        repository = ChallengeRepository(this, userId)
        tracker = LocationTracker(this)
        permissionGate = PermissionGate(this, tracker) // registered in onCreate, as required
        compass = CompassSensor(this)
        stepCounter = StepCounter(this)
        bindViews()

        launchUi {
            repository.expireActiveChallengeIfNeeded()?.let {
                showExpiredDialogAndFinish(it)
                return@launchUi
            }
            val active = repository.getActiveChallenge()
            if (active == null) {
                Toast.makeText(this@MapActivity, "No active challenge found.", Toast.LENGTH_SHORT).show()
                finish()
                return@launchUi
            }
            challenge = active
            findViewById<TextView>(R.id.tvMapTarget).text = "Target: ${active.targetPlaceName}"
            findViewById<Button>(R.id.btnCheckCompletion).setOnClickListener { checkCompletionManually() }

            loadMap(active)
            startCompass()
            startStepCounter(active)
            permissionGate.request(this@MapActivity::onLocationAccess)
        }
    }

    private fun bindViews() {
        mapView = findViewById(R.id.mapWebView)
        tvMapDistance = findViewById(R.id.tvMapDistance)
        tvGpsStatus = findViewById(R.id.tvGpsStatus)
        tvMapCoordinates = findViewById(R.id.tvMapCoordinates)
        tvMapSteps = findViewById(R.id.tvMapSteps)
        tvCompassHeading = findViewById(R.id.tvCompassHeading)
        imgCompassArrow = findViewById(R.id.imgCompassArrow)
    }

    // ---------------------------------------------------------------- GPS

    private fun onLocationAccess(access: LocationAccess) {
        // The permission dialog may have just granted "Physical activity" too.
        if (!stepsTracking) challenge?.let { startStepCounter(it) }
        when (access) {
            LocationAccess.READY -> startLocationUpdates()
            LocationAccess.SERVICES_OFF -> useFallbackLocation("Location is off")
            LocationAccess.DENIED -> useFallbackLocation("No location permission")
        }
    }

    private fun startLocationUpdates() {
        tvGpsStatus.text = "Searching GPS…"
        locationJob?.cancel()
        locationJob = launchUi {
            // Updates stop automatically when the screen is not visible (saves battery).
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // [GPS] Poziții live; repeatOnLifecycle le oprește când ecranul nu e vizibil
                tracker.locationUpdates()
                    .catch { useFallbackLocation("GPS error") }
                    .collect { fix -> onNewFix(fix) }
            }
        }
    }

    /** Without GPS the map still works, but the position is clearly marked and cannot complete. */
    private fun useFallbackLocation(reason: String) {
        val current = challenge ?: return
        val fallback = LocationFix(
            latitude = current.userLatitude,
            longitude = current.userLongitude,
            accuracyMeters = Float.MAX_VALUE,
            isDemo = true
        )
        tvGpsStatus.text = "$reason – demo"
        onNewFix(fallback)
    }

    private fun onNewFix(fix: LocationFix) {
        val current = challenge ?: return
        lastFix = fix
        val distance = distanceBetweenMeters(fix.latitude, fix.longitude, current.targetLatitude, current.targetLongitude)

        tvMapDistance.text = "Distance: ${formatDistance(distance)}"
        if (!fix.isDemo) {
            tvGpsStatus.text = when {
                fix.accuracyMeters <= 15f -> "GPS ±${fix.accuracyMeters.roundToInt()} m · excellent"
                fix.accuracyMeters <= CompletionRules.MAX_ACCURACY_METERS -> "GPS ±${fix.accuracyMeters.roundToInt()} m · good"
                else -> "GPS ±${fix.accuracyMeters.roundToInt()} m · weak"
            }
        }
        tvMapCoordinates.text = "Location source: %s\nYou: %.5f, %.5f\nTarget: %.5f, %.5f · zone %d m".format(
            Locale.US,
            sourceLabel(fix),
            fix.latitude,
            fix.longitude,
            current.targetLatitude,
            current.targetLongitude,
            CompletionRules.RADIUS_METERS
        )
        pushUserToMap(fix)

        // Auto-complete: the user does not even need to press the button.
        // [GPS] Completare automată când utilizatorul intră în zona de 150 m
        if (CompletionRules.evaluate(distance, fix) == CompletionRules.Outcome.COMPLETED) {
            completeChallenge()
        }
    }

    private fun sourceLabel(fix: LocationFix): String = when {
        !fix.isDemo -> if (tracker.hasPreciseLocation()) "live GPS" else "approximate location"
        kotlin.math.abs(fix.latitude - DemoLocation.LATITUDE) < 0.0002 &&
            kotlin.math.abs(fix.longitude - DemoLocation.LONGITUDE) < 0.0002 -> DemoLocation.LABEL
        else -> "position when the challenge was created (GPS off)"
    }

    private fun checkCompletionManually() {
        launchUi {
            repository.expireActiveChallengeIfNeeded()?.let {
                showExpiredDialogAndFinish(it)
                return@launchUi
            }
            val current = challenge ?: return@launchUi
            val fix = lastFix
            if (fix == null) {
                toast("Still waiting for the first GPS fix…")
                return@launchUi
            }
            val distance = distanceBetweenMeters(fix.latitude, fix.longitude, current.targetLatitude, current.targetLongitude)
            when (CompletionRules.evaluate(distance, fix)) {
                CompletionRules.Outcome.COMPLETED -> completeChallenge()
                CompletionRules.Outcome.TOO_FAR -> toast(
                    "Not yet: ${formatDistance(distance)} left (you must be within ${CompletionRules.RADIUS_METERS} m)."
                )
                CompletionRules.Outcome.LOW_ACCURACY -> toast(
                    "You look close, but GPS accuracy is only ±${fix.accuracyMeters.roundToInt()} m. " +
                        "Wait a few seconds in an open area."
                )
                CompletionRules.Outcome.DEMO_LOCATION -> {
                    toast("Turn on precise location to complete challenges.")
                    permissionGate.request(this@MapActivity::onLocationAccess)
                }
            }
        }
    }

    private fun completeChallenge() {
        if (isCompleting) return
        isCompleting = true
        launchUi {
            // [PAȘI] Citim pedometrul ca să salvăm pașii făcuți pe challenge
            val stepsNow = stepCounter.readOnce()
            val completed = try {
                repository.completeActiveChallenge(stepsNow) ?: challenge ?: return@launchUi
            } catch (e: Exception) {
                isCompleting = false // allow a retry on the next GPS fix
                throw e
            }
            locationJob?.cancel() // stop GPS once the goal is reached
            showCompletionDialog(completed)
        }
    }

    // ---------------------------------------------------------------- Map (Leaflet in WebView)

    private fun loadMap(challenge: Challenge) {
        mapView.settings.javaScriptEnabled = true
        mapView.settings.domStorageEnabled = true
        mapView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                mapReady = true
                lastFix?.let { pushUserToMap(it) }
            }

            // [HARTĂ] Biblioteca Leaflet vine din assets (inclusă în aplicație), nu de pe internet
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val url = request?.url ?: return null
                if (url.host != MAP_HOST) return null
                val path = url.path?.removePrefix("/") ?: return null
                val mime = when {
                    path.endsWith(".js") -> "application/javascript"
                    path.endsWith(".css") -> "text/css"
                    path.endsWith(".png") -> "image/png"
                    else -> return null
                }
                return runCatching { WebResourceResponse(mime, "UTF-8", assets.open(path)) }.getOrNull()
            }
        }
        // The page is loaded ONCE; afterwards only the user marker moves (no flicker, no reload).
        mapView.loadDataWithBaseURL(
            "https://$MAP_HOST/",
            buildLeafletMapHtml(challenge),
            "text/html",
            "UTF-8",
            null
        )
    }

    private fun pushUserToMap(fix: LocationFix) {
        if (!mapReady) return
        val accuracy = fix.accuracyMeters.coerceAtMost(2_000f)
        // [HARTĂ] Mutăm doar punctul utilizatorului pe hartă (Leaflet), fără reîncărcare
        mapView.evaluateJavascript(
            "updateUser(${fix.latitude}, ${fix.longitude}, $accuracy, ${fix.isDemo});",
            null
        )
    }

    private fun buildLeafletMapHtml(challenge: Challenge): String {
        val targetName = challenge.targetPlaceName.escapeForJavaScript()
        return """
            <!DOCTYPE html>
            <html>
            <head>
                <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0">
                <link rel="stylesheet" href="leaflet/leaflet.css">
                <script src="leaflet/leaflet.js"></script>
                <style>
                    html, body, #map { height: 100%; width: 100%; margin: 0; padding: 0; }
                    #offline { display: none; position: absolute; z-index: 1000; left: 12px; right: 12px; bottom: 12px;
                        background: #fff3cd; color: #5c4400; padding: 8px 10px; border-radius: 10px;
                        font: 14px sans-serif; box-shadow: 0 1px 4px rgba(0,0,0,.2); }
                </style>
            </head>
            <body>
                <div id="map"></div>
                <div id="offline">Map tiles need internet. Distance, compass and GPS still work.</div>
                <script>
                    const target = [${challenge.targetLatitude}, ${challenge.targetLongitude}];
                    const start = [${challenge.userLatitude}, ${challenge.userLongitude}];
                    const map = L.map('map');
                    L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
                        maxZoom: 19,
                        attribution: '&copy; OpenStreetMap contributors'
                    }).addTo(map).on('tileerror', function () {
                        document.getElementById('offline').style.display = 'block';
                    });

                    L.marker(target).addTo(map).bindPopup('$targetName');
                    L.circle(target, {
                        radius: ${CompletionRules.RADIUS_METERS},
                        color: '#2E7D32', weight: 2, dashArray: '6', fillOpacity: 0.08
                    }).addTo(map);

                    const accuracyCircle = L.circle(start, {
                        radius: 0, color: '#1E88E5', weight: 1, fillOpacity: 0.12
                    }).addTo(map);
                    const userDot = L.circleMarker(start, {
                        radius: 8, color: '#FFFFFF', weight: 3, fillColor: '#1E88E5', fillOpacity: 1
                    }).addTo(map).bindPopup('You');
                    const line = L.polyline([start, target], {
                        color: '#D50000', weight: 4, opacity: 0.8, dashArray: '8 6'
                    }).addTo(map);

                    map.fitBounds(L.latLngBounds([start, target]).pad(0.35));
                    let fittedToLiveFix = false;

                    function updateUser(lat, lng, accuracy, isDemo) {
                        const p = [lat, lng];
                        userDot.setLatLng(p);
                        userDot.setStyle({ fillColor: isDemo ? '#9E9E9E' : '#1E88E5' });
                        accuracyCircle.setLatLng(p).setRadius(isDemo ? 0 : accuracy);
                        line.setLatLngs([p, target]);
                        if (!isDemo && !fittedToLiveFix) {
                            map.fitBounds(L.latLngBounds([p, target]).pad(0.35));
                            fittedToLiveFix = true;
                        }
                    }
                </script>
            </body>
            </html>
        """.trimIndent()
    }

    private fun String.escapeForJavaScript(): String =
        replace("\\", "\\\\")
            .replace("'", "\\'")
            .replace("<", "\\u003c")
            .replace("\n", " ")
            .replace("\r", " ")

    // ---------------------------------------------------------------- Sensor 1: compass

    private fun startCompass() {
        if (!compass.isAvailable) {
            imgCompassArrow.visibility = View.GONE
            tvCompassHeading.text = "No compass\nsensor"
            return
        }
        launchUi {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                compass.readings().collect { reading -> renderCompass(reading) }
            }
        }
    }

    private fun renderCompass(reading: CompassReading) {
        val current = challenge ?: return
        val fix = lastFix
        val fromLat = fix?.latitude ?: current.userLatitude
        val fromLon = fix?.longitude ?: current.userLongitude

        // The magnetometer measures magnetic North; the bearing uses geographic North.
        // [BUSOLĂ] Corecție din nordul magnetic în nordul geografic
        val declination = GeomagneticField(
            fromLat.toFloat(),
            fromLon.toFloat(),
            0f,
            System.currentTimeMillis()
        ).declination
        val trueAzimuth = reading.azimuthDegrees + declination

        val bearing = bearingDegrees(fromLat, fromLon, current.targetLatitude, current.targetLongitude)
        // [BUSOLĂ] Rotim săgeata spre destinație
        imgCompassArrow.rotation = CompassSensor.arrowRotation(bearing, trueAzimuth)
        tvCompassHeading.text = if (reading.needsCalibration) {
            "Calibrate:\nmove phone in 8"
        } else {
            "Target ${cardinalDirection(bearing)}\n${bearing.roundToInt()}°"
        }
    }

    // ---------------------------------------------------------------- Sensor 2: pedometer

    private fun startStepCounter(active: Challenge) {
        when {
            !stepCounter.isAvailable -> {
                tvMapSteps.text = "Step counter not available on this device"
                return
            }
            !stepCounter.hasPermission() -> {
                tvMapSteps.text = "Allow \"Physical activity\" to count your steps"
                return
            }
        }
        stepsTracking = true
        launchUi {
            var baseline = active.stepsAtStart
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // [PAȘI] Pași live de la senzor
                stepCounter.totalSteps().collect { total ->
                    if (!isCompleting && (baseline == null || total < baseline!!)) {
                        // Challenge started before the permission was granted, or the phone rebooted.
                        baseline = total
                        val updated = (challenge ?: active).copy(stepsAtStart = total)
                        challenge = updated
                        repository.updateActiveChallenge(updated)
                    }
                    // [PAȘI] Pași pe challenge = valoarea de acum - valoarea de la start
                    val steps = StepCounter.stepsBetween(baseline, total) ?: 0
                    tvMapSteps.text = "Steps on this challenge: $steps"
                }
            }
        }
    }

    // ---------------------------------------------------------------- Dialogs

    private fun showCompletionDialog(challenge: Challenge) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_challenge_completed)
        dialog.setCancelable(false)

        val steps = challenge.stepsTaken?.let { " You walked $it steps." } ?: ""
        dialog.findViewById<TextView>(R.id.tvCompletedMessage).text =
            "You completed ${challenge.targetPlaceName}.$steps Add a journal note from History!"

        dialog.findViewById<Button>(R.id.btnContinueHome).setOnClickListener {
            dialog.dismiss()
            finish()
        }

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.show()
    }

    private fun showExpiredDialogAndFinish(challenge: Challenge) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_challenge_expired)
        dialog.setCancelable(false)

        dialog.findViewById<TextView>(R.id.tvExpiredMessage).text =
            "${challenge.targetPlaceName} expired after 24 hours. Try a fresh challenge from Home."

        dialog.findViewById<Button>(R.id.btnExpiredNewChallenge).setOnClickListener {
            dialog.dismiss()
            finish()
        }

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.show()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    companion object {
        /** Fake host for the map page; requests to it are served from the app's assets. */
        private const val MAP_HOST = "city-explorer.local"
    }
}
