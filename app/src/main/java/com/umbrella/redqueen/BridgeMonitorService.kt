package com.umbrella.redqueen

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import android.widget.RemoteViews
import kotlinx.coroutines.*

/**
 * BridgeMonitorService — Persistent foreground service that monitors the Hermes
 * desktop bridge connection and shows a notification with live status.
 *
 * Pings the server every 30 seconds and updates the notification accordingly.
 * Runs until the app process is killed or the service is explicitly stopped.
 */
class BridgeMonitorService : Service() {

    companion object {
        private const val TAG = "RQ-Monitor"
        private const val CHANNEL_ID = "hermes_bridge_monitor"
        private const val NOTIFICATION_ID = 9668
        private const val PING_INTERVAL_MS = 30_000L

        /** Whether the monitor service is currently running. Read by the tile. */
        @Volatile
        var isRunning: Boolean = false
            private set

        /** Start the monitor service. Safe to call even if already running. */
        fun start(context: Context) {
            val intent = Intent(context, BridgeMonitorService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        /** Stop the monitor service. */
        fun stop(context: Context) {
            context.stopService(Intent(context, BridgeMonitorService::class.java))
        }
    }

    private lateinit var hermesClient: HermesClient
    private lateinit var notificationManager: NotificationManager
    private var isServiceRunning = false
    private var isPinging = false
    private var lastStatus: String = "Initializing…"
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    override fun onCreate() {
        super.onCreate()
        hermesClient = HermesClient(this)
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createNotificationChannel()
        Log.d(TAG, "BridgeMonitorService created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!isServiceRunning) {
            isServiceRunning = true
            isRunning = true
            val notification = buildNotification("Connecting…", "Red Queen · Bridge Monitor", false)
            try {
                startForeground(NOTIFICATION_ID, notification)
                startMonitoring()
                Log.d(TAG, "BridgeMonitorService started in foreground")
            } catch (e: Exception) {
                Log.e(TAG, "startForeground failed — notifications likely denied", e)
                isServiceRunning = false
                isRunning = false
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isServiceRunning = false
        isRunning = false
        scope.cancel()
        Log.d(TAG, "BridgeMonitorService destroyed")
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val importance = hermesClient.getNotificationImportance()
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.bridge_monitor_channel_name),
                importance
            ).apply {
                description = getString(R.string.bridge_monitor_channel_desc)
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun startMonitoring() {
        scope.launch {
            while (isActive && isServiceRunning) {
                if (!isPinging) {
                    isPinging = true
                    try {
                        hermesClient.ping { success, message ->
                            try {
                                val newStatus = if (success) "Connected" else "Disconnected"
                                if (newStatus != lastStatus) {
                                    lastStatus = newStatus
                                    val title = if (success) "Hive Online"
                                               else "Hive Connection Lost"
                                    val body = if (success) message else "Server unreachable — $message"
                                    updateNotification(title, body, success)
                                    Log.d(TAG, "Bridge status changed: $newStatus — $message")
                                }
                            } finally {
                                isPinging = false
                            }
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Ping error in monitor loop", e)
                        isPinging = false
                    }
                }
                delay(PING_INTERVAL_MS)
            }
        }
    }

    private var notificationViews: RemoteViews? = null
    private val dotGreen = 0xFF00FF41.toInt()
    private val dotRed = 0xFFFF4444.toInt()

    private fun buildNotification(title: String, body: String, isConnected: Boolean): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dotColor = if (isConnected) dotGreen else dotRed
        notificationViews = RemoteViews(packageName, R.layout.notification_bridge_monitor).apply {
            setTextViewText(R.id.notifTitle, title)
            setTextViewText(R.id.notifStatus, body)
            setInt(R.id.notifDot, "setBackgroundColor", dotColor)
        }

        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_bridge)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setCustomContentView(notificationViews)
            .setPriority(Notification.PRIORITY_LOW)
            .setCategory(Notification.CATEGORY_SERVICE)

        return builder.build()
    }

    private fun updateNotification(title: String, body: String, isConnected: Boolean) {
        val notification = buildNotification(title, body, isConnected)
        notificationManager.notify(NOTIFICATION_ID, notification)
    }
}
