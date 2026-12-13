package com.devicebase.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Устройство хранится как JSON + несколько индексируемых колонок. Это упрощает обновление схемы данных. */
@Entity(tableName = "devices")
data class DeviceEntity(
    @PrimaryKey val id: String,
    val brand: String,
    val name: String,
    val year: Int,
    val json: String
)

@Entity(tableName = "user_data")
data class UserDataEntity(
    @PrimaryKey val deviceId: String,
    val favorite: Boolean,
    val owned: Boolean,
    val wishlist: Boolean,
    val note: String,
    val lastViewed: Long?
)

@Entity(tableName = "saved_comparisons")
data class SavedComparisonEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val deviceIds: String,
    val createdAt: Long
)

@Dao
interface DeviceDao {
    @Query("SELECT * FROM devices")
    fun observeAll(): Flow<List<DeviceEntity>>

    @Query("SELECT COUNT(*) FROM devices")
    suspend fun count(): Int

    @Query("SELECT * FROM devices WHERE id IN (:ids)")
    suspend fun findByIds(ids: List<String>): List<DeviceEntity>

    @Upsert
    suspend fun upsertAll(items: List<DeviceEntity>)
}

@Dao
interface UserDao {
    @Query("SELECT * FROM user_data")
    fun observeAll(): Flow<List<UserDataEntity>>

    @Query("SELECT * FROM user_data WHERE deviceId = :id")
    suspend fun get(id: String): UserDataEntity?

    @Upsert
    suspend fun upsert(entity: UserDataEntity)

    @Upsert
    suspend fun upsertAll(entities: List<UserDataEntity>)

    @Query("UPDATE user_data SET lastViewed = NULL")
    suspend fun clearHistory()
}

@Dao
interface ComparisonDao {
    @Query("SELECT * FROM saved_comparisons ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<SavedComparisonEntity>>

    @Insert
    suspend fun insert(entity: SavedComparisonEntity): Long

    @Insert
    suspend fun insertAll(entities: List<SavedComparisonEntity>)

    @Query("DELETE FROM saved_comparisons WHERE id = :id")
    suspend fun delete(id: Long)
}

@Database(
    entities = [DeviceEntity::class, UserDataEntity::class, SavedComparisonEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun deviceDao(): DeviceDao
    abstract fun userDao(): UserDao
    abstract fun comparisonDao(): ComparisonDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "devicebase.db"
            ).build().also { instance = it }
        }
    }
}
