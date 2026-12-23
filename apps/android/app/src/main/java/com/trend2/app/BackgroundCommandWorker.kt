package com.trend2.app

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Pulls durable background commands from Cloudflare while MainActivity is closed. */
internal class BackgroundCommandWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val base = applicationContext.getSharedPreferences("trend2_server", Context.MODE_PRIVATE)
            .getString("base", "").orEmpty()
        val token = DeviceTokenVault(applicationContext).load()
        if (base.isBlank() || token.isNullOrBlank()) return@withContext Result.success()

        try {
            var processed = 0
            while (!isStopped && processed < MAX_COMMANDS_PER_RUN) {
                val response = apiRequest(
                    base,
                    "/api/v1/device/background/commands",
                    "GET",
                    token
                )
                val command = response.optJSONObject("command") ?: break
                processCommand(base, token, command)
                processed += 1
            }
            reportStatus(base, token)
            BackgroundSearchScheduler.updateState(
                applicationContext,
                BackgroundSearchScheduler.lastState(applicationContext),
                applicationContext.getSharedPreferences(
                    BackgroundSearchScheduler.PREFS, Context.MODE_PRIVATE
                ).getString(BackgroundSearchScheduler.KEY_LAST_ERROR, null)
            )
            Result.success()
        } catch (error: Exception) {
            val message = error.message ?: error.javaClass.simpleName
            if (message.contains("401") || message.contains("403") ||
                message.contains("UNAUTHORIZED") || message.contains("DEVICE_NOT_PAIRED")) {
                Result.success()
            } else {
                Result.retry()
            }
        }
    }

    companion object {
        private const val MAX_COMMANDS_PER_RUN = 10
    }

    private suspend fun reportStatus(base: String, token: String) {
        val prefs = applicationContext.getSharedPreferences(
            BackgroundSearchScheduler.PREFS, Context.MODE_PRIVATE
        )
        runCatching {
            apiRequest(
                base,
                "/api/v1/device/background/status",
                "POST",
                token,
                JSONObject()
                    .put("enabled", BackgroundSearchScheduler.isEnabled(applicationContext))
                    .put("intervalMinutes", BackgroundSearchScheduler.intervalMinutes(applicationContext))
                    .put("state", BackgroundSearchScheduler.lastState(applicationContext))
                    .put("lastError", prefs.getString(BackgroundSearchScheduler.KEY_LAST_ERROR, null) ?: JSONObject.NULL)
            )
        }
    }

    private suspend fun processCommand(base: String, token: String, command: JSONObject) {
        val commandId = command.optString("command_id")
        val action = command.optString("action")
        var resultStatus = "completed"
        var detail = "تم تنفيذ الأمر."
        val prefs = applicationContext.getSharedPreferences(
            BackgroundSearchScheduler.PREFS, Context.MODE_PRIVATE
        )

        when (action) {
            "set_interval" -> {
                val minutes = command.optInt("interval_minutes", -1)
                if (!BackgroundSearchScheduler.saveInterval(applicationContext, minutes)) {
                    resultStatus = "rejected"
                    detail = "الفاصل غير صالح؛ القيم المسموحة 15 أو 30 أو 60 دقيقة."
                } else {
                    detail = "تم حفظ الفاصل: $minutes دقيقة."
                }
            }
            "disable" -> {
                prefs.edit().putBoolean(BackgroundSearchScheduler.KEY_ENABLED, false).commit()
                BackgroundSearchScheduler.updateSearchSchedule(applicationContext)
                BackgroundSearchScheduler.updateState(
                    applicationContext,
                    BackgroundSearchScheduler.STATE_DISABLED,
                    null
                )
                detail = "تم إيقاف البحث الخلفي على الهاتف."
            }
            "enable", "run_now" -> {
                if (!BackgroundSearchScheduler.hasApprovedSource(applicationContext)) {
                    prefs.edit().putBoolean(BackgroundSearchScheduler.KEY_ENABLED, false).commit()
                    BackgroundSearchScheduler.updateState(
                        applicationContext,
                        BackgroundSearchScheduler.STATE_WAITING_FOR_SOURCE,
                        "BACKGROUND_SOURCE_NOT_CONFIGURED"
                    )
                    resultStatus = "rejected"
                    detail = "لم يبدأ البحث: لا يوجد مصدر خلفي معتمد ومهيأ في هذا الإصدار. بقي الفحص المرئي اليدوي كما هو."
                } else if (action == "enable") {
                    if (BackgroundSearchScheduler.setEnabled(applicationContext, true)) {
                        detail = "تم تفعيل البحث الخلفي."
                    } else {
                        resultStatus = "rejected"
                        detail = "تعذر تفعيل البحث الخلفي."
                    }
                } else {
                    val request = androidx.work.OneTimeWorkRequestBuilder<BackgroundSearchWorker>().build()
                    androidx.work.WorkManager.getInstance(applicationContext).enqueueUniqueWork(
                        BackgroundSearchScheduler.SEARCH_WORK_NAME + "-now",
                        androidx.work.ExistingWorkPolicy.KEEP,
                        request
                    )
                    detail = "تمت جدولة فحص خلفي فوري."
                }
            }
            else -> {
                resultStatus = "rejected"
                detail = "نوع أمر خلفي غير معروف."
            }
        }

        runCatching {
            apiRequest(
                base,
                "/api/v1/device/background/commands/$commandId/ack",
                "POST",
                token,
                JSONObject()
                    .put("status", resultStatus)
                    .put("details", JSONObject().put("message", detail))
            )
        }.getOrElse { throw it }

        runCatching {
            apiRequest(
                base,
                "/api/v1/device/background/status",
                "POST",
                token,
                JSONObject()
                    .put("enabled", BackgroundSearchScheduler.isEnabled(applicationContext))
                    .put("intervalMinutes", BackgroundSearchScheduler.intervalMinutes(applicationContext))
                    .put("state", BackgroundSearchScheduler.lastState(applicationContext))
                    .put(
                        "lastError",
                        prefs.getString(BackgroundSearchScheduler.KEY_LAST_ERROR, null) ?: JSONObject.NULL
                    )
            )
        }
    }
}
