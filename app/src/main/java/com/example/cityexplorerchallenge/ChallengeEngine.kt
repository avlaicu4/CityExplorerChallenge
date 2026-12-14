package com.example.cityexplorerchallenge

import com.example.cityexplorerchallenge.location.CompletionRules
import java.util.Calendar

class ChallengeEngine {
    fun generate(
        userLatitude: Double,
        userLongitude: Double,
        places: List<Place>,
        history: List<Challenge>,
        recentSuggestedPlaceNames: Set<String> = emptySet(),
        preferredCategory: String? = null,
        hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    ): Challenge? {
        // [ALGORITM] Locurile din zona de validare (150 m) s-ar completa instant, deci le ignorăm
        val reachablePlaces = places.filter { it.distanceMeters >= MIN_DISTANCE_METERS }
        if (reachablePlaces.isEmpty()) return null

        // [ALGORITM] Categoria aleasă de utilizator: dacă există locuri din ea, alegem DOAR dintre ele
        val inPreferredCategory = reachablePlaces.filter { it.category == preferredCategory }
        val basePlaces = inPreferredCategory.ifEmpty { reachablePlaces }

        val freshPlaces = basePlaces.filter { it.name.lowercase() !in recentSuggestedPlaceNames }
        val candidatePlaces = if (freshPlaces.size >= MIN_FRESH_PLACES_TO_AVOID_REPEATS || freshPlaces.isNotEmpty() && inPreferredCategory.isNotEmpty()) {
            freshPlaces
        } else {
            basePlaces
        }
        val completed = history.filter { it.status == Challenge.STATUS_COMPLETED }
        val recentlyCompletedNames = completed.take(5).map { it.targetPlaceName.lowercase() }.toSet()
        val completedCategories = completed.map { it.category }.toSet()
        val lastCategory = completed.firstOrNull()?.category
        val preferredTimeCategories = preferredCategoriesForHour(hourOfDay)
        val completionCount = completed.size
        val maxDistance = when {
            completionCount >= 10 -> 1600
            completionCount >= 5 -> 1200
            else -> 900
        }

        // [ALGORITM] Fiecare loc primește un scor; câștigă cel cu scorul cel mai mare
        val scoredPlaces = candidatePlaces.map { place ->
            val reasons = mutableListOf<String>()
            var score = 0

            if (place.distanceMeters <= maxDistance) {
                score += 35
                reasons.add("destination is within today's difficulty range (${formatDistance(maxDistance)})")
            } else {
                score -= 20
                reasons.add("destination is farther, so it receives lower priority")
            }

            if (place.name.lowercase() !in recentlyCompletedNames) {
                score += 25
                reasons.add("this exact place was not completed recently")
            } else {
                score -= 50
                reasons.add("recently completed places are avoided")
            }

            if (place.name.lowercase() !in recentSuggestedPlaceNames) {
                score += 22
                reasons.add("not suggested in the last few refreshes")
            } else {
                score -= 80
                reasons.add("recently suggested places are avoided")
            }

            if (place.category !in completedCategories) {
                score += 30
                reasons.add("category not explored before")
            } else {
                score += 8
                reasons.add("category was explored before, but nearby place is still relevant")
            }

            if (lastCategory == null || place.category != lastCategory) {
                score += 18
                reasons.add("avoids repeating the last completed category")
            } else {
                score -= 15
                reasons.add("same as the last category, so it is slightly deprioritized")
            }

            if (place.category in preferredTimeCategories) {
                score += 16
                reasons.add("category matches the current time of day")
            }

            if (preferredCategory != null && place.category == preferredCategory) {
                score += 120
                reasons.add("matches your selected category preference")
            }

            if (place.isSavedPlace) {
                score += 20
                reasons.add("this is one of your saved places")
            }

            ScoredPlace(place, score, reasons)
        }

        val selected = scoredPlaces.maxWithOrNull(
            // On equal score the closer place wins (maxWith picks the "largest" element).
            compareBy<ScoredPlace> { it.score }.thenByDescending { it.place.distanceMeters }
        ) ?: return null

        val source = if (selected.place.isSavedPlace) Challenge.SOURCE_SAVED_PLACE else Challenge.SOURCE_ALGORITHM
        return buildChallenge(
            selected.place,
            userLatitude,
            userLongitude,
            completed.size,
            selected.reasons.take(5),
            source
        )
    }

    /**
     * Builds a challenge for one specific place. Used by the scoring algorithm,
     * by "Start challenge" on a saved place and by the AI guide.
     */
    fun buildChallenge(
        place: Place,
        userLatitude: Double,
        userLongitude: Double,
        completedCount: Int,
        reasons: List<String>,
        source: String
    ): Challenge {
        val difficulty = difficultyFor(completedCount)
        val title = when (place.category) {
            Categories.FOOD -> "Find a local food spot: ${place.name}"
            Categories.NATURE -> "Reach a green or active place: ${place.name}"
            Categories.CULTURE -> "Discover a cultural place: ${place.name}"
            Categories.HISTORY -> "Visit a historical point: ${place.name}"
            Categories.SHOPPING -> "Explore a local shopping place: ${place.name}"
            Categories.LEARNING -> "Find a learning place: ${place.name}"
            else -> "Explore ${place.name}"
        }

        return Challenge(
            title = title,
            description = "$difficulty challenge: go to ${place.name}, about ${formatDistance(place.distanceMeters)} away.",
            category = place.category,
            targetPlaceName = place.name,
            rawPlaceType = place.rawType,
            targetLatitude = place.latitude,
            targetLongitude = place.longitude,
            userLatitude = userLatitude,
            userLongitude = userLongitude,
            distanceMeters = place.distanceMeters,
            reasoning = reasons,
            source = source
        )
    }

    fun difficultyFor(completedCount: Int): String = when {
        completedCount >= 10 -> "Explorer"
        completedCount >= 5 -> "Balanced"
        else -> "Easy"
    }

    internal fun preferredCategoriesForHour(hour: Int): Set<String> {
        return when (hour) {
            in 6..10 -> setOf("Food", "Nature / Sport")
            in 11..14 -> setOf("Food", "Culture")
            in 15..18 -> setOf("Nature / Sport", "History", "Culture")
            else -> setOf("Culture", "History", "Local discovery")
        }
    }

    companion object {
        private const val MIN_FRESH_PLACES_TO_AVOID_REPEATS = 3

        /** A challenge must be a real walk: farther than the 150 m completion radius (+50 m margin). */
        const val MIN_DISTANCE_METERS = CompletionRules.RADIUS_METERS + 50
    }

    private data class ScoredPlace(
        val place: Place,
        val score: Int,
        val reasons: List<String>
    )
}
