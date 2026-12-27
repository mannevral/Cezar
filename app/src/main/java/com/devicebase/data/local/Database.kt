package com.devicebase.data.local

import com.devicebase.shared.CameraRanking
import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.Index
import androidx.room.Embedded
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
@Entity(tableName = "devices", indices = [Index(value = ["brand", "year"]), Index(value = ["year"]), Index(value = ["brand", "series", "year"])])
data class DeviceEntity(
    @PrimaryKey val id: String,
    val brand: String,
    val name: String,
    val year: Int,
    val json: String,
    val launchPriceUsd: Int? = null,
    @ColumnInfo(defaultValue = "0") val displayInches: Double = 0.0,
    val refreshHz: Int? = null,
    @ColumnInfo(defaultValue = "0") val maxRam: Int = 0,
    @ColumnInfo(defaultValue = "0") val maxStorage: Int = 0,
    @ColumnInfo(defaultValue = "0") val batteryMah: Int = 0,
    val wiredW: Double? = null,
    val wirelessW: Double? = null,
    val ip: String? = null,
    val has5g: Boolean? = null,
    @ColumnInfo(defaultValue = "'Нет данных'") val os: String = "Нет данных",
    val frame: String? = null,
    @ColumnInfo(defaultValue = "'Нет данных'") val resolution: String = "Нет данных",
    val antutu: Int? = null,
    val nrScore: Int? = null,
    val nrPerformance: Int? = null,
    val nrCamera: Int? = null,
    val mainCameraMp: Int? = null,
    @ColumnInfo(defaultValue = "'Нет данных'") val soc: String = "Нет данных",
    @ColumnInfo(defaultValue = "''") val searchText: String = "",
    @ColumnInfo(defaultValue = "''") val series: String = ""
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

@Entity(
    tableName = "device_ratings",
    primaryKeys = ["kind", "deviceId"],
    indices = [Index(value = ["kind", "value"])]
)
data class DeviceRatingEntity(
    val kind: String,
    val deviceId: String,
    val value: Double
)

@Entity(tableName = "rating_cache_state")
data class RatingCacheStateEntity(
    @PrimaryKey val kind: String,
    val deviceCount: Int,
    val scoringKey: Int
)

data class DeviceRatingRow(
    @Embedded val device: DeviceEntity,
    val ratingValue: Double
)

data class BrandCountRow(val brand: String, val count: Int)
data class SocDeviceCountRow(val soc: String, val count: Int)

@Dao
interface DeviceDao {
    @Query("SELECT * FROM devices")
    fun observeAll(): Flow<List<DeviceEntity>>

    @Query("SELECT COUNT(*) FROM devices")
    suspend fun count(): Int

    @Query("SELECT id FROM devices WHERE json LIKE '%TechAPI%' OR json LIKE '%NanoReview%'")
    suspend fun catalogDeviceIds(): List<String>

    @Query("DELETE FROM devices WHERE id IN (:ids)")
    suspend fun deleteDevices(ids: List<String>): Int

    @Query("""
        DELETE FROM devices
        WHERE lower(brand) NOT IN (
            'apple','samsung','google','oneplus','xiaomi','redmi','poco','nothing',
            'oppo','vivo','realme','iqoo','motorola','sony','asus','huawei','honor',
            'zte','nubia','tecno','infinix','meizu','fairphone','sharp','tcl','lenovo'
        )
    """)
    suspend fun deleteUnsupportedDevices(): Int

    @Query("SELECT * FROM devices WHERE id IN (:ids)")
    suspend fun findByIds(ids: List<String>): List<DeviceEntity>

    @Query("SELECT * FROM devices WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<DeviceEntity?>

    @Query("SELECT * FROM devices WHERE brand = :brand AND series = :series ORDER BY year DESC LIMIT :limit")
    suspend fun devicesBySeries(brand: String, series: String, limit: Int): List<DeviceEntity>

    @Query("SELECT soc, COUNT(*) AS count FROM devices GROUP BY soc ORDER BY count DESC")
    suspend fun socDeviceCounts(): List<SocDeviceCountRow>

    @Query("SELECT * FROM devices WHERE soc = :soc ORDER BY year DESC, brand COLLATE NOCASE, name COLLATE NOCASE")
    fun socPaging(soc: String): PagingSource<Int, DeviceEntity>

    @Query("""
        SELECT * FROM devices
        WHERE (:query = '' OR brand LIKE '%' || :query || '%' OR name LIKE '%' || :query || '%' OR id LIKE '%' || :query || '%' OR soc LIKE '%' || :query || '%' OR searchText LIKE '%' || :query || '%')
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
          AND (:socVendorsCsv = '' OR
              (instr(',' || :socVendorsCsv || ',', ',Qualcomm,') > 0 AND (soc LIKE '%Snapdragon%' OR soc LIKE '%Qualcomm%')) OR
              (instr(',' || :socVendorsCsv || ',', ',MediaTek,') > 0 AND (soc LIKE '%Dimensity%' OR soc LIKE '%Helio%' OR soc LIKE '%MediaTek%')) OR
              (instr(',' || :socVendorsCsv || ',', ',Apple,') > 0 AND (soc LIKE '%Apple%' OR soc LIKE 'A%')) OR
              (instr(',' || :socVendorsCsv || ',', ',Samsung,') > 0 AND soc LIKE '%Exynos%') OR
              (instr(',' || :socVendorsCsv || ',', ',Google,') > 0 AND soc LIKE '%Tensor%'))
          AND (:resolutionMin IS NULL OR CAST(substr(resolution, instr(resolution, 'x') + 1) AS INTEGER) >= :resolutionMin)
        ORDER BY
          CASE WHEN :sort = 'NEWEST' AND :query != '' AND brand LIKE :query || '%' THEN 0
               WHEN :sort = 'NEWEST' AND :query != '' AND name LIKE :query || '%' THEN 1
               WHEN :sort = 'NEWEST' AND :query != '' THEN 2 ELSE 0 END ASC,
          CASE WHEN :sort = 'PRICE_ASC' AND launchPriceUsd IS NULL THEN 1 ELSE 0 END ASC,
          CASE WHEN :sort = 'PRICE_ASC' THEN launchPriceUsd END ASC,
          CASE WHEN :sort = 'PRICE_DESC' THEN launchPriceUsd END DESC,
          CASE WHEN :sort = 'PERFORMANCE' THEN COALESCE(antutu, nrPerformance * 50000, 0) END DESC,
          CASE WHEN :sort = 'RATING' THEN COALESCE(nrScore, 0) END DESC,
          CASE WHEN :sort = 'BATTERY' THEN batteryMah END DESC,
          CASE WHEN :sort = 'CAMERA' THEN
              CASE """ + CameraRanking.SQL_KEY + " " + CameraRanking.SQL_CASES + """
              ELSE MIN(COALESCE(nrCamera, 0), """ + CameraRanking.UNLISTED_CAP + """) END
          END DESC,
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
        framesCsv: String, socVendorsCsv: String, resolutionMin: Int?, sort: String
    ): PagingSource<Int, DeviceEntity>

    @Query("""
        SELECT * FROM devices
        WHERE brand = :brand
          AND (:series IS NULL OR series = :series)
          AND (:year IS NULL OR year = :year)
        ORDER BY year DESC, name COLLATE NOCASE
    """)
    fun brandPaging(brand: String, series: String?, year: Int?): PagingSource<Int, DeviceEntity>

    @Query("SELECT DISTINCT series FROM devices WHERE brand = :brand ORDER BY series COLLATE NOCASE")
    suspend fun brandSeries(brand: String): List<String>

    @Query("SELECT DISTINCT year FROM devices WHERE brand = :brand AND year > 0 ORDER BY year DESC")
    suspend fun brandYears(brand: String): List<Int>

    @Query("SELECT COUNT(*) FROM devices WHERE brand = :brand")
    suspend fun brandDeviceCount(brand: String): Int

    @Query("SELECT DISTINCT brand FROM devices ORDER BY brand COLLATE NOCASE")
    suspend fun brands(): List<String>

    @Query("SELECT COALESCE(MAX(year), 0) FROM devices")
    suspend fun maxYear(): Int

    @Query("SELECT * FROM devices ORDER BY year DESC, brand COLLATE NOCASE, name COLLATE NOCASE LIMIT :limit")
    suspend fun topNewest(limit: Int): List<DeviceEntity>

    @Query("SELECT brand, COUNT(*) AS count FROM devices GROUP BY brand ORDER BY count DESC, brand COLLATE NOCASE")
    suspend fun brandCounts(): List<BrandCountRow>

    @Query("""
        SELECT devices.*, device_ratings.value AS ratingValue
        FROM devices INNER JOIN device_ratings ON devices.id = device_ratings.deviceId
        WHERE device_ratings.kind = :kind
          AND (:kind != 'COMPACT' OR (devices.year >= 2020 AND devices.displayInches BETWEEN 4.5 AND 7.5 AND (devices.os LIKE 'Android%' OR devices.os LIKE 'iOS%')))
        ORDER BY device_ratings.value DESC, devices.year DESC
        LIMIT :limit
    """)
    suspend fun topRatingRows(kind: String, limit: Int): List<DeviceRatingRow>

    @Query("SELECT * FROM devices ORDER BY id LIMIT :limit OFFSET :offset")
    suspend fun pageAll(offset: Int, limit: Int): List<DeviceEntity>

    @Query("SELECT * FROM rating_cache_state WHERE kind = :kind LIMIT 1")
    suspend fun ratingCacheState(kind: String): RatingCacheStateEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM rating_cache_state)")
    suspend fun hasRatingCache(): Boolean

    @Query("DELETE FROM device_ratings")
    suspend fun clearRatings()

    @Query("DELETE FROM rating_cache_state")
    suspend fun clearRatingStates()

    @Query("DELETE FROM device_ratings WHERE kind = :kind")
    suspend fun clearRatingsForKind(kind: String)

    @Query("DELETE FROM rating_cache_state WHERE kind = :kind")
    suspend fun clearRatingStateForKind(kind: String)

    @Upsert
    suspend fun upsertRatings(items: List<DeviceRatingEntity>)

    @Upsert
    suspend fun setRatingCacheState(state: RatingCacheStateEntity)

    @Query("""
        SELECT devices.*, device_ratings.value AS ratingValue
        FROM devices INNER JOIN device_ratings ON devices.id = device_ratings.deviceId
        WHERE device_ratings.kind = :kind
          AND (:brandsCsv = '' OR instr(',' || :brandsCsv || ',', ',' || devices.brand || ',') > 0)
          AND (:yearFrom IS NULL OR devices.year >= :yearFrom)
          AND (:minPrice IS NULL OR (devices.launchPriceUsd IS NOT NULL AND devices.launchPriceUsd >= :minPrice))
          AND (:maxPrice IS NULL OR (devices.launchPriceUsd IS NOT NULL AND devices.launchPriceUsd <= :maxPrice))
          AND (:kind != 'COMPACT' OR (devices.year >= 2020 AND devices.displayInches BETWEEN 4.5 AND 7.5 AND (devices.os LIKE 'Android%' OR devices.os LIKE 'iOS%')))
        ORDER BY
          CASE WHEN :ascending = 1 THEN device_ratings.value END ASC,
          CASE WHEN :ascending = 0 THEN device_ratings.value END DESC,
          devices.year DESC, devices.brand COLLATE NOCASE ASC, devices.name COLLATE NOCASE ASC
    """)
    fun ratingPaging(
        kind: String, ascending: Boolean, brandsCsv: String,
        yearFrom: Int?, minPrice: Int?, maxPrice: Int?
    ): PagingSource<Int, DeviceRatingRow>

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
    entities = [DeviceEntity::class, UserDataEntity::class, SavedComparisonEntity::class, DeviceRatingEntity::class, RatingCacheStateEntity::class],
    version = 6,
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

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS device_ratings (kind TEXT NOT NULL, deviceId TEXT NOT NULL, value REAL NOT NULL, PRIMARY KEY(kind, deviceId))")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_device_ratings_kind_value ON device_ratings(kind, value)")
                db.execSQL("CREATE TABLE IF NOT EXISTS rating_cache_state (kind TEXT NOT NULL PRIMARY KEY, deviceCount INTEGER NOT NULL, scoringKey INTEGER NOT NULL)")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE devices ADD COLUMN soc TEXT NOT NULL DEFAULT 'Нет данных'")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE devices ADD COLUMN searchText TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE devices ADD COLUMN series TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_devices_brand_series_year ON devices(brand, series, year)")
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "devicebase.db"
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6).build().also { instance = it }
        }
    }
}
