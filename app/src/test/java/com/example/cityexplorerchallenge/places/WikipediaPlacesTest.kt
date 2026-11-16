package com.example.cityexplorerchallenge.places

import com.example.cityexplorerchallenge.Categories
import com.example.cityexplorerchallenge.Place
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class WikipediaPlacesTest {
    @Test
    fun categorize_understandsEnglishRomanianAndPolish() {
        assertEquals(Categories.CULTURE, WikipediaPlaces.categorize("Muzeul Național al Banatului").first)
        assertEquals(Categories.HISTORY, WikipediaPlaces.categorize("Catedrala Mitropolitană din Timișoara").first)
        assertEquals(Categories.HISTORY, WikipediaPlaces.categorize("Bastionul Theresia").first)
        assertEquals(Categories.NATURE, WikipediaPlaces.categorize("Parcul Rozelor").first)
        assertEquals(Categories.LEARNING, WikipediaPlaces.categorize("Universitatea Politehnica Timișoara").first)
        assertEquals(Categories.LOCAL, WikipediaPlaces.categorize("Piața Unirii").first)
        assertEquals(Categories.HISTORY, WikipediaPlaces.categorize("Kościół Mariacki w Krakowie").first)
        assertEquals(Categories.LOCAL to "landmark", WikipediaPlaces.categorize("Iulius Town"))
    }

    @Test
    fun parse_readsGeoSearchAnswer() {
        val json = JSONObject().put(
            "query", JSONObject().put(
                "geosearch", JSONArray()
                    .put(JSONObject().put("pageid", 11).put("title", "Muzeul de Artă (Timișoara)").put("lat", 45.7579).put("lon", 21.2290))
                    .put(JSONObject().put("pageid", 12).put("title", "No coordinates"))
            )
        )
        val places = WikipediaPlaces.parse(json, 45.7537, 21.2257, "ro")
        assertEquals(1, places.size)
        val place = places.single()
        assertEquals("wiki-ro-11", place.id)
        assertEquals("Muzeul de Artă", place.name)
        assertEquals(Categories.CULTURE, place.category)
        assertEquals(530.0, place.distanceMeters.toDouble(), 60.0)
    }

    @Test
    fun merge_skipsSamePlaceFromSecondSource() {
        fun place(id: String, name: String, lat: Double, dist: Int) =
            Place(id, name, Categories.CULTURE, "museum", lat, 21.0, dist)
        val osm = listOf(place("osm-1", "Muzeul de Artă", 45.0, 300))
        val wiki = listOf(
            place("wiki-1", "Muzeul de Arta", 45.1, 400),      // same name without diacritics
            place("wiki-2", "Other museum", 45.00001, 310),     // ~1 m away -> same spot
            place("wiki-3", "Bastion", 45.01, 100)              // really new
        )
        val merged = WikipediaPlaces.merge(osm, wiki)
        assertEquals(listOf("wiki-3", "osm-1"), merged.map { it.id })
    }
}
