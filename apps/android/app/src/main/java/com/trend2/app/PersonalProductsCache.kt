package com.trend2.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Small bounded offline cache; D1 remains canonical for confirmed observations and user state. */
internal object PersonalProductsCache {
    private const val PREFS = "trend2_personal_products_cache_v1"
    private const val MAX_ROWS = 200

    fun save(context: Context, storeId: String, mode: String, rows: List<JSONObject>) {
        require(storeId.matches(Regex("[a-z][a-z0-9_]{2,39}")))
        val safeMode = mode.takeIf { it in setOf("active", "favorites", "archived") } ?: "active"
        val array = JSONArray()
        rows.take(MAX_ROWS).forEach { array.put(JSONObject(it.toString())) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("$storeId:$safeMode", array.toString()).apply()
    }

    fun load(context: Context, storeId: String, mode: String): List<JSONObject> {
        require(storeId.matches(Regex("[a-z][a-z0-9_]{2,39}")))
        val safeMode = mode.takeIf { it in setOf("active", "favorites", "archived") } ?: "active"
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("$storeId:$safeMode", "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(raw)
            (0 until minOf(array.length(), MAX_ROWS)).mapNotNull { array.optJSONObject(it)?.let { row -> JSONObject(row.toString()) } }
        }.getOrDefault(emptyList())
    }
}

internal fun savePersonalProductsCache(context: Context, storeId: String, mode: String, products: List<JSONObject>) =
    PersonalProductsCache.save(context, storeId, mode, products)

internal fun loadPersonalProductsCache(context: Context, storeId: String, mode: String): List<JSONObject> =
    PersonalProductsCache.load(context, storeId, mode)