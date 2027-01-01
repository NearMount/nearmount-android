package com.nearmount

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import com.nearmount.language.AppLanguage
import com.nearmount.language.Keys

/**
 * Keeps the process (and therefore the QUIC server) alive while the screen is
 * off. Android 15+ caps `dataSync` services at 6h/24h, so this uses the
 * unrestricted `specialUse` type.
 */
class ShareService : Service() {
    companion object {
        const val CHANNEL_ID = "nearmount_share_v2"
        private const val LEGACY_CHANNEL_ID = "nearmount_share"
        private const val NOTIFICATION_ID = 4242
        const val ACTION_STOP = "com.nearmount.action.STOP_SHARING"

        fun start(context: Context) {
            SharePrefs.setEnabled(context, true)
            val intent = Intent(context, ShareService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            SharePrefs.setEnabled(context, false)
            context.stopService(Intent(context, ShareService::class.java))
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private fun acquireLocks() {
        if (wakeLock == null) {
            // Keep the CPU and Wi-Fi path alive while the screen sleeps.
            // Battery optimization exemption is requested separately from the UI.
            val power = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NearMount:share").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        if (wifiLock == null) {
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = try {
                wifi.createWifiLock(mode, "NearMountShareWifi").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            } catch (_: SecurityException) {
                null
            } catch (_: RuntimeException) {
                null
            }
        }
    }

    private fun releaseLocks() {
        wifiLock?.let { if (it.isHeld) it.release() }
        wifiLock = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    override fun onCreate() {
        super.onCreate()
        AppLanguage.init(applicationContext)
        ApprovalBridge.attach(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stop(this)
            return START_NOT_STICKY
        }

        // A user stop clears the preference; Android may still deliver a
        // sticky restart, which must not resurrect sharing behind the user's back.
        if (!SharePrefs.isEnabled(applicationContext)) {
            stopSelf()
            return START_NOT_STICKY
        }

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                AppLanguage.tr("NearMount paylaşımı"),
                NotificationManager.IMPORTANCE_DEFAULT,
            )
            channel.setShowBadge(false)
            channel.setSound(null, null)
            channel.enableVibration(false)
            manager.createNotificationChannel(channel)
            manager.deleteNotificationChannel(LEGACY_CHANNEL_ID)
        }

        // If Android restarts a sticky service after killing the process, bring
        // the native server back instead of leaving a notification with no server.
        if (!ServerState.running && hasAllFilesAccess()) {
            val root = sharedStoragePath(this)
            migrateLegacyState(this, root)
            NativeCore().startServer(root, privateStatePath(this), DevicePrefs.deviceName(this), 4242)
            ServerState.running = true
            NearMountTileService.requestUpdate(applicationContext)
        }

        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ShareService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = "NearMount"
        val body = AppLanguage.tr("Paylaşım etkin — Diğer cihazlar aynı ağ üzerinden bu cihaza bağlanabilir.")
        val contentView = RemoteViews(packageName, R.layout.notification_sharing).apply {
            setImageViewResource(R.id.notification_icon, R.mipmap.ic_launcher)
            setTextViewText(R.id.notification_title, title)
            setTextViewText(R.id.notification_text, body)
            setTextViewText(R.id.notification_stop, AppLanguage.tr(Keys.K135_KAPAT))
            setOnClickPendingIntent(R.id.notification_content, contentIntent)
            setOnClickPendingIntent(R.id.notification_stop, stopIntent)
        }
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(body)
            .setSmallIcon(R.drawable.ic_notification_nearmount)
            .setCustomContentView(contentView)
            .setCustomBigContentView(contentView)
            .addAction(R.drawable.ic_action_close, AppLanguage.tr(Keys.K135_KAPAT), stopIntent)
            .setColor(0xFF0F6CBD.toInt())
            .setColorized(false)
            .setContentIntent(stopIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        startForeground(NOTIFICATION_ID, notification)
        acquireLocks()
        return START_STICKY
    }

    override fun onDestroy() {
        ServerState.running = false
        NativeCore().stopServer()
        NearMountTileService.requestUpdate(applicationContext)
        releaseLocks()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
