package com.example.cityexplorerchallenge.auth

import android.app.Activity
import android.content.Intent

/**
 * Every screen behind the login calls this in onCreate.
 * Returns the logged-in user id, or redirects to Login and returns null.
 */
fun Activity.requireLoggedInUserId(): Long? {
    val session = SessionManager(this)
    if (session.isLoggedIn) return session.currentUserId

    startActivity(
        Intent(this, LoginActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    )
    finish()
    return null
}
