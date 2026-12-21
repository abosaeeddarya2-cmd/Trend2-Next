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

internal object ScanOutboxScheduler {
    private const val PERIODIC_NAME = "trend2-scan-outbox-periodic"
    private const val ONE_TIME_NAME = "trend2-scan-outbox-drain"
    private const val NOTIFICATION_ONE_TIME_NAME = "trend2-personal-product-notification-check"

    private fun networkConstraints() = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    fun ensurePeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<ScanOutboxWorker>(15, TimeUnit.MINUTES)
            .setConstraints(networkConstraints())
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            PERIODIC_NAME, ExistingPeriodicWorkPolicy.KEEP, request
        )
    }

    fun ensureNotificationChecks(context: Context) {
        val request = PeriodicWorkRequestBuilder<PersonalProductNotificationWorker>(15, TimeUnit.MINUTES)
            .setConstraints(networkConstraints())
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            "trend2-personal-product-notifications", ExistingPeriodicWorkPolicy.KEEP, request
        )
    }

    fun enqueueNotificationCheckNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<PersonalProductNotificationWorker>()
            .setConstraints(networkConstraints())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            NOTIFICATION_ONE_TIME_NAME, ExistingWorkPolicy.KEEP, request
        )
    }

    fun cancelNotificationChecks(context: Context) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork("trend2-personal-product-notifications")
    }

    fun enqueueNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<ScanOutboxWorker>()
            .setConstraints(networkConstraints())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            ONE_TIME_NAME, ExistingWorkPolicy.KEEP, request
        )
    }
}
