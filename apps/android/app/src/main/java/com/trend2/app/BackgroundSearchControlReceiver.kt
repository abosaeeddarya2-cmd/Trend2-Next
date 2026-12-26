package com.trend2.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Handles notification actions without opening MainActivity, and restores the
 * durable WorkManager schedule/status notification after device reboot or app update.
 */
internal class BackgroundSearchControlReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        when (intent?.action) {
            ACTION_START_NOW -> {
                // WorkManager state lookup may wait on its database. Do not block the
                // BroadcastReceiver main thread or let Android time out the notification tap.
                val pending = goAsync()
                receiverScope.launch {
                    try {
                        val accepted = BackgroundSearchScheduler.startNow(app)
                        if (!accepted && !BackgroundSearchScheduler.isChallengeCooldownActive(app)) {
                            BackgroundSearchScheduler.updateState(
                                app,
                                BackgroundSearchScheduler.STATE_FAILED,
                                "BACKGROUND_START_REQUEST_REJECTED"
                            )
                        }
                    } finally {
                        BackgroundSearchStatusNotification.refresh(app, force = true)
                        pending.finish()
                    }
                }
            }
            ACTION_STOP_SEARCH -> {
                BackgroundSearchScheduler.stopSearch(app)
                BackgroundSearchStatusNotification.refresh(app, force = true)
            }
            ACTION_TOGGLE_SEARCH -> {
                val enable = !BackgroundSearchScheduler.isEnabled(app)
                val accepted = BackgroundSearchScheduler.setEnabled(app, enable)
                if (!accepted && enable) {
                    BackgroundSearchScheduler.updateState(
                        app,
                        BackgroundSearchScheduler.STATE_WAITING_FOR_SOURCE,
                        "BACKGROUND_SOURCE_NOT_CONFIGURED"
                    )
                }
                BackgroundSearchStatusNotification.refresh(app, force = true)
            }

            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                BackgroundSearchScheduler.updateSearchSchedule(app)
                BackgroundSearchScheduler.ensureCommandPolling(app)
                BackgroundSearchStatusNotification.refresh(app, force = true)
            }
        }
    }

    companion object {
        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        const val ACTION_TOGGLE_SEARCH = "com.trend2.app.action.TOGGLE_BACKGROUND_SEARCH"
        const val ACTION_START_NOW = "com.trend2.app.action.START_BACKGROUND_SCAN_NOW"
        const val ACTION_STOP_SEARCH = "com.trend2.app.action.STOP_BACKGROUND_SEARCH"
    }
}
