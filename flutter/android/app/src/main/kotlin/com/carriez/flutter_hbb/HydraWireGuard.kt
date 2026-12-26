package com.carriez.flutter_hbb

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.util.Log
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import java.io.ByteArrayInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class HydraWireGuard(private val context: Context) {
    companion object {
        const val REQ_PREPARE = 0x4859
        private const val TAG = "HydraWireGuard"
    }

    private val backend by lazy { GoBackend(context.applicationContext) }
    private val tunnel = HydraTunnel()
    @Volatile private var connecting = false
    private val prepareLatch = AtomicReference<CountDownLatch?>(null)
    @Volatile private var prepareGranted = false

    fun prepare(activity: Activity): Boolean {
        val intent = VpnService.prepare(activity) ?: return true
        val latch = CountDownLatch(1)
        prepareLatch.set(latch)
        prepareGranted = false
        activity.runOnUiThread {
            activity.startActivityForResult(intent, REQ_PREPARE)
        }
        return try {
            latch.await(120, TimeUnit.SECONDS) && prepareGranted
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        } finally {
            prepareLatch.set(null)
        }
    }

    fun onPrepareResult(resultCode: Int) {
        prepareGranted = resultCode == Activity.RESULT_OK
        prepareLatch.get()?.countDown()
    }

    fun connect(wgConfigText: String, tunnelName: String): Map<String, Any?> {
        validate(wgConfigText)
        connecting = true
        return try {
            val name = tunnelName.ifBlank { "hydra" }
            tunnel.label = name
            val config = Config.parse(ByteArrayInputStream(wgConfigText.toByteArray(Charsets.UTF_8)))
            backend.setState(tunnel, Tunnel.State.UP, config)
            HydraVpnForegroundService.start(context, name)
            status()
        } catch (e: Exception) {
            Log.e(TAG, "WireGuard connect failed", e)
            throw e
        } finally {
            connecting = false
        }
    }

    fun disconnect(): Map<String, Any?> {
        return try {
            if (backend.getState(tunnel) == Tunnel.State.UP) {
                backend.setState(tunnel, Tunnel.State.DOWN, null)
            }
            HydraVpnForegroundService.stop(context)
            status()
        } catch (e: Exception) {
            Log.e(TAG, "WireGuard disconnect failed", e)
            HydraVpnForegroundService.stop(context)
            status()
        }
    }

    fun status(): Map<String, Any?> {
        val up = try {
            backend.getState(tunnel) == Tunnel.State.UP
        } catch (_: Exception) {
            false
        }
        val state = when {
            connecting -> "connecting"
            up -> "connected"
            else -> "disconnected"
        }
        var rx = 0L
        var tx = 0L
        if (up) {
            try {
                val stats = backend.getStatistics(tunnel)
                rx = stats.totalRx()
                tx = stats.totalTx()
            } catch (e: Exception) {
                Log.w(TAG, "WireGuard stats unavailable", e)
            }
        }
        return mapOf(
            "state" to state,
            "tunnel" to if (up) tunnel.label else "",
            "rx_bytes" to rx,
            "tx_bytes" to tx,
        )
    }

    fun validate(config: String) {
        val text = config.trim()
        require(text.isNotEmpty()) { "WireGuard config is empty" }
        val lower = text.lowercase()
        require(lower.contains("[interface]")) { "WireGuard config is missing [Interface]" }
        require(lower.contains("[peer]")) { "WireGuard config is missing [Peer]" }
        require(lower.contains("privatekey")) { "WireGuard config is missing PrivateKey" }
        require(lower.contains("publickey")) { "WireGuard config is missing PublicKey" }
        require(lower.contains("endpoint")) { "WireGuard config is missing Endpoint" }
        require(lower.contains("allowedips")) { "WireGuard config is missing AllowedIPs" }
        require(lower.contains("address")) { "WireGuard config is missing Address" }
    }

    private class HydraTunnel : Tunnel {
        @Volatile var label: String = "hydra"
        override fun getName(): String = label
        override fun onStateChange(newState: Tunnel.State) {
            Log.i(TAG, "Tunnel $label -> $newState")
        }
    }
}
