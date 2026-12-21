package com.trend2.app

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat

/** Entry points exposed from the home screen and the launcher's long-press menu. */
internal object Trend2HomeActions {
    const val ACTION_START_SAVED_LINK_SCAN = "com.trend2.app.action.START_SAVED_LINK_SCAN"
    private const val SHORTCUT_ID = "start_saved_link_scan"

    fun startSavedLinksIntent(context: Context): Intent = Intent(context, MainActivity::class.java).apply {
        action = ACTION_START_SAVED_LINK_SCAN
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    fun publishSavedLinksShortcut(context: Context) {
        val shortcut = ShortcutInfoCompat.Builder(context, SHORTCUT_ID)
            .setShortLabel("بدء فحص الروابط")
            .setLongLabel("بدء فحص روابط البحث المحفوظة في Trend2")
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setActivity(android.content.ComponentName(context, MainActivity::class.java))
            .setIntent(startSavedLinksIntent(context))
            .setRank(0)
            .build()
        // Android shows this action when the user long-presses the Trend2 app icon.
        runCatching { ShortcutManagerCompat.addDynamicShortcuts(context, listOf(shortcut)) }
    }
}
