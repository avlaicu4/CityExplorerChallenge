package com.example.cityexplorerchallenge

import android.app.Application
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

/**
 * Firebase AI Logic is protected by Firebase App Check, so only this app can use the
 * project's Gemini quota. For a course project the DEBUG provider is used: on first start it
 * prints a token in Logcat ("DebugAppCheckProvider"), which is registered once in the console
 * (Security > App Check > Apps > Manage debug tokens).
 * A published app would use the Play Integrity provider instead.
 */
class CityExplorerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (FirebaseApp.getApps(this).isEmpty()) return // google-services.json not added yet
        // [FIREBASE] App Check: doar aplicația noastră poate folosi Gemini din proiect
        FirebaseAppCheck.getInstance()
            .installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
    }
}
