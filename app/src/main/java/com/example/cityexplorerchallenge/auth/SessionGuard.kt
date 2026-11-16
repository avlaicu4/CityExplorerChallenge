package com.example.cityexplorerchallenge.auth

import android.app.Activity
import android.content.Context
import android.content.Intent
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth

/** The logged-in user as seen by the UI. Firebase keeps the session between app restarts. */
object Session {
    /** False when app/google-services.json was not added, so Firebase could not start. */
    fun isFirebaseConfigured(context: Context): Boolean = FirebaseApp.getApps(context).isNotEmpty()

    private val auth: FirebaseAuth?
        get() = try {
            FirebaseAuth.getInstance()
        } catch (e: IllegalStateException) {
            null // Firebase not configured yet
        }

    // [AUTH] Id-ul utilizatorului logat; Firebase păstrează sesiunea și după repornire
    val uid: String? get() = auth?.currentUser?.uid
    val isLoggedIn: Boolean get() = uid != null

    val username: String
        get() {
            val user = auth?.currentUser
            return user?.displayName?.takeIf { it.isNotBlank() }
                ?: user?.email?.substringBefore('@')
                ?: "explorer"
        }
}

/**
 * Every screen behind the login calls this in onCreate.
 * Returns the Firebase uid, or redirects to Login and returns null.
 */
fun Activity.requireLoggedInUserId(): String? {
    // [AUTH] Ecranele protejate: fără login, utilizatorul e trimis la Login
    Session.uid?.let { return it }

    startActivity(
        Intent(this, LoginActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    )
    finish()
    return null
}
