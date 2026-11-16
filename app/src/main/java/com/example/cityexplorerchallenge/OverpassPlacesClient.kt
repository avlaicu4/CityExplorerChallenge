package com.example.cityexplorerchallenge

import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class OverpassPlacesClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(28, TimeUnit.SECONDS)
        .build()

    /**
     * Public Overpass servers are often overloaded (HTTP 502/504, timeouts), so all of them are
     * asked IN PARALLEL and the first valid answer wins; the other requests are cancelled.
     * Results are cached for a few minutes per area.
     */
    suspend fun fetchNearbyPlaces(
        latitude: Double,
        longitude: Double,
        radiusMeters: Int = DEFAULT_RADIUS_METERS
    ): List<Place> {
        val r = radiusMeters.coerceIn(100, MAX_RADIUS_METERS)
        // [API] Cache 10 minute: nu repetăm cererea în aceeași zonă
        cachedPlaces(latitude, longitude, r)?.let { return it }

        val places = coroutineScope {
            val firstSuccess = CompletableDeferred<List<Place>>()
            var lastError: Exception? = null
            // [API] Întrebăm toate serverele Overpass deodată; primul răspuns câștigă
            val requests = ENDPOINTS.map { endpoint ->
                launch {
                    try {
                        firstSuccess.complete(fetchFrom(endpoint, latitude, longitude, r))
                    } catch (e: Exception) {
                        if (firstSuccess.isActive) Log.w(TAG, "Overpass server failed: $endpoint (${e.message})")
                        lastError = e
                    }
                }
            }
            // When every server has failed, report the last error.
            launch {
                requests.joinAll()
                firstSuccess.completeExceptionally(lastError ?: IllegalStateException("No Overpass server available"))
            }
            val result = try {
                firstSuccess.await()
            } catch (e: Exception) {
                lastFailureMillis = System.currentTimeMillis()
                throw e
            }
            coroutineContext[kotlinx.coroutines.Job]?.children?.forEach { it.cancel() } // stop the slower servers
            result
        }
        cache = CacheEntry(latitude, longitude, r, System.currentTimeMillis(), places)
        return places
    }

    /** Places found less than [CACHE_MILLIS] ago within ~200 m of here, re-measured from the new position. */
    private fun cachedPlaces(latitude: Double, longitude: Double, radius: Int): List<Place>? {
        val entry = cache ?: return null
        val fresh = System.currentTimeMillis() - entry.timeMillis < CACHE_MILLIS
        val near = distanceBetweenMeters(latitude, longitude, entry.latitude, entry.longitude) <= 200
        if (!fresh || !near || radius > entry.radius) return null
        return entry.places
            .map { it.copy(distanceMeters = distanceBetweenMeters(latitude, longitude, it.latitude, it.longitude)) }
            .filter { it.distanceMeters <= radius }
            .sortedBy { it.distanceMeters }
    }

    private suspend fun fetchFrom(endpoint: String, latitude: Double, longitude: Double, r: Int): List<Place> {
        // The area is searched once (named elements around the user), then filtered by type.
        val query = """
            [out:json][timeout:25];
            nwr(around:$r,$latitude,$longitude)["name"]->.named;
            (
              node.named["amenity"];
              node.named["tourism"];
              node.named["leisure"];
              node.named["historic"];
              node.named["shop"];
              way.named["amenity"];
              way.named["tourism"];
              way.named["leisure"];
              way.named["historic"];
              way.named["shop"];
            );
            out center 60;
        """.trimIndent()

        // Headers of a well-behaved client: descriptive User-Agent with a contact URL, explicit
        // Accept and Accept-Language (OkHttp adds Accept-Encoding: gzip automatically).
        val request = Request.Builder()
            .url(endpoint)
            .post(FormBody.Builder().add("data", query).build())
            .header("User-Agent", APP_USER_AGENT)
            .header("Accept", "application/json")
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()

        client.newCall(request).await().use { response ->
            if (!response.isSuccessful) {
                error("Overpass error: HTTP ${response.code}")
            }

            val body = response.body?.string().orEmpty()
            val json = JSONObject(body) // an HTML error page throws here -> next server is tried
            // Overpass reports timeouts/overload as HTTP 200 with a "remark"; treat it as a failure.
            val remark = json.optString("remark")
            if (remark.contains("error", ignoreCase = true)) error("Overpass remark: $remark")
            val elements = json.optJSONArray("elements") ?: return emptyList()
            val places = mutableListOf<Place>()

            for (i in 0 until elements.length()) {
                val element = elements.optJSONObject(i) ?: continue
                val tags = element.optJSONObject("tags") ?: continue
                val name = tags.optString("name").takeIf { it.isNotBlank() } ?: continue
                val placeLatitude = element.optDoubleOrNull("lat")
                    ?: element.optJSONObject("center")?.optDoubleOrNull("lat")
                    ?: continue
                val placeLongitude = element.optDoubleOrNull("lon")
                    ?: element.optJSONObject("center")?.optDoubleOrNull("lon")
                    ?: continue
                val rawType = firstTagValue(tags) ?: continue
                val category = categoryFor(rawType)
                val distance = distanceBetweenMeters(latitude, longitude, placeLatitude, placeLongitude)

                places.add(
                    Place(
                        id = "${element.optString("type")}-${element.optLong("id")}",
                        name = name,
                        category = category,
                        rawType = rawType.replace("_", " "),
                        latitude = placeLatitude,
                        longitude = placeLongitude,
                        distanceMeters = distance
                    )
                )
            }

            return places
                .distinctBy { it.name.lowercase() to it.category }
                .sortedBy { it.distanceMeters }
        }
    }

    private fun JSONObject.optDoubleOrNull(name: String): Double? =
        if (has(name) && !isNull(name)) optDouble(name) else null

    private fun firstTagValue(tags: JSONObject): String? {
        val keys = listOf("historic", "tourism", "leisure", "amenity", "shop")
        return keys.firstNotNullOfOrNull { key ->
            tags.optString(key).takeIf { it.isNotBlank() }
        }
    }

    internal fun categoryFor(rawType: String): String {
        return when (rawType) {
            "cafe", "restaurant", "fast_food", "bar", "pub", "bakery", "confectionery" -> "Food"
            "park", "garden", "playground", "nature_reserve", "pitch", "sports_centre" -> "Nature / Sport"
            "museum", "gallery", "artwork", "attraction", "viewpoint", "theatre", "cinema" -> "Culture"
            "monument", "memorial", "castle", "archaeological_site", "ruins", "wayside_cross" -> "History"
            "books", "mall", "clothes", "supermarket", "marketplace", "gift" -> "Shopping"
            "library", "university", "college", "school" -> "Learning"
            else -> "Local discovery"
        }
    }

    private class CacheEntry(
        val latitude: Double,
        val longitude: Double,
        val radius: Int,
        val timeMillis: Long,
        val places: List<Place>
    )

    companion object {
        const val DEFAULT_RADIUS_METERS = 1600
        const val MAX_RADIUS_METERS = 3000

        private const val TAG = "OverpassPlacesClient"
        private const val CACHE_MILLIS = 10 * 60 * 1000L

        /** Public Overpass servers, all asked at the same time. */
        private val ENDPOINTS = listOf(
            "https://overpass-api.de/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter",
            "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
            "https://overpass.private.coffee/api/interpreter"
        )

        @Volatile
        private var lastFailureMillis = 0L

        /** True if every Overpass server failed in the last 2 minutes (no point waiting long again). */
        fun recentlyFailed(): Boolean = System.currentTimeMillis() - lastFailureMillis < 2 * 60_000L

        /** Shared by all screens (Home, AI guide), so one search serves both. */
        @Volatile
        private var cache: CacheEntry? = null
    }
}
