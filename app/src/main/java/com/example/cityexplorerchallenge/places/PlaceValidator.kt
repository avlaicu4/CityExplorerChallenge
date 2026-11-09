package com.example.cityexplorerchallenge.places

/** Form validation for saved places. Pure Kotlin, unit tested. */
object PlaceValidator {
    fun validateName(name: String): String? = when {
        name.isBlank() -> "Name is required."
        name.trim().length < 2 -> "Name is too short."
        else -> null
    }

    /** Accepts both "45.75" and "45,75" (Romanian keyboards use a comma). */
    fun parseCoordinate(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()

    fun validateLatitude(text: String): String? {
        val value = parseCoordinate(text) ?: return "Enter a number."
        return if (value in -90.0..90.0) null else "Latitude must be between -90 and 90."
    }

    fun validateLongitude(text: String): String? {
        val value = parseCoordinate(text) ?: return "Enter a number."
        return if (value in -180.0..180.0) null else "Longitude must be between -180 and 180."
    }
}
