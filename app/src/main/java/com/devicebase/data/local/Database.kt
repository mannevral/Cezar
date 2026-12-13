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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.paging.PagingSource
import kotlinx.coroutines.flow.Flow

/** Устройство хранится как JSON + несколько индексируемых колонок. Это упрощает обновление схемы данных. */
@Entity(tableName = "devices")
data class DeviceEntity(
    @PrimaryKey val id: String,
    val brand: String,
    val name: String,
    val year: Int,
    val json: String,
    val launchPriceUsd: Int?,
    val displayInches: Double,
    val refreshHz: Int?,
    val maxRam: Int,
    val maxStorage: Int,
    val batteryMah: Int,
    val wiredW: Double?,
    val wirelessW: Double?,
    val ip: String?,
    val has5g: Boolean?,
    val os: String,
    val frame: String?,
    val resolution: String,
    val antutu: Int?,
    val nrScore: Int?,
    val nrPerformance: Int?,
    val nrCamera: Int?,
    val mainCameraMp: Int?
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

    @Query("""
        SELECT * FROM devices
        WHERE (:query = '' OR brand LIKE '%' || :query || '%' OR name LIKE '%' || :query || '%' OR id LIKE '%' || :query || '%')
          AND (:brandsCsv = '' OR instr(',' || :brandsCsv || ',', ',' || brand || ',') > 0)
          AND (:yearFrom IS NULL OR year >= :yearFrom)
          AND (:maxPrice IS NULL OR (launchPriceUsd IS NOT NULL AND launchPriceUsd <= :maxPrice))
          AND (:minInches IS NULL OR displayInches >= :minInches)
          AND (:maxInches IS NULL OR displayInches <= :maxInches)
          AND (:minRefresh IS NULL OR refreshHz >= :minRefresh)
          AND (:minRam IS NULL OR maxRam >= :minRam)
          AND (:minStorage IS NULL OR maxStorage >= :minStorage)
          AND (:minBattery IS NULL OR batteryMah >= :minBattery)
          AND (:minWired IS NULL OR wiredW >= :minWired)
          AND (:onlyIp = 0 OR ip LIKE 'IP%')
          AND (:only5g = 0 OR has5g = 1)
          AND (:onlyWireless = 0 OR wirelessW > 0)
          AND (:osFilter = '' OR (:osFilter = 'iOS' AND os LIKE 'iOS%') OR (:osFilter = 'Android' AND os NOT LIKE 'iOS%'))
          AND (:framesCsv = '' OR instr(',' || :framesCsv || ',', ',' || frame || ',') > 0)
          AND (:resolutionMin IS NULL OR CAST(substr(resolution, instr(resolution, 'x') + 1) AS INTEGER) >= :resolutionMin)
        ORDER BY
          CASE WHEN :sort = 'PRICE_ASC' THEN launchPriceUsd END ASC,
          CASE WHEN :sort = 'PRICE_DESC' THEN launchPriceUsd END DESC,
          CASE WHEN :sort = 'PERFORMANCE' THEN COALESCE(antutu, nrPerformance * 50000, 0) END DESC,
          CASE WHEN :sort = 'RATING' THEN COALESCE(nrScore, 0) END DESC,
          CASE WHEN :sort = 'BATTERY' THEN batteryMah END DESC,
          CASE WHEN :sort = 'CAMERA' THEN COALESCE(nrCamera, mainCameraMp, 0) END DESC,
          CASE WHEN :sort = 'DIAGONAL' THEN displayInches END DESC,
          CASE WHEN :sort = 'MEMORY' THEN maxRam END DESC,
          CASE WHEN :sort = 'MEMORY' THEN maxStorage END DESC,
          CASE WHEN :sort = 'NAME' THEN brand || ' ' || name END COLLATE NOCASE ASC,
          year DESC, brand COLLATE NOCASE ASC, name COLLATE NOCASE ASC
    """)
    fun paging(
        query: String, brandsCsv: String, yearFrom: Int?, maxPrice: Int?,
        minInches: Double?, maxInches: Double?, minRefresh: Int?,
        minRam: Int?, minStorage: Int?, minBattery: Int?, minWired: Double?,
        onlyIp: Boolean, only5g: Boolean, onlyWireless: Boolean, osFilter: String,
        framesCsv: String, resolutionMin: Int?, sort: String
    ): PagingSource<Int, DeviceEntity>

    @Query("SELECT DISTINCT brand FROM devices ORDER BY brand COLLATE NOCASE")
    suspend fun brands(): List<String>

    @Query("SELECT COALESCE(MAX(year), 0) FROM devices")
    suspend fun maxYear(): Int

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
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun deviceDao(): DeviceDao
    abstract fun userDao(): UserDao
    abstract fun comparisonDao(): ComparisonDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE devices ADD COLUMN launchPriceUsd INTEGER")
                db.execSQL("ALTER TABLE devices ADD COLUMN displayInches REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE devices ADD COLUMN refreshHz INTEGER")
                db.execSQL("ALTER TABLE devices ADD COLUMN maxRam INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE devices ADD COLUMN maxStorage INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE devices ADD COLUMN batteryMah INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE devices ADD COLUMN wiredW REAL")
                db.execSQL("ALTER TABLE devices ADD COLUMN wirelessW REAL")
                db.execSQL("ALTER TABLE devices ADD COLUMN ip TEXT")
                db.execSQL("ALTER TABLE devices ADD COLUMN has5g INTEGER")
                db.execSQL("ALTER TABLE devices ADD COLUMN os TEXT NOT NULL DEFAULT 'Нет данных'")
                db.execSQL("ALTER TABLE devices ADD COLUMN frame TEXT")
                db.execSQL("ALTER TABLE devices ADD COLUMN resolution TEXT NOT NULL DEFAULT 'Нет данных'")
                db.execSQL("ALTER TABLE devices ADD COLUMN antutu INTEGER")
                db.execSQL("ALTER TABLE devices ADD COLUMN nrScore INTEGER")
                db.execSQL("ALTER TABLE devices ADD COLUMN nrPerformance INTEGER")
                db.execSQL("ALTER TABLE devices ADD COLUMN nrCamera INTEGER")
                db.execSQL("ALTER TABLE devices ADD COLUMN mainCameraMp INTEGER")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_devices_brand_year ON devices(brand, year)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_devices_year ON devices(year)")
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "devicebase.db"
            ).addMigrations(MIGRATION_1_2).build().also { instance = it }
        }
    }
}
