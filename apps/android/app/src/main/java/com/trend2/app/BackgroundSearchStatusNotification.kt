package com.trend2.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Single compact ongoing notification shared by scheduled and manual Trendyol scans. */
internal object BackgroundSearchStatusNotification {
    const val CHANNEL_ID = "trend2_background_status_v2"
    const val STATUS_NOTIFICATION_ID = 23020
    const val FOREGROUND_NOTIFICATION_ID = 23021
    private const val START_REQUEST_CODE = 23023
    private const val STOP_REQUEST_CODE = 23024
    private const val STATUS_LAST_UPDATE_KEY = "status_notification_updated_at"
    private const val LAST_ATTEMPT_KEY = "status_notification_last_attempt_at"
    private const val LAST_SUCCESS_KEY = "status_notification_last_success_at"
    private const val LAST_ERROR_KEY = "status_notification_last_error"
    private const val TAG = "Trend2Notifications"
    private const val REFRESH_THROTTLE_MS = 1_800L

    fun refresh(context: Context, force: Boolean = false) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(BackgroundSearchScheduler.PREFS, Context.MODE_PRIVATE)
        var state = BackgroundSearchScheduler.lastState(app)
        val now = System.currentTimeMillis()
        val runLease = prefs.getLong(BackgroundSearchScheduler.KEY_RUN_LEASE_UNTIL, 0L)
        val manualLease = prefs.getLong(BackgroundSearchScheduler.KEY_MANUAL_RUN_LEASE_UNTIL, 0L)
        var stateChanged = false

        if (state == BackgroundSearchScheduler.STATE_RUNNING && runLease <= now) {
            state = if (prefs.getString(BackgroundSearchScheduler.KEY_ACTIVE_LINK_ID, "").orEmpty().isNotBlank() &&
                BackgroundSearchScheduler.isEnabled(app)) BackgroundSearchScheduler.STATE_CONTINUING
            else if (BackgroundSearchScheduler.isEnabled(app)) BackgroundSearchScheduler.STATE_SCHEDULED
            else BackgroundSearchScheduler.STATE_DISABLED
            prefs.edit().putString(BackgroundSearchScheduler.KEY_STATE, state).apply()
            stateChanged = true
        }
        if (state == BackgroundSearchScheduler.STATE_MANUAL_RUNNING && manualLease <= now) {
            state = if (BackgroundSearchScheduler.isEnabled(app)) BackgroundSearchScheduler.STATE_SCHEDULED
            else BackgroundSearchScheduler.STATE_COMPLETED
            prefs.edit().putString(BackgroundSearchScheduler.KEY_STATE, state)
                .remove(BackgroundSearchScheduler.KEY_MANUAL_RUN_LEASE_UNTIL).apply()
            stateChanged = true
        }

        prefs.edit().putLong(LAST_ATTEMPT_KEY, now).apply()
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) {
            recordFailure(app, "APP_NOTIFICATIONS_DISABLED")
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            recordFailure(app, "POST_NOTIFICATIONS_PERMISSION_DENIED")
            return
        }
        val lastPosted = prefs.getLong(STATUS_LAST_UPDATE_KEY, 0L)
        if (!force && !stateChanged && now - lastPosted < REFRESH_THROTTLE_MS) return
        try {
            ensureChannel(app)
            val systemManager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) systemManager.getNotificationChannel(CHANNEL_ID) else null
            if (channel?.importance == NotificationManager.IMPORTANCE_NONE) {
                recordFailure(app, "STATUS_NOTIFICATION_CHANNEL_BLOCKED")
                return
            }
            val manager = NotificationManagerCompat.from(app)
            val targetId = if (BackgroundSearchNotificationPolicy.useForegroundNotification(state, runLease, now)) {
                manager.cancel(STATUS_NOTIFICATION_ID)
                FOREGROUND_NOTIFICATION_ID
            } else STATUS_NOTIFICATION_ID
            manager.notify(targetId, build(app))
            prefs.edit().putLong(STATUS_LAST_UPDATE_KEY, now)
                .putLong(LAST_SUCCESS_KEY, now).remove(LAST_ERROR_KEY).apply()
        } catch (error: SecurityException) {
            recordFailure(app, "SECURITY_EXCEPTION:" + (error.message ?: "notification permission denied"))
        } catch (error: RuntimeException) {
            recordFailure(app, error.javaClass.simpleName + ":" + (error.message ?: "notification posting failed"))
        }
    }

    fun cancel(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context.applicationContext).apply {
                cancel(STATUS_NOTIFICATION_ID)
                cancel(FOREGROUND_NOTIFICATION_ID)
            }
        }
    }

    private fun recordFailure(context: Context, reason: String) {
        val prefs = context.getSharedPreferences(BackgroundSearchScheduler.PREFS, Context.MODE_PRIVATE)
        prefs.edit().putLong(LAST_ATTEMPT_KEY, System.currentTimeMillis())
            .putString(LAST_ERROR_KEY, reason.take(300)).apply()
        Log.w(TAG, reason)
    }

    /** Device-side report for app permission, per-channel blocking and notification delivery. */
    fun diagnostics(context: Context): String {
        val app = context.applicationContext
        refresh(app, force = true)
        Trend2NewProductNotifications.flushPending(app)
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val appEnabled = NotificationManagerCompat.from(app).areNotificationsEnabled()
        val runtimePermission = if (Build.VERSION.SDK_INT >= 33) {
            if (app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) "مسموح" else "مرفوض"
        } else "غير مطلوب"
        val statusChannel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) manager.getNotificationChannel(CHANNEL_ID) else null
        val productChannel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) manager.getNotificationChannel("trend2_personal_product_updates") else null
        fun channelLabel(channel: NotificationChannel?): String = when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.O -> "غير مستخدم"
            channel == null -> "غير منشأة"
            channel.importance == NotificationManager.IMPORTANCE_NONE -> "محظورة (importance=0)"
            else -> "مفعّلة (importance=" + channel.importance + ")"
        }
        val active = runCatching {
            manager.activeNotifications.filter { it.packageName == app.packageName }
                .joinToString(",") { it.id.toString() }.ifBlank { "لا يوجد" }
        }.getOrDefault("تعذر قراءة الإشعارات النشطة")
        val statusPrefs = app.getSharedPreferences(BackgroundSearchScheduler.PREFS, Context.MODE_PRIVATE)
        val productPrefs = app.getSharedPreferences("trend2_notification_state", Context.MODE_PRIVATE)
        val lastError = statusPrefs.getString(LAST_ERROR_KEY, null).orEmpty().ifBlank { "لا يوجد" }
        val lastSuccess = statusPrefs.getLong(LAST_SUCCESS_KEY, 0L)
        val productError = productPrefs.getString("last_delivery_error", null).orEmpty().ifBlank { "لا يوجد" }
        val productSuccess = productPrefs.getLong("last_delivery_success_at", 0L)
        return buildString {
            append("صلاحية التطبيق: ").append(if (appEnabled) "مسموحة" else "محظورة")
            append(" • إذن Android 13+: ").append(runtimePermission)
            append("\nقناة حالة البحث: ").append(channelLabel(statusChannel))
            append("\nقناة المنتجات: ").append(channelLabel(productChannel))
            append("\nإشعارات المنتجات مفعّلة: ").append(productPrefs.getBoolean("enabled", true))
            append(" • منتجات بانتظار الإرسال: ").append(Trend2NewProductNotifications.pendingCount(app))
            append("\nحالة البحث: ").append(BackgroundSearchScheduler.lastState(app))
            append("\nآخر إرسال ناجح: ").append(if (lastSuccess > 0L) formatTime(lastSuccess) else "لا يوجد")
            append("\nآخر سبب منع/خطأ للحالة: ").append(lastError)
            append("\nآخر نجاح لتنبيهات المنتجات: ").append(if (productSuccess > 0L) formatTime(productSuccess) else "لا يوجد")
            append("\nآخر سبب منع/خطأ للمنتجات: ").append(productError)
            append("\nمعرّفات الإشعارات النشطة: ").append(active)
        }
    }


    internal fun buildForeground(context: Context): Notification = build(context.applicationContext)

    internal fun build(context: Context): Notification {
        ensureChannel(context)
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(BackgroundSearchScheduler.PREFS, Context.MODE_PRIVATE)
        val enabled = BackgroundSearchScheduler.isEnabled(app)
        val state = BackgroundSearchScheduler.lastState(app)
        val now = System.currentTimeMillis()
        val runLease = prefs.getLong(BackgroundSearchScheduler.KEY_RUN_LEASE_UNTIL, 0L)
        val manualLease = prefs.getLong(BackgroundSearchScheduler.KEY_MANUAL_RUN_LEASE_UNTIL, 0L)
        val running = (state == BackgroundSearchScheduler.STATE_RUNNING && runLease > now) ||
            (state == BackgroundSearchScheduler.STATE_MANUAL_RUNNING && manualLease > now)
        val continuing = state == BackgroundSearchScheduler.STATE_CONTINUING ||
            (state == BackgroundSearchScheduler.STATE_RUNNING && runLease <= now &&
                prefs.getString(BackgroundSearchScheduler.KEY_ACTIVE_LINK_ID, "").orEmpty().isNotBlank())
        val progressJson = prefs.getString(
            if (running || continuing) BackgroundSearchScheduler.KEY_PROGRESS else BackgroundSearchScheduler.KEY_LAST_RESULT,
            null
        )
        val counts = runCatching { JSONObject(progressJson ?: "{}") }.getOrDefault(JSONObject())
        val scanned = counts.optInt("scanned", 0).coerceAtLeast(0)
        val extracted = counts.optInt("extracted", 0).coerceAtLeast(0)
        val matched = counts.optInt("thresholdMatched", counts.optInt("qualified", 0)).coerceAtLeast(0)
        val stored = counts.optInt("stored", 0).coerceAtLeast(0)
        val newFirstSeen = counts.optInt("newlyDiscovered", 0).coerceAtLeast(0)
        val pendingAlerts = Trend2NewProductNotifications.pendingCount(app).coerceAtLeast(0)

        val lastCompletedAt = prefs.getLong(BackgroundSearchScheduler.KEY_LAST_RUN_AT, 0L)
        val lastStartedAt = prefs.getLong(BackgroundSearchScheduler.KEY_LAST_STARTED_AT, 0L)
        val lastRunAt = if (running || continuing) lastStartedAt.takeIf { it > 0L } ?: lastCompletedAt
            else lastCompletedAt.takeIf { it > 0L } ?: lastStartedAt
        val blockedUntil = prefs.getLong(BackgroundSearchScheduler.KEY_CHALLENGE_BLOCKED_UNTIL, 0L)
        val nextRunAt = prefs.getLong(BackgroundSearchScheduler.KEY_NEXT_RUN_AT, 0L)
            .takeIf { it > 0L }
            ?: if (enabled) lastRunAt + BackgroundSearchScheduler.intervalMinutes(app) * 60_000L else 0L
        val nextLabel = when {
            !enabled -> "غير مجدول"
            blockedUntil > now -> formatTime(blockedUntil)
            nextRunAt > now -> formatTime(nextRunAt)
            nextRunAt > 0L -> "مستحق الآن"
            else -> "بعد ${BackgroundSearchScheduler.intervalMinutes(app)} د"
        }
        val stateLabel = when {
            running && state == BackgroundSearchScheduler.STATE_MANUAL_RUNNING -> "بحث يدوي يعمل"
            running -> "يبحث الآن"
            continuing -> "يستكمل الرابط نفسه"
            !enabled -> "البحث متوقف"
            blockedUntil > now -> "متوقف مؤقتًا بسبب حماية الموقع"
            state == BackgroundSearchScheduler.STATE_FAILED -> "يحتاج إلى مراجعة"
            else -> "مفعّل وينتظر الموعد"
        }
        val lastRunLabel = if (lastRunAt > 0L) formatTime(lastRunAt) else "لم يبدأ بعد"
        val lastUrl = prefs.getString(BackgroundSearchScheduler.KEY_LAST_URL, null).orEmpty()
        val error = prefs.getString(BackgroundSearchScheduler.KEY_LAST_ERROR, null).orEmpty()
        val details = buildString {
            append("مستخرجة: ").append(extracted)
            append(" • آخر بحث: ").append(lastRunLabel)
            if (lastUrl.isNotBlank()) append("\nالرابط: ").append(lastUrl.take(90))
            if (error.isNotBlank() && (state == BackgroundSearchScheduler.STATE_FAILED || blockedUntil > now)) {
                append("\nالتفاصيل: ").append(error.take(100))
            }
        }

        val openIntent = PendingIntent.getActivity(
            app, STATUS_NOTIFICATION_ID,
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val startIntent = actionPendingIntent(app, BackgroundSearchControlReceiver.ACTION_START_NOW, START_REQUEST_CODE)
        val stopIntent = actionPendingIntent(app, BackgroundSearchControlReceiver.ACTION_STOP_SEARCH, STOP_REQUEST_CODE)

        fun bindActions(views: RemoteViews, startLabel: String, stopLabel: String) {
            views.setTextViewText(R.id.trend2_notification_start, startLabel)
            views.setTextViewText(R.id.trend2_notification_stop, stopLabel)
            views.setOnClickPendingIntent(R.id.trend2_notification_start, startIntent)
            views.setOnClickPendingIntent(R.id.trend2_notification_stop, stopIntent)
        }

        val compact = RemoteViews(app.packageName, R.layout.trend2_notification_compact).apply {
            setTextViewText(R.id.trend2_notification_metrics,
                "فحص $scanned • مطابقة $matched • جديدة $newFirstSeen • حفظ $stored")
            bindActions(this, BackgroundSearchNotificationText.START_COMPACT, BackgroundSearchNotificationText.STOP_COMPACT)
        }
        val expanded = RemoteViews(app.packageName, R.layout.trend2_notification_expanded).apply {
            setTextViewText(R.id.trend2_metric_scanned, scanned.toString())
            setTextViewText(R.id.trend2_metric_matched, matched.toString())
            setTextViewText(R.id.trend2_metric_new, newFirstSeen.toString())
            setTextViewText(R.id.trend2_metric_saved, stored.toString())
            setTextViewText(R.id.trend2_notification_next_run, nextLabel)
            setTextViewText(R.id.trend2_notification_pending_alerts, "تنبيهات جديدة $pendingAlerts")
            setTextViewText(R.id.trend2_notification_details, details)
            bindActions(this, BackgroundSearchNotificationText.START_EXPANDED, BackgroundSearchNotificationText.STOP_EXPANDED)
        }

        return NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            // The system header owns the one and only app icon. Do not insert another
            // launcher image in RemoteViews; that caused the duplicate logo on Android.
            .setContentTitle("Trend2-Next · ● $stateLabel")
            .setContentText("مطابقة $matched • القادم $nextLabel")
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(compact)
            .setCustomBigContentView(expanded)
            .setContentIntent(openIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
    }

    private fun actionPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, requestCode,
            Intent(context, BackgroundSearchControlReceiver::class.java).setAction(action).setPackage(context.packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "حالة البحث في Trend2", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "إشعار حالة بحث ظاهر وصامت؛ بلا صوت أو اهتزاز، مع أزرار البدء والإيقاف."
                    setShowBadge(false)
                    enableVibration(false)
                    setSound(null, null)
                }
            )
        }
    }

    private fun formatTime(timestamp: Long): String = SimpleDateFormat("HH:mm", Locale("ar")).format(Date(timestamp))
}

internal object BackgroundSearchNotificationText {
    const val START_COMPACT = "ابدأ الآن"
    const val START_EXPANDED = "ابدأ الآن"
    const val STOP_COMPACT = "إيقاف"
    const val STOP_EXPANDED = "إيقاف"

    fun metrics(scanned: Int, matched: Int, newProducts: Int, stored: Int): String =
        "مفحوصة ${scanned.coerceAtLeast(0)} • مطابقة ${matched.coerceAtLeast(0)}\n" +
            "جديدة ${newProducts.coerceAtLeast(0)} • محفوظة ${stored.coerceAtLeast(0)}"

    fun footer(nextRun: String, pendingAlerts: Int): String =
        "البحث القادم $nextRun • تنبيهات ${pendingAlerts.coerceAtLeast(0)}"
}

internal object BackgroundSearchNotificationPolicy {
    fun useForegroundNotification(state: String, runLeaseUntilMs: Long, nowMs: Long): Boolean =
        state == BackgroundSearchScheduler.STATE_RUNNING && runLeaseUntilMs > nowMs
}
