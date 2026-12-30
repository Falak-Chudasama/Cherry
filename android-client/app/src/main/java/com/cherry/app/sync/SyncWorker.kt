package com.cherry.app.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.cherry.app.CherryApp
import com.cherry.app.data.SyncResult
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.URI
import java.util.concurrent.TimeUnit

class SyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val graph = (applicationContext as? CherryApp)?.graph ?: return Result.success()
        return when (graph.repository.syncNowWithStatus(isBackground = true)) {
            SyncResult.Synced -> Result.success()
            SyncResult.SkippedNoTailscale -> Result.success() // Wait quietly for Tailscale VPN
            is SyncResult.Offline -> if (runAttemptCount < 3) Result.retry() else Result.success()
        }
    }

    companion object {
        private const val PERIODIC_WORK = "cherry_periodic_sync"
        private const val IMMEDIATE_WORK = "cherry_immediate_sync"
        private const val VPN_WAIT_WORK = "cherry_vpn_connect_sync"

        fun isTailscaleUrl(url: String): Boolean {
            val host = runCatching { URI(url.trim()).host?.lowercase().orEmpty() }.getOrDefault("")
            if (host.endsWith(".ts.net")) return true
            val parts = host.split('.')
            if (parts.size == 4) {
                val a = parts[0].toIntOrNull()
                val b = parts[1].toIntOrNull()
                if (a == 100 && b != null && b in 64..127) return true
            }
            return false
        }

        fun isTailscaleAddress(hostAddress: String): Boolean {
            val addr = runCatching { java.net.InetAddress.getByName(hostAddress) }.getOrNull() ?: return false
            val bytes = addr.address
            return when (addr) {
                is Inet4Address -> {
                    val b0 = bytes[0].toInt() and 0xFF
                    val b1 = bytes[1].toInt() and 0xFF
                    b0 == 100 && b1 in 64..127 // CGNAT 100.64.0.0/10 used by Tailscale
                }
                is Inet6Address -> {
                    // Tailscale ULA prefix fd7a:115c:a1e0::/48
                    (bytes[0].toInt() and 0xFF) == 0xFD &&
                        (bytes[1].toInt() and 0xFF) == 0x7A &&
                        (bytes[2].toInt() and 0xFF) == 0x11 &&
                        (bytes[3].toInt() and 0xFF) == 0x5C &&
                        (bytes[4].toInt() and 0xFF) == 0xA1 &&
                        (bytes[5].toInt() and 0xFF) == 0xE0
                }
                else -> false
            }
        }

        @Suppress("DEPRECATION")
        fun isTailscaleConnected(context: Context): Boolean {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
            val networks = cm.allNetworks
            var hasAnyVpn = false
            var hasTailscaleIp = false
            for (net in networks) {
                val caps = cm.getNetworkCapabilities(net) ?: continue
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                hasAnyVpn = true
                val lp = cm.getLinkProperties(net)
                if (lp != null) {
                    if (lp.linkAddresses.any { la ->
                            la.address?.hostAddress?.let { isTailscaleAddress(it) } == true
                        }
                    ) {
                        hasTailscaleIp = true
                    }
                    if (lp.domains?.contains("ts.net") == true) {
                        hasTailscaleIp = true
                    }
                }
            }
            // Prefer exact Tailscale tunnel check; fall back to any active VPN if OS hides link addresses.
            return hasTailscaleIp || hasAnyVpn
        }

        private fun buildVpnRequest(): NetworkRequest =
            NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()

        fun schedulePeriodic(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK,
                ExistingPeriodicWorkPolicy.KEEP,
                req,
            )
        }

        fun enqueueWhenTailscaleConnected(context: Context, serverUrl: String) {
            val constraintsBuilder = Constraints.Builder()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && isTailscaleUrl(serverUrl)) {
                constraintsBuilder.setRequiredNetworkRequest(buildVpnRequest(), NetworkType.CONNECTED)
            } else {
                constraintsBuilder.setRequiredNetworkType(NetworkType.CONNECTED)
            }
            val req = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraintsBuilder.build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                VPN_WAIT_WORK,
                ExistingWorkPolicy.KEEP,
                req,
            )
        }

        fun enqueueImmediate(context: Context, serverUrl: String = "") {
            val constraintsBuilder = Constraints.Builder()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                serverUrl.isNotBlank() &&
                isTailscaleUrl(serverUrl)
            ) {
                constraintsBuilder.setRequiredNetworkRequest(buildVpnRequest(), NetworkType.CONNECTED)
            } else {
                constraintsBuilder.setRequiredNetworkType(NetworkType.CONNECTED)
            }
            val req = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraintsBuilder.build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_WORK,
                ExistingWorkPolicy.REPLACE,
                req,
            )
        }
    }
}
