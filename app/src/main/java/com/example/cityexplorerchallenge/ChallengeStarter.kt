package com.example.cityexplorerchallenge

import android.content.Context
import com.example.cityexplorerchallenge.data.ChallengeRepository
import com.example.cityexplorerchallenge.data.SavedPlaceRepository
import com.example.cityexplorerchallenge.location.DemoLocation
import com.example.cityexplorerchallenge.location.LocationFix
import com.example.cityexplorerchallenge.location.LocationTracker
import com.example.cityexplorerchallenge.sensors.StepCounter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Creates and starts challenges. Shared by the Home screen (scoring algorithm),
 * the "My places" screen (start from a saved place) and the AI guide.
 */
class ChallengeStarter(context: Context, userId: String) {
    private val repository = ChallengeRepository(context, userId)
    private val savedPlaces = SavedPlaceRepository(userId)
    private val tracker = LocationTracker(context)
    private val stepCounter = StepCounter(context)
    private val placesClient = OverpassPlacesClient()
    private val engine = ChallengeEngine()

    data class Result(
        val challenge: Challenge?,
        val fix: LocationFix,
        val onlinePlacesLoaded: Boolean,
        val errorMessage: String? = null
    )

    /** Real GPS if possible; the demo location only as a clearly flagged last resort. */
    suspend fun currentLocation(): LocationFix = tracker.getBestLocation() ?: LocationFix.demo()

    /** Places around [fix]: OpenStreetMap + the user's own saved places. */
    suspend fun nearbyPlaces(fix: LocationFix, radiusMeters: Int = OverpassPlacesClient.DEFAULT_RADIUS_METERS): Pair<List<Place>, Boolean> {
        val online = withContext(Dispatchers.IO) {
            runCatching { placesClient.fetchNearbyPlaces(fix.latitude, fix.longitude, radiusMeters) }
        }.getOrNull()
        val saved = runCatching { savedPlaces.getAll() }.getOrDefault(emptyList())
            .map { it.toPlace(fix.latitude, fix.longitude) }
            .filter { it.distanceMeters <= radiusMeters }

        var places = (online.orEmpty() + saved).sortedBy { it.distanceMeters }
        if (places.isEmpty() && fix.isDemo) places = demoPlaces(fix)
        return places to (online != null)
    }

    suspend fun generate(preferredCategory: String?, fix: LocationFix? = null): Result {
        val location = fix ?: currentLocation()
        val (places, online) = nearbyPlaces(location)
        if (places.isEmpty()) {
            return Result(
                challenge = null,
                fix = location,
                onlinePlacesLoaded = online,
                errorMessage = if (online) "No named places found within 1.6 km." else
                    "Could not reach OpenStreetMap. Check your internet or add places in \"My places\"."
            )
        }

        val generated = engine.generate(
            location.latitude,
            location.longitude,
            places,
            repository.getHistory(),
            repository.getRecentSuggestedPlaceNames(),
            preferredCategory
        ) ?: return Result(null, location, online, "No suitable place found.")

        return Result(start(generated), location, online)
    }

    suspend fun startForPlace(place: Place, fix: LocationFix, reasons: List<String>, source: String): Challenge {
        val completedCount = repository.getHistory().count { it.status == Challenge.STATUS_COMPLETED }
        val challenge = engine.buildChallenge(place, fix.latitude, fix.longitude, completedCount, reasons, source)
        return start(challenge)
    }

    /** Saves the challenge as active and stores the pedometer baseline. */
    private suspend fun start(challenge: Challenge): Challenge {
        val started = challenge.copy(stepsAtStart = stepCounter.readOnce())
        repository.saveActiveChallenge(started)
        return started
    }

    private fun demoPlaces(fix: LocationFix): List<Place> = listOf(
        demoPlace("Planty Park", Categories.NATURE, "park", 50.0618, 19.9354, fix),
        demoPlace("Muzeum Krakowa", Categories.CULTURE, "museum", 50.0616, 19.9385, fix),
        demoPlace("St. Mary's Basilica", Categories.HISTORY, "monument", 50.0617, 19.9394, fix),
        demoPlace("Cafe Camelot", Categories.FOOD, "cafe", 50.0632, 19.9382, fix),
        demoPlace("Jagiellonian University", Categories.LEARNING, "university", 50.0610, 19.9328, fix),
        demoPlace("Cloth Hall", Categories.SHOPPING, "marketplace", 50.0616, 19.9373, fix)
    ).takeIf {
        // Only meaningful around the demo coordinates.
        distanceBetweenMeters(fix.latitude, fix.longitude, DemoLocation.LATITUDE, DemoLocation.LONGITUDE) < 5_000
    }.orEmpty()

    private fun demoPlace(name: String, category: String, rawType: String, lat: Double, lon: Double, fix: LocationFix) =
        Place(
            id = "demo-$name",
            name = name,
            category = category,
            rawType = rawType,
            latitude = lat,
            longitude = lon,
            distanceMeters = distanceBetweenMeters(fix.latitude, fix.longitude, lat, lon)
        )
}
