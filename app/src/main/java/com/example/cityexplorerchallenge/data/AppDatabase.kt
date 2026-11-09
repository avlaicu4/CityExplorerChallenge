package com.example.cityexplorerchallenge.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import org.json.JSONArray

@Database(
    entities = [
        UserEntity::class,
        ChallengeEntity::class,
        SavedPlaceEntity::class,
        JournalEntryEntity::class
    ],
    version = 1,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun challengeDao(): ChallengeDao
    abstract fun savedPlaceDao(): SavedPlaceDao
    abstract fun journalDao(): JournalDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "city_explorer.db"
                ).build().also { instance = it }
            }
    }
}

class Converters {
    @TypeConverter
    fun fromStringList(values: List<String>): String = JSONArray(values).toString()

    @TypeConverter
    fun toStringList(raw: String): List<String> {
        val array = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        return List(array.length()) { array.optString(it) }
    }
}
