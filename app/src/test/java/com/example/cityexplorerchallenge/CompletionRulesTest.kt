package com.example.cityexplorerchallenge

import com.example.cityexplorerchallenge.location.CompletionRules
import com.example.cityexplorerchallenge.location.CompletionRules.Outcome
import com.example.cityexplorerchallenge.location.LocationFix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CompletionRulesTest {
    private fun fix(accuracy: Float, demo: Boolean = false) = LocationFix(45.75, 21.22, accuracy, demo)

    @Test
    fun insideRadius_withGoodAccuracy_completes() {
        assertEquals(Outcome.COMPLETED, CompletionRules.evaluate(120, fix(12f)))
    }

    @Test
    fun outsideRadius_isTooFar() {
        assertEquals(Outcome.TOO_FAR, CompletionRules.evaluate(151, fix(5f)))
    }

    @Test
    fun insideRadius_butImpreciseFix_isRejected() {
        // A ±300 m fix could be anywhere: it must not validate a 150 m challenge.
        assertEquals(Outcome.LOW_ACCURACY, CompletionRules.evaluate(80, fix(300f)))
    }

    @Test
    fun demoLocation_neverCompletes() {
        assertEquals(Outcome.DEMO_LOCATION, CompletionRules.evaluate(0, fix(1f, demo = true)))
    }

    @Test
    fun challengeCompletion_storesStepsWalked() {
        val challenge = Challenge(
            title = "t", description = "d", category = Categories.FOOD, targetPlaceName = "Cafe",
            rawPlaceType = "cafe", targetLatitude = 0.0, targetLongitude = 0.0, userLatitude = 0.0,
            userLongitude = 0.0, distanceMeters = 300, reasoning = emptyList(), stepsAtStart = 5_000
        )
        assertEquals(420, challenge.completed(now = 10L, stepsNow = 5_420).stepsTaken)
        assertNull(challenge.completed(now = 10L, stepsNow = 30).stepsTaken) // phone rebooted
        assertEquals(Challenge.STATUS_COMPLETED, challenge.completed(now = 10L).status)
    }

    @Test
    fun challengeExpires_after24Hours() {
        val challenge = Challenge(
            title = "t", description = "d", category = Categories.FOOD, targetPlaceName = "Cafe",
            rawPlaceType = "cafe", targetLatitude = 0.0, targetLongitude = 0.0, userLatitude = 0.0,
            userLongitude = 0.0, distanceMeters = 300, reasoning = emptyList(), generatedAt = 0L
        )
        assertEquals(false, challenge.isExpired(now = Challenge.EXPIRATION_MILLIS - 1))
        assertEquals(true, challenge.isExpired(now = Challenge.EXPIRATION_MILLIS))
    }
}
