package com.example.cityexplorerchallenge

import org.json.JSONObject
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** All categories the app knows about (OpenStreetMap places and user-saved places). */
object Categories {
    const val FOOD = "Food"
    const val NATURE = "Nature / Sport"
    const val CULTURE = "Culture"
    const val HISTORY = "History"
    const val SHOPPING = "Shopping"
    const val LEARNING = "Learning"
    const val LOCAL = "Local discovery"

    val ALL = listOf(FOOD, NATURE, CULTURE, HISTORY, SHOPPING, LEARNING, LOCAL)
}

data class Place(
    val id: String,
    val name: String,
    val category: String,
    val rawType: String,
    val latitude: Double,
    val longitude: Double,
    val distanceMeters: Int
) {
    val isSavedPlace: Boolean get() = id.startsWith(SAVED_PREFIX)

    fun toJson(): JSONObject = JSONObject()
        .put("place_id", id)
        .put("name", name)
        .put("category", category)
        .put("type", rawType)
        .put("latitude", latitude)
        .put("longitude", longitude)
        .put("distance_meters", distanceMeters)

    companion object {
        const val SAVED_PREFIX = "saved-"
    }
}

data class Challenge(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val description: String,
    val category: String,
    val targetPlaceName: String,
    val rawPlaceType: String,
    val targetLatitude: Double,
    val targetLongitude: Double,
    val userLatitude: Double,
    val userLongitude: Double,
    val distanceMeters: Int,
    val reasoning: List<String>,
    val generatedAt: Long = System.currentTimeMillis(),
    val status: String = STATUS_ACTIVE,
    val completedAt: Long? = null,
    val expiredAt: Long? = null,
    /** Hardware step counter value when the challenge started (null = no step sensor / permission). */
    val stepsAtStart: Long? = null,
    /** Steps walked between start and completion (pedometer sensor). */
    val stepsTaken: Int? = null,
    /** How the challenge was created: algorithm, saved place or AI guide. */
    val source: String = SOURCE_ALGORITHM
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("category", category)
        .put("place", targetPlaceName)
        .put("distance_meters", distanceMeters)
        .put("status", status)
        .put("source", source)
        .put("steps_taken", stepsTaken ?: JSONObject.NULL)

    fun completed(now: Long = System.currentTimeMillis(), stepsNow: Long? = null): Challenge {
        val steps = if (stepsNow != null && stepsAtStart != null && stepsNow >= stepsAtStart) {
            (stepsNow - stepsAtStart).toInt()
        } else {
            null // device rebooted in between, or no step sensor
        }
        return copy(status = STATUS_COMPLETED, completedAt = now, stepsTaken = steps)
    }

    fun expired(now: Long = System.currentTimeMillis()): Challenge =
        copy(status = STATUS_EXPIRED, expiredAt = now)

    fun isExpired(now: Long = System.currentTimeMillis()): Boolean =
        status == STATUS_ACTIVE && now - generatedAt >= EXPIRATION_MILLIS

    companion object {
        const val STATUS_ACTIVE = "Active"
        const val STATUS_COMPLETED = "Completed"
        const val STATUS_EXPIRED = "Expired"

        const val SOURCE_ALGORITHM = "Algorithm"
        const val SOURCE_SAVED_PLACE = "Saved place"
        const val SOURCE_AI_GUIDE = "AI guide"

        const val EXPIRATION_MILLIS = 24L * 60L * 60L * 1000L
    }
}

// [GPS] Formula Haversine: distanța reală pe suprafața Pământului
fun distanceBetweenMeters(
    startLat: Double,
    startLon: Double,
    endLat: Double,
    endLon: Double
): Int {
    val earthRadiusMeters = 6371000.0
    val dLat = Math.toRadians(endLat - startLat)
    val dLon = Math.toRadians(endLon - startLon)
    val lat1 = Math.toRadians(startLat)
    val lat2 = Math.toRadians(endLat)
    val a = sin(dLat / 2) * sin(dLat / 2) +
        cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
    val c = 2 * atan2(sqrt(a), sqrt(1 - a))
    return (earthRadiusMeters * c).roundToInt()
}

/**
 * Initial bearing (forward azimuth) from start to end, in degrees 0..360,
 * where 0 = North, 90 = East. Used by the compass arrow.
 */
fun bearingDegrees(
    startLat: Double,
    startLon: Double,
    endLat: Double,
    endLon: Double
): Double {
    val lat1 = Math.toRadians(startLat)
    val lat2 = Math.toRadians(endLat)
    val dLon = Math.toRadians(endLon - startLon)
    val y = sin(dLon) * cos(lat2)
    val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
    return normalizeDegrees(Math.toDegrees(atan2(y, x)))
}

fun normalizeDegrees(degrees: Double): Double {
    val result = degrees % 360.0
    return if (result < 0) result + 360.0 else result
}

/** 0 -> "N", 45 -> "NE", ... */
fun cardinalDirection(degrees: Double): String {
    val names = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    val index = ((normalizeDegrees(degrees) + 22.5) / 45.0).toInt() % 8
    return names[index]
}

fun formatDistance(meters: Int): String =
    if (meters >= 1000) "%.1f km".format(java.util.Locale.US, meters / 1000.0) else "$meters m"
