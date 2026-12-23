package com.trend2.app

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Phone-owned periodic search entry point.
 *
 * This worker deliberately does not create a hidden WebView or scrape retailer pages.
 * A permitted, non-WebView BackgroundProductSource must be registered before this worker
 * can execute product acquisition. Until then it records a clear blocked state and exits
 * without fabricating discoveries or affecting the existing visible scanner.
 */
internal class BackgroundSearchWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (!BackgroundSearchScheduler.isEnabled(applicationContext)) {
            BackgroundSearchScheduler.updateState(
                applicationContext,
                BackgroundSearchScheduler.STATE_DISABLED,
                null
            )
            return@withContext Result.success()
        }

        if (!BackgroundSearchScheduler.hasApprovedSource(applicationContext)) {
            val error = "BACKGROUND_SOURCE_NOT_CONFIGURED"
            applicationContext.getSharedPreferences(BackgroundSearchScheduler.PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(BackgroundSearchScheduler.KEY_ENABLED, false).commit()
            BackgroundSearchScheduler.updateState(
                applicationContext,
                BackgroundSearchScheduler.STATE_WAITING_FOR_SOURCE,
                error
            )
            reportStatus(error)
            return@withContext Result.success()
        }

        // A source adapter is intentionally not wired into this release.
        // Do not claim a scan was performed until an approved adapter returns real observations.
        val error = "BACKGROUND_SOURCE_ADAPTER_MISSING"
        BackgroundSearchScheduler.updateState(
            applicationContext,
            BackgroundSearchScheduler.STATE_WAITING_FOR_SOURCE,
            error
        )
        reportStatus(error)
        Result.success()
    }

    private suspend fun reportStatus(error: String) {
        val base = applicationContext.getSharedPreferences("trend2_server", Context.MODE_PRIVATE)
            .getString("base", "").orEmpty()
        val token = DeviceTokenVault(applicationContext).load()
        if (base.isBlank() || token.isNullOrBlank()) return
        runCatching {
            apiRequest(
                base,
                "/api/v1/device/background/status",
                "POST",
                token,
                JSONObject()
                    .put("enabled", BackgroundSearchScheduler.isEnabled(applicationContext))
                    .put("intervalMinutes", BackgroundSearchScheduler.intervalMinutes(applicationContext))
                    .put("state", BackgroundSearchScheduler.STATE_WAITING_FOR_SOURCE)
                    .put("lastError", error)
            )
        }
    }
}
