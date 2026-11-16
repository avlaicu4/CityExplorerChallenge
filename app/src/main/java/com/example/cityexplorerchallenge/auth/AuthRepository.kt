package com.example.cityexplorerchallenge.auth

import com.example.cityexplorerchallenge.data.Fs
import com.example.cityexplorerchallenge.data.userDoc
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.tasks.await

/**
 * Accounts with Firebase Authentication (email + password).
 * Firebase stores and hashes the passwords on its servers; the app never keeps them.
 * The username is saved as the Firebase display name and in Firestore (users/{uid}),
 * and reserved in usernames/{name} so two people cannot pick the same one.
 */
class AuthRepository {
    private val auth = FirebaseAuth.getInstance()
    private val db = FirebaseFirestore.getInstance()

    val currentUser: FirebaseUser? get() = auth.currentUser

    suspend fun register(username: String, email: String, password: String): Result<FirebaseUser> {
        val cleanUsername = username.trim()
        val cleanEmail = email.trim().lowercase()
        AuthValidator.validateUsername(cleanUsername)?.let { return failure(it) }
        AuthValidator.validateEmail(cleanEmail)?.let { return failure(it) }
        AuthValidator.validatePassword(password)?.let { return failure(it) }

        // 1. Create the Firebase account (this also logs the user in).
        val user = try {
            // [AUTH] Firebase creează contul (email + parolă); parola o păstrează Firebase, nu aplicația
            auth.createUserWithEmailAndPassword(cleanEmail, password).await().user
                ?: return failure("Could not create the account.")
        } catch (e: Exception) {
            return failure(friendlyMessage(e))
        }

        // 2. Reserve the username and create the profile in one transaction.
        try {
            // [FIRESTORE] Tranzacție: rezervă username-ul (unic) și creează profilul users/{uid}
            db.runTransaction { tx ->
                val nameRef = db.collection(Fs.USERNAMES).document(cleanUsername.lowercase())
                if (tx.get(nameRef).exists()) {
                    throw FirebaseFirestoreException(USERNAME_TAKEN, FirebaseFirestoreException.Code.ABORTED)
                }
                tx.set(nameRef, mapOf("uid" to user.uid))
                tx.set(
                    db.userDoc(user.uid),
                    mapOf(
                        "username" to cleanUsername,
                        "email" to cleanEmail,
                        "createdAt" to System.currentTimeMillis()
                    )
                )
            }.await()
            user.updateProfile(UserProfileChangeRequest.Builder().setDisplayName(cleanUsername).build()).await()
        } catch (e: Exception) {
            // Roll back: do not leave an account without a profile.
            // [AUTH] Dacă profilul nu s-a salvat, ștergem contul creat (rollback)
            runCatching { user.delete().await() }
            auth.signOut()
            return failure(
                if (e.hasMessage(USERNAME_TAKEN)) "This username is already taken." else friendlyMessage(e)
            )
        }
        return Result.success(user)
    }

    suspend fun login(email: String, password: String): Result<FirebaseUser> {
        val cleanEmail = email.trim().lowercase()
        if (cleanEmail.isEmpty() || password.isEmpty()) return failure("Enter your email and password.")
        return try {
            // [AUTH] Login cu Firebase Authentication
            val user = auth.signInWithEmailAndPassword(cleanEmail, password).await().user
                ?: return failure("Login failed.")
            Result.success(user)
        } catch (e: Exception) {
            failure(friendlyMessage(e))
        }
    }

    /** Firebase sends an email with a reset link. */
    suspend fun sendPasswordReset(email: String): Result<Unit> {
        val cleanEmail = email.trim().lowercase()
        AuthValidator.validateEmail(cleanEmail)?.let { return Result.failure(AuthException(it)) }
        return try {
            // [AUTH] Firebase trimite emailul de resetare a parolei
            auth.sendPasswordResetEmail(cleanEmail).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(AuthException(friendlyMessage(e)))
        }
    }

    fun logout() = auth.signOut()

    /**
     * Deletes all Firestore data, the username reservation and the Firebase account.
     * Firebase requires a recent login for deletion, so the password is asked again first.
     */
    suspend fun deleteAccount(password: String): Result<Unit> {
        val user = auth.currentUser ?: return Result.failure(AuthException("Not logged in."))
        val email = user.email ?: return Result.failure(AuthException("Account has no email."))
        return try {
            // [AUTH] Firebase cere re-autentificare înainte de ștergerea contului
            user.reauthenticate(EmailAuthProvider.getCredential(email, password)).await()

            val userRef = db.userDoc(user.uid)
            val username = userRef.get().await().getString("username")
            // Firestore does not delete sub-collections automatically.
            for (sub in listOf(Fs.CHALLENGES, Fs.SAVED_PLACES)) {
                val docs = userRef.collection(sub).get().await().documents
                docs.chunked(400).forEach { chunk ->
                    val batch = db.batch()
                    chunk.forEach { batch.delete(it.reference) }
                    batch.commit().await()
                }
            }
            val batch = db.batch()
            if (username != null) batch.delete(db.collection(Fs.USERNAMES).document(username.lowercase()))
            batch.delete(userRef)
            batch.commit().await()

            // [AUTH] La final ștergem și contul din Firebase Authentication
            user.delete().await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(AuthException(friendlyMessage(e)))
        }
    }

    private fun failure(message: String): Result<FirebaseUser> = Result.failure(AuthException(message))

    companion object {
        private const val USERNAME_TAKEN = "USERNAME_TAKEN"

        /** Turns Firebase exceptions into messages a user understands. */
        // [UI] Erorile Firebase devin mesaje clare pentru utilizator
        fun friendlyMessage(e: Throwable): String = when (e) {
            is FirebaseAuthWeakPasswordException -> "Password is too weak."
            is FirebaseAuthUserCollisionException -> "An account with this email already exists."
            is FirebaseAuthInvalidUserException -> "Wrong email or password."
            is FirebaseAuthInvalidCredentialsException -> "Wrong email or password."
            is FirebaseTooManyRequestsException -> "Too many attempts. Wait a few minutes and try again."
            is FirebaseNetworkException -> "No internet connection."
            is FirebaseFirestoreException -> when (e.code) {
                FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                    "The database refused the request. Check the Firestore security rules."
                FirebaseFirestoreException.Code.UNAVAILABLE -> "No internet connection."
                else -> "Database error: ${e.message}"
            }
            else -> when {
                e.message?.contains("CONFIGURATION_NOT_FOUND") == true ->
                    "Firebase Authentication is not enabled. In the Firebase console open " +
                        "Authentication, press Get started and enable Email/Password."
                else -> e.message ?: "Something went wrong."
            }
        }

        private fun Throwable.hasMessage(text: String): Boolean =
            generateSequence(this) { it.cause }.any { it.message?.contains(text) == true }
    }
}

class AuthException(message: String) : Exception(message)
