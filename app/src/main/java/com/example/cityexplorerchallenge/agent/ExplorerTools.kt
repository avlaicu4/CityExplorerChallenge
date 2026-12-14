package com.example.cityexplorerchallenge.agent

import android.content.Context
import com.example.cityexplorerchallenge.Categories
import com.example.cityexplorerchallenge.Challenge
import com.example.cityexplorerchallenge.ChallengeStarter
import com.example.cityexplorerchallenge.OverpassPlacesClient
import com.example.cityexplorerchallenge.Place
import com.example.cityexplorerchallenge.data.ChallengeRepository
import com.example.cityexplorerchallenge.data.SavedPlace
import com.example.cityexplorerchallenge.data.SavedPlaceRepository
import com.example.cityexplorerchallenge.location.LocationFix
import com.example.cityexplorerchallenge.places.PlaceValidator
import org.json.JSONArray
import org.json.JSONObject

/**
 * The app functions exposed to Claude as tools. Every tool works only on the
 * logged-in user's data, so the agent can never read or change another account.
 */
class ExplorerTools(
    context: Context,
    userId: String,
    /** Called when the agent started a challenge, so the UI can offer "Open map". */
    private val onChallengeStarted: (Challenge) -> Unit
) : AgentToolbox {
    private val starter = ChallengeStarter(context, userId)
    private val repository = ChallengeRepository(context, userId)
    private val savedPlaces = SavedPlaceRepository(userId)

    /** Places returned by the last searches, so start_challenge can refer to them by id. */
    private val knownPlaces = mutableMapOf<String, Place>()
    private var cachedFix: LocationFix? = null

    private suspend fun location(): LocationFix {
        val cached = cachedFix
        if (cached != null && System.currentTimeMillis() - cached.timeMillis < 120_000) return cached
        return starter.currentLocation().copy(timeMillis = System.currentTimeMillis()).also { cachedFix = it }
    }

    override fun definitions(): List<ToolSpec> = listOf(
        ToolSpec(
            "get_user_location",
            "Get the user's current GPS position and its accuracy. is_demo=true means GPS is off " +
                "and a demo location is used."
        ),
        ToolSpec(
            "search_nearby_places",
            "Search real places around the user (OpenStreetMap, Wikipedia landmarks and the user's saved places), sorted by " +
                "distance. Each result has a place_id usable with start_challenge and a " +
                "completed_before flag.",
            listOf(
                ParamSpec("category", ParamSpec.Type.STRING, "Optional category filter.",
                    required = false, enumValues = Categories.ALL),
                ParamSpec("radius_meters", ParamSpec.Type.INTEGER, "Search radius, 200-3000. Default 1600.",
                    required = false),
                ParamSpec("limit", ParamSpec.Type.INTEGER, "Max results, 1-20. Default 10.", required = false)
            )
        ),
        ToolSpec(
            "get_explorer_profile",
            "The user's exploration statistics: completed challenges, categories, steps, recently " +
                "visited places, average journal rating and the currently active challenge."
        ),
        ToolSpec(
            "list_saved_places",
            "List the places the user saved in 'My places', with distances from the user."
        ),
        ToolSpec(
            "save_place",
            "Save a place to the user's 'My places' list. Only call when the user asks to save it.",
            listOf(
                ParamSpec("name", ParamSpec.Type.STRING, "Name of the place."),
                ParamSpec("category", ParamSpec.Type.STRING, "Category of the place.", enumValues = Categories.ALL),
                ParamSpec("latitude", ParamSpec.Type.NUMBER, "Latitude in degrees."),
                ParamSpec("longitude", ParamSpec.Type.NUMBER, "Longitude in degrees."),
                ParamSpec("note", ParamSpec.Type.STRING, "Optional short note.", required = false)
            )
        ),
        ToolSpec(
            "start_challenge",
            "Start a challenge to a place from search_nearby_places or list_saved_places. Replaces the " +
                "user's current active challenge, so only call it after the user agreed.",
            listOf(
                ParamSpec("place_id", ParamSpec.Type.STRING, "place_id returned by a previous search."),
                ParamSpec("reason", ParamSpec.Type.STRING, "One short sentence: why this place fits the user.")
            )
        )
    )

    // [AI] Aici se execută unealta cerută de Gemini
    override suspend fun execute(name: String, input: JSONObject): String = when (name) {
        "get_user_location" -> getUserLocation()
        "search_nearby_places" -> searchNearbyPlaces(input)
        "get_explorer_profile" -> getExplorerProfile()
        "list_saved_places" -> listSavedPlaces()
        "save_place" -> savePlace(input)
        "start_challenge" -> startChallenge(input)
        else -> throw IllegalArgumentException("Unknown tool: $name")
    }

    private suspend fun getUserLocation(): String {
        val fix = location()
        return JSONObject()
            .put("latitude", fix.latitude)
            .put("longitude", fix.longitude)
            .put("accuracy_meters", if (fix.isDemo) JSONObject.NULL else fix.accuracyMeters.toInt())
            .put("is_demo", fix.isDemo)
            .toString()
    }

    private suspend fun searchNearbyPlaces(input: JSONObject): String {
        val fix = location()
        val radius = input.optInt("radius_meters", OverpassPlacesClient.DEFAULT_RADIUS_METERS)
            .coerceIn(200, OverpassPlacesClient.MAX_RADIUS_METERS)
        val limit = input.optInt("limit", 10).coerceIn(1, 20)
        val category = input.optString("category").takeIf { it in Categories.ALL }

        // [AI] În chat, OpenStreetMap are doar 6 s: răspunsul vine mai repede, Wikipedia acoperă restul
        val (places, online) = starter.nearbyPlaces(fix, radius, osmBudgetMillis = CHAT_OSM_BUDGET_MILLIS)
        val completedNames = repository.getHistory()
            .filter { it.status == Challenge.STATUS_COMPLETED }
            .map { it.targetPlaceName.lowercase() }
            .toSet()

        val results = places
            .filter { category == null || it.category == category }
            .take(limit)
        results.forEach { knownPlaces[it.id] = it }

        return JSONObject()
            .put("openstreetmap_available", online)
            .put("location_is_demo", fix.isDemo)
            .put("places", JSONArray(results.map {
                it.toJson().put("completed_before", it.name.lowercase() in completedNames)
            }))
            .toString()
    }

    private suspend fun getExplorerProfile(): String {
        val stats = repository.stats()
        val active = repository.getActiveChallenge()
        return JSONObject()
            .put("completed_total", stats.completedTotal)
            .put("completed_today", stats.completedToday)
            .put("explored_meters", stats.exploredMeters)
            .put("steps_on_challenges", stats.totalSteps)
            .put("categories_completed", JSONObject(stats.categoryCounts))
            .put("favorite_category", stats.favoriteCategory ?: JSONObject.NULL)
            .put("average_journal_rating", stats.averageRating ?: JSONObject.NULL)
            .put("recent_places", JSONArray(stats.recentPlaces))
            .put("active_challenge", active?.toJson() ?: JSONObject.NULL)
            .toString()
    }

    private suspend fun listSavedPlaces(): String {
        val fix = location()
        val places = savedPlaces.getAll().map { entity ->
            val place = entity.toPlace(fix.latitude, fix.longitude)
            knownPlaces[place.id] = place
            place.toJson().put("note", entity.note)
        }
        return JSONObject().put("saved_places", JSONArray(places)).toString()
    }

    private suspend fun savePlace(input: JSONObject): String {
        val name = input.optString("name").trim()
        PlaceValidator.validateName(name)?.let { throw IllegalArgumentException(it) }
        val category = input.optString("category").takeIf { it in Categories.ALL } ?: Categories.LOCAL
        val latitude = input.optDouble("latitude")
        val longitude = input.optDouble("longitude")
        PlaceValidator.validateLatitude(latitude.toString())?.let { throw IllegalArgumentException(it) }
        PlaceValidator.validateLongitude(longitude.toString())?.let { throw IllegalArgumentException(it) }

        val id = savedPlaces.add(
            SavedPlace(
                name = name,
                category = category,
                latitude = latitude,
                longitude = longitude,
                note = input.optString("note").take(300)
            )
        )
        return JSONObject().put("saved", true).put("place_id", "${Place.SAVED_PREFIX}$id").toString()
    }

    private suspend fun startChallenge(input: JSONObject): String {
        val placeId = input.optString("place_id")
        val place = knownPlaces[placeId]
            ?: throw IllegalArgumentException(
                "Unknown place_id '$placeId'. Call search_nearby_places or list_saved_places first."
            )
        val reason = input.optString("reason").ifBlank { "recommended by the AI guide" }
        val challenge = starter.startForPlace(
            place = place,
            fix = location(),
            reasons = listOf("AI guide: $reason"),
            source = Challenge.SOURCE_AI_GUIDE
        )
        onChallengeStarted(challenge)
        return JSONObject().put("started", true).put("challenge", challenge.toJson()).toString()
    }

    companion object {
        private const val CHAT_OSM_BUDGET_MILLIS = 6_000L
    }
}
