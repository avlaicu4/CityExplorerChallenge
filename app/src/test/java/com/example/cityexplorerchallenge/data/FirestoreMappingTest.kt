package com.example.cityexplorerchallenge.data

import com.example.cityexplorerchallenge.Categories
import com.example.cityexplorerchallenge.Challenge
import com.example.cityexplorerchallenge.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Firestore stores whole numbers as Long and decimals as Double; the mappers must survive that. */
class FirestoreMappingTest {
    private val challenge = Challenge(
        id = "c1", title = "Find a local food spot: Cafe", description = "Easy challenge",
        category = Categories.FOOD, targetPlaceName = "Cafe", rawPlaceType = "cafe",
        targetLatitude = 45.75, targetLongitude = 21.22, userLatitude = 45.74, userLongitude = 21.21,
        distanceMeters = 420, reasoning = listOf("close", "food time"), generatedAt = 1_000L,
        status = Challenge.STATUS_COMPLETED, completedAt = 2_000L, stepsAtStart = 5_000L, stepsTaken = 380,
        source = Challenge.SOURCE_AI_GUIDE
    )

    /** Simulates what Firestore gives back: Int -> Long. */
    private fun asFirestore(map: Map<String, Any?>): Map<String, Any?> =
        map.mapValues { (_, v) -> if (v is Int) v.toLong() else v }

    @Test
    fun challenge_roundTrip() {
        val back = ChallengeMapper.fromMap("c1", asFirestore(ChallengeMapper.toMap(challenge)))
        assertEquals(challenge, back)
    }

    @Test
    fun challenge_withMissingRequiredField_isSkipped() {
        val broken = ChallengeMapper.toMap(challenge) - "targetLatitude"
        assertNull(ChallengeMapper.fromMap("c1", broken))
    }

    @Test
    fun historyItem_readsEmbeddedJournal() {
        val data = asFirestore(ChallengeMapper.toMap(challenge)) +
            (Fs.JOURNAL to asFirestore(JournalEntry(rating = 4, note = "Great coffee", createdAt = 1, updatedAt = 2).toMap()))
        val item = ChallengeMapper.historyItemFromMap("c1", data)!!
        assertEquals(4, item.journal?.rating)
        assertEquals("Great coffee", item.journal?.note)
        assertNull(ChallengeMapper.historyItemFromMap("c1", asFirestore(ChallengeMapper.toMap(challenge)))!!.journal)
    }

    @Test
    fun savedPlace_roundTripAndConversionToPlace() {
        val place = SavedPlace(id = "abc", name = "My bench", category = Categories.NATURE,
            latitude = 45.7537, longitude = 21.2257, note = "sunset", createdAt = 1, updatedAt = 2)
        val back = SavedPlace.fromMap("abc", asFirestore(place.toMap()))
        assertEquals(place, back)

        val asPlace = place.toPlace(45.7537, 21.2257)
        assertEquals("${Place.SAVED_PREFIX}abc", asPlace.id)
        assertTrue(asPlace.isSavedPlace)
        assertEquals(0, asPlace.distanceMeters)
    }

    @Test
    fun history_isSortedNewestFirst() {
        val old = HistoryItem(challenge.copy(id = "old", completedAt = 10L), null)
        val expired = HistoryItem(challenge.copy(id = "exp", status = Challenge.STATUS_EXPIRED, completedAt = null, expiredAt = 30L), null)
        val recent = HistoryItem(challenge.copy(id = "new", completedAt = 20L), null)
        assertEquals(listOf("exp", "new", "old"), ChallengeMapper.sortHistory(listOf(old, expired, recent)).map { it.challenge.id })
    }

    @Test
    fun stats_countStepsRatingsAndCategories() {
        val now = 1_700_000_000_000L
        val items = listOf(
            HistoryItem(challenge.copy(id = "a", completedAt = now, stepsTaken = 300), JournalEntry(5, "")),
            HistoryItem(challenge.copy(id = "b", category = Categories.NATURE, completedAt = now - 3 * 86_400_000L, stepsTaken = null), JournalEntry(3, "")),
            HistoryItem(challenge.copy(id = "c", status = Challenge.STATUS_EXPIRED, completedAt = null, expiredAt = now), null)
        )
        val stats = ExplorerStats.from(items, now)
        assertEquals(2, stats.completedTotal)
        assertEquals(1, stats.completedToday)
        assertEquals(840, stats.exploredMeters)
        assertEquals(300, stats.totalSteps)
        assertEquals(4.0, stats.averageRating!!, 1e-9)
        assertEquals(mapOf(Categories.FOOD to 1, Categories.NATURE to 1), stats.categoryCounts)
    }
}
