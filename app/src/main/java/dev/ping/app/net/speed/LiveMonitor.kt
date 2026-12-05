package dev.ping.app.net.speed

import android.net.TrafficStats
import dev.ping.app.net.NetworkInfoProvider
import dev.ping.app.net.WifiSnapshot
import dev.ping.app.net.scan.Probes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

data class LiveSamples(
    val wifi: WifiSnapshot = WifiSnapshot.Disconnected,
    /** Phone throughput, bits per second. */
    val rxBps: List<Float> = emptyList(),
    val txBps: List<Float> = emptyList(),
    val gatewayPingMs: List<Float> = emptyList(),
    val internetPingMs: List<Float> = emptyList(),
    val rssi: List<Float> = emptyList(),
    val lastGatewayPing: Double? = null,
    val lastInternetPing: Double? = null,
    val packetLossPercent: Int = 0,
)

/**
 * Live data for the dashboard: throughput of this phone (TrafficStats), Wi-Fi signal and latency
 * to the router and to the internet. Only runs while the UI is observing it.
 */
class LiveMonitor(private val networkInfo: NetworkInfoProvider, scope: CoroutineScope) {

    val samples: StateFlow<LiveSamples> = flow {
        var state = LiveSamples(wifi = networkInfo.snapshot())
        emit(state)
        var lastRx = TrafficStats.getTotalRxBytes()
        var lastTx = TrafficStats.getTotalTxBytes()
        var lastT = System.nanoTime()
        var tick = 0
        val pingResults = ArrayDeque<Boolean>()
        while (true) {
            delay(1000)
            val now = System.nanoTime()
            val rx = TrafficStats.getTotalRxBytes()
            val tx = TrafficStats.getTotalTxBytes()
            val secs = (now - lastT) / 1e9
            val rxBps = ((rx - lastRx).coerceAtLeast(0) * 8 / secs).toFloat()
            val txBps = ((tx - lastTx).coerceAtLeast(0) * 8 / secs).toFloat()
            lastRx = rx; lastTx = tx; lastT = now

            val wifi = networkInfo.snapshot()
            var gw = state.lastGatewayPing
            var inet = state.lastInternetPing
            var gwList = state.gatewayPingMs
            var inetList = state.internetPingMs
            if (tick % 2 == 0) {
                val (g, i) = coroutineScope {
                    val g = async { wifi.gateway?.let { Probes.ping(it, 1000) ?: Probes.tcpLatency(it, 80, 1000) } }
                    val i = async { Probes.tcpLatency("1.1.1.1", 443, 1500) ?: Probes.ping("1.1.1.1", 1500) }
                    g.await() to i.await()
                }
                gw = g; inet = i
                pingResults.addLast(i != null)
                if (pingResults.size > 30) pingResults.removeFirst()
                gwList = (gwList + (g?.toFloat() ?: 0f)).takeLast(WINDOW)
                inetList = (inetList + (i?.toFloat() ?: 0f)).takeLast(WINDOW)
            }
            tick++
            state = state.copy(
                wifi = wifi,
                rxBps = (state.rxBps + rxBps).takeLast(WINDOW),
                txBps = (state.txBps + txBps).takeLast(WINDOW),
                rssi = (state.rssi + (wifi.rssi?.toFloat() ?: -100f)).takeLast(WINDOW),
                gatewayPingMs = gwList,
                internetPingMs = inetList,
                lastGatewayPing = gw,
                lastInternetPing = inet,
                packetLossPercent = if (pingResults.isEmpty()) 0 else pingResults.count { !it } * 100 / pingResults.size,
            )
            emit(state)
        }
    }.flowOn(Dispatchers.IO).stateIn(scope, SharingStarted.WhileSubscribed(5_000), LiveSamples())

    companion object {
        const val WINDOW = 60
    }
}
