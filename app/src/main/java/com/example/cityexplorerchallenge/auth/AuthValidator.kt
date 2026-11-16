package com.example.cityexplorerchallenge.auth

/** Pure validation rules (unit tested). Each function returns an error message or null. */
object AuthValidator {
    private val USERNAME_REGEX = Regex("^[A-Za-z0-9_.]{3,20}$")
    private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    fun validateUsername(username: String): String? = when {
        username.isBlank() -> "Username is required."
        !USERNAME_REGEX.matches(username) -> "3-20 characters: letters, digits, '.' or '_'."
        else -> null
    }

    fun validateEmail(email: String): String? = when {
        email.isBlank() -> "Email is required."
        !EMAIL_REGEX.matches(email) -> "Enter a valid email address."
        else -> null
    }

    /** Stricter than Firebase's own minimum (6 characters). */
    // [VALIDARE] Parolă: minim 8 caractere, cu litere și cifre
    fun validatePassword(password: String): String? = when {
        password.length < 8 -> "Password must have at least 8 characters."
        password.none { it.isLetter() } || password.none { it.isDigit() } ->
            "Password must contain letters and digits."
        else -> null
    }

    fun validateConfirmation(password: String, confirmation: String): String? =
        if (password != confirmation) "Passwords do not match." else null
}
