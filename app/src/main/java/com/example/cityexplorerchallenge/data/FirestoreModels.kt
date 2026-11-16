package com.example.cityexplorerchallenge.data

import com.example.cityexplorerchallenge.Challenge
import com.example.cityexplorerchallenge.Place
import com.example.cityexplorerchallenge.distanceBetweenMeters

/*
 * Cloud Firestore structure (one document tree per Firebase user):
 *
 *   users/{uid}                        { username, email, createdAt }
 *   users/{uid}/challenges/{id}        challenge fields + optional "journal" map
 *   users/{uid}/savedPlaces/{id}       { name, category, latitude, longitude, note, createdAt, updatedAt }
 *   usernames/{usernameLowercase}      { uid }   -> guarantees unique usernames
 *
 * The security rules in /firestore.rules allow every user to touch only users/{his own uid}.
 *
 * Conversions are written by hand (Map <-> Kotlin) instead of toObject(), so they need no
 * no-arg constructors and can be unit tested without Firebase.
 */
object Fs {
    const val USERS = "users"
    const val USERNAMES = "usernames"
    const val CHALLENGES = "challenges"
    const val SAVED_PLACES = "savedPlaces"
    const val JOURNAL = "journal"
}

/** CRUD entity #1: a place the user saved himself. */
data class SavedPlace(
    val id: String = "",
    val name: String,
    val category: String,
    val latitude: Double,
    val longitude: Double,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    /** Converts the saved place to a [Place] so the challenge engine can use it. */
    fun toPlace(fromLatitude: Double, fromLongitude: Double): Place = Place(
        id = "${Place.SAVED_PREFIX}$id",
        name = name,
        category = category,
        rawType = "saved place",
        latitude = latitude,
        longitude = longitude,
        distanceMeters = distanceBetweenMeters(fromLatitude, fromLongitude, latitude, longitude)
    )

    // [FIRESTORE] Obiect Kotlin → document Firestore (Map)
    fun toMap(): Map<String, Any?> = mapOf(
        "name" to name,
        "category" to category,
        "latitude" to latitude,
        "longitude" to longitude,
        "note" to note,
        "createdAt" to createdAt,
        "updatedAt" to updatedAt
    )

    companion object {
        // [FIRESTORE] Document Firestore → obiect Kotlin (Firestore dă numerele ca Long/Double)
        fun fromMap(id: String, data: Map<String, Any?>): SavedPlace? {
            val latitude = data.double("latitude") ?: return null
            val longitude = data.double("longitude") ?: return null
            return SavedPlace(
                id = id,
                name = data.string("name") ?: return null,
                category = data.string("category") ?: "Local discovery",
                latitude = latitude,
                longitude = longitude,
                note = data.string("note").orEmpty(),
                createdAt = data.long("createdAt") ?: 0L,
                updatedAt = data.long("updatedAt") ?: 0L
            )
        }
    }
}

/** CRUD entity #2: rating + impressions, stored inside its challenge document. */
data class JournalEntry(
    val rating: Int,
    val note: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toMap(): Map<String, Any?> = mapOf(
        "rating" to rating,
        "note" to note,
        "createdAt" to createdAt,
        "updatedAt" to updatedAt
    )

    companion object {
        fun fromMap(data: Map<String, Any?>?): JournalEntry? {
            if (data == null) return null
            val rating = data.long("rating")?.toInt() ?: return null
            return JournalEntry(
                rating = rating.coerceIn(1, 5),
                note = data.string("note").orEmpty(),
                createdAt = data.long("createdAt") ?: 0L,
                updatedAt = data.long("updatedAt") ?: 0L
            )
        }
    }
}

/** One row of the History screen: a finished challenge plus its (optional) journal entry. */
data class HistoryItem(val challenge: Challenge, val journal: JournalEntry?)

object ChallengeMapper {
    /** The journal is NOT included: it is written separately so saving a challenge never erases it. */
    fun toMap(c: Challenge): Map<String, Any?> = mapOf(
        "title" to c.title,
        "description" to c.description,
        "category" to c.category,
        "targetPlaceName" to c.targetPlaceName,
        "rawPlaceType" to c.rawPlaceType,
        "targetLatitude" to c.targetLatitude,
        "targetLongitude" to c.targetLongitude,
        "userLatitude" to c.userLatitude,
        "userLongitude" to c.userLongitude,
        "distanceMeters" to c.distanceMeters,
        "reasoning" to c.reasoning,
        "generatedAt" to c.generatedAt,
        "status" to c.status,
        "completedAt" to c.completedAt,
        "expiredAt" to c.expiredAt,
        "stepsAtStart" to c.stepsAtStart,
        "stepsTaken" to c.stepsTaken,
        "source" to c.source
    )

    fun fromMap(id: String, d: Map<String, Any?>): Challenge? {
        return Challenge(
            id = id,
            title = d.string("title") ?: return null,
            description = d.string("description").orEmpty(),
            category = d.string("category").orEmpty(),
            targetPlaceName = d.string("targetPlaceName") ?: return null,
            rawPlaceType = d.string("rawPlaceType").orEmpty(),
            targetLatitude = d.double("targetLatitude") ?: return null,
            targetLongitude = d.double("targetLongitude") ?: return null,
            userLatitude = d.double("userLatitude") ?: 0.0,
            userLongitude = d.double("userLongitude") ?: 0.0,
            distanceMeters = d.long("distanceMeters")?.toInt() ?: 0,
            reasoning = (d["reasoning"] as? List<*>)?.filterIsInstance<String>().orEmpty(),
            generatedAt = d.long("generatedAt") ?: 0L,
            status = d.string("status") ?: Challenge.STATUS_ACTIVE,
            completedAt = d.long("completedAt"),
            expiredAt = d.long("expiredAt"),
            stepsAtStart = d.long("stepsAtStart"),
            stepsTaken = d.long("stepsTaken")?.toInt(),
            source = d.string("source") ?: Challenge.SOURCE_ALGORITHM
        )
    }

    fun historyItemFromMap(id: String, d: Map<String, Any?>): HistoryItem? {
        val challenge = fromMap(id, d) ?: return null
        @Suppress("UNCHECKED_CAST")
        val journal = JournalEntry.fromMap(d[Fs.JOURNAL] as? Map<String, Any?>)
        return HistoryItem(challenge, journal)
    }

    /** Newest first: completion/expiration time, falling back to generation time. */
    fun sortHistory(items: List<HistoryItem>): List<HistoryItem> =
        items.sortedByDescending { it.challenge.completedAt ?: it.challenge.expiredAt ?: it.challenge.generatedAt }
}

// Firestore returns whole numbers as Long and decimals as Double; these helpers accept both.
private fun Map<String, Any?>.string(key: String): String? = this[key] as? String
private fun Map<String, Any?>.long(key: String): Long? = (this[key] as? Number)?.toLong()
private fun Map<String, Any?>.double(key: String): Double? = (this[key] as? Number)?.toDouble()
