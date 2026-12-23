package com.trend2.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Small, silent, ongoing status notification for phone-owned background searching.
 *
 * The notification is informational; WorkManager remains responsible for executing
 * the actual work. Expanding it reveals progress and the next estimated run.
 */
internal object BackgroundSearchStatusNotification {
    const val CHANNEL_ID = "trend2_background_status_v1"
    const val STATUS_NOTIFICATION_ID = 23020
    const val ACTION_REQUEST_CODE = 23022
    private const val GROUP_KEY = "trend2_background_search_group"
    private const val FOREGROUND_LAST_UPDATE_KEY = "foreground_notification_updated_at"
    private const val STATUS_LAST_UPDATE_KEY = "status_notification_updated_at"
    private const val REFRESH_THROTTLE_MS = 1_800L

    fun refresh(context: Context, force: Boolean = false) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(BackgroundSearchScheduler.PREFS, Context.MODE_PRIVATE)
        val enabled = BackgroundSearchScheduler.isEnabled(app)
        var state = BackgroundSearchScheduler.lastState(app)
        val now = System.currentTimeMillis()
        val leaseUntil = prefs.getLong(BackgroundSearchScheduler.KEY_RUN_LEASE_UNTIL, 0L)

        // Recover a stale RUNNING label if the worker process was killed before cleanup.
        if (state == BackgroundSearchScheduler.STATE_RUNNING && leaseUntil <= now) {
            state = if (enabled) BackgroundSearchScheduler.STATE_SCHEDULED else BackgroundSearchScheduler.STATE_DISABLED
            prefs.edit().putString(BackgroundSearchScheduler.KEY_STATE, state).apply()
        }

        // Keep the status summary in the notification shade while the foreground
        // worker notification is grouped beneath it during an active scan.
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return

        val lastPosted = prefs.getLong(STATUS_LAST_UPDATE_KEY, 0L)
        if (!force && now - lastPosted < REFRESH_THROTTLE_MS) return
        try {
            ensureChannel(app)
            NotificationManagerCompat.from(app).notify(
                STATUS_NOTIFICATION_ID,
                build(app, STATUS_NOTIFICATION_ID, foreground = false)
            )
            prefs.edit().putLong(STATUS_LAST_UPDATE_KEY, now).apply()
        } catch (_: SecurityException) {
            // Android 13+ can deny notification drawer access independently of WorkManager.
        } catch (_: RuntimeException) {
            // A notification failure must never fail the background search worker.
        }
    }

    fun cancel(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context.applicationContext).cancel(STATUS_NOTIFICATION_ID)
        }
    }

    fun shouldRefreshForeground(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(BackgroundSearchScheduler.PREFS, Context.MODE_PRIVATE)
        val previous = prefs.getLong(FOREGROUND_LAST_UPDATE_KEY, 0L)
        if (nowMs - previous < REFRESH_THROTTLE_MS) return false
        prefs.edit().putLong(FOREGROUND_LAST_UPDATE_KEY, nowMs).apply()
        return true
    }

    fun buildForeground(context: Context, currentUrl: String): Notification =
        build(context.applicationContext, BackgroundSearchWorker.FOREGROUND_NOTIFICATION_ID, foreground = true, currentUrl = currentUrl)

    private fun build(
        context: Context,
        notificationId: Int,
        foreground: Boolean,
        currentUrl: String? = null
    ): Notification {
        ensureChannel(context)
        val prefs = context.getSharedPreferences(BackgroundSearchScheduler.PREFS, Context.MODE_PRIVATE)
        val enabled = BackgroundSearchScheduler.isEnabled(context)
        val state = BackgroundSearchScheduler.lastState(context)
        val running = foreground || state == BackgroundSearchScheduler.STATE_RUNNING
        val now = System.currentTimeMillis()
        val progressJson = prefs.getString(
            if (running) BackgroundSearchScheduler.KEY_PROGRESS else BackgroundSearchScheduler.KEY_LAST_RESULT,
            null
        )
        val counts = runCatching { JSONObject(progressJson ?: "{}") }.getOrDefault(JSONObject())
        val scanned = counts.optInt("scanned", 0).coerceAtLeast(0)
        val matched = counts.optInt("qualified", counts.optInt("thresholdMatched", 0)).coerceAtLeast(0)
        val stored = counts.optInt("stored", 0).coerceAtLeast(0)
        val lastCompletedAt = prefs.getLong(BackgroundSearchScheduler.KEY_LAST_RUN_AT, 0L)
        val lastStartedAt = prefs.getLong(BackgroundSearchScheduler.KEY_LAST_STARTED_AT, 0L)
        val lastRunAt = if (running) maxOf(lastStartedAt, lastCompletedAt) else maxOf(lastCompletedAt, lastStartedAt)
        val blockedUntil = prefs.getLong(BackgroundSearchScheduler.KEY_CHALLENGE_BLOCKED_UNTIL, 0L)
        val nextRunAt = prefs.getLong(BackgroundSearchScheduler.KEY_NEXT_RUN_AT, 0L)
            .takeIf { it > 0L }
            ?: if (enabled) lastRunAt + BackgroundSearchScheduler.intervalMinutes(context) * 60_000L else 0L
        val lastRunLabel = if (lastRunAt > 0L) formatTime(lastRunAt) else "لم يبدأ بعد"
        val nextRunLabel = when {
            !enabled -> "غير مجدول"
            blockedUntil > now -> "بعد انتهاء حماية الموقع: ${formatTime(blockedUntil)}"
            nextRunAt > now -> formatTime(nextRunAt)
            nextRunAt > 0L -> "مستحق الآن؛ قد يؤخره Android"
            else -> "بعد ${BackgroundSearchScheduler.intervalMinutes(context)} دقيقة تقريبًا"
        }
        val stateLabel = when {
            running -> "يبحث الآن"
            !enabled -> "البحث متوقف"
            blockedUntil > now -> "متوقف مؤقتًا بسبب حماية الموقع"
            state == BackgroundSearchScheduler.STATE_FAILED -> "يحتاج إلى مراجعة"
            else -> "مفعّل وينتظر الموعد"
        }
        val title = if (running) "Trend2 • البحث يعمل" else "Trend2 • $stateLabel"
        val compact = BackgroundSearchNotificationText.compact(scanned, matched, stored, nextRunLabel)
        val error = prefs.getString(BackgroundSearchScheduler.KEY_LAST_ERROR, null).orEmpty()
        val lastUrl = prefs.getString(BackgroundSearchScheduler.KEY_LAST_URL, null).orEmpty()
        val detail = buildString {
            append("الحالة: ").append(stateLabel)
            append("\nآخر بحث: ").append(lastRunLabel)
            append("\nالمنتجات المفحوصة: ").append(scanned)
            append("\nالنتائج المطابقة: ").append(matched)
            append("\nالمنتجات المحفوظة محليًا: ").append(stored)
            append("\nالبحث القادم المتوقع: ").append(nextRunLabel)
            if (!currentUrl.isNullOrBlank()) append("\nالرابط الحالي: ").append(currentUrl.take(120))
            else if (lastUrl.isNotBlank()) append("\nآخر رابط: ").append(lastUrl.take(120))
            if (error.isNotBlank() && (state == BackgroundSearchScheduler.STATE_FAILED || blockedUntil > now)) {
                append("\nالتفاصيل: ").append(error.take(180))
            }
            append("\nقد يؤخر Android موعد التنفيذ بسبب توفير الطاقة أو عدم توفر الإنترنت.")
        }

        val openIntent = PendingIntent.getActivity(
            context,
            notificationId,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val toggleIntent = PendingIntent.getBroadcast(
            context,
            ACTION_REQUEST_CODE,
            Intent(context, BackgroundSearchControlReceiver::class.java)
                .setAction(BackgroundSearchControlReceiver.ACTION_TOGGLE_SEARCH)
                .setPackage(context.packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val actionLabel = BackgroundSearchNotificationText.toggleAction(enabled)
        val actionIcon = if (enabled) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle(title)
            .setContentText(compact)
            .setStyle(NotificationCompat.BigTextStyle().setBigContentTitle(title).bigText(detail))
            .setContentIntent(openIntent)
            .addAction(actionIcon, actionLabel, toggleIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setGroup(GROUP_KEY)
            .setGroupSummary(!foreground)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "حالة البحث في Trend2", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "إشعار صغير وصامت يعرض حالة البحث وآخر النتائج وموعد البحث المتوقع."
                    setShowBadge(false)
                    enableVibration(false)
                    setSound(null, null)
                }
            )
        }
    }

    private fun formatTime(timestamp: Long): String =
        SimpleDateFormat("dd/MM HH:mm", Locale("ar")).format(Date(timestamp))
}

internal object BackgroundSearchNotificationText {
    fun compact(scanned: Int, matched: Int, stored: Int, nextRun: String): String =
        "فحص: ${scanned.coerceAtLeast(0)} • نتائج: ${matched.coerceAtLeast(0)} • حفظ: ${stored.coerceAtLeast(0)} • التالي: $nextRun"

    fun toggleAction(enabled: Boolean): String = if (enabled) "إيقاف البحث" else "بدء البحث"
}
