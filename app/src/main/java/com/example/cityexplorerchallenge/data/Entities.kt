package com.example.cityexplorerchallenge.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.example.cityexplorerchallenge.Challenge
import com.example.cityexplorerchallenge.Place
import com.example.cityexplorerchallenge.distanceBetweenMeters

/** An app account. Passwords are never stored, only a salted PBKDF2 hash. */
@Entity(
    tableName = "users",
    indices = [
        Index(value = ["username"], unique = true),
        Index(value = ["email"], unique = true)
    ]
)
data class UserEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val username: String,
    val email: String,
    val passwordHash: String,
    val salt: String,
    val createdAt: Long = System.currentTimeMillis()
)

/** A challenge (active, completed or expired) that belongs to one user. */
@Entity(
    tableName = "challenges",
    foreignKeys = [
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["id"],
            childColumns = ["userId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("userId"), Index(value = ["userId", "status"])]
)
data class ChallengeEntity(
    @PrimaryKey val id: String,
    val userId: Long,
    val title: String,
    val description: String,
    val category: String,
    val targetPlaceName: String,
    val rawPlaceType: String,
    val targetLatitude: Double,
    val targetLongitude: Double,
    val userLatitude: Double,
    val userLongitude: Double,
    val distanceMeters: Int,
    val reasoning: List<String>,
    val generatedAt: Long,
    val status: String,
    val completedAt: Long?,
    val expiredAt: Long?,
    val stepsAtStart: Long?,
    val stepsTaken: Int?,
    val source: String
) {
    fun toDomain(): Challenge = Challenge(
        id = id,
        title = title,
        description = description,
        category = category,
        targetPlaceName = targetPlaceName,
        rawPlaceType = rawPlaceType,
        targetLatitude = targetLatitude,
        targetLongitude = targetLongitude,
        userLatitude = userLatitude,
        userLongitude = userLongitude,
        distanceMeters = distanceMeters,
        reasoning = reasoning,
        generatedAt = generatedAt,
        status = status,
        completedAt = completedAt,
        expiredAt = expiredAt,
        stepsAtStart = stepsAtStart,
        stepsTaken = stepsTaken,
        source = source
    )

    companion object {
        fun fromDomain(challenge: Challenge, userId: Long) = ChallengeEntity(
            id = challenge.id,
            userId = userId,
            title = challenge.title,
            description = challenge.description,
            category = challenge.category,
            targetPlaceName = challenge.targetPlaceName,
            rawPlaceType = challenge.rawPlaceType,
            targetLatitude = challenge.targetLatitude,
            targetLongitude = challenge.targetLongitude,
            userLatitude = challenge.userLatitude,
            userLongitude = challenge.userLongitude,
            distanceMeters = challenge.distanceMeters,
            reasoning = challenge.reasoning,
            generatedAt = challenge.generatedAt,
            status = challenge.status,
            completedAt = challenge.completedAt,
            expiredAt = challenge.expiredAt,
            stepsAtStart = challenge.stepsAtStart,
            stepsTaken = challenge.stepsTaken,
            source = challenge.source
        )
    }
}

/** CRUD entity #1: a place the user saved himself (favourite spot, place to visit later). */
@Entity(
    tableName = "saved_places",
    foreignKeys = [
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["id"],
            childColumns = ["userId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("userId")]
)
data class SavedPlaceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val userId: Long,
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
}

/** CRUD entity #2: a journal entry (rating + impressions) attached to one finished challenge. */
@Entity(
    tableName = "journal_entries",
    foreignKeys = [
        ForeignKey(
            entity = ChallengeEntity::class,
            parentColumns = ["id"],
            childColumns = ["challengeId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["challengeId"], unique = true), Index("userId")]
)
data class JournalEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val challengeId: String,
    val userId: Long,
    val rating: Int,
    val note: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

/** One row of the History screen: a finished challenge plus its (optional) journal entry. */
data class HistoryItem(
    @Embedded val challenge: ChallengeEntity,
    @Relation(parentColumn = "id", entityColumn = "challengeId")
    val journal: JournalEntryEntity?
)
