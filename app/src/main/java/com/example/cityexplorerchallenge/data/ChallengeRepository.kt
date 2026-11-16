package com.example.cityexplorerchallenge.data

import android.content.Context
import com.example.cityexplorerchallenge.Challenge
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import org.json.JSONArray

/**
 * Everything related to the logged-in user's challenges, stored in Cloud Firestore under
 * users/{uid}/challenges. Small UI counters stay in per-user SharedPreferences.
 */
class ChallengeRepository(context: Context, private val uid: String) {
    private val db = FirebaseFirestore.getInstance()
    // [FIRESTORE] Challenge-urile utilizatorului: users/{uid}/challenges
    private val challenges = db.userDoc(uid).collection(Fs.CHALLENGES)
    private val prefs = context.applicationContext
        .getSharedPreferences("CityExplorerPrefs_user_$uid", Context.MODE_PRIVATE)

    // ---- Active challenge -------------------------------------------------------------

    suspend fun getActiveChallenge(): Challenge? =
        challenges.whereEqualTo("status", Challenge.STATUS_ACTIVE).get().await().documents
            .mapNotNull { doc -> doc.data?.let { ChallengeMapper.fromMap(doc.id, it) } }
            .maxByOrNull { it.generatedAt }

    /** Replaces any active challenge with [challenge] (one atomic batch) and remembers the place name. */
    suspend fun saveActiveChallenge(challenge: Challenge) {
        val oldActive = challenges.whereEqualTo("status", Challenge.STATUS_ACTIVE).get().await()
        // [FIRESTORE] Batch: ștergem challenge-ul activ vechi și salvăm noul, într-o singură operație
        val batch = db.batch()
        oldActive.documents.forEach { batch.delete(it.reference) }
        batch.set(
            challenges.document(challenge.id),
            ChallengeMapper.toMap(challenge.copy(status = Challenge.STATUS_ACTIVE))
        )
        batch.commit().awaitWrite()

        val recentNames = readRecentNames()
            .filterNot { it.equals(challenge.targetPlaceName, ignoreCase = true) }
            .toMutableList()
        recentNames.add(0, challenge.targetPlaceName)
        prefs.edit()
            .putString(KEY_RECENT_SUGGESTIONS, JSONArray(recentNames.take(MAX_RECENT_SUGGESTIONS)).toString())
            .apply()
    }

    /** Updates the active challenge in place (e.g. to store the pedometer baseline). */
    suspend fun updateActiveChallenge(challenge: Challenge) = write(challenge)

    suspend fun completeActiveChallenge(stepsNow: Long?): Challenge? {
        val active = getActiveChallenge() ?: return null
        val completed = active.completed(stepsNow = stepsNow)
        write(completed)
        resetChallengeSkips()
        return completed
    }

    suspend fun expireActiveChallengeIfNeeded(now: Long = System.currentTimeMillis()): Challenge? {
        val active = getActiveChallenge() ?: return null
        if (!active.isExpired(now)) return null
        val expired = active.expired(now)
        write(expired)
        return expired
    }

    /** merge = true keeps fields we do not send (the journal). */
    private suspend fun write(challenge: Challenge) {
        challenges.document(challenge.id)
            // merge() păstrează câmpurile pe care nu le trimitem (de ex. jurnalul)
            .set(ChallengeMapper.toMap(challenge), SetOptions.merge())
            .awaitWrite()
    }

    // ---- History ----------------------------------------------------------------------

    private val historyQuery = challenges.whereIn(
        "status",
        listOf(Challenge.STATUS_COMPLETED, Challenge.STATUS_EXPIRED)
    )

    suspend fun getHistoryItems(): List<HistoryItem> = ChallengeMapper.sortHistory(
        historyQuery.get().await().documents.mapNotNull { doc ->
            doc.data?.let { ChallengeMapper.historyItemFromMap(doc.id, it) }
        }
    )

    suspend fun getHistory(): List<Challenge> = getHistoryItems().map { it.challenge }

    /** Real-time history (snapshot listener). */
    fun observeHistory(): Flow<List<HistoryItem>> =
        // [CRUD Read] Istoric + jurnal, în timp real
        historyQuery.observe(ChallengeMapper::historyItemFromMap).map { ChallengeMapper.sortHistory(it) }

    suspend fun deleteHistoryChallenge(challengeId: String) {
        // The journal lives inside the challenge document, so it disappears with it.
        // [CRUD Delete] Șterge tot challenge-ul
        challenges.document(challengeId).delete().awaitWrite()
    }

    // ---- Journal (CRUD inside the challenge document) ---------------------------------

    suspend fun saveJournal(challengeId: String, rating: Int, note: String, existing: JournalEntry?) {
        val now = System.currentTimeMillis()
        val entry = existing?.copy(rating = rating, note = note, updatedAt = now)
            ?: JournalEntry(rating = rating, note = note, createdAt = now, updatedAt = now)
        // [CRUD Create/Update] Scrie doar câmpul "journal" din documentul challenge-ului
        challenges.document(challengeId).update(Fs.JOURNAL, entry.toMap()).awaitWrite()
    }

    suspend fun deleteJournal(challengeId: String) {
        // [CRUD Delete] Șterge doar jurnalul, challenge-ul rămâne
        challenges.document(challengeId).update(Fs.JOURNAL, FieldValue.delete()).awaitWrite()
    }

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

    suspend fun stats(): ExplorerStats = ExplorerStats.from(getHistoryItems())

    companion object {
        private const val KEY_RECENT_SUGGESTIONS = "RECENT_SUGGESTIONS"
        private const val KEY_CONSECUTIVE_SKIPS = "CONSECUTIVE_SKIPS"
        private const val MAX_RECENT_SUGGESTIONS = 6
    }
}
