package com.example.cityexplorerchallenge.location

/** One location reading, with its accuracy and whether it is a real GPS fix or the demo fallback. */
data class LocationFix(
    val latitude: Double,
    val longitude: Double,
    /** Radius (meters) of 68% confidence, as reported by the fused provider. */
    val accuracyMeters: Float,
    val isDemo: Boolean = false,
    val timeMillis: Long = System.currentTimeMillis()
) {
    companion object {
        fun demo() = LocationFix(
            latitude = DemoLocation.LATITUDE,
            longitude = DemoLocation.LONGITUDE,
            accuracyMeters = Float.MAX_VALUE,
            isDemo = true
        )
    }
}

/**
 * Fallback position used ONLY when there is no permission / no GPS, so the app can still be
 * demonstrated. It is always labelled as demo in the UI and can never complete a challenge.
 */
object DemoLocation {
    const val LATITUDE = 50.06143
    const val LONGITUDE = 19.93658
    const val LABEL = "Demo location (Kraków Old Town)"
}

/** The GPS rule that decides when a challenge counts as reached. Pure Kotlin, unit tested. */
object CompletionRules {
    const val RADIUS_METERS = 150

    /** A fix less precise than this could put the user "inside" the radius by mistake. */
    const val MAX_ACCURACY_METERS = 50f

    enum class Outcome { COMPLETED, TOO_FAR, LOW_ACCURACY, DEMO_LOCATION }

    // [GPS] Validare: demo → niciodată; > 150 m → prea departe; precizie > 50 m → așteaptă
    fun evaluate(distanceMeters: Int, fix: LocationFix): Outcome = when {
        fix.isDemo -> Outcome.DEMO_LOCATION
        distanceMeters > RADIUS_METERS -> Outcome.TOO_FAR
        fix.accuracyMeters > MAX_ACCURACY_METERS -> Outcome.LOW_ACCURACY
        else -> Outcome.COMPLETED
    }
}

enum class LocationAccess {
    /** Permission granted and location services are on. */
    READY,

    /** Permission granted, but the user refused to turn location services on. */
    SERVICES_OFF,

    /** The user denied the location permission. */
    DENIED
}
