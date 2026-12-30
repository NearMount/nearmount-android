package com.nearmount

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.nearmount.language.AppLanguage
import com.nearmount.language.Keys
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow

/** What the Windows peer is asking for. */
data class PendingAccess(
    val clientName: String,
    /** Quick mode: the 8-character verification code both screens show. */
    val verificationCode: String,
    /** Secure mode: hex SHA-256 of the one-time code shown on Windows; null in quick mode. */
    val codeHash: String?,
    /** True when Windows asked for an automatic connection. */
    val autoConnect: Boolean,
)

/**
 * Bridge used by the native core: it parks a pending access request here and
 * the Compose UI resolves it, then calls NativeCore.decideAccess.
 */
object ApprovalBridge {
    val pending = MutableStateFlow<PendingAccess?>(null)

    private const val CHANNEL_ID = "nearmount_approval"
    private const val NOTIFICATION_ID = 4243

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var uiVisible: Boolean = false

    private val mainHandler = Handler(Looper.getMainLooper())

    /** Keeps the application context so background access requests can open the approval UI. */
    fun attach(context: Context) {
        val app = context.applicationContext
        appContext = app
        AppLanguage.init(app)
    }

    fun setUiVisible(visible: Boolean) {
        uiVisible = visible
    }

    @JvmStatic
    fun requestAccess(name: String, verificationCode: String, codeHash: String?, autoConnect: Boolean) {
        pending.value = PendingAccess(name, verificationCode, codeHash, autoConnect)
        if (uiVisible) {
            return
        }
        val context = appContext ?: return
        mainHandler.post {
            showApprovalNotification(context, name)
            try {
                context.startActivity(approvalIntent(context))
            } catch (_: Exception) {
                // Some Android versions block background activity starts; the
                // heads-up notification is the fallback to open the approval sheet.
            }
        }
    }

    /** Clears the pending request and removes the approval notification. */
    fun clear() {
        pending.value = null
        appContext?.let { NotificationManagerCompat.from(it).cancel(NOTIFICATION_ID) }
    }

    private fun approvalIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT,
            )
            putExtra("approval", true)
        }

    @SuppressLint("MissingPermission")
    private fun showApprovalNotification(context: Context, clientName: String) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) {
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Bağlantı istekleri",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Cihaz bağlantı onay istekleri"
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            manager.createNotificationChannel(channel)
        }
        val launch = approvalIntent(context)
        val pendingIntent = PendingIntent.getActivity(
            context,
            1,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(AppLanguage.tr("Bağlantı isteği"))
            .setContentText(AppLanguage.tr(Keys.K094_CLIENT_BA_LANMAK_ISTIYOR, clientName))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setFullScreenIntent(pendingIntent, true)
            .setTimeoutAfter(180_000)
            .build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Notification permission was revoked; the UI still shows the sheet
            // whenever NearMount is opened.
        }
    }
}
