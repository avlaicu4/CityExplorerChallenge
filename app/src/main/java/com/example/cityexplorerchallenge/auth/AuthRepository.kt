package com.example.cityexplorerchallenge.auth

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import com.example.cityexplorerchallenge.data.AppDatabase
import com.example.cityexplorerchallenge.data.UserEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Keeps track of who is logged in (only the user id is stored, never the password). */
class SessionManager(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("CityExplorerSession", Context.MODE_PRIVATE)

    val currentUserId: Long get() = prefs.getLong(KEY_USER_ID, NO_USER)
    val currentUsername: String get() = prefs.getString(KEY_USERNAME, "").orEmpty()
    val isLoggedIn: Boolean get() = currentUserId != NO_USER

    fun login(user: UserEntity) {
        prefs.edit()
            .putLong(KEY_USER_ID, user.id)
            .putString(KEY_USERNAME, user.username)
            .apply()
    }

    fun logout() {
        prefs.edit().clear().apply()
    }

    companion object {
        const val NO_USER = -1L
        private const val KEY_USER_ID = "USER_ID"
        private const val KEY_USERNAME = "USERNAME"
    }
}

class AuthRepository(context: Context) {
    private val userDao = AppDatabase.get(context).userDao()

    suspend fun register(username: String, email: String, password: String): Result<UserEntity> {
        val cleanUsername = username.trim()
        val cleanEmail = email.trim().lowercase()

        AuthValidator.validateUsername(cleanUsername)?.let { return failure(it) }
        AuthValidator.validateEmail(cleanEmail)?.let { return failure(it) }
        AuthValidator.validatePassword(password)?.let { return failure(it) }

        if (userDao.findByUsername(cleanUsername) != null) return failure("This username is already taken.")
        if (userDao.findByEmail(cleanEmail) != null) return failure("An account with this email already exists.")

        // PBKDF2 is deliberately slow, so it runs off the main thread.
        val hashed = withContext(Dispatchers.Default) { PasswordHasher.hash(password) }
        val user = UserEntity(
            username = cleanUsername,
            email = cleanEmail,
            passwordHash = hashed.hash,
            salt = hashed.salt
        )
        return try {
            val id = userDao.insert(user)
            Result.success(user.copy(id = id))
        } catch (e: SQLiteConstraintException) {
            failure("This username or email is already registered.")
        }
    }

    /** [login] can be either the username or the email. */
    suspend fun login(login: String, password: String): Result<UserEntity> {
        val key = login.trim()
        if (key.isEmpty() || password.isEmpty()) return failure("Enter your username/email and password.")

        val user = if ('@' in key) userDao.findByEmail(key.lowercase()) else userDao.findByUsername(key)
        // Same message for "no such user" and "wrong password" so accounts cannot be enumerated.
        val valid = user != null && withContext(Dispatchers.Default) {
            PasswordHasher.verify(password, user.passwordHash, user.salt)
        }
        if (user == null || !valid) {
            return failure("Wrong username/email or password.")
        }
        return Result.success(user)
    }

    suspend fun getUser(id: Long): UserEntity? = userDao.findById(id)

    suspend fun deleteAccount(id: Long) {
        userDao.findById(id)?.let { userDao.delete(it) }
    }

    private fun failure(message: String): Result<UserEntity> = Result.failure(AuthException(message))
}

class AuthException(message: String) : Exception(message)
