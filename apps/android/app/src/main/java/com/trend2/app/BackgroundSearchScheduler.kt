package com.trend2.app

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Scheduling and durable local preferences for phone-owned background search.
 *
 * The current Trendyol source is a visible WebView runner and is not a background data source.
 * Keep the search switch blocked until a permitted non-WebView source adapter is implemented.
 * Telegram command polling is independent and remains available while the Activity is closed.
 */
internal object BackgroundSearchScheduler {
    const val PREFS = "trend2_background_search"
    const val KEY_ENABLED = "enabled"
    const val KEY_INTERVAL_MINUTES = "interval_minutes"
    const val KEY_STATE = "state"
    const val KEY_LAST_RUN_AT = "last_run_at"
    const val KEY_LAST_ERROR = "last_error"
    const val KEY_LAST_COMMAND_AT = "last_command_at"

    const val STATE_DISABLED = "disabled"
    const val STATE_WAITING_FOR_SOURCE = "waiting_for_approved_source"
    const val STATE_SCHEDULED = "scheduled"
    const val STATE_RUNNING = "running"
    const val STATE_COMPLETED = "completed"
    const val STATE_FAILED = "failed"

    const val SEARCH_WORK_NAME = "trend2-phone-background-search"
    const val COMMAND_WORK_NAME = "trend2-phone-background-command-poll"

    val supportedIntervals = listOf(15, 30, 60)

    fun isSupportedInterval(minutes: Int): Boolean = minutes in supportedIntervals

    /** No approved headless Trendyol source adapter is currently registered in this build. */
    fun hasApprovedSource(context: Context): Boolean = false

    fun intervalMinutes(context: Context): Int {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_INTERVAL_MINUTES, 30)
        return stored.takeIf(::isSupportedInterval) ?: 30
    }

    fun saveInterval(context: Context, minutes: Int): Boolean {
        if (!isSupportedInterval(minutes)) return false
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_INTERVAL_MINUTES, minutes)
            .commit()
        if (saved) updateSearchSchedule(context)
        return saved
    }

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean): Boolean {
        if (enabled && !hasApprovedSource(context)) {
            updateState(context, STATE_WAITING_FOR_SOURCE, "BACKGROUND_SOURCE_NOT_CONFIGURED")
            return false
        }
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .commit()
        if (!saved) return false
        updateSearchSchedule(context)
        updateState(context, if (enabled) STATE_SCHEDULED else STATE_DISABLED, null)
        return true
    }

    fun updateState(context: Context, state: String, error: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_STATE, state)
            .putString(KEY_LAST_ERROR, error)
            .apply()
    }

    fun lastState(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_STATE, STATE_WAITING_FOR_SOURCE) ?: STATE_WAITING_FOR_SOURCE

    fun updateSearchSchedule(context: Context) {
        val manager = WorkManager.getInstance(context.applicationContext)
        if (!isEnabled(context) || !hasApprovedSource(context)) {
            manager.cancelUniqueWork(SEARCH_WORK_NAME)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<BackgroundSearchWorker>(
            intervalMinutes(context).toLong(), TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        manager.enqueueUniquePeriodicWork(
            SEARCH_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    /**
     * Cloudflare stores Telegram background commands until the paired phone claims them.
     * Poll every 15 minutes while the app process is not open; the Activity's existing
     * foreground command poll remains untouched and can respond faster while visible.
     */
    fun ensureCommandPolling(context: Context) {
        val manager = WorkManager.getInstance(context.applicationContext)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val periodic = PeriodicWorkRequestBuilder<BackgroundCommandWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        manager.enqueueUniquePeriodicWork(
            COMMAND_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            periodic
        )
        val immediate = OneTimeWorkRequestBuilder<BackgroundCommandWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        manager.enqueueUniqueWork(
            "$COMMAND_WORK_NAME-now",
            ExistingWorkPolicy.KEEP,
            immediate
        )
    }
}
