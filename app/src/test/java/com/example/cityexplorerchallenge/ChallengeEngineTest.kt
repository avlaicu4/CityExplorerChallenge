package com.example.cityexplorerchallenge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChallengeEngineTest {
    private val engine = ChallengeEngine()
    private val userLat = 45.7537
    private val userLon = 21.2257

    private fun place(name: String, category: String, distance: Int, id: String = "osm-$name") =
        Place(id, name, category, "type", userLat, userLon, distance)

    private fun completed(name: String, category: String) = Challenge(
        title = "t", description = "d", category = category, targetPlaceName = name, rawPlaceType = "x",
        targetLatitude = 0.0, targetLongitude = 0.0, userLatitude = 0.0, userLongitude = 0.0,
        distanceMeters = 100, reasoning = emptyList(), status = Challenge.STATUS_COMPLETED, completedAt = 1L
    )

    @Test
    fun noPlaces_returnsNull() {
        assertNull(engine.generate(userLat, userLon, emptyList(), emptyList(), hourOfDay = 12))
    }

    @Test
    fun preferredCategory_winsOverEverythingElse() {
        val places = listOf(
            place("Cafe", Categories.FOOD, 250),
            place("Museum", Categories.CULTURE, 300),
            place("Old Wall", Categories.HISTORY, 800)
        )
        val challenge = engine.generate(userLat, userLon, places, emptyList(), preferredCategory = Categories.HISTORY, hourOfDay = 12)
        assertEquals("Old Wall", challenge?.targetPlaceName)
    }

    @Test
    fun equalScores_closerPlaceWins() {
        // Same category and no history -> identical scores except distance bonus band.
        val places = listOf(place("Far park", Categories.NATURE, 700), place("Near park", Categories.NATURE, 650))
        val challenge = engine.generate(userLat, userLon, places, emptyList(), hourOfDay = 3)
        assertEquals("Near park", challenge?.targetPlaceName)
    }

    @Test
    fun placesInsideCompletionRadius_areNeverChosen() {
        // McDonald's at 33 m would complete instantly, so the farther museum wins.
        val places = listOf(place("McDonald's", Categories.FOOD, 33), place("Museum", Categories.CULTURE, 600))
        val challenge = engine.generate(userLat, userLon, places, emptyList(), hourOfDay = 12)
        assertEquals("Museum", challenge?.targetPlaceName)
        assertTrue(challenge!!.distanceMeters >= ChallengeEngine.MIN_DISTANCE_METERS)
    }

    @Test
    fun preferredCategory_isTheOnlyChoiceWhenAvailable() {
        // Even a recently suggested café beats a great museum when the user asked for Food.
        val places = listOf(place("Museum", Categories.CULTURE, 300), place("Cafe", Categories.FOOD, 900))
        val challenge = engine.generate(
            userLat, userLon, places, emptyList(),
            recentSuggestedPlaceNames = setOf("cafe"), preferredCategory = Categories.FOOD, hourOfDay = 12
        )
        assertEquals("Cafe", challenge?.targetPlaceName)
    }

    @Test
    fun preferredCategoryMissing_fallsBackToOtherPlaces() {
        val places = listOf(place("Library", Categories.LEARNING, 300))
        val challenge = engine.generate(userLat, userLon, places, emptyList(), preferredCategory = Categories.FOOD, hourOfDay = 12)
        assertEquals("Library", challenge?.targetPlaceName)
    }

    @Test
    fun onlyTooClosePlaces_returnsNull() {
        val places = listOf(place("Kiosk", Categories.FOOD, 40), place("Bench", Categories.NATURE, 199))
        assertNull(engine.generate(userLat, userLon, places, emptyList(), hourOfDay = 12))
    }

    @Test
    fun recentlyCompletedPlace_isAvoided() {
        val places = listOf(place("Cafe A", Categories.FOOD, 300), place("Cafe B", Categories.FOOD, 400))
        val history = listOf(completed("Cafe A", Categories.FOOD))
        val challenge = engine.generate(userLat, userLon, places, history, hourOfDay = 12)
        assertEquals("Cafe B", challenge?.targetPlaceName)
    }

    @Test
    fun savedPlace_getsBonusAndSource() {
        val places = listOf(
            place("Some shop", Categories.SHOPPING, 300),
            place("My bench", Categories.SHOPPING, 300, id = "${Place.SAVED_PREFIX}7")
        )
        val challenge = engine.generate(userLat, userLon, places, emptyList(), hourOfDay = 3)
        assertNotNull(challenge)
        assertEquals("My bench", challenge!!.targetPlaceName)
        assertEquals(Challenge.SOURCE_SAVED_PLACE, challenge.source)
        assertTrue(challenge.reasoning.size <= 5)
    }

    @Test
    fun difficulty_growsWithCompletedChallenges() {
        assertEquals("Easy", engine.difficultyFor(0))
        assertEquals("Balanced", engine.difficultyFor(5))
        assertEquals("Explorer", engine.difficultyFor(10))
    }

    @Test
    fun timeOfDay_mapping() {
        assertTrue(Categories.FOOD in engine.preferredCategoriesForHour(8))
        assertTrue(Categories.HISTORY in engine.preferredCategoriesForHour(16))
        assertTrue(Categories.LOCAL in engine.preferredCategoriesForHour(22))
    }
}
