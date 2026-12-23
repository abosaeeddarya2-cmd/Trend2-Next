package com.trend2.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Handles notification actions without opening MainActivity, and restores the
 * durable WorkManager schedule/status notification after device reboot or app update.
 */
internal class BackgroundSearchControlReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        when (intent?.action) {
            ACTION_START_NOW -> {
                BackgroundSearchScheduler.startNow(app)
                BackgroundSearchStatusNotification.refresh(app, force = true)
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
        const val ACTION_TOGGLE_SEARCH = "com.trend2.app.action.TOGGLE_BACKGROUND_SEARCH"
        const val ACTION_START_NOW = "com.trend2.app.action.START_BACKGROUND_SCAN_NOW"
        const val ACTION_STOP_SEARCH = "com.trend2.app.action.STOP_BACKGROUND_SEARCH"
    }
}
