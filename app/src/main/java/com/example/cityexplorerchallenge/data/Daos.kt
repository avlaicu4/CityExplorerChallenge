package com.example.cityexplorerchallenge.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface UserDao {
    /** Throws SQLiteConstraintException if username or email already exists. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(user: UserEntity): Long

    @Query("SELECT * FROM users WHERE id = :id")
    suspend fun findById(id: Long): UserEntity?

    @Query("SELECT * FROM users WHERE username = :username COLLATE NOCASE LIMIT 1")
    suspend fun findByUsername(username: String): UserEntity?

    @Query("SELECT * FROM users WHERE email = :email COLLATE NOCASE LIMIT 1")
    suspend fun findByEmail(email: String): UserEntity?

    @Update
    suspend fun update(user: UserEntity)

    /** Cascades to the user's challenges, saved places and journal entries. */
    @Delete
    suspend fun delete(user: UserEntity)
}

@Dao
interface ChallengeDao {
    @Upsert
    suspend fun upsert(challenge: ChallengeEntity)

    @Query("SELECT * FROM challenges WHERE userId = :userId AND status = 'Active' ORDER BY generatedAt DESC LIMIT 1")
    suspend fun getActive(userId: Long): ChallengeEntity?

    @Query("DELETE FROM challenges WHERE userId = :userId AND status = 'Active'")
    suspend fun deleteActive(userId: Long)

    @Query(
        "SELECT * FROM challenges WHERE userId = :userId AND status != 'Active' " +
            "ORDER BY COALESCE(completedAt, expiredAt, generatedAt) DESC"
    )
    suspend fun getHistory(userId: Long): List<ChallengeEntity>

    @Transaction
    @Query(
        "SELECT * FROM challenges WHERE userId = :userId AND status != 'Active' " +
            "ORDER BY COALESCE(completedAt, expiredAt, generatedAt) DESC"
    )
    fun observeHistory(userId: Long): Flow<List<HistoryItem>>

    @Query("DELETE FROM challenges WHERE id = :challengeId AND userId = :userId")
    suspend fun delete(challengeId: String, userId: Long)
}

@Dao
interface SavedPlaceDao {
    @Insert
    suspend fun insert(place: SavedPlaceEntity): Long

    @Query("SELECT * FROM saved_places WHERE userId = :userId ORDER BY updatedAt DESC")
    fun observeAll(userId: Long): Flow<List<SavedPlaceEntity>>

    @Query("SELECT * FROM saved_places WHERE userId = :userId ORDER BY updatedAt DESC")
    suspend fun getAll(userId: Long): List<SavedPlaceEntity>

    @Query("SELECT * FROM saved_places WHERE id = :id AND userId = :userId")
    suspend fun getById(id: Long, userId: Long): SavedPlaceEntity?

    @Update
    suspend fun update(place: SavedPlaceEntity)

    @Query("DELETE FROM saved_places WHERE id = :id AND userId = :userId")
    suspend fun delete(id: Long, userId: Long)
}

@Dao
interface JournalDao {
    @Upsert
    suspend fun upsert(entry: JournalEntryEntity)

    @Query("SELECT * FROM journal_entries WHERE challengeId = :challengeId AND userId = :userId")
    suspend fun getForChallenge(challengeId: String, userId: Long): JournalEntryEntity?

    @Query("DELETE FROM journal_entries WHERE challengeId = :challengeId AND userId = :userId")
    suspend fun deleteForChallenge(challengeId: String, userId: Long)

    @Query("SELECT AVG(rating) FROM journal_entries WHERE userId = :userId")
    suspend fun averageRating(userId: Long): Double?
}
