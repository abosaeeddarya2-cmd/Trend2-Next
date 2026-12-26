package com.trend2.app

import android.content.Context
import android.content.Intent
import org.json.JSONArray

/** In-process/app-private signal emitted only after a newly discovered product is committed to Room. */
internal object Trend2ProductLibraryEvents {
    const val ACTION_PRODUCTS_DISCOVERED = "com.trend2.app.action.PERSONAL_PRODUCTS_DISCOVERED"
    const val EXTRA_ROWS_JSON = "rows_json"

    fun publish(context: Context, rows: JSONArray) {
        if (rows.length() == 0) return
        val intent = Intent(ACTION_PRODUCTS_DISCOVERED)
            .setPackage(context.packageName)
            .putExtra(EXTRA_ROWS_JSON, rows.toString())
        context.sendBroadcast(intent)
    }
}
