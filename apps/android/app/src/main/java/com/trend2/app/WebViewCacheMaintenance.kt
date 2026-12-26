package com.trend2.app

import android.content.Context
import android.util.Log
import android.webkit.WebView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal object WebViewCacheMaintenancePolicy {
    const val CLEANUP_THRESHOLD_BYTES = 128L * 1024L * 1024L
    const val CLEANUP_COOLDOWN_MS = 12L * 60L * 60L * 1000L

    fun shouldClear(cacheBytes: Long, lastCleanupAt: Long, nowMs: Long): Boolean {
        if (cacheBytes < CLEANUP_THRESHOLD_BYTES) return false
        if (lastCleanupAt <= 0L) return true
        return nowMs >= lastCleanupAt && nowMs - lastCleanupAt >= CLEANUP_COOLDOWN_MS
    }
}

/** Measures and trims only Chromium HTTP/code/GPU caches, never cookies or web storage. */
internal object WebViewCacheMaintenance {
    private const val PREFS = "trend2_webview_cache_maintenance"
    private const val KEY_LAST_CLEANUP_AT = "last_cleanup_at"
    private const val KEY_LAST_BYTES_BEFORE = "last_bytes_before"
    private const val KEY_LAST_BYTES_AFTER = "last_bytes_after"
    private const val LOG_TAG = "Trend2Cache"

    private val cacheDirectoryNames = setOf("Cache", "Code Cache", "GPUCache", "GrShaderCache")

    private fun directoryBytes(directory: File): Long {
        if (!directory.exists()) return 0L
        if (directory.isFile) return directory.length()
        return directory.listFiles()?.sumOf(::directoryBytes) ?: 0L
    }

    fun webViewDiskCacheBytes(context: Context): Long {
        val root = File(context.applicationInfo.dataDir, "app_webview")
        if (!root.exists()) return 0L
        var total = 0L
        val pending = ArrayDeque<File>()
        pending.add(root)
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            val children = current.listFiles() ?: continue
            children.forEach { child ->
                if (child.isDirectory && child.name in cacheDirectoryNames) {
                    total += directoryBytes(child)
                } else if (child.isDirectory) {
                    pending.add(child)
                }
            }
        }
        return total
    }

    fun appCacheBytes(context: Context): Long = directoryBytes(context.cacheDir)

    fun lastCleanupAt(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_LAST_CLEANUP_AT, 0L)

    /** Runs only above the threshold, outside active scans, and at most once per 12 hours. */
    fun maybeClear(context: Context) {
        val app = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val before = webViewDiskCacheBytes(app)
            val now = System.currentTimeMillis()
            if (!WebViewCacheMaintenancePolicy.shouldClear(before, lastCleanupAt(app), now)) return@launch
            if (!BackgroundSearchScheduler.acquireCacheMaintenanceLease(app)) return@launch
            try {
                withContext(Dispatchers.Main.immediate) {
                    val cacheView = WebView(app)
                    try {
                        cacheView.clearCache(true)
                    } finally {
                        cacheView.destroy()
                    }
                }
                val after = webViewDiskCacheBytes(app)
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putLong(KEY_LAST_CLEANUP_AT, System.currentTimeMillis())
                    .putLong(KEY_LAST_BYTES_BEFORE, before)
                    .putLong(KEY_LAST_BYTES_AFTER, after)
                    .commit()
                Log.i(LOG_TAG, "WebView cache maintenance: before=$before after=$after")
            } catch (error: Exception) {
                Log.w(LOG_TAG, "WebView cache maintenance failed", error)
            } finally {
                BackgroundSearchScheduler.releaseCacheMaintenanceLease(app)
            }
        }
    }

    fun lastCleanupSummary(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val before = prefs.getLong(KEY_LAST_BYTES_BEFORE, 0L)
        val after = prefs.getLong(KEY_LAST_BYTES_AFTER, 0L)
        return "lastAt=" + prefs.getLong(KEY_LAST_CLEANUP_AT, 0L) +
            "; beforeBytes=$before; afterBytes=$after"
    }
}
