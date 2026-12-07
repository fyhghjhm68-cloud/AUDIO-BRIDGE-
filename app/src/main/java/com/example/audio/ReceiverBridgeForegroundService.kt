package com.example.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Foreground service (`mediaPlayback`) that keeps AudioBridge receiving network PCM audio
 * and routing it to a connected Bluetooth A2DP or wired speaker even when the phone screen is locked.
 */
class ReceiverBridgeForegroundService : Service() {
    companion object {
        const val ACTION_START_BRIDGE = "com.example.audio.ACTION_START_BRIDGE"
        const val ACTION_STOP_BRIDGE = "com.example.audio.ACTION_STOP_BRIDGE"
        const val EXTRA_PORT = "extra_port"
        private const val CHANNEL_ID = "audiobridge_stream_channel"
        private const val NOTIFICATION_ID = 1042

        fun start(context: Context, port: Int = AudioProtocol.DEFAULT_STREAM_PORT) {
            val intent =
                Intent(context, ReceiverBridgeForegroundService::class.java).apply {
                    action = ACTION_START_BRIDGE
                    putExtra(EXTRA_PORT, port)
                }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent =
                Intent(context, ReceiverBridgeForegroundService::class.java).apply {
                    action = ACTION_STOP_BRIDGE
                }
            context.startService(intent)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var notificationUpdateJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_BRIDGE -> {
                stopBridgeAndService()
                return START_NOT_STICKY
            }
            ACTION_START_BRIDGE, null -> {
                val port = intent?.getIntExtra(EXTRA_PORT, AudioProtocol.DEFAULT_STREAM_PORT)
                    ?: AudioProtocol.DEFAULT_STREAM_PORT
                promoteToForeground()
                acquireLocks()
                val locator = AudioBridgeLocator.getInstance(applicationContext)
                locator.receiverEngine.setForegroundActive(true)
                locator.receiverEngine.start(port)
                locator.discoveryService.startAdvertising(port = port, role = DeviceRole.MOBILE_BRIDGE)
                observeStateForNotification()
                return START_STICKY
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        notificationUpdateJob?.cancel()
        releaseLocks()
        val locator = AudioBridgeLocator.getInstance(applicationContext)
        locator.discoveryService.stopAdvertising()
        locator.receiverEngine.stop()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun stopBridgeAndService() {
        val locator = AudioBridgeLocator.getInstance(applicationContext)
        locator.discoveryService.stopAdvertising()
        locator.receiverEngine.stop()
        releaseLocks()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun promoteToForeground() {
        ensureNotificationChannel()
        val notification =
            buildNotification(
                title = "AudioBridge Speaker Active",
                subtitle = "Listening for desktop audio • Screen-lock bridging enabled",
            )
        val serviceType =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                0
            }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
    }

    private fun observeStateForNotification() {
        notificationUpdateJob?.cancel()
        val locator = AudioBridgeLocator.getInstance(applicationContext)
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationUpdateJob =
            serviceScope.launch {
                combine(
                    locator.receiverEngine.state,
                    locator.outputMonitor.activeRoute,
                ) { receiverState, route ->
                    val title =
                        when (receiverState.status) {
                            StreamStatus.STREAMING ->
                                "Streaming • ${receiverState.totalBridgeLatencyMs} ms (${receiverState.jitterStats.mode.shortLabel})"
                            StreamStatus.LISTENING ->
                                "Bridge Ready on :${receiverState.listenPort}"
                            StreamStatus.ERROR ->
                                "Bridge Error"
                            StreamStatus.IDLE ->
                                "AudioBridge"
                        }
                    val subtitle =
                        when (receiverState.status) {
                            StreamStatus.STREAMING ->
                                "${route.label} • From ${receiverState.connectedPeerAddress ?: "Host"}"
                            else -> route.label
                        }
                    title to subtitle
                }.collect { (title, subtitle) ->
                    nm.notify(NOTIFICATION_ID, buildNotification(title, subtitle))
                }
            }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel =
                    NotificationChannel(
                        CHANNEL_ID,
                        getString(R.string.notification_channel_name),
                        NotificationManager.IMPORTANCE_LOW,
                    ).apply {
                        description = getString(R.string.notification_channel_desc)
                        setShowBadge(false)
                    }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(title: String, subtitle: String): Notification {
        val openAppIntent =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val stopIntent =
            PendingIntent.getService(
                this,
                1,
                Intent(this, ReceiverBridgeForegroundService::class.java).apply {
                    action = ACTION_STOP_BRIDGE
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(
                0,
                getString(R.string.notification_action_stop),
                stopIntent,
            )
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (wakeLock == null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AudioBridge::BridgeWakeLock")
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(6 * 60 * 60 * 1000L)
            }
        }
        runCatching {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val mode =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
            if (wifiLock == null) {
                wifiLock = wm.createWifiLock(mode, "AudioBridge::BridgeWifiLock")
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        }
    }

    private fun releaseLocks() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
    }
}
