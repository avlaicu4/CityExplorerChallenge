package com.example.cityexplorerchallenge.data

import android.content.Context
import com.example.cityexplorerchallenge.Challenge
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Single entry point for everything related to the logged-in user's challenges.
 * Replaces the old SharedPreferences-based ChallengeStorage: challenges now live in Room
 * and belong to a user, small UI counters stay in per-user SharedPreferences.
 */
class ChallengeRepository(context: Context, private val userId: Long) {
    private val db = AppDatabase.get(context)
    private val challengeDao = db.challengeDao()
    private val journalDao = db.journalDao()
    private val prefs = context.applicationContext
        .getSharedPreferences("CityExplorerPrefs_user_$userId", Context.MODE_PRIVATE)

    // ---- Active challenge -------------------------------------------------------------

    suspend fun getActiveChallenge(): Challenge? = challengeDao.getActive(userId)?.toDomain()

    /** Replaces any active challenge with [challenge] and remembers it as "recently suggested". */
    suspend fun saveActiveChallenge(challenge: Challenge) {
        challengeDao.deleteActive(userId)
        challengeDao.upsert(ChallengeEntity.fromDomain(challenge.copy(status = Challenge.STATUS_ACTIVE), userId))

        val recentNames = readRecentNames()
            .filterNot { it.equals(challenge.targetPlaceName, ignoreCase = true) }
            .toMutableList()
        recentNames.add(0, challenge.targetPlaceName)
        prefs.edit()
            .putString(KEY_RECENT_SUGGESTIONS, JSONArray(recentNames.take(MAX_RECENT_SUGGESTIONS)).toString())
            .apply()
    }

    /** Updates the active challenge in place (e.g. to store the pedometer baseline). */
    suspend fun updateActiveChallenge(challenge: Challenge) {
        challengeDao.upsert(ChallengeEntity.fromDomain(challenge, userId))
    }

    suspend fun completeActiveChallenge(stepsNow: Long?): Challenge? {
        val active = getActiveChallenge() ?: return null
        val completed = active.completed(stepsNow = stepsNow)
        challengeDao.upsert(ChallengeEntity.fromDomain(completed, userId))
        resetChallengeSkips()
        return completed
    }

    suspend fun expireActiveChallengeIfNeeded(now: Long = System.currentTimeMillis()): Challenge? {
        val active = getActiveChallenge() ?: return null
        if (!active.isExpired(now)) return null
        val expired = active.expired(now)
        challengeDao.upsert(ChallengeEntity.fromDomain(expired, userId))
        return expired
    }

    // ---- History ----------------------------------------------------------------------

    suspend fun getHistory(): List<Challenge> = challengeDao.getHistory(userId).map { it.toDomain() }

    fun observeHistory(): Flow<List<HistoryItem>> = challengeDao.observeHistory(userId)

    /** Also deletes the journal entry (FK cascade). */
    suspend fun deleteHistoryChallenge(challengeId: String) = challengeDao.delete(challengeId, userId)

    // ---- Journal (CRUD) ---------------------------------------------------------------

    suspend fun getJournal(challengeId: String): JournalEntryEntity? =
        journalDao.getForChallenge(challengeId, userId)

    suspend fun saveJournal(challengeId: String, rating: Int, note: String) {
        val existing = journalDao.getForChallenge(challengeId, userId)
        val entry = existing?.copy(
            rating = rating,
            note = note,
            updatedAt = System.currentTimeMillis()
        ) ?: JournalEntryEntity(challengeId = challengeId, userId = userId, rating = rating, note = note)
        journalDao.upsert(entry)
    }

    suspend fun deleteJournal(challengeId: String) = journalDao.deleteForChallenge(challengeId, userId)

    suspend fun averageRating(): Double? = journalDao.averageRating(userId)

    // ---- Anti-repetition + skip counter ----------------------------------------------

    fun getRecentSuggestedPlaceNames(): Set<String> =
        readRecentNames().map { it.lowercase() }.toSet()

    private fun readRecentNames(): List<String> {
        val raw = prefs.getString(KEY_RECENT_SUGGESTIONS, "[]") ?: "[]"
        val array = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        return List(array.length()) { array.optString(it) }.filter { it.isNotBlank() }
    }

    fun recordChallengeSkipped(): Int {
        val next = prefs.getInt(KEY_CONSECUTIVE_SKIPS, 0) + 1
        prefs.edit().putInt(KEY_CONSECUTIVE_SKIPS, next).apply()
        return next
    }

    fun resetChallengeSkips() {
        prefs.edit().putInt(KEY_CONSECUTIVE_SKIPS, 0).apply()
    }

    // ---- Statistics -------------------------------------------------------------------

    suspend fun stats(): ExplorerStats {
        val completed = getHistory().filter { it.status == Challenge.STATUS_COMPLETED }
        val dayFormat = SimpleDateFormat("yyyyMMdd", Locale.US)
        val today = dayFormat.format(Date())
        return ExplorerStats(
            completedTotal = completed.size,
            completedToday = completed.count { c ->
                c.completedAt != null && dayFormat.format(Date(c.completedAt)) == today
            },
            exploredMeters = completed.sumOf { it.distanceMeters },
            totalSteps = completed.sumOf { it.stepsTaken ?: 0 },
            categoryCounts = completed.groupingBy { it.category }.eachCount(),
            averageRating = averageRating(),
            recentPlaces = completed.take(5).map { it.targetPlaceName }
        )
    }

    companion object {
        private const val KEY_RECENT_SUGGESTIONS = "RECENT_SUGGESTIONS"
        private const val KEY_CONSECUTIVE_SKIPS = "CONSECUTIVE_SKIPS"
        private const val MAX_RECENT_SUGGESTIONS = 6
    }
}

data class ExplorerStats(
    val completedTotal: Int,
    val completedToday: Int,
    val exploredMeters: Int,
    val totalSteps: Int,
    val categoryCounts: Map<String, Int>,
    val averageRating: Double?,
    val recentPlaces: List<String>
) {
    val favoriteCategory: String? get() = categoryCounts.maxByOrNull { it.value }?.key
}
