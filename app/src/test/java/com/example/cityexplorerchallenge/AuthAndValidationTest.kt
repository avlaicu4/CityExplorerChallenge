package com.example.cityexplorerchallenge

import com.example.cityexplorerchallenge.auth.AuthValidator
import com.example.cityexplorerchallenge.auth.PasswordHasher
import com.example.cityexplorerchallenge.places.PlaceValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthAndValidationTest {
    @Test
    fun passwordHash_verifiesOnlyTheRightPassword() {
        val hashed = PasswordHasher.hash("explorer123")
        assertTrue(PasswordHasher.verify("explorer123", hashed.hash, hashed.salt))
        assertFalse(PasswordHasher.verify("explorer124", hashed.hash, hashed.salt))
    }

    @Test
    fun samePassword_getsDifferentSaltAndHash() {
        val a = PasswordHasher.hash("explorer123")
        val b = PasswordHasher.hash("explorer123")
        assertNotEquals(a.salt, b.salt)
        assertNotEquals(a.hash, b.hash)
    }

    @Test
    fun usernameRules() {
        assertNull(AuthValidator.validateUsername("ana_maria"))
        assertNotNull(AuthValidator.validateUsername("ab"))
        assertNotNull(AuthValidator.validateUsername("ana maria"))
    }

    @Test
    fun emailRules() {
        assertNull(AuthValidator.validateEmail("ana@student.upt.ro"))
        assertNotNull(AuthValidator.validateEmail("ana@upt"))
        assertNotNull(AuthValidator.validateEmail(""))
    }

    @Test
    fun passwordRules() {
        assertNull(AuthValidator.validatePassword("explorer1"))
        assertNotNull(AuthValidator.validatePassword("short1"))
        assertNotNull(AuthValidator.validatePassword("onlyletters"))
        assertNotNull(AuthValidator.validatePassword("12345678"))
        assertNotNull(AuthValidator.validateConfirmation("explorer1", "explorer2"))
    }

    @Test
    fun placeCoordinates_acceptCommaAndCheckRanges() {
        assertEquals(45.7537, PlaceValidator.parseCoordinate("45,7537")!!, 1e-9)
        assertNull(PlaceValidator.validateLatitude("45.75"))
        assertNotNull(PlaceValidator.validateLatitude("95"))
        assertNotNull(PlaceValidator.validateLongitude("-181"))
        assertNotNull(PlaceValidator.validateLongitude("abc"))
        assertNotNull(PlaceValidator.validateName(" "))
    }
}
