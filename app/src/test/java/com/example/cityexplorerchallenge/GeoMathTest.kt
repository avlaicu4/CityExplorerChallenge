package com.example.cityexplorerchallenge

import com.example.cityexplorerchallenge.sensors.CompassSensor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GeoMathTest {
    @Test
    fun haversine_knownDistance() {
        // Two points in central Timișoara, ~530 m apart (checked independently).
        val d = distanceBetweenMeters(45.7537, 21.2257, 45.7579, 21.2290)
        assertEquals(530.0, d.toDouble(), 60.0)
    }

    @Test
    fun haversine_samePoint_isZero() {
        assertEquals(0, distanceBetweenMeters(50.0, 19.9, 50.0, 19.9))
    }

    @Test
    fun bearing_cardinalDirections() {
        assertEquals(0.0, bearingDegrees(45.0, 21.0, 46.0, 21.0), 0.5)   // north
        assertEquals(90.0, bearingDegrees(0.0, 21.0, 0.0, 22.0), 0.5)    // east (on the equator)
        assertEquals(180.0, bearingDegrees(46.0, 21.0, 45.0, 21.0), 0.5) // south
        assertEquals(270.0, bearingDegrees(0.0, 22.0, 0.0, 21.0), 0.5)   // west
    }

    @Test
    fun cardinalNames() {
        assertEquals("N", cardinalDirection(359.0))
        assertEquals("NE", cardinalDirection(44.0))
        assertEquals("SW", cardinalDirection(225.0))
    }

    @Test
    fun compassArrow_isRelativeToPhoneHeading() {
        // Target to the east, phone pointing east -> arrow straight up.
        assertEquals(0f, CompassSensor.arrowRotation(90.0, 90f), 0.01f)
        // Target north, phone pointing east -> arrow points left (270°).
        assertEquals(270f, CompassSensor.arrowRotation(0.0, 90f), 0.01f)
    }

    @Test
    fun compassSmoothing_handlesWrapAround() {
        val smoothed = CompassSensor.smoothAngle(350f, 10f)
        // Moves 20% of the 20° gap through north, not 340° the long way round.
        assertEquals(354f, smoothed, 0.01f)
    }

    @Test
    fun formatDistance_usesKmAboveOneThousand() {
        assertEquals("850 m", formatDistance(850))
        assertEquals("1.2 km", formatDistance(1234))
    }

    @Test
    fun stepsBetween_handlesRebootAndMissingSensor() {
        assertEquals(120, com.example.cityexplorerchallenge.sensors.StepCounter.stepsBetween(1000, 1120))
        assertNull(com.example.cityexplorerchallenge.sensors.StepCounter.stepsBetween(1000, 50))
        assertNull(com.example.cityexplorerchallenge.sensors.StepCounter.stepsBetween(null, 50))
    }
}
