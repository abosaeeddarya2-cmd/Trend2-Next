package com.trend2.app

import android.content.Context
import android.os.StatFs
import android.util.JsonWriter
import java.io.File
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.withTransaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.OffsetDateTime

@Entity(tableName = "pending_scan_batches", indices = [Index(value = ["createdAt"])])
internal data class PendingScanBatchEntity(
    @PrimaryKey val batchId: String,
    val payloadJson: String,
    val productCount: Int,
    val createdAt: Long,
    val attempts: Int = 0,
    val lastError: String = ""
)

@Entity(tableName = "rejected_scan_batches", indices = [Index(value = ["archivedAt"])])
internal data class RejectedScanBatchEntity(
    @PrimaryKey val batchId: String,
    val recordJson: String,
    val archivedAt: Long
)

@Entity(
    tableName = "local_products",
    primaryKeys = ["storeId", "listingKey"],
    indices = [Index(value = ["storeId", "lastSeenAt"])]
)
internal data class LocalProductEntity(
    val storeId: String,
    val listingId: String,
    val title: String,
    val productUrl: String,
    val imageUrl: String,
    val currentPriceMinor: Long,
    val referencePriceMinor: Long,
    val currency: String,
    val firstDiscoveredAt: Long,
    val lastSeenAt: Long,
    val lastUpdatedAt: Long,
    val syncState: String,
    val rejectionReason: String,
    val listingKey: String,
    val rawJson: String
)

@Entity(
    tableName = "local_price_history",
    indices = [Index(value = ["storeId", "listingKey", "observedAt"])]
)
internal data class LocalPriceHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val storeId: String,
    val listingId: String,
    val listingKey: String,
    val priceMinor: Long,
    val referencePriceMinor: Long,
    val currency: String,
    val discountPercent: Double,
    val observedAt: Long,
    val source: String
)

@Entity(
    tableName = "personal_product_cache",
    primaryKeys = ["storeId", "mode", "listingKey"],
    indices = [Index(value = ["storeId", "mode", "updatedAt"])]
)
internal data class PersonalProductCacheEntity(
    val storeId: String,
    val mode: String,
    val listingKey: String,
    val listingId: String,
    val rawJson: String,
    val updatedAt: Long
)

@Entity(tableName = "local_migration_state")
internal data class LocalMigrationStateEntity(@PrimaryKey val migrationId: String, val completedAt: Long)

@Dao
internal interface PendingScanBatchDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(row: PendingScanBatchEntity): Long

    @Query("SELECT * FROM pending_scan_batches WHERE batchId = :batchId")
    suspend fun get(batchId: String): PendingScanBatchEntity?

    @Query("SELECT * FROM pending_scan_batches ORDER BY createdAt ASC LIMIT :limit")
    suspend fun page(limit: Int): List<PendingScanBatchEntity>

    @Query("SELECT * FROM pending_scan_batches ORDER BY createdAt ASC")
    suspend fun all(): List<PendingScanBatchEntity>

    @Query("SELECT * FROM pending_scan_batches ORDER BY createdAt ASC LIMIT :limit OFFSET :offset")
    suspend fun pageAll(limit: Int, offset: Int): List<PendingScanBatchEntity>

    @Query("SELECT COUNT(*) FROM pending_scan_batches")
    suspend fun count(): Int

    @Query("SELECT MIN(createdAt) FROM pending_scan_batches")
    suspend fun oldestCreatedAt(): Long?

    @Query("DELETE FROM pending_scan_batches WHERE batchId = :batchId")
    suspend fun delete(batchId: String): Int

    @Query("DELETE FROM pending_scan_batches")
    suspend fun clearAll()

    @Query("UPDATE pending_scan_batches SET attempts = attempts + 1, lastError = :error WHERE batchId = :batchId")
    suspend fun recordFailure(batchId: String, error: String): Int
}

@Dao
internal interface RejectedScanBatchDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(row: RejectedScanBatchEntity)

    @Query("SELECT * FROM rejected_scan_batches ORDER BY archivedAt DESC LIMIT :limit OFFSET :offset")
    suspend fun page(limit: Int, offset: Int): List<RejectedScanBatchEntity>

    @Query("SELECT * FROM rejected_scan_batches ORDER BY archivedAt DESC")
    suspend fun all(): List<RejectedScanBatchEntity>

    @Query("SELECT COUNT(*) FROM rejected_scan_batches")
    suspend fun count(): Long

    @Query("DELETE FROM rejected_scan_batches")
    suspend fun clearAll()
}

@Dao
internal interface LocalProductDao {
    @Query("SELECT * FROM local_products WHERE storeId = :storeId AND listingKey = :listingKey")
    suspend fun get(storeId: String, listingKey: String): LocalProductEntity?

    @Upsert
    suspend fun upsert(row: LocalProductEntity)

    @Upsert
    suspend fun upsertAll(rows: List<LocalProductEntity>)

    @Query("UPDATE local_products SET syncState = 'synced', rejectionReason = '' WHERE storeId = :storeId AND listingKey = :listingKey")
    suspend fun markSynced(storeId: String, listingKey: String): Int

    @Query("UPDATE local_products SET syncState = 'rejected', rejectionReason = :reason WHERE storeId = :storeId AND listingKey = :listingKey")
    suspend fun markRejected(storeId: String, listingKey: String, reason: String): Int

    @Query("SELECT * FROM local_products WHERE storeId = :storeId ORDER BY lastSeenAt DESC, listingKey ASC LIMIT :limit OFFSET :offset")
    suspend fun page(storeId: String, limit: Int, offset: Int): List<LocalProductEntity>

    @Query("SELECT * FROM local_products ORDER BY storeId, listingKey")
    suspend fun all(): List<LocalProductEntity>

    @Query("SELECT * FROM local_products ORDER BY lastSeenAt DESC, listingKey ASC LIMIT :limit OFFSET :offset")
    suspend fun pageAll(limit: Int, offset: Int): List<LocalProductEntity>

    @Query("SELECT COUNT(*) FROM local_products")
    suspend fun count(): Long

    @Query("DELETE FROM local_products")
    suspend fun clearAll()
}

@Dao
internal interface LocalPriceHistoryDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(row: LocalPriceHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(rows: List<LocalPriceHistoryEntity>)

    @Query("SELECT * FROM local_price_history WHERE storeId = :storeId AND listingKey = :listingKey ORDER BY observedAt DESC LIMIT :limit OFFSET :offset")
    suspend fun page(storeId: String, listingKey: String, limit: Int, offset: Int): List<LocalPriceHistoryEntity>

    @Query("SELECT * FROM local_price_history ORDER BY observedAt")
    suspend fun all(): List<LocalPriceHistoryEntity>

    @Query("SELECT * FROM local_price_history ORDER BY observedAt ASC LIMIT :limit OFFSET :offset")
    suspend fun pageAll(limit: Int, offset: Int): List<LocalPriceHistoryEntity>

    @Query("SELECT COUNT(*) FROM local_price_history")
    suspend fun count(): Long

    @Query("DELETE FROM local_price_history")
    suspend fun clearAll()
}

@Dao
internal interface PersonalProductCacheDao {
    @Upsert
    suspend fun upsertAll(rows: List<PersonalProductCacheEntity>)

    @Query("SELECT * FROM personal_product_cache WHERE storeId = :storeId AND mode = :mode ORDER BY updatedAt DESC, listingKey ASC LIMIT :limit OFFSET :offset")
    suspend fun page(storeId: String, mode: String, limit: Int, offset: Int): List<PersonalProductCacheEntity>

    @Query("SELECT * FROM personal_product_cache ORDER BY storeId, mode, updatedAt DESC")
    suspend fun all(): List<PersonalProductCacheEntity>

    @Query("SELECT * FROM personal_product_cache ORDER BY storeId, mode, updatedAt DESC LIMIT :limit OFFSET :offset")
    suspend fun pageAll(limit: Int, offset: Int): List<PersonalProductCacheEntity>

    @Query("SELECT COUNT(*) FROM personal_product_cache")
    suspend fun count(): Long

    @Query("DELETE FROM personal_product_cache")
    suspend fun clearAll()
}

@Dao
internal interface LocalMigrationDao {
    @Query("SELECT * FROM local_migration_state WHERE migrationId = :id")
    suspend fun get(id: String): LocalMigrationStateEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(row: LocalMigrationStateEntity)
}

@Database(
    entities = [
        PendingScanBatchEntity::class,
        RejectedScanBatchEntity::class,
        LocalProductEntity::class,
        LocalPriceHistoryEntity::class,
        PersonalProductCacheEntity::class,
        LocalMigrationStateEntity::class
    ],
    version = 2,
    exportSchema = false
)
internal abstract class Trend2Database : RoomDatabase() {
    abstract fun pendingBatches(): PendingScanBatchDao
    abstract fun rejectedBatches(): RejectedScanBatchDao
    abstract fun products(): LocalProductDao
    abstract fun priceHistory(): LocalPriceHistoryDao
    abstract fun personalCache(): PersonalProductCacheDao
    abstract fun migrations(): LocalMigrationDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // Preserve legacy rows. Unknown seller/variant fields remain explicitly legacy.
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS local_products_v2 (
                        storeId TEXT NOT NULL, listingId TEXT NOT NULL, title TEXT NOT NULL,
                        productUrl TEXT NOT NULL, imageUrl TEXT NOT NULL, currentPriceMinor INTEGER NOT NULL,
                        referencePriceMinor INTEGER NOT NULL, currency TEXT NOT NULL,
                        firstDiscoveredAt INTEGER NOT NULL, lastSeenAt INTEGER NOT NULL,
                        lastUpdatedAt INTEGER NOT NULL, syncState TEXT NOT NULL, rejectionReason TEXT NOT NULL,
                        listingKey TEXT NOT NULL, rawJson TEXT NOT NULL,
                        PRIMARY KEY(storeId, listingKey)
                    )
                """.trimIndent())
                database.execSQL("""
                    INSERT OR REPLACE INTO local_products_v2
                    SELECT storeId, listingId, title, productUrl, imageUrl, currentPriceMinor,
                        referencePriceMinor, currency, firstDiscoveredAt, lastSeenAt, lastUpdatedAt,
                        syncState, rejectionReason,
                        COALESCE(NULLIF(listingKey, ''), 'legacy=' || storeId || '&listingId=' || listingId),
                        rawJson FROM local_products
                """.trimIndent())
                database.execSQL("DROP TABLE local_products")
                database.execSQL("ALTER TABLE local_products_v2 RENAME TO local_products")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_local_products_storeId_lastSeenAt ON local_products(storeId, lastSeenAt)")
                // Rebuild instead of ALTER ADD COLUMN with a DEFAULT: Room expects a column
                // without a default in the new entity schema and validates defaults at open time.
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS local_price_history_v2 (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        storeId TEXT NOT NULL, listingId TEXT NOT NULL, listingKey TEXT NOT NULL,
                        priceMinor INTEGER NOT NULL, referencePriceMinor INTEGER NOT NULL,
                        currency TEXT NOT NULL, discountPercent REAL NOT NULL,
                        observedAt INTEGER NOT NULL, source TEXT NOT NULL
                    )
                """.trimIndent())
                database.execSQL("""
                    INSERT INTO local_price_history_v2
                    (id, storeId, listingId, listingKey, priceMinor, referencePriceMinor, currency, discountPercent, observedAt, source)
                    SELECT id, storeId, listingId,
                        'legacy=' || storeId || '&listingId=' || listingId,
                        priceMinor, referencePriceMinor, currency, discountPercent, observedAt, source
                    FROM local_price_history
                """.trimIndent())
                database.execSQL("DROP TABLE local_price_history")
                database.execSQL("ALTER TABLE local_price_history_v2 RENAME TO local_price_history")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_local_price_history_storeId_listingKey_observedAt ON local_price_history(storeId, listingKey, observedAt)")
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS personal_product_cache_v2 (
                        storeId TEXT NOT NULL, mode TEXT NOT NULL, listingKey TEXT NOT NULL,
                        listingId TEXT NOT NULL, rawJson TEXT NOT NULL, updatedAt INTEGER NOT NULL,
                        PRIMARY KEY(storeId, mode, listingKey)
                    )
                """.trimIndent())
                database.execSQL("""
                    INSERT OR REPLACE INTO personal_product_cache_v2
                    SELECT storeId, mode, 'legacy=' || storeId || '&cacheId=' || listingId,
                        listingId, rawJson, updatedAt FROM personal_product_cache
                """.trimIndent())
                database.execSQL("DROP TABLE personal_product_cache")
                database.execSQL("ALTER TABLE personal_product_cache_v2 RENAME TO personal_product_cache")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_personal_product_cache_storeId_mode_updatedAt ON personal_product_cache(storeId, mode, updatedAt)")
            }
        }

        @Volatile private var instance: Trend2Database? = null

        fun get(context: Context): Trend2Database = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                Trend2Database::class.java,
                "trend2_local_v2.db"
            ).addMigrations(MIGRATION_1_2)
                .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING).build().also { instance = it }
        }
    }
}

/**
 * Durable local catalogue and outbox. Product history is independent from delivery state:
 * acknowledging a batch never deletes the product or its price observations.
 */
internal class RoomLocalDataStore(context: Context) {
    private val appContext = context.applicationContext
    private val db = Trend2Database.get(appContext)
    suspend fun ensureLegacyImported() = withContext(Dispatchers.IO) {
        if (isLegacyImported) return@withContext
        GLOBAL_MIGRATION_MUTEX.withLock {
            if (isLegacyImported) return@withLock
            if (db.migrations().get(LEGACY_MIGRATION) != null) {
                isLegacyImported = true
                return@withLock
            }
            val legacy = appContext.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
            val pendingRaw = legacy.getString("pending_batches", "[]")
            val rejectedRaw = legacy.getString("rejected_scan_batches", "[]")
            val pending = parseArray(pendingRaw)
            val rejected = parseArray(rejectedRaw)
            val cachePrefs = appContext.getSharedPreferences(PERSONAL_CACHE_PREFS, Context.MODE_PRIVATE)
            val cacheRows = cachePrefs.all
            db.withTransaction {
                if (pending == null) {
                    val id = "legacy-pending-array-" + now()
                    val record = JSONObject().put("batchId", id).put("payloadRaw", pendingRaw ?: "")
                        .put("quarantineReason", "LEGACY_PENDING_ARRAY_MALFORMED").put("archivedAt", now())
                    db.rejectedBatches().insert(RejectedScanBatchEntity(id, record.toString(), now()))
                }
                if (rejected == null) {
                    val id = "legacy-rejected-array-" + now()
                    val record = JSONObject().put("batchId", id).put("payloadRaw", rejectedRaw ?: "")
                        .put("quarantineReason", "LEGACY_REJECTED_ARRAY_MALFORMED").put("archivedAt", now())
                    db.rejectedBatches().insert(RejectedScanBatchEntity(id, record.toString(), now()))
                }
                for (i in 0 until (pending?.length() ?: 0)) {
                    val rawRow = pending?.opt(i)
                    val row = rawRow as? JSONObject
                    if (row == null) {
                        val id = "legacy-pending-row-" + i + "-" + now()
                        val record = JSONObject().put("batchId", id).put("payloadRaw", rawRow?.toString() ?: "null")
                            .put("quarantineReason", "LEGACY_PENDING_ROW_INVALID").put("archivedAt", now())
                        db.rejectedBatches().insert(RejectedScanBatchEntity(id, record.toString(), now()))
                        continue
                    }
                    val id = row.optString("batchId")
                    val payload = row.optJSONObject("payload")
                    if (id.isBlank() || payload == null) {
                        val quarantineId = "legacy-pending-row-" + i + "-" + now()
                        val record = JSONObject().put("batchId", quarantineId).put("payloadRaw", row.toString())
                            .put("quarantineReason", "LEGACY_PENDING_PAYLOAD_INVALID").put("archivedAt", now())
                        db.rejectedBatches().insert(RejectedScanBatchEntity(quarantineId, record.toString(), now()))
                        continue
                    }
                    val products = payload.optJSONArray("items") ?: payload.optJSONArray("products") ?: JSONArray()
                    if (products.length() !in 1..MAX_PRODUCTS_PER_BATCH ||
                        payload.toString().toByteArray(Charsets.UTF_8).size > MAX_BATCH_BYTES) {
                        val record = JSONObject().put("batchId", id).put("payloadRaw", row.toString())
                            .put("quarantineReason", "LEGACY_PENDING_BATCH_INVALID").put("archivedAt", now())
                        db.rejectedBatches().insert(RejectedScanBatchEntity(id, record.toString(), now()))
                        continue
                    }
                    val inserted = db.pendingBatches().insert(
                        PendingScanBatchEntity(id, payload.toString(), row.optInt("productCount", products.length()),
                            row.optLong("createdAt", now()), row.optInt("attempts"), row.optString("lastError"))
                    )
                    if (inserted >= 0L) indexPayload(payload, "pending")
                }
                for (i in 0 until (rejected?.length() ?: 0)) {
                    val rawRow = rejected?.opt(i)
                    val row = rawRow as? JSONObject
                    if (row == null) {
                        val id = "legacy-rejected-row-" + i + "-" + now()
                        val record = JSONObject().put("batchId", id).put("payloadRaw", rawRow?.toString() ?: "null")
                            .put("quarantineReason", "LEGACY_REJECTED_ROW_INVALID").put("archivedAt", now())
                        db.rejectedBatches().insert(RejectedScanBatchEntity(id, record.toString(), now()))
                        continue
                    }
                    val id = row.optString("batchId").ifBlank { "legacy-rejected-row-" + i + "-" + now() }
                    db.rejectedBatches().insert(
                        RejectedScanBatchEntity(id, row.toString(), row.optLong("archivedAt", now()))
                    )
                    val payload = row.optJSONObject("payload") ?: continue
                    val items = payload.optJSONArray("items") ?: payload.optJSONArray("products") ?: JSONArray()
                    for (j in 0 until items.length()) {
                        val item = items.optJSONObject(j) ?: continue
                        val reason = item.optString("localRejectionReason", "SERVER_REJECTED")
                        upsertProduct(payload.optString("storeId", "trendyol"), item, "rejected", reason)
                    }
                }
                cacheRows.entries.forEachIndexed { cacheIndex, entry ->
                    val key = entry.key
                    val value = entry.value
                    val raw = value as? String
                    val separator = key.lastIndexOf(':')
                    if (raw == null || separator <= 0) {
                        val id = "legacy-cache-key-" + cacheIndex + "-" + now()
                        val record = JSONObject().put("batchId", id).put("legacyKey", key)
                            .put("payloadRaw", raw ?: value.toString())
                            .put("quarantineReason", "LEGACY_PERSONAL_CACHE_ENTRY_INVALID").put("archivedAt", now())
                        db.rejectedBatches().insert(RejectedScanBatchEntity(id, record.toString(), now()))
                        return@forEachIndexed
                    }
                    val storeId = key.substring(0, separator)
                    val mode = key.substring(separator + 1)
                    if (mode !in CACHE_MODES) {
                        val id = "legacy-cache-mode-" + cacheIndex + "-" + now()
                        val record = JSONObject().put("batchId", id).put("legacyKey", key).put("payloadRaw", raw)
                            .put("quarantineReason", "LEGACY_PERSONAL_CACHE_MODE_INVALID").put("archivedAt", now())
                        db.rejectedBatches().insert(RejectedScanBatchEntity(id, record.toString(), now()))
                        return@forEachIndexed
                    }
                    val rows = parseArray(raw)
                    if (rows == null) {
                        val id = ("legacy-cache-" + storeId + "-" + mode + "-" + now()).take(100)
                        val record = JSONObject().put("batchId", id).put("payloadRaw", raw)
                            .put("quarantineReason", "LEGACY_PERSONAL_CACHE_ARRAY_MALFORMED").put("archivedAt", now())
                        db.rejectedBatches().insert(RejectedScanBatchEntity(id, record.toString(), now()))
                        return@forEachIndexed
                    }
                    for (i in 0 until rows.length()) {
                        val rawItem = rows.opt(i)
                        val item = rawItem as? JSONObject
                        if (item == null) {
                            val id = ("legacy-cache-row-" + storeId + "-" + mode + "-" + i + "-" + now()).take(100)
                            val record = JSONObject().put("batchId", id).put("payloadRaw", rawItem?.toString() ?: "null")
                                .put("quarantineReason", "LEGACY_PERSONAL_CACHE_ROW_INVALID").put("archivedAt", now())
                            db.rejectedBatches().insert(RejectedScanBatchEntity(id, record.toString(), now()))
                            continue
                        }
                        val listingId = item.optString("listingId")
                        if (listingId.isBlank()) {
                            val id = "legacy-cache-missing-id-" + cacheIndex + "-" + i + "-" + now()
                            val record = JSONObject().put("batchId", id).put("legacyKey", key).put("payloadRaw", item.toString())
                                .put("quarantineReason", "LEGACY_PERSONAL_CACHE_LISTING_ID_MISSING").put("archivedAt", now())
                            db.rejectedBatches().insert(RejectedScanBatchEntity(id, record.toString(), now()))
                            continue
                        }
                        db.personalCache().upsertAll(listOf(
                            PersonalProductCacheEntity(storeId, mode, localListingKey(storeId, item), listingId, item.toString(), now())
                        ))
                        upsertProduct(storeId, item, "synced", "")
                    }
                }
                // The raw SharedPreferences payload is now either imported or preserved in quarantine.
                db.migrations().insert(LocalMigrationStateEntity(LEGACY_MIGRATION, now()))
            }
            // Remove old payloads only after the Room transaction (including quarantine) committed.
            // A failed commit leaves the old keys intact; imported data is still safe in Room.
            legacy.edit().remove("pending_batches").remove("rejected_scan_batches").commit()
            cachePrefs.edit().clear().commit()
            isLegacyImported = true
        }
    }

    suspend fun enqueueScanBatch(raw: String): JSONObject {
        require(raw.toByteArray(Charsets.UTF_8).size <= MAX_BATCH_BYTES) { "LOCAL_BATCH_TOO_LARGE" }
        val payload = JSONObject(raw)
        val id = payload.optString("batchId")
        require(id.matches(Regex("[A-Za-z0-9_-]{1,100}"))) { "LOCAL_BATCH_ID_INVALID" }
        val storeId = payload.optString("storeId", "trendyol")
        require(storeId == "trendyol") { "LOCAL_SCAN_STORE_UNSUPPORTED" }
        val items = payload.optJSONArray("items") ?: payload.optJSONArray("products") ?: JSONArray()
        require(items.length() in 1..MAX_PRODUCTS_PER_BATCH) { "LOCAL_BATCH_PRODUCT_LIMIT" }
        ensureLegacyImported()
        val newlyDiscovered = mutableListOf<JSONObject>()
        val inserted = db.withTransaction {
            if (db.pendingBatches().get(id) != null) false
            else {
                db.pendingBatches().insert(PendingScanBatchEntity(id, payload.toString(), items.length(), now()))
                indexPayload(payload, "pending", newlyDiscovered)
                true
            }
        }
        val newProducts = JSONArray().apply {
            newlyDiscovered.forEach { row ->
                row.put("storeId", storeId)
                    .put("latestPriceMinor", row.optLong("currentPriceMinor", 0L))
                    .put("personalFirstSeenAt", row.optString("firstSeenAt"))
                put(row)
            }
        }
        // The broadcast is emitted only after the Room transaction has committed.
        Trend2ProductLibraryEvents.publish(appContext, newProducts)
        return JSONObject().put("duplicate", !inserted).put("stored", items.length())
            .put("newProducts", newProducts).put("pendingBatches", db.pendingBatches().count())
    }

    /**
     * Stores visible prices from non-Trendyol adapters on this device only.
     * No outbox row is created, so the Trendyol Worker cannot upload these products
     * to the Trendyol endpoint or generate remote alerts before source approval.
     */
    suspend fun saveLocalOnlyProducts(storeId: String, rawItems: JSONArray): JSONObject {
        require(StoreEngineRegistry.isLocalCaptureOnly(storeId)) { "LOCAL_ONLY_ENGINE_NOT_REGISTERED" }
        require(rawItems.length() in 1..MAX_PRODUCTS_PER_BATCH) { "LOCAL_ONLY_PRODUCT_LIMIT" }
        ensureLegacyImported()

        val prepared = mutableListOf<JSONObject>()
        for (index in 0 until rawItems.length()) {
            val raw = rawItems.optJSONObject(index) ?: continue
            val productUrl = StoreEngineRegistry.normalizeProductUrl(storeId, raw.optString("productUrl").ifBlank { raw.optString("url") })
                ?: continue
            val listingId = raw.optString("listingId").trim().take(100)
            val title = raw.optString("title").trim().take(240)
            val price = raw.optLong("currentPriceMinor", 0L)
            if (listingId.isBlank() || title.length < 2 || price <= 0L) continue

            prepared += JSONObject(raw.toString())
                .put("storeId", storeId)
                .put("listingId", listingId)
                .put("title", title)
                .put("productUrl", productUrl)
                .put("url", productUrl)
                .put("currentPriceMinor", price)
                .put("currency", "TRY")
                .put("sellerKey", raw.optString("sellerKey").ifBlank { "unknown" })
                .put("variantKey", raw.optString("variantKey").ifBlank { "default" })
                .put("localOnly", true)
                .put("sourceApprovalState", "SOURCE_APPROVAL_REQUIRED")
                .put("serverSyncEligible", false)
        }
        require(prepared.isNotEmpty()) { "LOCAL_ONLY_NO_VALID_PRODUCTS" }

        val created = db.withTransaction {
            var inserted = 0
            prepared.forEach { item ->
                if (upsertProduct(storeId, item, "pending", "") != null) inserted += 1
            }
            inserted
        }
        return JSONObject()
            .put("storeId", storeId)
            .put("stored", prepared.size)
            .put("newlyDiscovered", created)
            .put("localOnly", true)
            .put("sourceApprovalState", "SOURCE_APPROVAL_REQUIRED")
    }

    suspend fun pendingBatches(limit: Int = 2): List<JSONObject> {
        ensureLegacyImported()
        return db.pendingBatches().page(limit.coerceAtLeast(1)).map { row ->
            val payload = runCatching { JSONObject(row.payloadJson) }.getOrNull()
            JSONObject().put("batchId", row.batchId)
                .put("payload", payload ?: JSONObject.NULL)
                .put("payloadMalformed", payload == null)
                .put("productCount", row.productCount).put("createdAt", row.createdAt)
                .put("attempts", row.attempts).put("lastError", row.lastError)
        }
    }

    suspend fun hasPendingBatches(): Boolean {
        ensureLegacyImported()
        return db.pendingBatches().count() > 0
    }

    suspend fun recordBatchFailure(batchId: String, error: String) {
        ensureLegacyImported()
        db.pendingBatches().recordFailure(batchId, error.take(500))
    }

    /**
     * Moves a permanently malformed/invalid batch to a quarantine archive without losing
     * its original payload. Other queued batches can continue to sync afterwards.
     */
    suspend fun quarantineBatch(batchId: String, reason: String): Boolean {
        ensureLegacyImported()
        return db.withTransaction {
            val row = db.pendingBatches().get(batchId) ?: return@withTransaction false
            val payload = runCatching { JSONObject(row.payloadJson) }.getOrNull()
            val storeId = payload?.optString("storeId", "trendyol") ?: "trendyol"
            val items = payload?.optJSONArray("items") ?: payload?.optJSONArray("products") ?: JSONArray()
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val listingId = item.optString("listingId")
                if (listingId.isNotBlank()) db.products().markRejected(storeId, localListingKey(storeId, item), reason.take(500))
            }
            val record = JSONObject()
                .put("batchId", batchId)
                .put("payloadRaw", row.payloadJson)
                .put("payload", payload ?: JSONObject.NULL)
                .put("quarantineReason", reason.take(500))
                .put("attempts", row.attempts)
                .put("lastError", row.lastError)
                .put("createdAt", row.createdAt)
                .put("archivedAt", now())
            db.rejectedBatches().insert(RejectedScanBatchEntity(batchId, record.toString(), now()))
            db.pendingBatches().delete(batchId) > 0
        }
    }

    suspend fun markBatchSynced(batchId: String): Boolean {
        ensureLegacyImported()
        val deleted = db.withTransaction {
            val row = db.pendingBatches().get(batchId) ?: return@withTransaction false
            val payload = JSONObject(row.payloadJson)
            val storeId = payload.optString("storeId", "trendyol")
            val items = payload.optJSONArray("items") ?: payload.optJSONArray("products") ?: JSONArray()
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val id = item.optString("listingId")
                if (id.isNotBlank()) db.products().markSynced(storeId, localListingKey(storeId, item))
            }
            db.pendingBatches().delete(batchId) > 0
        }
        if (deleted) appContext.getSharedPreferences("trend2_sync_health", Context.MODE_PRIVATE)
            .edit().putLong("last_successful_sync_at", now()).apply()
        return deleted
    }


    suspend fun storageDiagnostics(): JSONObject = withContext(Dispatchers.IO) {
        ensureLegacyImported()
        val nowMs = now()
        val pendingCount = db.pendingBatches().count()
        val oldestPending = db.pendingBatches().oldestCreatedAt()
        val rejectedCount = db.rejectedBatches().count()
        val productCount = db.products().count()
        val historyCount = db.priceHistory().count()
        val cacheCount = db.personalCache().count()
        val databaseFile = appContext.getDatabasePath("trend2_local_v2.db")
        val databaseBytes = sequenceOf(
            databaseFile,
            File(databaseFile.absolutePath + "-wal"),
            File(databaseFile.absolutePath + "-shm")
        ).filter { it.exists() }.sumOf { it.length() }
        val webViewCacheBytes = WebViewCacheMaintenance.webViewDiskCacheBytes(appContext)
        val appCacheBytes = WebViewCacheMaintenance.appCacheBytes(appContext)
        val lastCacheCleanupAt = WebViewCacheMaintenance.lastCleanupAt(appContext)
        val availableDiskBytes = runCatching {
            StatFs(appContext.filesDir.absolutePath).availableBytes
        }.getOrDefault(0L)
        val lastSuccess = appContext.getSharedPreferences("trend2_sync_health", Context.MODE_PRIVATE)
            .getLong("last_successful_sync_at", 0L)
        JSONObject()
            .put("pendingOutboxBatches", pendingCount)
            .put("oldestPendingCreatedAt", oldestPending ?: JSONObject.NULL)
            .put("oldestPendingAgeMs", oldestPending?.let { (nowMs - it).coerceAtLeast(0L) } ?: 0L)
            .put("rejectedArchiveBatches", rejectedCount)
            .put("localOfferCount", productCount)
            .put("localPriceObservationCount", historyCount)
            .put("personalCacheRows", cacheCount)
            .put("databaseAndWalBytes", databaseBytes)
            .put("webViewDiskCacheBytes", webViewCacheBytes)
            .put("appCacheBytes", appCacheBytes)
            .put("lastWebViewCacheCleanupAt", lastCacheCleanupAt.takeIf { it > 0L } ?: JSONObject.NULL)
            .put("availableDiskBytes", availableDiskBytes)
            .put("lastSuccessfulSyncAt", lastSuccess.takeIf { it > 0L } ?: JSONObject.NULL)
    }

    suspend fun rejectedBatches(limit: Int = 50): List<JSONObject> {
        ensureLegacyImported()
        return db.rejectedBatches().page(limit.coerceAtLeast(1), 0).map { JSONObject(it.recordJson) }
    }

    suspend fun markBatchRejected(batchId: String, serverResponse: JSONObject): Boolean {
        ensureLegacyImported()
        return db.withTransaction {
            val row = db.pendingBatches().get(batchId) ?: return@withTransaction false
            val payload = JSONObject(row.payloadJson)
            val storeId = payload.optString("storeId", "trendyol")
            val sourceItems = payload.optJSONArray("items") ?: payload.optJSONArray("products") ?: JSONArray()
            val serverRejected = serverResponse.optJSONArray("rejected")
            val rejectedItems = JSONArray()
            val rejectedReasons = JSONArray()
            val rejectedIndexes = mutableSetOf<Int>()
            if (serverRejected != null) {
                for (i in 0 until serverRejected.length()) {
                    val rejection = serverRejected.optJSONObject(i) ?: continue
                    val index = rejection.optInt("index", -1)
                    val item = sourceItems.optJSONObject(index) ?: continue
                    rejectedIndexes += index
                    val reason = rejection.optString("reason", "SERVER_REJECTED")
                    rejectedItems.put(JSONObject(item.toString()).put("localRejectionReason", reason))
                    rejectedReasons.put(JSONObject(rejection.toString()))
                    val productId = item.optString("listingId")
                    if (productId.isNotBlank()) db.products().markRejected(storeId, localListingKey(storeId, item), reason)
                }
            }
            for (i in 0 until sourceItems.length()) {
                if (i in rejectedIndexes) continue
                val item = sourceItems.optJSONObject(i) ?: continue
                val productId = item.optString("listingId")
                if (productId.isNotBlank()) db.products().markSynced(storeId, localListingKey(storeId, item))
            }
            val archivedPayload = JSONObject(payload.toString()).apply {
                remove("products")
                put("items", rejectedItems)
            }
            val record = JSONObject().put("batchId", batchId).put("payload", archivedPayload)
                .put("rejections", rejectedReasons).put("serverStored", serverResponse.optInt("stored", 0))
                .put("serverQualified", serverResponse.optInt("qualified", 0)).put("archivedAt", now())
            db.rejectedBatches().insert(RejectedScanBatchEntity(batchId, record.toString(), now()))
            db.pendingBatches().delete(batchId)
            true
        }
    }

    suspend fun localProducts(storeId: String, limit: Int = 100, offset: Int = 0): List<JSONObject> {
        ensureLegacyImported()
        return db.products().page(storeId, limit.coerceAtLeast(1), offset.coerceAtLeast(0)).map { row ->
            val raw = JSONObject(row.rawJson)
            JSONObject()
                .put("storeId", row.storeId)
                .put("listingId", row.listingId).put("title", row.title)
                .put("latestPriceMinor", row.currentPriceMinor).put("currency", row.currency)
                .put("latestConfirmed", row.syncState == "synced")
                .put("localPending", row.syncState == "pending")
                .put("localRejected", row.syncState == "rejected").put("rejectionReason", row.rejectionReason)
                .put("localOnly", raw.optBoolean("localOnly", false))
                .put("sourceApprovalState", raw.optString("sourceApprovalState"))
                .put("localOnly", raw.optBoolean("localOnly", false))
                .put("sourceApprovalState", raw.optString("sourceApprovalState"))
                .put("url", row.productUrl)
                .put("imageUrl", row.imageUrl.ifBlank { raw.optString("image_url") })
                .put("imageUrls", raw.optJSONArray("imageUrls") ?: raw.optJSONArray("images") ?: JSONArray())
                .put("rawProduct", raw)
                .put("currentPriceMinor", row.currentPriceMinor)
                .put("referencePriceMinor", row.referencePriceMinor)
                .put("previousPriceMinor", if (row.referencePriceMinor > row.currentPriceMinor) row.referencePriceMinor else JSONObject.NULL)
                .put("advertisedDiscountPercent", raw.optDouble("advertisedDiscountPercent", -1.0))
                .put("calculatedDiscountPercent", if (row.referencePriceMinor > row.currentPriceMinor)
                    (row.referencePriceMinor - row.currentPriceMinor).toDouble() * 100.0 / row.referencePriceMinor else -1.0)
                .put("observedAt", raw.optString("observedAt"))
                .put("firstSeenAt", Instant.ofEpochMilli(row.firstDiscoveredAt).toString())
                .put("personalFirstSeenAt", Instant.ofEpochMilli(row.firstDiscoveredAt).toString())
                .put("discoveredAt", Instant.ofEpochMilli(row.firstDiscoveredAt).toString())
                .put("lastSeenAt", Instant.ofEpochMilli(row.lastSeenAt).toString())
                .put("latestObservedAt", Instant.ofEpochMilli(parseTimestampValue(raw.opt("observedAt")).takeIf { it > 0L } ?: row.lastSeenAt).toString())
                .put("lastUpdatedAt", row.lastUpdatedAt).put("listingKey", row.listingKey)
                .put("sellerKey", raw.optString("sellerKey")).put("variantKey", raw.optString("variantKey"))
                .put("condition", raw.optString("condition")).put("priceBasis", raw.optString("priceBasis"))
        }
    }

    suspend fun priceHistory(storeId: String, listingKey: String, limit: Int = 100, offset: Int = 0): List<JSONObject> {
        ensureLegacyImported()
        return db.priceHistory().page(storeId, listingKey, limit.coerceAtLeast(1), offset.coerceAtLeast(0)).map { row ->
            JSONObject().put("priceMinor", row.priceMinor).put("referencePriceMinor", row.referencePriceMinor)
                .put("listingKey", row.listingKey).put("currency", row.currency)
                .put("discountPercent", row.discountPercent).put("observedAt", row.observedAt).put("source", row.source)
        }
    }

    suspend fun savePersonalCache(storeId: String, mode: String, rows: List<JSONObject>) {
        require(mode in CACHE_MODES)
        ensureLegacyImported()
        val timestamp = now()
        val entries = rows.mapNotNull { row ->
            val id = row.optString("listingId").ifBlank { row.optString("listingKey") }
            if (id.isBlank()) null else {
                upsertProduct(storeId, row, "synced", "")
                PersonalProductCacheEntity(storeId, mode, localListingKey(storeId, row), id, row.toString(), timestamp)
            }
        }
        if (entries.isNotEmpty()) db.personalCache().upsertAll(entries)
    }

    suspend fun loadPersonalCache(storeId: String, mode: String, limit: Int = 100, offset: Int = 0): List<JSONObject> {
        require(mode in CACHE_MODES)
        ensureLegacyImported()
        return db.personalCache().page(storeId, mode, limit.coerceAtLeast(1), offset.coerceAtLeast(0))
            .map { JSONObject(it.rawJson) }
    }


    suspend fun writeSnapshotJson(writer: JsonWriter, metadata: JSONObject) = withContext(Dispatchers.IO) {
        ensureLegacyImported()
        writer.beginObject()
        val metadataKeys = metadata.keys()
        while (metadataKeys.hasNext()) {
            val key = metadataKeys.next()
            writer.name(key)
            writeBackupJsonValue(writer, metadata.opt(key))
        }
        writer.name("schemaVersion").value(2)

        writer.name("pendingScanBatches").beginArray()
        var pendingOffset = 0
        while (true) {
            val page = db.pendingBatches().pageAll(200, pendingOffset)
            if (page.isEmpty()) break
            page.forEach { row ->
                val payload = runCatching { JSONObject(row.payloadJson) }.getOrNull()
                val record = if (payload == null) {
                    JSONObject().put("batchId", row.batchId).put("payloadRaw", row.payloadJson)
                        .put("quarantineReason", "BACKUP_FOUND_MALFORMED_PENDING_PAYLOAD")
                        .put("attempts", row.attempts).put("lastError", row.lastError)
                        .put("createdAt", row.createdAt).put("archivedAt", now())
                } else {
                    JSONObject().put("batchId", row.batchId).put("payload", payload)
                        .put("productCount", row.productCount).put("createdAt", row.createdAt)
                        .put("attempts", row.attempts).put("lastError", row.lastError)
                }
                writeBackupJsonValue(writer, record)
            }
            pendingOffset += page.size
        }
        writer.endArray()

        writer.name("rejectedScanBatches").beginArray()
        var rejectedOffset = 0
        while (true) {
            val page = db.rejectedBatches().page(200, rejectedOffset)
            if (page.isEmpty()) break
            page.forEach { row ->
                val record = runCatching { JSONObject(row.recordJson) }.getOrElse {
                    JSONObject().put("batchId", row.batchId).put("payloadRaw", row.recordJson)
                        .put("quarantineReason", "BACKUP_FOUND_MALFORMED_REJECTED_ARCHIVE")
                        .put("archivedAt", row.archivedAt)
                }
                writeBackupJsonValue(writer, record)
            }
            rejectedOffset += page.size
        }
        writer.endArray()

        writer.name("localProducts").beginArray()
        var productOffset = 0
        while (true) {
            val page = db.products().pageAll(200, productOffset)
            if (page.isEmpty()) break
            page.forEach { writeBackupJsonValue(writer, productToJson(it)) }
            productOffset += page.size
        }
        writer.endArray()

        writer.name("localPriceHistory").beginArray()
        var historyOffset = 0
        while (true) {
            val page = db.priceHistory().pageAll(200, historyOffset)
            if (page.isEmpty()) break
            page.forEach { row ->
                writeBackupJsonValue(writer, JSONObject().put("storeId", row.storeId)
                    .put("listingId", row.listingId).put("listingKey", row.listingKey)
                    .put("priceMinor", row.priceMinor).put("referencePriceMinor", row.referencePriceMinor)
                    .put("currency", row.currency).put("discountPercent", row.discountPercent)
                    .put("observedAt", row.observedAt).put("source", row.source))
            }
            historyOffset += page.size
        }
        writer.endArray()

        writer.name("personalProductCache").beginArray()
        var cacheOffset = 0
        while (true) {
            val page = db.personalCache().pageAll(200, cacheOffset)
            if (page.isEmpty()) break
            page.forEach { row ->
                writeBackupJsonValue(writer, JSONObject().put("storeId", row.storeId)
                    .put("mode", row.mode).put("listingKey", row.listingKey).put("listingId", row.listingId)
                    .put("rawJson", row.rawJson).put("updatedAt", row.updatedAt))
            }
            cacheOffset += page.size
        }
        writer.endArray()
        writer.endObject()
    }

    suspend fun buildSnapshot(metadata: JSONObject): JSONObject {
        ensureLegacyImported()
        val pending = JSONArray()
        val rejected = JSONArray()
        var pendingOffset = 0
        while (true) {
            val page = db.pendingBatches().pageAll(500, pendingOffset)
            if (page.isEmpty()) break
            page.forEach { row ->
                val payload = runCatching { JSONObject(row.payloadJson) }.getOrNull()
                if (payload == null) {
                    rejected.put(JSONObject().put("batchId", row.batchId).put("payloadRaw", row.payloadJson)
                        .put("quarantineReason", "BACKUP_FOUND_MALFORMED_PENDING_PAYLOAD")
                        .put("attempts", row.attempts).put("lastError", row.lastError)
                        .put("createdAt", row.createdAt).put("archivedAt", now()))
                } else {
                    pending.put(JSONObject().put("batchId", row.batchId).put("payload", payload)
                        .put("productCount", row.productCount).put("createdAt", row.createdAt)
                        .put("attempts", row.attempts).put("lastError", row.lastError))
                }
            }
            pendingOffset += page.size
        }
        var rejectedOffset = 0
        while (true) {
            val page = db.rejectedBatches().page(500, rejectedOffset)
            if (page.isEmpty()) break
            page.forEach { rejected.put(JSONObject(it.recordJson)) }
            rejectedOffset += page.size
        }
        val products = JSONArray()
        var productOffset = 0
        while (true) {
            val page = db.products().pageAll(500, productOffset)
            if (page.isEmpty()) break
            page.forEach { products.put(productToJson(it)) }
            productOffset += page.size
        }
        val history = JSONArray()
        var historyOffset = 0
        while (true) {
            val page = db.priceHistory().pageAll(500, historyOffset)
            if (page.isEmpty()) break
            page.forEach { row ->
                history.put(JSONObject().put("storeId", row.storeId).put("listingId", row.listingId)
                    .put("listingKey", row.listingKey).put("priceMinor", row.priceMinor)
                    .put("referencePriceMinor", row.referencePriceMinor).put("currency", row.currency)
                    .put("discountPercent", row.discountPercent).put("observedAt", row.observedAt)
                    .put("source", row.source))
            }
            historyOffset += page.size
        }
        val cache = JSONArray()
        var cacheOffset = 0
        while (true) {
            val page = db.personalCache().pageAll(500, cacheOffset)
            if (page.isEmpty()) break
            page.forEach { row ->
                cache.put(JSONObject().put("storeId", row.storeId).put("mode", row.mode)
                    .put("listingKey", row.listingKey).put("listingId", row.listingId)
                    .put("rawJson", row.rawJson).put("updatedAt", row.updatedAt))
            }
            cacheOffset += page.size
        }
        return JSONObject(metadata.toString()).put("schemaVersion", 2)
            .put("pendingScanBatches", pending).put("rejectedScanBatches", rejected)
            .put("localProducts", products).put("localPriceHistory", history)
            .put("personalProductCache", cache)
    }

    suspend fun restoreSnapshot(snapshot: JSONObject) {
        ensureLegacyImported()
        val pending = snapshot.optJSONArray("pendingScanBatches") ?: JSONArray()
        val rejected = snapshot.optJSONArray("rejectedScanBatches") ?: JSONArray()
        val products = snapshot.optJSONArray("localProducts") ?: JSONArray()
        val history = snapshot.optJSONArray("localPriceHistory") ?: JSONArray()
        val cache = snapshot.optJSONArray("personalProductCache") ?: JSONArray()
        db.withTransaction {
            if (snapshot.optInt("schemaVersion") >= 2) {
                db.pendingBatches().clearAll()
                db.rejectedBatches().clearAll()
                db.products().clearAll()
                db.priceHistory().clearAll()
                db.personalCache().clearAll()
            } else {
                db.pendingBatches().clearAll()
                db.rejectedBatches().clearAll()
            }
            for (i in 0 until pending.length()) {
                val row = pending.optJSONObject(i) ?: continue
                val payload = row.optJSONObject("payload") ?: continue
                val id = row.optString("batchId")
                if (id.isBlank()) continue
                val items = payload.optJSONArray("items") ?: payload.optJSONArray("products") ?: JSONArray()
                require(items.length() in 1..MAX_PRODUCTS_PER_BATCH) { "LOCAL_BACKUP_BATCH_INVALID" }
                require(payload.toString().toByteArray(Charsets.UTF_8).size <= MAX_BATCH_BYTES) { "LOCAL_BACKUP_BATCH_TOO_LARGE" }
                db.pendingBatches().insert(PendingScanBatchEntity(
                    id, payload.toString(), items.length(), row.optLong("createdAt", now()),
                    row.optInt("attempts"), row.optString("lastError")
                ))
                indexPayload(payload, "pending")
            }
            for (i in 0 until rejected.length()) {
                val row = rejected.optJSONObject(i) ?: continue
                val id = row.optString("batchId")
                if (id.isNotBlank()) db.rejectedBatches().insert(RejectedScanBatchEntity(id, row.toString(), row.optLong("archivedAt", now())))
            }
            val importedProducts = mutableListOf<LocalProductEntity>()
            for (i in 0 until products.length()) {
                val row = products.optJSONObject(i) ?: continue
                importedProducts += productFromJson(row)
            }
            if (importedProducts.isNotEmpty()) db.products().upsertAll(importedProducts)
            val importedHistory = mutableListOf<LocalPriceHistoryEntity>()
            for (i in 0 until history.length()) {
                val row = history.optJSONObject(i) ?: continue
                importedHistory += LocalPriceHistoryEntity(
                    storeId = row.optString("storeId"), listingId = row.optString("listingId"),
                    listingKey = row.optString("listingKey").ifBlank { localListingKey(row.optString("storeId"), row) },
                    priceMinor = row.optLong("priceMinor"), referencePriceMinor = row.optLong("referencePriceMinor"),
                    currency = row.optString("currency", "TRY"), discountPercent = row.optDouble("discountPercent", 0.0),
                    observedAt = row.optLong("observedAt", now()), source = row.optString("source", "backup")
                )
            }
            if (importedHistory.isNotEmpty()) db.priceHistory().insertAll(importedHistory)
            val importedCache = mutableListOf<PersonalProductCacheEntity>()
            for (i in 0 until cache.length()) {
                val row = cache.optJSONObject(i) ?: continue
                if (row.optString("mode") !in CACHE_MODES) continue
                importedCache += PersonalProductCacheEntity(
                    row.optString("storeId"), row.optString("mode"),
                    row.optString("listingKey").ifBlank { "legacy=" + row.optString("storeId") + "&cacheId=" + row.optString("listingId") },
                    row.optString("listingId"), row.optString("rawJson"), row.optLong("updatedAt", now())
                )
            }
            if (importedCache.isNotEmpty()) db.personalCache().upsertAll(importedCache)
        }
    }

    private suspend fun indexPayload(
        payload: JSONObject,
        state: String,
        newlyDiscovered: MutableList<JSONObject>? = null
    ) {
        val storeId = payload.optString("storeId", "trendyol")
        val items = payload.optJSONArray("items") ?: payload.optJSONArray("products") ?: JSONArray()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            upsertProduct(storeId, item, state, "")?.let { newlyDiscovered?.add(it) }
        }
    }

    private suspend fun upsertProduct(storeId: String, item: JSONObject, state: String, rejectionReason: String): JSONObject? {
        val listingId = item.optString("listingId").ifBlank { item.optString("listingKey") }
        if (listingId.isBlank()) return null
        val observedAt = parseTimestampValue(item.opt("observedAt")).takeIf { it > 0L } ?: now()
        val currentPrice = item.optLong("currentPriceMinor", item.optLong("latestPriceMinor", 0L))
        val referencePrice = item.optLong("referencePriceMinor", item.optLong("originalPriceMinor", 0L))
        val listingKey = localListingKey(storeId, item)
        val previous = db.products().get(storeId, listingKey)
        val sourceFirstSeen = parseTimestampValue(item.opt("firstDiscoveredAt"))
            .takeIf { it > 0L } ?: parseTimestampValue(item.opt("discoveredAt")).takeIf { it > 0L } ?: observedAt
        val sourceLastSeen = parseTimestampValue(item.opt("lastSeenAt")).takeIf { it > 0L } ?: observedAt
        val firstSeen = previous?.firstDiscoveredAt ?: sourceFirstSeen
        val lastSeen = maxOf(previous?.lastSeenAt ?: 0L, sourceLastSeen, observedAt)
        val merged = if (previous == null) JSONObject(item.toString()) else JSONObject(previous.rawJson).apply {
            val keys = item.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                put(key, item.opt(key))
            }
        }
        val row = LocalProductEntity(
            storeId = storeId, listingId = listingId,
            title = item.optString("title").ifBlank { previous?.title.orEmpty() },
            productUrl = item.optString("productUrl").ifBlank { item.optString("url", previous?.productUrl.orEmpty()) },
            imageUrl = item.optString("imageUrl").ifBlank {
                item.optString("image_url").ifBlank {
                    item.optJSONArray("imageUrls")?.optString(0)?.takeIf { it.isNotBlank() }
                        ?: item.optJSONArray("images")?.optString(0)?.takeIf { it.isNotBlank() }
                        ?: previous?.imageUrl.orEmpty()
                }
            },
            currentPriceMinor = if (currentPrice > 0L) currentPrice else previous?.currentPriceMinor ?: 0L,
            referencePriceMinor = if (referencePrice > 0L) referencePrice else previous?.referencePriceMinor ?: 0L,
            currency = item.optString("currency").ifBlank { previous?.currency ?: "TRY" },
            firstDiscoveredAt = firstSeen, lastSeenAt = lastSeen, lastUpdatedAt = now(),
            syncState = if (state == "pending" && previous?.syncState == "synced") "synced" else state,
            rejectionReason = rejectionReason,
            listingKey = listingKey,
            rawJson = merged.toString()
        )
        db.products().upsert(row)
        if (currentPrice > 0L && (previous == null || previous.currentPriceMinor != currentPrice ||
                previous.referencePriceMinor != referencePrice)) {
            db.priceHistory().insert(
                LocalPriceHistoryEntity(
                    storeId = storeId, listingId = listingId, listingKey = listingKey, priceMinor = currentPrice,
                    referencePriceMinor = referencePrice, currency = row.currency,
                    discountPercent = item.optDouble("calculatedDiscountPercent", item.optDouble("advertisedDiscountPercent", 0.0)),
                    observedAt = observedAt, source = "visible_scan"
                )
            )
        }
        return if (previous == null && state == "pending") {
            val oldPriceMinor = when {
                row.referencePriceMinor > row.currentPriceMinor -> row.referencePriceMinor
                else -> 0L
            }
            val advertisedDiscount = item.optDouble("advertisedDiscountPercent", -1.0)
            val calculatedDiscount = item.optDouble("calculatedDiscountPercent", -1.0)
            val derivedDiscount = if (oldPriceMinor > row.currentPriceMinor && oldPriceMinor > 0L) {
                (oldPriceMinor - row.currentPriceMinor).toDouble() * 100.0 / oldPriceMinor
            } else -1.0
            val visibleDiscount = when {
                calculatedDiscount in 1.0..100.0 -> calculatedDiscount
                advertisedDiscount in 1.0..100.0 -> advertisedDiscount
                derivedDiscount in 1.0..100.0 -> derivedDiscount
                else -> -1.0
            }
            JSONObject().put("listingKey", listingKey).put("listingId", row.listingId)
                .put("title", row.title).put("currentPriceMinor", row.currentPriceMinor)
                .put("previousPriceMinor", oldPriceMinor).put("referencePriceMinor", row.referencePriceMinor)
                .put("currency", row.currency).put("imageUrl", row.imageUrl).put("url", row.productUrl)
                .put("imageUrls", item.optJSONArray("imageUrls") ?: item.optJSONArray("images") ?: JSONArray())
                .put("advertisedDiscountPercent", advertisedDiscount)
                .put("calculatedDiscountPercent", calculatedDiscount)
                .put("discountPercent", visibleDiscount)
                .put("firstSeenAt", Instant.ofEpochMilli(row.firstDiscoveredAt).toString())
        } else null
    }

    private fun productToJson(row: LocalProductEntity): JSONObject = JSONObject()
        .put("storeId", row.storeId).put("listingId", row.listingId).put("title", row.title)
        .put("productUrl", row.productUrl).put("imageUrl", row.imageUrl)
        .put("currentPriceMinor", row.currentPriceMinor).put("referencePriceMinor", row.referencePriceMinor)
        .put("currency", row.currency).put("firstDiscoveredAt", row.firstDiscoveredAt)
        .put("lastSeenAt", row.lastSeenAt).put("lastUpdatedAt", row.lastUpdatedAt)
        .put("syncState", row.syncState).put("rejectionReason", row.rejectionReason)
        .put("listingKey", row.listingKey).put("rawJson", row.rawJson)

    private fun productFromJson(row: JSONObject): LocalProductEntity = LocalProductEntity(
        storeId = row.optString("storeId"), listingId = row.optString("listingId"),
        title = row.optString("title"), productUrl = row.optString("productUrl"), imageUrl = row.optString("imageUrl"),
        currentPriceMinor = row.optLong("currentPriceMinor"), referencePriceMinor = row.optLong("referencePriceMinor"),
        currency = row.optString("currency", "TRY"), firstDiscoveredAt = row.optLong("firstDiscoveredAt", now()),
        lastSeenAt = row.optLong("lastSeenAt", now()), lastUpdatedAt = row.optLong("lastUpdatedAt", now()),
        syncState = row.optString("syncState", "synced"), rejectionReason = row.optString("rejectionReason"),
        listingKey = row.optString("listingKey").ifBlank { localListingKey(row.optString("storeId"), row) },
        rawJson = row.optString("rawJson").ifBlank { "{}" }
    )

    private fun parseTimestampValue(rawValue: Any?): Long {
        if (rawValue == null || rawValue == JSONObject.NULL) return 0L
        if (rawValue is Number) return rawValue.toLong().takeIf { it > 0L } ?: 0L
        val raw = rawValue.toString().trim()
        if (raw.isBlank()) return 0L
        raw.toLongOrNull()?.let { return it.takeIf { value -> value > 0L } ?: 0L }
        return runCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }
            .getOrElse { runCatching { Instant.parse(raw).toEpochMilli() }.getOrDefault(0L) }
    }

    private fun parseArray(raw: String?): JSONArray? = try { JSONArray(raw ?: "[]") } catch (_: Exception) { null }

    private fun localListingKey(storeId: String, item: JSONObject): String {
        item.optString("listingKey").takeIf { it.isNotBlank() }?.let { return it }
        val listingId = item.optString("listingId")
        val parts = listOf(storeId, listingId, item.optString("sellerKey"), item.optString("variantKey"),
            item.optString("condition").ifBlank { item.optString("conditionKey") },
            item.optString("currency"), item.optString("priceBasis"))
        if (parts.all { it.isNotBlank() }) {
            val names = listOf("storeId", "listingId", "sellerKey", "variantKey", "condition", "currency", "priceBasis")
            return names.zip(parts).joinToString("&") { pair -> pair.first + "=" + encodeComponent(pair.second) }
        }
        // Older records may lack offer identity. Keep them in a separate namespace, never merging sellers.
        return "legacy=" + encodeComponent(storeId) + "&listingId=" + encodeComponent(listingId)
    }

    private fun encodeComponent(value: String): String = java.net.URLEncoder.encode(value, "UTF-8")
        .replace("+", "%20").replace("%21", "!").replace("%27", "'").replace("%28", "(")
        .replace("%29", ")").replace("%2A", "*").replace("%7E", "~")
    private fun now() = System.currentTimeMillis()

    companion object {
        private val GLOBAL_MIGRATION_MUTEX = Mutex()
        @Volatile private var isLegacyImported = false
        
private fun writeBackupJsonValue(writer: JsonWriter, value: Any?) {
    when (value) {
        null, JSONObject.NULL -> writer.nullValue()
        is JSONObject -> {
            writer.beginObject()
            val keys = value.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                writer.name(key)
                writeBackupJsonValue(writer, value.opt(key))
            }
            writer.endObject()
        }
        is JSONArray -> {
            writer.beginArray()
            for (index in 0 until value.length()) writeBackupJsonValue(writer, value.opt(index))
            writer.endArray()
        }
        is String -> writer.value(value)
        is Boolean -> writer.value(value)
        is Number -> writer.value(value)
        else -> writer.value(value.toString())
    }
}

private const val LEGACY_PREFS = "trend2_local_first_v1"
        private const val PERSONAL_CACHE_PREFS = "trend2_personal_products_cache_v1"
        private const val LEGACY_MIGRATION = "legacy_shared_preferences_to_room_v1"
        private const val MAX_BATCH_BYTES = 64 * 1024
        private const val MAX_PRODUCTS_PER_BATCH = 20
        private val CACHE_MODES = setOf("active", "favorites", "archived", "new", "all")
    }
}
