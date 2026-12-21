package com.trend2.app

import android.content.Context
import org.json.JSONObject

/**
 * Persistent personal-product cache backed by Room. Rows are upserted and are not
 * truncated to a fixed total count. Callers load a page to keep the UI memory bounded.
 */
internal object PersonalProductsCache {
    suspend fun save(context: Context, storeId: String, mode: String, rows: List<JSONObject>) {
        require(storeId.matches(Regex("[a-z][a-z0-9_]{2,39}")))
        val safeMode = mode.takeIf { it in setOf("active", "favorites", "archived", "new", "all") } ?: "active"
        RoomLocalDataStore(context.applicationContext).savePersonalCache(storeId, safeMode, rows)
    }

    suspend fun load(context: Context, storeId: String, mode: String, limit: Int = 100, offset: Int = 0): List<JSONObject> {
        require(storeId.matches(Regex("[a-z][a-z0-9_]{2,39}")))
        val safeMode = mode.takeIf { it in setOf("active", "favorites", "archived", "new", "all") } ?: "active"
        return RoomLocalDataStore(context.applicationContext).loadPersonalCache(storeId, safeMode, limit, offset)
    }
}

internal suspend fun savePersonalProductsCache(context: Context, storeId: String, mode: String, products: List<JSONObject>) =
    PersonalProductsCache.save(context, storeId, mode, products)

internal suspend fun loadPersonalProductsCache(context: Context, storeId: String, mode: String, limit: Int = 100, offset: Int = 0): List<JSONObject> =
    PersonalProductsCache.load(context, storeId, mode, limit, offset)
