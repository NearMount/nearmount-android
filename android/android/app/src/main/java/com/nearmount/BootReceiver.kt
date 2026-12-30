package com.nearmount

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Brings the share back after a reboot only if the user left it enabled.
 * HyperOS may still block this unless the app is allowed to auto-start, so it
 * is best effort.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!SharePrefs.isEnabled(context)) return
        if (ServerState.running) return
        if (!hasAllFilesAccess()) return

        ShareService.start(context)
    }
}
