package com.trolldroid.helper

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.trolldroid.helper.adb.WirelessAdbBootstrap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class HelperAdbMonitorService : Service() {
    private lateinit var bootstrap: WirelessAdbBootstrap
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        bootstrap = WirelessAdbBootstrap(this)
        Companion.mutableStatus.value = "Searching for Wireless Debugging ADB connection"
        startForeground(
            NOTIFICATION_ID,
            buildNotification(bootstrap.status.value),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        )
        scope.launch {
            bootstrap.status.collect { status ->
                Companion.mutableStatus.value = status
                notifications.notify(NOTIFICATION_ID, buildNotification(status))
            }
        }
        bootstrap.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                bootstrap.close()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_START, ACTION_RETRY -> bootstrap.retryConnection()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        bootstrap.close()
        scope.cancel()
        notifications.cancel(NOTIFICATION_ID)
        Companion.mutableStatus.value = "Helper monitor stopped"
        super.onDestroy()
    }

    private fun buildNotification(status: String): Notification {
        val paired = bootstrap.paired
        val transportFailed = status.startsWith("Could not connect to Wireless Debugging")
        val binderFailed = status.startsWith("Could not bind to Helper Server Binder")
        val failed = transportFailed || binderFailed
        val running = status.contains("running as UID 2000", ignoreCase = true)
        val title = when {
            transportFailed -> "Could not connect to Wireless Debugging"
            binderFailed -> "Could not bind to Helper Server Binder"
            running -> "Helper server running as UID 2000"
            !paired -> "Helper pairing required"
            else -> "Searching for Helper server connection"
        }
        val text = when {
            transportFailed -> status.removePrefix("Could not connect to Wireless Debugging. ").take(180)
            binderFailed -> status.removePrefix("Could not bind to Helper Server Binder. ").take(180)
            running -> "TrollDroid can connect to the Helper Binder now."
            !paired -> "Open Helper and choose Pair with Wireless Debugging."
            else -> status.take(180)
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.trolldroid_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(!failed && !running)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (failed) {
            val retryIntent = PendingIntent.getService(
                this, REQUEST_RETRY,
                Intent(this, HelperAdbMonitorService::class.java).setAction(ACTION_RETRY),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(android.R.drawable.ic_popup_sync, "Retry", retryIntent)
        }

        if (!running) {
            val stopIntent = PendingIntent.getService(
                this, REQUEST_STOP,
                Intent(this, HelperAdbMonitorService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop searching", stopIntent)
        }
        return builder.build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notifications.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Wireless ADB Helper", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    companion object {
        private const val CHANNEL_ID = "helper_wireless_adb"
        const val NOTIFICATION_ID = 7101
        private const val REQUEST_STOP = 7103
        private const val REQUEST_RETRY = 7104
        const val ACTION_STOP = "com.trolldroid.helper.action.STOP_ADB_SEARCH"
        const val ACTION_START = "com.trolldroid.helper.action.START_ADB_SEARCH"
        const val ACTION_RETRY = "com.trolldroid.helper.action.RETRY_ADB"

        fun stopForPairing(context: Context) {
            context.stopService(Intent(context, HelperAdbMonitorService::class.java))
            context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        }

        internal val mutableStatus = MutableStateFlow("Helper monitor stopped")
        val status: StateFlow<String> = mutableStatus.asStateFlow()
    }
}
