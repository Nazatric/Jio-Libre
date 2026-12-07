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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

/**
 * Foreground service that hosts the local CWMP server the set-top box talks to.
 *
 * The service presents the upstream TLS identity for `acs.oss.jio.com` and automatically switches
 * to the second identity when the box refuses the first one with TLS alert 48
 * (`certificate_unknown`).
 */
class Tr069UnlockService : Service() {

    private var server: Tr069CwmpServer? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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
            else -> startServer()
        }
        return START_STICKY
    }

    private fun startServer() {
        if (server?.isRunning == true) return
        startForegroundCompat()
        scope.launch {
            val provider = TlsIdentityProvider(applicationContext)
            val identities = provider.loadIdentities()
            val config = CwmpServerConfig(
                tlsPorts = CwmpConfigStore.DEFAULT_TLS_PORTS,
                bindAddress = "0.0.0.0",
                identity = identities.firstOrNull()?.identity,
                fallbackIdentities = identities.drop(1).map { it.identity },
                adbProbePort = CwmpConfigStore.DEFAULT_ADB_PROBE_PORT,
            )
            if (identities.isEmpty()) {
                _state.tryEmit(ServiceState.FAILED)
                _events.tryEmit(
                    CwmpServerEvent.Failure(
                        "No TLS identity is available, so the local server cannot be started.",
                    ),
                )
                return@launch
            }
            val instance = Tr069CwmpServer(config) { event -> _events.tryEmit(event) }
            server = instance
            instance.start()
            _state.tryEmit(ServiceState.RUNNING)
        }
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
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "jioenhance_tr069"
        private const val NOTIFICATION_ID = 4711
        const val ACTION_STOP = "com.jioenhance.mobile.action.STOP_TR069"

        fun start(context: Context) {
            val intent = Intent(context, Tr069UnlockService::class.java)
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
