package com.example.cityexplorerchallenge

import android.content.Context
import com.example.cityexplorerchallenge.data.ChallengeRepository
import com.example.cityexplorerchallenge.data.SavedPlaceRepository
import com.example.cityexplorerchallenge.location.DemoLocation
import com.example.cityexplorerchallenge.location.LocationFix
import com.example.cityexplorerchallenge.location.LocationTracker
import com.example.cityexplorerchallenge.sensors.StepCounter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.example.cityexplorerchallenge.places.WikipediaPlaces
import com.example.cityexplorerchallenge.places.WikipediaPlacesClient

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
    private val wikipediaClient = WikipediaPlacesClient()
    private val engine = ChallengeEngine()

    data class Result(
        val challenge: Challenge?,
        val fix: LocationFix,
        val onlinePlacesLoaded: Boolean,
        val errorMessage: String? = null
    )

    /** Real GPS if possible; the demo location only as a clearly flagged last resort. */
    suspend fun currentLocation(): LocationFix = tracker.getBestLocation() ?: LocationFix.demo()

    /**
     * Places around [fix] from three sources:
     *  - OpenStreetMap (Overpass): most detailed (cafés, shops...), but public servers are often overloaded,
     *    so it gets a time budget;
     *  - Wikipedia GeoSearch: landmarks (museums, churches, squares, parks), fast and reliable;
     *  - the user's own saved places (Firestore).
     * The online sources run in parallel and are merged without duplicates.
     */
    suspend fun nearbyPlaces(
        fix: LocationFix,
        radiusMeters: Int = OverpassPlacesClient.DEFAULT_RADIUS_METERS,
        osmBudgetMillis: Long = OSM_BUDGET_MILLIS
    ): Pair<List<Place>, Boolean> {
        val online: List<Place>? = withContext(Dispatchers.IO) {
            coroutineScope {
                // [API] Wikipedia și OpenStreetMap sunt întrebate în paralel
                val wikipedia = async {
                    runCatching { wikipediaClient.fetchNearbyPlaces(fix.latitude, fix.longitude, radiusMeters) }.getOrNull()
                }
                val budget = if (OverpassPlacesClient.recentlyFailed()) 3_000L else osmBudgetMillis
                // [API] OpenStreetMap are maxim 15 s (3 s dacă a picat recent)
                val osm = withTimeoutOrNull(budget) {
                    runCatching { placesClient.fetchNearbyPlaces(fix.latitude, fix.longitude, radiusMeters) }.getOrNull()
                }
                val wiki = wikipedia.await()
                when {
                    osm != null && wiki != null -> WikipediaPlaces.merge(osm, wiki)
                    else -> osm ?: wiki
                }
            }
        }
        // [FIRESTORE] Locurile salvate de utilizator intră și ele în generare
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
                    "Could not reach OpenStreetMap or Wikipedia. Check your internet or add places in \"My places\"."
            )
        }

        val generated = engine.generate(
            location.latitude,
            location.longitude,
            places,
            repository.getHistory(),
            repository.getRecentSuggestedPlaceNames(),
            preferredCategory
        ) ?: return Result(
            null, location, online,
            "No place found farther than ${ChallengeEngine.MIN_DISTANCE_METERS} m. Walk a bit and try again."
        )

        return Result(start(generated), location, online)
    }

    suspend fun startForPlace(place: Place, fix: LocationFix, reasons: List<String>, source: String): Challenge {
        val completedCount = repository.getHistory().count { it.status == Challenge.STATUS_COMPLETED }
        val challenge = engine.buildChallenge(place, fix.latitude, fix.longitude, completedCount, reasons, source)
        return start(challenge)
    }

    /** Saves the challenge as active and stores the pedometer baseline. */
    private suspend fun start(challenge: Challenge): Challenge {
        // [PAȘI] Salvăm valoarea pedometrului la începutul challenge-ului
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

    companion object {
        /** How long to wait for OpenStreetMap before using only Wikipedia + saved places. */
        private const val OSM_BUDGET_MILLIS = 15_000L
    }
}
