package com.example.cityexplorerchallenge.places

import com.example.cityexplorerchallenge.Categories
import com.example.cityexplorerchallenge.Place
import com.example.cityexplorerchallenge.distanceBetweenMeters
import org.json.JSONObject
import java.text.Normalizer

/**
 * Pure logic for the Wikipedia place source (unit tested):
 * parsing GeoSearch answers, guessing a category from the article title, merging sources.
 */
object WikipediaPlaces {

    private class Rule(val category: String, val rawType: String, val keywords: List<String>)

    // English, Romanian and Polish keywords (the app is used in Timișoara and Kraków).
    private val RULES = listOf(
        Rule(Categories.CULTURE, "museum", listOf("museum", "muzeu", "muzeul", "muzeum", "gallery", "galeria")),
        Rule(Categories.CULTURE, "theatre", listOf("theatre", "theater", "teatru", "teatrul", "opera", "filharmonica", "philharmonic", "teatr")),
        Rule(Categories.HISTORY, "church", listOf("church", "cathedral", "biserica", "catedrala", "synagogue", "sinagoga", "mosque", "kosciol", "bazylika", "basilica", "monastery", "manastirea")),
        Rule(Categories.HISTORY, "monument", listOf("monument", "statue", "statuia", "memorial", "pomnik", "column", "coloana")),
        Rule(Categories.HISTORY, "castle", listOf("castle", "castelul", "fortress", "cetatea", "bastion", "bastionul", "zamek", "palace", "palatul", "palac", "tower", "turnul", "gate", "brama")),
        Rule(Categories.NATURE, "park", listOf("park", "parcul", "parc", "garden", "gradina", "ogrod", "lake", "lacul", "forest", "padurea", "zoo", "stadium", "stadionul", "stadion")),
        Rule(Categories.LEARNING, "university", listOf("university", "universitatea", "uniwersytet", "college", "colegiul", "library", "biblioteca", "biblioteka", "school", "liceul", "academy", "academia")),
        Rule(Categories.SHOPPING, "market", listOf("mall", "shopping", "market", "hala", "bazar")),
        Rule(Categories.LOCAL, "square", listOf("square", "piata", "plac", "rynek", "street", "strada", "bulevardul", "boulevard", "bridge", "podul", "most"))
    )

    /** Removes diacritics and lower-cases, so "Biserica Romano-Catolică" matches "biserica". */
    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace('ł', 'l').replace('Ł', 'L')
            .lowercase()

    /** Returns (category, rawType). Unknown titles become "Local discovery". */
    fun categorize(title: String): Pair<String, String> {
        val words = normalize(title).split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }.toSet()
        val rule = RULES.firstOrNull { rule -> rule.keywords.any { it in words } }
        return if (rule != null) rule.category to rule.rawType else Categories.LOCAL to "landmark"
    }

    /** Parses a MediaWiki `list=geosearch` answer. */
    fun parse(json: JSONObject, fromLat: Double, fromLon: Double, language: String): List<Place> {
        val results = json.optJSONObject("query")?.optJSONArray("geosearch") ?: return emptyList()
        return (0 until results.length()).mapNotNull { i ->
            val item = results.optJSONObject(i) ?: return@mapNotNull null
            val title = item.optString("title").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (!item.has("lat") || !item.has("lon")) return@mapNotNull null
            val lat = item.optDouble("lat")
            val lon = item.optDouble("lon")
            val (category, rawType) = categorize(title)
            Place(
                id = "wiki-$language-${item.optLong("pageid")}",
                name = title.substringBefore(" (").trim(), // "Bastionul Theresia (Timișoara)" -> "Bastionul Theresia"
                category = category,
                rawType = rawType,
                latitude = lat,
                longitude = lon,
                distanceMeters = distanceBetweenMeters(fromLat, fromLon, lat, lon)
            )
        }
    }

    /**
     * Combines sources: everything from [primary], plus the [extra] places that are not the same place
     * (same normalized name, or closer than [sameSpotMeters] to one already in the list).
     */
    fun merge(primary: List<Place>, extra: List<Place>, sameSpotMeters: Int = 30): List<Place> {
        val result = primary.toMutableList()
        for (candidate in extra) {
            val duplicate = result.any { existing ->
                normalize(existing.name) == normalize(candidate.name) ||
                    distanceBetweenMeters(existing.latitude, existing.longitude, candidate.latitude, candidate.longitude) < sameSpotMeters
            }
            if (!duplicate) result += candidate
        }
        return result.sortedBy { it.distanceMeters }
    }
}
