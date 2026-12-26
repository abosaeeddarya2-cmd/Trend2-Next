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
import androidx.work.WorkInfo
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * WorkManager scheduling and per-link session coordination for phone-owned Trendyol search.
 * A saved URL is complete only after PAGE_END_CONFIRMED. Partial slices preserve that URL's
 * checkpoint, yield to the next enabled URL, and continue at a paced interval.
 */
internal object BackgroundSearchScheduler {
    const val PREFS = "trend2_background_search"
    const val KEY_ENABLED = "enabled"
    const val KEY_INTERVAL_MINUTES = "interval_minutes"
    const val KEY_STATE = "state"
    const val KEY_LAST_RUN_AT = "last_run_at"
    const val KEY_LAST_STARTED_AT = "last_started_at"
    const val KEY_NEXT_RUN_AT = "next_run_at"
    const val KEY_LAST_ERROR = "last_error"
    const val KEY_LAST_COMMAND_AT = "last_command_at"
    const val KEY_PROGRESS = "last_progress_json"
    const val KEY_LAST_URL = "last_url"
    const val KEY_LAST_RESULT = "last_result_json"
    const val KEY_BACKGROUND_LAST_LINK_ID = "background_last_link_id"
    const val KEY_CYCLE_COMPLETED_LINK_IDS = "cycle_completed_link_ids"
    private const val KEY_LINK_SESSION_PREFIX = "link_session:"
    const val KEY_ACTIVE_LINK_ID = "active_link_id"
    const val KEY_ACTIVE_SESSION_ID = "active_session_id"
    const val KEY_RUN_LEASE_UNTIL = "run_lease_until"
    const val KEY_RUN_LEASE_OWNER_ID = "run_lease_owner_id"
    private const val KEY_CACHE_MAINTENANCE_LEASE_UNTIL = "cache_maintenance_lease_until"
    const val KEY_MANUAL_RUN_LEASE_UNTIL = "manual_run_lease_until"
    const val KEY_MANUAL_STOP_REQUESTED = "manual_stop_requested"
    const val KEY_CHALLENGE_BLOCKED_UNTIL = "challenge_blocked_until"
    const val KEY_LAST_START_TAP_AT = "last_start_tap_at"

    const val STATE_DISABLED = "disabled"
    const val STATE_WAITING_FOR_SOURCE = "waiting_for_approved_source"
    const val STATE_SCHEDULED = "scheduled"
    const val STATE_RUNNING = "running"
    const val STATE_CONTINUING = "continuing"
    const val STATE_MANUAL_RUNNING = "manual_running"
    const val STATE_COMPLETED = "completed"
    const val STATE_FAILED = "failed"

    const val SEARCH_WORK_NAME = "trend2-phone-background-search"
    const val COMMAND_WORK_NAME = "trend2-phone-background-command-poll"

    val supportedIntervals = listOf(15, 30, 60)

    fun isSupportedInterval(minutes: Int): Boolean = minutes in supportedIntervals

    fun hasApprovedSource(context: Context): Boolean = runCatching {
        context.applicationContext.assets.open("scanner/trendyol-runner.js").use { it.read() > 0 }
    }.getOrDefault(false)

    fun intervalMinutes(context: Context): Int {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_INTERVAL_MINUTES, 30)
        return stored.takeIf(::isSupportedInterval) ?: 30
    }

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

    fun saveInterval(context: Context, minutes: Int): Boolean {
        if (!isSupportedInterval(minutes)) return false
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_INTERVAL_MINUTES, minutes).commit()
        if (saved) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putLong(KEY_NEXT_RUN_AT, if (isEnabled(context)) System.currentTimeMillis() + minutes * 60_000L else 0L).apply()
            updateSearchSchedule(context)
        }
        return saved
    }

    fun setEnabled(context: Context, enabled: Boolean): Boolean {
        if (enabled && isChallengeCooldownActive(context)) {
            updateState(context, STATE_FAILED, "SITE_CHALLENGE_COOLDOWN_ACTIVE")
            return false
        }
        if (enabled && !hasApprovedSource(context)) {
            updateState(context, STATE_WAITING_FOR_SOURCE, "BACKGROUND_SOURCE_NOT_CONFIGURED")
            return false
        }
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ENABLED, enabled)
            .putBoolean(KEY_MANUAL_STOP_REQUESTED, !enabled)
            .putLong(KEY_NEXT_RUN_AT, if (enabled) System.currentTimeMillis() + intervalMinutes(context) * 60_000L else 0L)
            .commit()
        if (!saved) return false
        updateSearchSchedule(context)
        updateState(context, if (enabled) STATE_SCHEDULED else STATE_DISABLED, null)
        if (enabled) enqueueNow(context)
        return true
    }

    @Synchronized
    fun startNow(context: Context): Boolean {
        val app = context.applicationContext
        if (!hasApprovedSource(app) || isChallengeCooldownActive(app)) return false
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val lastTap = prefs.getLong(KEY_LAST_START_TAP_AT, 0L)
        if (BackgroundSearchStartPolicy.isDuplicateTap(lastTap, now)) return true
        if (!prefs.edit().putLong(KEY_LAST_START_TAP_AT, now).commit()) return false

        val wasEnabled = isEnabled(app)
        if (!wasEnabled) {
            val enabled = prefs.edit()
                .putBoolean(KEY_ENABLED, true)
                .putBoolean(KEY_MANUAL_STOP_REQUESTED, false)
                .putLong(KEY_NEXT_RUN_AT, now + intervalMinutes(app) * 60_000L)
                .remove(KEY_CHALLENGE_BLOCKED_UNTIL)
                .commit()
            if (!enabled) return false
            updateSearchSchedule(app)
            updateState(app, STATE_SCHEDULED, null)
        }

        val manager = WorkManager.getInstance(app)
        val nowName = "$SEARCH_WORK_NAME-now"
        val continueName = "$SEARCH_WORK_NAME-continue"
        val nowInfos = runCatching {
            manager.getWorkInfosForUniqueWork(nowName).get(4, TimeUnit.SECONDS).orEmpty()
        }.getOrElse { return false }
        val continueInfos = runCatching {
            manager.getWorkInfosForUniqueWork(continueName).get(4, TimeUnit.SECONDS).orEmpty()
        }.getOrElse { return false }
        val periodicInfos = runCatching {
            manager.getWorkInfosForUniqueWork(SEARCH_WORK_NAME).get(4, TimeUnit.SECONDS).orEmpty()
        }.getOrDefault(emptyList())

        val state = lastState(app)
        val runningNow = nowInfos.any { it.state == WorkInfo.State.RUNNING }
        val runningContinuation = continueInfos.any { it.state == WorkInfo.State.RUNNING }
        val runningPeriodic = periodicInfos.any { it.state == WorkInfo.State.RUNNING }
        val anyRunning = runningNow || runningContinuation || runningPeriodic
        val manualLeaseActive = prefs.getLong(KEY_MANUAL_RUN_LEASE_UNTIL, 0L) > now
        if (manualLeaseActive || (wasEnabled && anyRunning && state != STATE_DISABLED && state != STATE_FAILED)) {
            BackgroundSearchStatusNotification.refresh(app, force = true)
            return true
        }

        val queuedNow = nowInfos.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }
        val queuedContinuation = continueInfos.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }
        val staleOrStopped = !wasEnabled || state == STATE_FAILED || state == STATE_DISABLED ||
            (state == STATE_RUNNING && prefs.getLong(KEY_RUN_LEASE_UNTIL, 0L) <= now) ||
            (state == STATE_CONTINUING && !queuedContinuation && !runningContinuation)

        if (!staleOrStopped && (queuedNow || queuedContinuation)) {
            BackgroundSearchStatusNotification.refresh(app, force = true)
            return true
        }

        // A failed WorkManager request can remain ENQUEUED during exponential backoff.
        // KEEP would silently preserve that stale request, making repeated Start taps appear
        // to do nothing. Replace stale queued work; if a cancelled worker is still exiting,
        // append behind that worker so its lease is released before the retry starts.
        if (staleOrStopped) {
            if (!runningNow) manager.cancelUniqueWork(nowName)
            if (!runningContinuation) manager.cancelUniqueWork(continueName)
            if (!anyRunning) prefs.edit().remove(KEY_RUN_LEASE_UNTIL).commit()
            updateState(app, STATE_SCHEDULED, null)
            when {
                runningNow -> enqueueNow(app, ExistingWorkPolicy.APPEND_OR_REPLACE)
                runningContinuation -> enqueueContinuation(app, 2L)
                runningPeriodic -> {
                    manager.cancelUniqueWork(SEARCH_WORK_NAME)
                    updateSearchSchedule(app)
                    enqueueNow(app, ExistingWorkPolicy.REPLACE, initialDelaySeconds = 8L)
                }
                else -> enqueueNow(app, ExistingWorkPolicy.REPLACE)
            }
            return true
        }

        enqueueNow(app, ExistingWorkPolicy.REPLACE)
        return true
    }

    fun stopSearch(context: Context) {
        setEnabled(context, false)
        val app = context.applicationContext
        val manager = WorkManager.getInstance(app)
        manager.cancelUniqueWork("$SEARCH_WORK_NAME-continue")
        manager.cancelUniqueWork("$SEARCH_WORK_NAME-now")
        manager.cancelUniqueWork(SEARCH_WORK_NAME)
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_LAST_START_TAP_AT).apply()
        updateState(app, STATE_DISABLED, null)
    }

    fun updateState(context: Context, state: String, error: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_STATE, state).putString(KEY_LAST_ERROR, error).apply()
        BackgroundSearchStatusNotification.refresh(context, force = true)
    }

    fun lastState(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_STATE, STATE_WAITING_FOR_SOURCE) ?: STATE_WAITING_FOR_SOURCE

    fun isChallengeCooldownActive(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_CHALLENGE_BLOCKED_UNTIL, 0L) > nowMs

    fun recordInterruptedResult(context: Context, url: String, result: org.json.JSONObject) {
        // Preserve partial counters from a challenge-interrupted page without moving
        // the six-hour protection cooldown or marking the saved link complete.
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_LAST_URL, url.take(500))
            .putString(KEY_LAST_RESULT, result.toString().take(20_000))
            .commit()
    }

    fun blockAfterChallenge(context: Context, reason: String, nowMs: Long = System.currentTimeMillis()) {
        val until = nowMs + 6 * 60 * 60_000L
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_CHALLENGE_BLOCKED_UNTIL, until).putLong(KEY_NEXT_RUN_AT, until)
            .putString(KEY_LAST_ERROR, reason.take(300)).putString(KEY_STATE, STATE_FAILED).commit()
        BackgroundSearchStatusNotification.refresh(context, force = true)
    }

    fun recordProgress(context: Context, event: org.json.JSONObject) {
        val progressPrefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val previous = runCatching { org.json.JSONObject(progressPrefs.getString(KEY_PROGRESS, null) ?: "{}") }
            .getOrDefault(org.json.JSONObject())
        val mergedProgress = BackgroundSearchProgressPolicy.merge(previous, event)
        val editor = progressPrefs.edit()
            .putString(KEY_PROGRESS, mergedProgress.toString().take(20_000))
        if (event.optString("type") == "started") {
            val startedAt = event.optLong("startedAt", System.currentTimeMillis())
            editor.putLong(KEY_LAST_STARTED_AT, startedAt)
                .putLong(KEY_NEXT_RUN_AT, startedAt + intervalMinutes(context) * 60_000L)
        }
        event.optString("pageUrl").takeIf { it.isNotBlank() }?.let { editor.putString(KEY_LAST_URL, it.take(500)) }
        // Run-lease renewal belongs exclusively to the worker heartbeat that owns the lease.
        editor.apply()
        BackgroundSearchStatusNotification.refresh(context)
    }

    fun canStartManualScan(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getLong(KEY_RUN_LEASE_UNTIL, 0L) <= nowMs &&
            prefs.getLong(KEY_MANUAL_RUN_LEASE_UNTIL, 0L) <= nowMs
    }

    fun isManualScanLeaseActive(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_MANUAL_RUN_LEASE_UNTIL, 0L) > nowMs

    fun consumeManualStopRequest(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_MANUAL_STOP_REQUESTED, false)) return false
        prefs.edit().putBoolean(KEY_MANUAL_STOP_REQUESTED, false).apply()
        return true
    }

    fun acquireManualScanLease(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        synchronized(this) {
            if (prefs.getLong(KEY_CACHE_MAINTENANCE_LEASE_UNTIL, 0L) > nowMs) return false
            if (prefs.getLong(KEY_RUN_LEASE_UNTIL, 0L) > nowMs) return false
            if (prefs.getLong(KEY_MANUAL_RUN_LEASE_UNTIL, 0L) > nowMs) return false
            return prefs.edit().putLong(KEY_MANUAL_RUN_LEASE_UNTIL, nowMs + 4 * 60_000L)
                .putBoolean(KEY_MANUAL_STOP_REQUESTED, false).commit()
        }
    }

    fun recordManualProgress(context: Context, event: org.json.JSONObject) {
        val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PROGRESS, event.toString().take(20_000))
        if (event.optString("type") == "started") {
            editor.putString(KEY_STATE, STATE_MANUAL_RUNNING)
                .putLong(KEY_LAST_STARTED_AT, event.optLong("startedAt", System.currentTimeMillis()))
        }
        event.optString("pageUrl").takeIf { it.isNotBlank() }?.let { editor.putString(KEY_LAST_URL, it.take(500)) }
        if (lastState(context) == STATE_MANUAL_RUNNING) editor.putLong(KEY_MANUAL_RUN_LEASE_UNTIL, System.currentTimeMillis() + 4 * 60_000L)
        editor.apply()
        BackgroundSearchStatusNotification.refresh(context)
    }

    fun finishManualScan(context: Context, url: String, result: org.json.JSONObject) {
        val now = System.currentTimeMillis()
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getLong(KEY_MANUAL_RUN_LEASE_UNTIL, 0L) <= now && lastState(context) != STATE_MANUAL_RUNNING) return
        val stoppedByUser = prefs.getBoolean(KEY_MANUAL_STOP_REQUESTED, false)
        prefs.edit().remove(KEY_MANUAL_RUN_LEASE_UNTIL).remove(KEY_MANUAL_STOP_REQUESTED)
            .putLong(KEY_LAST_RUN_AT, now)
            .putLong(KEY_NEXT_RUN_AT, if (isEnabled(context)) now + intervalMinutes(context) * 60_000L else 0L)
            .putString(KEY_LAST_URL, url.take(500)).putString(KEY_LAST_RESULT, result.toString().take(20_000))
            .putString(KEY_STATE, if (stoppedByUser) STATE_DISABLED else if (isEnabled(context)) STATE_SCHEDULED else STATE_COMPLETED).apply()
        BackgroundSearchStatusNotification.refresh(context, force = true)
        if (isEnabled(context)) enqueueNow(context)
    }

    fun releaseManualScanLease(context: Context) {
        if (context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getLong(KEY_MANUAL_RUN_LEASE_UNTIL, 0L) <= System.currentTimeMillis() &&
            lastState(context) != STATE_MANUAL_RUNNING) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_MANUAL_RUN_LEASE_UNTIL).apply()
        if (lastState(context) == STATE_MANUAL_RUNNING) {
            val stopped = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_MANUAL_STOP_REQUESTED, false)
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_MANUAL_STOP_REQUESTED).apply()
            updateState(context, if (stopped) STATE_DISABLED else if (isEnabled(context)) STATE_SCHEDULED else STATE_COMPLETED, null)
        }
        else BackgroundSearchStatusNotification.refresh(context, force = true)
        if (isEnabled(context)) enqueueNow(context)
    }

    private fun hasRunningSearchWorkForLegacyLease(context: Context): Boolean = runCatching {
        val manager = WorkManager.getInstance(context.applicationContext)
        listOf(
            "$SEARCH_WORK_NAME-now",
            "$SEARCH_WORK_NAME-continue",
            SEARCH_WORK_NAME
        ).any { name ->
            manager.getWorkInfosForUniqueWork(name).get(4, TimeUnit.SECONDS).orEmpty()
                .any { it.state == WorkInfo.State.RUNNING }
        }
    }.getOrDefault(true)

    @Synchronized
    fun acquireCacheMaintenanceLease(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getLong(KEY_RUN_LEASE_UNTIL, 0L) > nowMs) return false
        if (prefs.getLong(KEY_MANUAL_RUN_LEASE_UNTIL, 0L) > nowMs) return false
        if (prefs.getLong(KEY_CACHE_MAINTENANCE_LEASE_UNTIL, 0L) > nowMs) return false
        return prefs.edit().putLong(KEY_CACHE_MAINTENANCE_LEASE_UNTIL, nowMs + 90_000L).commit()
    }

    @Synchronized
    fun releaseCacheMaintenanceLease(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_CACHE_MAINTENANCE_LEASE_UNTIL).commit()
    }

    @Synchronized
    fun acquireRunLease(
        context: Context,
        ownerId: UUID,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getLong(KEY_CACHE_MAINTENANCE_LEASE_UNTIL, 0L) > nowMs) return false
        if (prefs.getLong(KEY_MANUAL_RUN_LEASE_UNTIL, 0L) > nowMs) return false

        val leaseUntil = prefs.getLong(KEY_RUN_LEASE_UNTIL, 0L)
        val currentOwner = prefs.getString(KEY_RUN_LEASE_OWNER_ID, "").orEmpty()
        if (leaseUntil > nowMs) {
            if (currentOwner.isBlank() && hasRunningSearchWorkForLegacyLease(app)) {
                return false // Never take a legacy lease from a worker that is still running.
            }
            if (currentOwner == ownerId.toString()) return true
            val previousOwnerState = runCatching {
                val previousId = UUID.fromString(currentOwner)
                WorkManager.getInstance(app).getWorkInfoById(previousId).get(4, TimeUnit.SECONDS)?.state
            }.getOrNull()
            if (previousOwnerState == null || previousOwnerState in setOf(
                    WorkInfo.State.RUNNING,
                    WorkInfo.State.ENQUEUED,
                    WorkInfo.State.BLOCKED
                )) return false
            // Only a terminal owner releases its lease before the TTL expires.
        }

        return prefs.edit()
            .putString(KEY_RUN_LEASE_OWNER_ID, ownerId.toString())
            .putLong(KEY_RUN_LEASE_UNTIL, nowMs + 4 * 60_000L)
            .commit()
    }

    @Synchronized
    fun renewRunLease(context: Context, ownerId: UUID, nowMs: Long = System.currentTimeMillis()) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getString(KEY_STATE, STATE_DISABLED) != STATE_RUNNING) return
        if (prefs.getString(KEY_RUN_LEASE_OWNER_ID, "") != ownerId.toString()) return
        prefs.edit().putLong(KEY_RUN_LEASE_UNTIL, nowMs + 4 * 60_000L).apply()
    }

    @Synchronized
    fun releaseRunLease(context: Context, ownerId: UUID) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getString(KEY_RUN_LEASE_OWNER_ID, "") != ownerId.toString()) return
        prefs.edit().remove(KEY_RUN_LEASE_UNTIL).remove(KEY_RUN_LEASE_OWNER_ID).commit()
        BackgroundSearchStatusNotification.refresh(context, force = true)
    }

    fun updateResult(context: Context, url: String, event: org.json.JSONObject) {
        val now = System.currentTimeMillis()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_LAST_RUN_AT, now).putLong(KEY_NEXT_RUN_AT, now + intervalMinutes(context) * 60_000L)
            .putString(KEY_LAST_URL, url.take(500)).putString(KEY_LAST_RESULT, event.toString().take(20_000)).apply()
        BackgroundSearchStatusNotification.refresh(context, force = true)
    }

    fun activeLinkId(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ACTIVE_LINK_ID, "").orEmpty()

    fun activeSessionId(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ACTIVE_SESSION_ID, "").orEmpty()

    private fun linkSessionKey(linkId: String): String = KEY_LINK_SESSION_PREFIX + linkId.take(160)

    fun completedLinksInCycle(context: Context, enabledLinkIds: Set<String>): Set<String> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getStringSet(KEY_CYCLE_COMPLETED_LINK_IDS, emptySet()).orEmpty().intersect(enabledLinkIds)
    }

    /** Returns true if another enabled URL still needs a full pass in this cycle. */
    fun recordPageComplete(context: Context, linkId: String, enabledLinkIds: Set<String>): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        synchronized(this) {
            val completed = prefs.getStringSet(KEY_CYCLE_COMPLETED_LINK_IDS, emptySet()).orEmpty()
                .intersect(enabledLinkIds).toMutableSet()
            completed.add(linkId)
            val allComplete = enabledLinkIds.isNotEmpty() && completed.containsAll(enabledLinkIds)
            val editor = prefs.edit().putString(KEY_BACKGROUND_LAST_LINK_ID, linkId)
            if (allComplete) editor.remove(KEY_CYCLE_COMPLETED_LINK_IDS)
            else editor.putStringSet(KEY_CYCLE_COMPLETED_LINK_IDS, completed)
            check(editor.commit())
            return !allComplete
        }
    }

    /** Yield a scan slice but retain the per-link session for the next cycle. */
    fun markSliceYielded(context: Context, linkId: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        synchronized(this) {
            val editor = prefs.edit().putString(KEY_BACKGROUND_LAST_LINK_ID, linkId)
            if (prefs.getString(KEY_ACTIVE_LINK_ID, "") == linkId) {
                editor.remove(KEY_ACTIVE_LINK_ID).remove(KEY_ACTIVE_SESSION_ID)
            }
            check(editor.commit())
        }
    }

    fun beginOrResumeSession(context: Context, linkId: String): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        synchronized(this) {
            val key = linkSessionKey(linkId)
            val existing = prefs.getString(key, "").orEmpty()
            val sessionId = existing.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            check(prefs.edit().putString(key, sessionId)
                .putString(KEY_ACTIVE_LINK_ID, linkId).putString(KEY_ACTIVE_SESSION_ID, sessionId).commit())
            return sessionId
        }
    }

    fun completeSession(context: Context, linkId: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        synchronized(this) {
            val editor = prefs.edit().putString(KEY_BACKGROUND_LAST_LINK_ID, linkId).remove(linkSessionKey(linkId))
            if (prefs.getString(KEY_ACTIVE_LINK_ID, "") == linkId) {
                editor.remove(KEY_ACTIVE_LINK_ID).remove(KEY_ACTIVE_SESSION_ID)
            }
            check(editor.commit())
        }
    }

    fun enqueueContinuation(context: Context, delaySeconds: Long = 8L) {
        if (!isEnabled(context)) return
        val safeDelaySeconds = delaySeconds.coerceIn(1L, 600L)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_NEXT_RUN_AT, System.currentTimeMillis() + safeDelaySeconds * 1000L).apply()
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val request = OneTimeWorkRequestBuilder<BackgroundSearchWorker>()
            .setInitialDelay(safeDelaySeconds, TimeUnit.SECONDS)
            .setConstraints(constraints).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            "$SEARCH_WORK_NAME-continue", ExistingWorkPolicy.APPEND_OR_REPLACE, request
        )
    }

    fun enqueueNow(
        context: Context,
        policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP,
        initialDelaySeconds: Long = 0L
    ) {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val builder = OneTimeWorkRequestBuilder<BackgroundSearchWorker>().setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
        if (initialDelaySeconds > 0L) builder.setInitialDelay(initialDelaySeconds.coerceIn(1L, 60L), TimeUnit.SECONDS)
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            "$SEARCH_WORK_NAME-now", policy, builder.build()
        )
    }

    fun updateSearchSchedule(context: Context) {
        val manager = WorkManager.getInstance(context.applicationContext)
        if (!isEnabled(context) || !hasApprovedSource(context)) {
            manager.cancelUniqueWork(SEARCH_WORK_NAME)
            manager.cancelUniqueWork("$SEARCH_WORK_NAME-now")
            manager.cancelUniqueWork("$SEARCH_WORK_NAME-continue")
            return
        }
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val request = PeriodicWorkRequestBuilder<BackgroundSearchWorker>(intervalMinutes(context).toLong(), TimeUnit.MINUTES)
            .setConstraints(constraints).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES).build()
        manager.enqueueUniquePeriodicWork(SEARCH_WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        BackgroundSearchStatusNotification.refresh(context)
    }

    fun ensureCommandPolling(context: Context) {
        val manager = WorkManager.getInstance(context.applicationContext)
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val periodic = PeriodicWorkRequestBuilder<BackgroundCommandWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        manager.enqueueUniquePeriodicWork(COMMAND_WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, periodic)
        val immediate = OneTimeWorkRequestBuilder<BackgroundCommandWorker>()
            .setConstraints(constraints).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        manager.enqueueUniqueWork("$COMMAND_WORK_NAME-now", ExistingWorkPolicy.KEEP, immediate)
    }
}


internal object BackgroundSearchStartPolicy {
    fun isDuplicateTap(lastAcceptedAtMs: Long, nowMs: Long, debounceMs: Long = 1_800L): Boolean =
        lastAcceptedAtMs > 0L && nowMs >= lastAcceptedAtMs && nowMs - lastAcceptedAtMs < debounceMs
}
