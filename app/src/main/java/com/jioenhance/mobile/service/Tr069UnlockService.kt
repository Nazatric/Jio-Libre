package com.jioenhance.mobile.service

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
import com.jioenhance.mobile.MainActivity
import com.jioenhance.mobile.R
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Foreground service that hosts the local CWMP diagnostic server.
 *
 * The service is intentionally bound to an authorised lab use case: it never impersonates the
 * carrier's ACS, it never disables device access controls and it reports every exchange it sees
 * back to the UI through [events].
 */
class Tr069UnlockService : Service() {

    private var server: Tr069CwmpServer? = null

    private val _events = MutableSharedFlow<CwmpServerEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<CwmpServerEvent> = _events.asSharedFlow()

    private val _state = MutableSharedFlow<ServiceState>(extraBufferCapacity = 8)
    val state: SharedFlow<ServiceState> = _state.asSharedFlow()

    enum class ServiceState { IDLE, RUNNING, FAILED }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopServer()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> startServer(intent)
        }
        return START_STICKY
    }

    private fun startServer(intent: Intent?) {
        val config = intent?.let { CwmpConfigStore.fromIntent(it) }
            ?: CwmpConfigStore.toConfig(CwmpConfigStore.SerializedConfig())
        val instance = Tr069CwmpServer(config) { event ->
            _events.tryEmit(event)
        }
        server = instance
        instance.start()
        _state.tryEmit(ServiceState.RUNNING)
        startForegroundCompat()
    }

    private fun stopServer() {
        server?.stop("Stopped from the app")
        server = null
        _state.tryEmit(ServiceState.IDLE)
    }

    private fun startForegroundCompat() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.tr069_channel_name))
            .setContentText(getString(R.string.tr069_channel_desc))
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.tr069_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.tr069_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopServer()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "jioenhance_tr069"
        private const val NOTIFICATION_ID = 4711
        const val ACTION_STOP = "com.jioenhance.mobile.action.STOP_TR069"

        fun start(context: Context, config: CwmpConfigStore.SerializedConfig) {
            val intent = Intent(context, Tr069UnlockService::class.java).apply {
                putExtra(CwmpConfigStore.EXTRA_PAYLOAD, CwmpConfigStore.encode(config))
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, Tr069UnlockService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
