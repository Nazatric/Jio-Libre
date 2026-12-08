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
import com.jioenhance.mobile.network.NextDnsApiClient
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
    private var localDnsResponder: LocalDnsResponder? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _events = MutableSharedFlow<CwmpServerEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<CwmpServerEvent> = _events.asSharedFlow()

    private fun emit(event: CwmpServerEvent) {
        _events.tryEmit(event)
        CwmpEventBus.publish(event)
    }

    private val _state = MutableSharedFlow<ServiceState>(extraBufferCapacity = 8)
    val state: SharedFlow<ServiceState> = _state.asSharedFlow()

    private fun emitState(state: ServiceState) {
        _state.tryEmit(state)
        CwmpEventBus.publishState(state)
    }

    enum class ServiceState { IDLE, RUNNING, FAILED }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopServer()
                stopLocalDns()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START_LOCAL_DNS -> {
                startLocalDns(intent)
                return START_STICKY
            }
            ACTION_STOP_LOCAL_DNS -> {
                stopLocalDns()
                return START_STICKY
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
                emitState(ServiceState.FAILED)
                emit(
                    CwmpServerEvent.Failure(
                        "No TLS identity is available, so the local server cannot be started.",
                    ),
                )
                return@launch
            }
            val instance = Tr069CwmpServer(config) { event -> emit(event) }
            server = instance
            instance.start()
            emitState(ServiceState.RUNNING)
        }
    }

    /**
     * Starts the phone's own DNS responder on the hotspot address.
     *
     * When the phone is the hotspot it is also the DNS server of everything that joins it, so a
     * responder there answers the provisioning lookup with the phone's own address.
     */
    private fun startLocalDns(intent: Intent) {
        startForegroundCompat()
        val address = intent.getStringExtra(EXTRA_DNS_ADDRESS).orEmpty()
        if (address.isBlank()) {
            emit(
                CwmpServerEvent.LocalDnsResponderState(
                    running = false,
                    note = "No hotspot address is known yet, so the phone cannot answer DNS.",
                ),
            )
            return
        }
        val target = intent.getStringExtra(EXTRA_DNS_TARGET)?.takeIf { it.isNotBlank() } ?: address
        val responder = localDnsResponder ?: LocalDnsResponder(
            bindAddress = address,
            rewriteTarget = target,
            rewrittenHosts = setOf(NextDnsApiClient.ACS_REDIRECT_HOSTNAME),
        ).also { localDnsResponder = it }

        val error = responder.start()
        if (error == null) {
            emit(
                CwmpServerEvent.LocalDnsResponderState(
                    running = true,
                    note = "The phone answers DNS on $address and sends the box to itself.",
                ),
            )
        } else {
            emit(CwmpServerEvent.LocalDnsResponderState(running = false, note = error))
        }
    }

    private fun stopLocalDns() {
        localDnsResponder?.stop()
        localDnsResponder = null
        emit(
            CwmpServerEvent.LocalDnsResponderState(
                running = false,
                note = "The phone stopped answering DNS.",
            ),
        )
    }

    private fun stopServer() {
        server?.stop("Stopped from the app")
        server = null
        emitState(ServiceState.IDLE)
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
        stopLocalDns()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "jioenhance_tr069"
        private const val NOTIFICATION_ID = 4711
        const val ACTION_STOP = "com.jioenhance.mobile.action.STOP_TR069"
        const val ACTION_START_LOCAL_DNS = "com.jioenhance.mobile.action.START_LOCAL_DNS"
        const val ACTION_STOP_LOCAL_DNS = "com.jioenhance.mobile.action.STOP_LOCAL_DNS"
        const val EXTRA_DNS_ADDRESS = "com.jioenhance.mobile.extra.DNS_ADDRESS"
        const val EXTRA_DNS_TARGET = "com.jioenhance.mobile.extra.DNS_TARGET"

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

        /** Starts the phone's own DNS responder on the hotspot address. */
        fun startLocalDns(context: Context, address: String, target: String) {
            val intent = Intent(context, Tr069UnlockService::class.java).apply {
                action = ACTION_START_LOCAL_DNS
                putExtra(EXTRA_DNS_ADDRESS, address)
                putExtra(EXTRA_DNS_TARGET, target)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        /** Stops the phone's own DNS responder. */
        fun stopLocalDns(context: Context) {
            val intent = Intent(context, Tr069UnlockService::class.java).apply {
                action = ACTION_STOP_LOCAL_DNS
            }
            context.startService(intent)
        }
    }
}
