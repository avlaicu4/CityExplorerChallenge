package com.example.cityexplorerchallenge.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Password hashing with PBKDF2-HMAC-SHA256 and a random per-user salt.
 * The plain password is never stored; only (hash, salt) go to the database.
 */
object PasswordHasher {
    private const val ITERATIONS = 120_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 16

    data class Hashed(val hash: String, val salt: String)

    fun hash(password: String): Hashed {
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        return Hashed(encode(derive(password, salt)), encode(salt))
    }

    fun verify(password: String, expectedHash: String, salt: String): Boolean {
        val actual = derive(password, decode(salt))
        // Constant-time comparison, so timing does not leak how many bytes matched.
        return MessageDigest.isEqual(actual, decode(expectedHash))
    }

    private fun derive(password: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, KEY_LENGTH_BITS)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
    private fun decode(text: String): ByteArray = Base64.getDecoder().decode(text)
}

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

    fun validatePassword(password: String): String? = when {
        password.length < 8 -> "Password must have at least 8 characters."
        password.none { it.isLetter() } || password.none { it.isDigit() } ->
            "Password must contain letters and digits."
        else -> null
    }

    fun validateConfirmation(password: String, confirmation: String): String? =
        if (password != confirmation) "Passwords do not match." else null
}
