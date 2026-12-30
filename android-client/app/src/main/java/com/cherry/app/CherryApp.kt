package com.cherry.app

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.memory.MemoryCache
import com.cherry.app.data.CherryRepository
import com.cherry.app.data.local.CherryDatabase
import com.cherry.app.data.local.PreferencesStore
import com.cherry.app.data.remote.SyncClient
import com.cherry.app.domain.LocalRatingEngine
import com.cherry.app.media.SoundEffects
import com.cherry.app.reminders.ReminderScheduler
import com.cherry.app.sync.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class CherryGraph(context: Context) {
    val db: CherryDatabase = CherryDatabase.get(context)
    val prefs: PreferencesStore = PreferencesStore(context)
    val syncClient: SyncClient = SyncClient()
    val ratingEngine: LocalRatingEngine = LocalRatingEngine(db)
    val sfx: SoundEffects = SoundEffects(context, prefs)
    val repository: CherryRepository = CherryRepository(
        context = context.applicationContext,
        db = db,
        prefs = prefs,
        syncClient = syncClient,
        ratingEngine = ratingEngine,
    )
}

class CherryApp : Application(), ImageLoaderFactory {
    lateinit var graph: CherryGraph
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var debounceSyncJob: Job? = null
    private val activeVpnNetworks = ConcurrentHashMap.newKeySet<Network>()

    fun triggerInstantSync(delayMs: Long = 300L, isBackground: Boolean = false) {
        debounceSyncJob?.cancel()
        debounceSyncJob = appScope.launch {
            if (delayMs > 0L) delay(delayMs)
            graph.repository.syncNowWithStatus(isBackground = isBackground)
        }
    }

    private fun registerNetworkCallbacks() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val caps = cm.getNetworkCapabilities(network)
                val isVpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
                if (isVpn) {
                    val wasNew = activeVpnNetworks.add(network)
                    if (wasNew) {
                        // Fire once on VPN connect transition: both in-process & durable WorkManager sync
                        triggerInstantSync(delayMs = 900L, isBackground = true)
                        SyncWorker.enqueueImmediate(this@CherryApp, graph.prefs.serverUrl.value)
                    }
                } else if (!SyncWorker.isTailscaleUrl(graph.prefs.serverUrl.value)) {
                    triggerInstantSync(delayMs = 900L, isBackground = true)
                }
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    // Only sync ONCE when a network newly becomes a VPN (avoid capability-change spam!)
                    val wasNew = activeVpnNetworks.add(network)
                    if (wasNew) {
                        triggerInstantSync(delayMs = 900L, isBackground = true)
                        SyncWorker.enqueueImmediate(this@CherryApp, graph.prefs.serverUrl.value)
                    }
                } else {
                    activeVpnNetworks.remove(network)
                }
            }

            override fun onLost(network: Network) {
                val removedVpn = activeVpnNetworks.remove(network)
                if (removedVpn && activeVpnNetworks.isEmpty()) {
                    graph.prefs.setSyncState(connected = false, status = "Tailscale disconnected")
                    // Re-arm a durable VPN-constrained background sync for the next time Tailscale connects
                    SyncWorker.enqueueWhenTailscaleConnected(this@CherryApp, graph.prefs.serverUrl.value)
                }
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(callback) }
        // Explicitly watch VPN transport (Tailscale often does not advertise NET_CAPABILITY_INTERNET)
        runCatching {
            val vpnRequest = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            cm.registerNetworkCallback(vpnRequest, callback)
        }
    }

    override fun onCreate() {
        super.onCreate()
        graph = CherryGraph(this)
        ReminderScheduler.ensureChannels(this)
        com.cherry.app.reminders.TaskAlarmStore.init(this)
        com.cherry.app.reminders.DailyDigestScheduler.scheduleNext(this)
        SyncWorker.schedulePeriodic(this)
        SyncWorker.enqueueWhenTailscaleConnected(this, graph.prefs.serverUrl.value)
        registerNetworkCallbacks()

        // Background-safe startup: NEVER fabricate a user login (app_open) from Application.onCreate(),
        // because WorkManager, alarms, and boot receivers also instantiate CherryApp in the background.
        appScope.launch {
            graph.repository.purgeExpiredPeriodReminders()
            if (SyncWorker.isTailscaleConnected(this@CherryApp) ||
                !SyncWorker.isTailscaleUrl(graph.prefs.serverUrl.value)
            ) {
                graph.repository.syncNowWithStatus(isBackground = true)
            }
        }
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.20)
                    .build()
            }
            .components {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .allowHardware(true)
            .crossfade(false)
            .build()
}
