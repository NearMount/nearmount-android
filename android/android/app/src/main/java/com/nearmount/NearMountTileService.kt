package com.nearmount

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Quick Settings tile that starts or stops sharing without opening the app.
 */
class NearMountTileService : TileService() {
    companion object {
        /** Ask the system to call onStartListening so the tile matches app state. */
        fun requestUpdate(context: Context) {
            val component = ComponentName(context.applicationContext, NearMountTileService::class.java)
            TileService.requestListeningState(context.applicationContext, component)
        }

        private fun isSharingActive(context: Context): Boolean =
            hasAllFilesAccess() && SharePrefs.isEnabled(context)
    }

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onTileAdded() {
        super.onTileAdded()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (ServerState.running || SharePrefs.isEnabled(this)) {
            ApprovalBridge.clear()
            NativeCore().stopServer()
            ShareService.stop(this)
            ServerState.running = false
            updateTile()
            requestUpdate(this)
        } else if (!hasAllFilesAccess()) {
            val intent = Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pending = PendingIntent.getActivity(
                    this,
                    0,
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                startActivityAndCollapse(pending)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
            updateTile()
        } else {
            ShareService.start(this)
            updateTile()
            requestUpdate(this)
        }
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val active = isSharingActive(this)
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "NearMount"
        tile.icon = Icon.createWithResource(this, R.drawable.ic_qs_nearmount)
        tile.updateTile()
    }
}
