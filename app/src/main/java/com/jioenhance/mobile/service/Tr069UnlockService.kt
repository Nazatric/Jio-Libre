package com.jioenhance.mobile.service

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
import androidx.core.app.NotificationCompat
import com.jioenhance.mobile.R
import com.jioenhance.mobile.StbConstants
import com.jioenhance.mobile.data.AppPrefs
import com.jioenhance.mobile.data.StbModel
import com.jioenhance.mobile.data.TlsChain
import com.jioenhance.mobile.data.UnlockBus
import com.jioenhance.mobile.data.UnlockSnapshot
import com.jioenhance.mobile.network.CwmpEngine
import com.jioenhance.mobile.network.CwmpListener
import com.jioenhance.mobile.network.CwmpTlsServer
import com.jioenhance.mobile.network.NetProbe
import com.jioenhance.mobile.network.PemKeyStoreLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class Tr069UnlockService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val failures = AtomicInteger(0)
    private val swapDone = AtomicBoolean(false)

    private lateinit var model: StbModel
    private var ports: List<Int> = DEFAULT_PORTS.toList()
    private var engine: CwmpEngine? = null
    private var server: CwmpTlsServer? = null
    private var unlockJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    @Volatile
    private var activeChain: TlsChain = TlsChain.RILROOTCA

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val prefs = AppPrefs(this)
        model = StbModel.fromName(intent?.getStringExtra(EXTRA_MODEL) ?: prefs.modelName)
        val requestedChain = intent?.getStringExtra(EXTRA_CHAIN)
            ?.let { name -> TlsChain.entries.firstOrNull { it.name == name } }
        activeChain = requestedChain ?: model.chain
        val requested = intent?.getIntArrayExtra(EXTRA_PORTS)
            ?.filter { it in 1024..65535 }
            ?.takeIf { it.isNotEmpty() }
            ?: DEFAULT_PORTS.toList()
        ports = requested

        // A second Start (or a chain override) re-enters the same instance.
        // Stop the old listeners and job first so two servers never share the ports.
        server?.stop()
        server = null
        engine = null
        unlockJob?.cancel()
        failures.set(0)
        swapDone.set(false)

        startForegroundCompat()
        unlockJob = scope.launch { runUnlock() }
        return START_NOT_STICKY
    }

    private suspend fun runUnlock() {
        UnlockBus.reset()
        UnlockBus.update {
            it.copy(
                running = true,
                chain = activeChain,
                stage = UnlockSnapshot.STAGE_SERVER
            )
        }
        UnlockBus.log(
            "[UNLOCK] Starting for ${model.display} with the ${activeChain.label} chain"
        )
        acquireLocks()

        val loaded = try {
            loadChain(activeChain)
        } catch (error: Exception) {
            fail("Could not load ${activeChain.label} chain: ${error.message}")
            return
        }

        val cwmpEngine = CwmpEngine(
            preferredRoot = when (activeChain) {
                TlsChain.RILROOTCA -> CwmpEngine.ROOT_JSTB
                TlsChain.EMUDHRA -> CwmpEngine.ROOT_JIOSTB
            },
            log = { UnlockBus.log(it) },
            listener = object : CwmpListener {
                override fun onInform() {
                    UnlockBus.stage(UnlockSnapshot.STAGE_INFORM)
                }

                override fun onUsbDebuggingSet() {
                    UnlockBus.stage(UnlockSnapshot.STAGE_INJECTED)
                    UnlockBus.log("[UNLOCK] USBDebugging is set. ADB should come up shortly.")
                }

                override fun onSessionComplete() {
                    UnlockBus.stage(UnlockSnapshot.STAGE_INJECTED)
                }
            }
        )
        engine = cwmpEngine

        val tlsServer = CwmpTlsServer(
            engine = cwmpEngine,
            log = { UnlockBus.log(it) },
            onClientAddress = { address ->
                if (address.isNotBlank() && address != "127.0.0.1") {
                    AppPrefs(applicationContext).stbIp = address
                    UnlockBus.update { it.copy(stbIp = address) }
                }
            },
            onHandshakeSuccess = {
                failures.set(0)
                UnlockBus.stage(UnlockSnapshot.STAGE_TLS)
            },
            onHandshakeFailure = { error -> onTlsFailure(error) }
        )
        server = tlsServer

        val bound = tlsServer.start(loaded.context, ports)
        if (bound.isEmpty()) {
            fail("No CWMP port could be opened. Check that nothing else is using 8443, 9443 or 7443.")
            return
        }

        UnlockBus.update { it.copy(ports = bound) }
        UnlockBus.log(
            "[UNLOCK] ${activeChain.label} chain loaded " +
                "(${loaded.certificates.size} certificates on ports ${bound.joinToString()})"
        )
        UnlockBus.log("[UNLOCK] Point acs.oss.jio.com at this phone with the NextDNS rewrite.")

        startProbeLoop()
    }

    private fun loadChain(chain: TlsChain) =
        assets.open(chain.assetPath).use { PemKeyStoreLoader.load(it.readBytes()) }

    private fun onTlsFailure(error: Throwable) {
        failures.incrementAndGet()
        UnlockBus.update { it.copy(tlsRejections = it.tlsRejections + 1) }
        val message = error.message.orEmpty()

        if (failures.get() < TLS_FAILURE_THRESHOLD) return

        if (swapDone.compareAndSet(false, true)) {
            scope.launch { swapChain() }
        } else {
            UnlockBus.update { it.copy(patchedFirmwareSuspected = true) }
            UnlockBus.log(
                "[TLS] Both chains were rejected ($message). If Settings > About shows " +
                    "STB-JHSD200-11.4.5 (Nov 2026 or newer), the eMudhra/RILROOTCA " +
                    "TR-069 unlock is patched on that firmware."
            )
        }
    }

    private suspend fun swapChain() {
        val alternate =
            if (activeChain == TlsChain.RILROOTCA) TlsChain.EMUDHRA else TlsChain.RILROOTCA
        UnlockBus.log("[TLS] Rejected ${activeChain.label}; hot-swapping to ${alternate.label}")
        failures.set(0)

        val loaded = try {
            loadChain(alternate)
        } catch (error: Exception) {
            fail("Could not load ${alternate.label} chain: ${error.message}")
            return
        }

        val current = server ?: return
        current.stop()
        UnlockBus.update {
            it.copy(chain = alternate, stage = UnlockSnapshot.STAGE_SERVER)
        }
        activeChain = alternate

        val bound = current.start(loaded.context, ports)
        if (bound.isEmpty()) {
            fail("Could not reopen the CWMP ports after the chain swap.")
            return
        }
        UnlockBus.log(
            "[TLS] ${alternate.label} chain active " +
                "(${loaded.certificates.size} certificates)"
        )
    }

    private fun startProbeLoop() {
        scope.launch {
            var waitingLogged = false
            while (isActive && UnlockBus.state.value.running) {
                val address = UnlockBus.state.value.stbIp
                    ?: AppPrefs(applicationContext).stbIp
                if (address.isBlank()) {
                    if (!waitingLogged) {
                        UnlockBus.log(
                            "[ADB] Waiting for the STB to contact the ACS so its IP can be learned."
                        )
                        waitingLogged = true
                    }
                } else {
                    waitingLogged = false
                    val open = NetProbe.isTcpOpen(address, StbConstants.ADB_PORT, 1_200)
                    if (open && !UnlockBus.state.value.adbOpen) {
                        UnlockBus.log("[ADB] Port 5555 is open on $address. Accept the debugging prompt on the TV.")
                        UnlockBus.update {
                            it.copy(adbOpen = true, stage = UnlockSnapshot.STAGE_ADB_OPEN)
                        }
                    } else if (!open && UnlockBus.state.value.adbOpen) {
                        UnlockBus.update { it.copy(adbOpen = false) }
                    }
                }
                delay(2_500)
            }
        }
    }

    private fun fail(message: String) {
        UnlockBus.log("[UNLOCK] $message")
        UnlockBus.update {
            it.copy(running = false, lastError = message)
        }
        releaseLocks()
        stopSelf()
    }

    private fun acquireLocks() {
        try {
            if (wakeLock == null) {
                val power = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = power.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "JioLibre:tr069"
                ).apply { setReferenceCounted(false); acquire() }
            }
            if (wifiLock == null) {
                val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                wifiLock = wifi.createWifiLock(
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                    "JioLibre:wifi"
                ).apply { setReferenceCounted(false); acquire() }
            }
        } catch (error: Exception) {
            UnlockBus.log("[UNLOCK] Could not acquire wake locks: ${error.message}")
        }
    }

    private fun releaseLocks() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        wifiLock = null
    }

    private fun startForegroundCompat() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Jio Libre unlock server",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Keeps the TR-069 unlock server running" }
            manager.createNotificationChannel(channel)
        }

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, Tr069UnlockService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_unlock)
            .setContentTitle("Jio Libre unlock server active")
            .setContentText("Listening on 8443, 9443 and 7443 for your Jio STB")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "Stop", stopIntent)
            .build()

        startForeground(NOTIFICATION_ID, notification)
    }

    override fun onDestroy() {
        scope.cancel()
        server?.stop()
        server = null
        engine = null
        releaseLocks()
        UnlockBus.update { it.copy(running = false) }
        UnlockBus.log("[UNLOCK] Server stopped")
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.jioenhance.mobile.action.START_TR069"
        const val ACTION_STOP = "com.jioenhance.mobile.action.STOP_TR069"
        const val EXTRA_MODEL = "model"
        const val EXTRA_PORTS = "ports"
        const val EXTRA_CHAIN = "chain"
        const val CHANNEL_ID = "tr069_unlock"
        const val NOTIFICATION_ID = 8443
        private const val TLS_FAILURE_THRESHOLD = 2
        val DEFAULT_PORTS = intArrayOf(
            StbConstants.CWMP_PORT_PRIMARY,
            StbConstants.CWMP_PORT_SECONDARY,
            StbConstants.CWMP_PORT_ALT
        )

        fun start(
            context: Context,
            model: StbModel,
            ports: IntArray = DEFAULT_PORTS,
            chainOverride: TlsChain? = null
        ) {
            val intent = Intent(context, Tr069UnlockService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_MODEL, model.name)
                .putExtra(EXTRA_PORTS, ports)
            if (chainOverride != null) intent.putExtra(EXTRA_CHAIN, chainOverride.name)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, Tr069UnlockService::class.java))
        }
    }
}
