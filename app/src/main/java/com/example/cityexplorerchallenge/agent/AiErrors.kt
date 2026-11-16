package com.example.cityexplorerchallenge.agent

/** Turns Firebase AI Logic errors into instructions the user can act on. Pure Kotlin, unit tested. */
object AiErrors {
    fun message(e: Throwable): String {
        val text = generateSequence(e) { it.cause }
            .mapNotNull { it.message }
            .joinToString(" | ")
        val lower = text.lowercase()
        return when {
            e is kotlinx.coroutines.TimeoutCancellationException ->
                "The guide took too long to answer (Gemini or OpenStreetMap is slow right now). " +
                    "Please try again in a moment."
            "app check" in lower || "appcheck" in lower || "attestation" in lower ->
                "Firebase App Check blocked the request. Copy the debug token from Logcat " +
                    "(search \"DebugAppCheckProvider\") and add it in the Firebase console: " +
                    "Security > App Check > Apps > Manage debug tokens."
            "has not been used" in lower || "service_disabled" in lower || "api_disabled" in lower ||
                "is disabled" in lower || "not enabled" in lower ->
                "Firebase AI Logic is not enabled for this project. In the Firebase console open " +
                    "AI Services > AI Logic > Get started and choose the Gemini Developer API."
            "quota" in lower || "resource_exhausted" in lower || "rate limit" in lower || "429" in lower ->
                "The free Gemini limit was reached. Wait a minute and try again."
            "model" in lower && ("not found" in lower || "not supported" in lower || "404" in lower) ->
                "This Gemini model is not available. Set GEMINI_MODEL in local.properties to another model."
            "unable to resolve host" in lower || "failed to connect" in lower || "timeout" in lower ||
                "unknownhost" in lower ->
                "No internet connection. Check the network and try again."
            else -> "I couldn't reach the guide: ${e.message ?: "unknown error"}. Please try again."
        }
    }
}
