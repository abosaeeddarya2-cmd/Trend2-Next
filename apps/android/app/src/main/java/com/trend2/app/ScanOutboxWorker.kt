package com.trend2.app

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Delivers the durable Room outbox. It never opens a retailer page or runs the WebView scanner. */
internal fun isPermanentOutboxError(message: String): Boolean {
    val permanentMarkers = listOf(
        "HTTP_400:", "HTTP_413:", "HTTP_422:", "INVALID_BATCH",
        "BATCH_ID_INVALID", "PRODUCT_DETAIL_PAGE_", "STORE_UNSUPPORTED",
        "LOCAL_OUTBOX_PAYLOAD_INVALID"
    )
    return permanentMarkers.any { marker -> message.contains(marker, ignoreCase = true) }
}

internal class ScanOutboxWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences("trend2_server", Context.MODE_PRIVATE)
        val base = prefs.getString("base", "").orEmpty()
        val token = DeviceTokenVault(applicationContext).load()
        if (base.isBlank() || token.isNullOrBlank()) return Result.success()

        val local = LocalFirstStore(applicationContext)
        val startedAt = System.currentTimeMillis()
        return try {
            while (!isStopped) {
                val row = local.pendingBatches(1).firstOrNull() ?: return Result.success()
                val batchId = row.optString("batchId")
                val payload = row.optJSONObject("payload")
                if (row.optBoolean("payloadMalformed", false) || payload == null) {
                    local.quarantineBatch(batchId, "LOCAL_OUTBOX_PAYLOAD_INVALID")
                    continue
                }
                try {
                    val response = withContext(Dispatchers.IO) {
                        apiRequest(base, "/api/v1/scans/trendyol/batches", "POST", token, payload)
                    }
                    val rejected = response.optJSONArray("rejected")?.length() ?: 0
                    // duplicateBatch means the server already processed the idempotent batch.
                    if (rejected > 0) local.markBatchRejected(batchId, response)
                    else local.markBatchSynced(batchId)
                } catch (error: Exception) {
                    val message = error.message ?: error.javaClass.simpleName
                    local.recordBatchFailure(batchId, message)
                    if (message.contains("401") || message.contains("403") ||
                        message.contains("UNAUTHORIZED") || message.contains("DEVICE_NOT_PAIRED")) {
                        return Result.success()
                    }
                    if (isPermanentOutboxError(message)) {
                        local.quarantineBatch(batchId, message)
                        continue
                    }
                    return Result.retry()
                }
                // WorkManager restarts the drain from the next persisted row after its runtime window.
                if (System.currentTimeMillis() - startedAt > MAX_RUNTIME_MS) return Result.retry()
            }
            Result.retry()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val MAX_RUNTIME_MS = 8 * 60 * 1000L
    }
}
