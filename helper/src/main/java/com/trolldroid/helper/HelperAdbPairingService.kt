package com.trolldroid.helper

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.trolldroid.helper.adb.AdbKey
import com.trolldroid.helper.adb.AdbMdns
import com.trolldroid.helper.adb.AdbPairingClient
import com.trolldroid.helper.adb.PreferenceAdbKeyStore
import java.net.ConnectException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HelperAdbPairingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private var adbMdns: AdbMdns? = null
    private var started = false

    private val observer = androidx.lifecycle.Observer<Int> { port ->
        Log.i(TAG, "Pairing service port discovered: $port")
        if (port !in 1..65535) return@Observer

        // The port is put in the PendingIntent because this service can be recreated before reply.
        notifications.notify(NOTIFICATION_ID, createInputNotification(port))
    }

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        var beginSearchAfterForeground = false
        val notification = when (intent?.action) {
            ACTION_START -> {
                beginSearchAfterForeground = true
                searchingNotification
            }
            ACTION_REPLY -> {
                val code = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(REMOTE_INPUT_CODE)?.toString().orEmpty()
                val port = intent.getIntExtra(EXTRA_PAIRING_PORT, -1)
                Log.i(TAG, "Pairing code submitted for captured port $port")
                if (port in 1..65535) {
                    onInput(code, port)
                } else {
                    beginSearchAfterForeground = true
                    searchingNotification
                }
            }
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                null
            }
            else -> return START_NOT_STICKY
        }

        if (notification != null) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        }
        if (beginSearchAfterForeground) startSearch()
        return START_REDELIVER_INTENT
    }

    private fun startSearch() {
        if (started) return
        started = true
        adbMdns = AdbMdns(this, AdbMdns.TLS_PAIRING, observer).apply { start() }
    }

    private fun stopSearch() {
        if (!started) return
        started = false
        adbMdns?.stop()
    }

    private fun onInput(code: String, port: Int): Notification {
        scope.launch(Dispatchers.IO) {
            Log.i(TAG, "Connecting to pairing endpoint 127.0.0.1:$port")
            val result = runCatching {
                val preferences = getSharedPreferences("wireless_adb", Context.MODE_PRIVATE)
                val key = AdbKey(PreferenceAdbKeyStore(preferences), "TrollDroid Helper")
                AdbPairingClient("127.0.0.1", port, code, key).use { it.start() }
            }

            withContext(Dispatchers.Main) {
                val exception = result.exceptionOrNull()
                val success = result.getOrNull() == true
                if (success) {
                    getSharedPreferences("wireless_adb", Context.MODE_PRIVATE)
                        .edit().putBoolean("paired", true).commit()
                    stopSearch()
                    // The monitor notification takes over from here and reports the useful
                    // end-to-end state. A separate success toast becomes misleading if the
                    // shell server subsequently fails to start.
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    runCatching {
                        ContextCompat.startForegroundService(
                            this@HelperAdbPairingService,
                            Intent(this@HelperAdbPairingService, HelperAdbMonitorService::class.java)
                                .setAction(HelperAdbMonitorService.ACTION_START)
                        )
                    }.onFailure { error ->
                        Log.e(TAG, "Could not start the separate TLS connect monitor", error)
                        notifications.notify(
                            NOTIFICATION_ID,
                            resultNotification("Could not start Helper server connection", error.message ?: "Open Helper and retry.")
                        )
                    }
                } else {
                    val detail = when (exception) {
                        is ConnectException -> "Could not connect to 127.0.0.1:$port. ${exception.message.orEmpty()}"
                        else -> exception?.let { "${it.javaClass.simpleName}: ${it.message}" }
                            ?: "Pairing code was rejected by Wireless Debugging."
                    }
                    Log.e(TAG, "Pairing failed on captured port $port: $detail", exception)
                    finishPairing(detail)
                }
                stopSelf()
            }
        }
        return workingNotification
    }

    private fun finishPairing(detail: String) {
        stopForeground(STOP_FOREGROUND_REMOVE)
        notifications.notify(
            NOTIFICATION_ID,
            resultNotification(
                "Wireless Debugging pairing failed",
                detail
            )
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopSearch()
        scope.cancel()
        super.onDestroy()
    }

    private fun replyNotificationAction(port: Int): NotificationCompat.Action {
        val input = RemoteInput.Builder(REMOTE_INPUT_CODE).setLabel("Pairing code").build()
        val intent = replyIntent(port)
        val pendingIntent = PendingIntent.getForegroundService(
            this,
            port,
            intent,
            replyPendingIntentFlags()
        )
        return NotificationCompat.Action.Builder(
            android.R.drawable.ic_menu_send,
            "Enter pairing code",
            pendingIntent
        ).addRemoteInput(input).build()
    }

    private fun createInputNotification(port: Int): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.trolldroid_notification)
            .setContentTitle("Pairing service found")
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(replyNotificationAction(port))
            .build()
    }

    private val searchingNotification: Notification by lazy {
        val stopIntent = PendingIntent.getService(
            this,
            STOP_REQUEST,
            Intent(this, HelperAdbPairingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.trolldroid_notification)
            .setContentTitle("Searching for pairing service")
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop searching", stopIntent)
            .build()
    }

    private val workingNotification: Notification by lazy {
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.trolldroid_notification)
            .setContentTitle("Pairing with Wireless Debugging")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun resultNotification(title: String, text: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.trolldroid_notification)
            .setContentTitle(title)
            .setContentText(text.take(180))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.take(500)))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()

    private fun replyIntent(port: Int) =
        Intent(this, HelperAdbPairingService::class.java)
            .setAction(ACTION_REPLY)
            // PendingIntent identity includes data, so one discovery can never overwrite another.
            .setData(Uri.parse("trolldroid-helper://pair/$port"))
            .putExtra(EXTRA_PAIRING_PORT, port)

    private fun replyPendingIntentFlags(): Int = PendingIntent.FLAG_UPDATE_CURRENT or
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notifications.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Wireless ADB pairing", NotificationManager.IMPORTANCE_HIGH).apply {
                    setSound(null, null)
                    setShowBadge(false)
                    setAllowBubbles(false)
                }
            )
        }
    }

    companion object {
        private const val TAG = "HelperAdbPairing"
        const val ACTION_START = "com.trolldroid.helper.action.START_PAIRING"
        const val ACTION_STOP = "com.trolldroid.helper.action.STOP_PAIRING"
        private const val ACTION_REPLY = "com.trolldroid.helper.action.REPLY_PAIRING_CODE"
        private const val CHANNEL_ID = "helper_wireless_adb_pairing"
        private const val NOTIFICATION_ID = 7100
        private const val STOP_REQUEST = 7102
        private const val REMOTE_INPUT_CODE = "wireless_pairing_code"
        private const val EXTRA_PAIRING_PORT = "wireless_pairing_port"
    }
}
