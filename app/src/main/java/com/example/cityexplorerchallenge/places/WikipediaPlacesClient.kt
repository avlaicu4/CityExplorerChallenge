package com.example.cityexplorerchallenge.places

import android.util.Log
import com.example.cityexplorerchallenge.APP_USER_AGENT
import com.example.cityexplorerchallenge.Place
import com.example.cityexplorerchallenge.await
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Second source of real places: Wikipedia articles with coordinates near the user
 * (MediaWiki GeoSearch API, no key needed). Museums, churches, squares, parks, monuments...
 * Very reliable, so the app still works when the public Overpass servers are overloaded.
 * English and Romanian Wikipedia are asked in parallel and merged.
 */
class WikipediaPlacesClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()

    suspend fun fetchNearbyPlaces(latitude: Double, longitude: Double, radiusMeters: Int): List<Place> =
        coroutineScope {
            val radius = radiusMeters.coerceIn(100, 10_000)
            val perLanguage = LANGUAGES.map { language ->
                async {
                    try {
                        fetch(language, latitude, longitude, radius)
                    } catch (e: Exception) {
                        Log.w(TAG, "Wikipedia ($language) failed: ${e.message}")
                        null
                    }
                }
            }.awaitAll()

            if (perLanguage.all { it == null }) throw IllegalStateException("Wikipedia is not reachable")
            perLanguage.filterNotNull().fold(emptyList()) { acc, places -> WikipediaPlaces.merge(acc, places) }
        }

    private suspend fun fetch(language: String, latitude: Double, longitude: Double, radius: Int): List<Place> {
        // [API] Wikipedia GeoSearch: articole cu coordonate din jurul utilizatorului
        val url = String.format(
            Locale.US,
            "https://%s.wikipedia.org/w/api.php?action=query&list=geosearch&gscoord=%.6f%%7C%.6f" +
                "&gsradius=%d&gslimit=50&format=json&formatversion=2",
            language, latitude, longitude, radius
        )
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", APP_USER_AGENT)
            .header("Accept", "application/json")
            .build()

        client.newCall(request).await().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            val body = response.body?.string().orEmpty()
            return WikipediaPlaces.parse(JSONObject(body), latitude, longitude, language)
        }
    }

    companion object {
        private const val TAG = "WikipediaPlacesClient"
        private val LANGUAGES = listOf("en", "ro")
    }
}
