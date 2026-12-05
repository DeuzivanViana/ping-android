package dev.ping.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.ping.app.net.WifiMath
import dev.ping.app.ui.NetworkViewModel
import dev.ping.app.ui.components.ChartSeries
import dev.ping.app.ui.components.Format
import dev.ping.app.ui.components.LineChart
import dev.ping.app.ui.components.Overline
import dev.ping.app.ui.components.PingCard
import dev.ping.app.ui.components.RadarPulse
import dev.ping.app.ui.components.SectionTitle
import dev.ping.app.ui.components.StatTile
import dev.ping.app.net.speed.LiveMonitor
import dev.ping.app.ui.theme.Mono
import dev.ping.app.ui.theme.NumberStyle

@Composable
fun HomeScreen(
    vm: NetworkViewModel,
    hasLocation: Boolean,
    onRequestLocation: () -> Unit,
    onOpenDevice: (String) -> Unit,
    onSeeAll: () -> Unit,
) {
    val wifi by vm.wifi.collectAsStateWithLifecycle()
    val scan by vm.scan.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val devices by vm.devices.collectAsStateWithLifecycle()
    val network by vm.network.collectAsStateWithLifecycle()

    val online = devices.count { it.isOnline }
    val offline = devices.size - online
    val newest = devices.filter { it.isOnline && !it.isSelf }.sortedByDescending { it.firstSeen }.take(4)

    LazyColumn(
        Modifier.windowInsetsPadding(WindowInsets.statusBars),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(Modifier.padding(top = 8.dp, bottom = 6.dp)) {
                Overline("Ping · Wi-Fi")
                Spacer(Modifier.height(6.dp))
                Text(
                    when {
                        !wifi.connected -> "Not connected"
                        wifi.ssid != null -> wifi.ssid!!
                        else -> "Your network"
                    },
                    style = MaterialTheme.typography.headlineLarge,
                    color = Mono.Snow,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = listOfNotNull(wifi.subnet?.cidr, wifi.gateway?.let { "gateway $it" }, wifi.band).joinToString("  ·  ")
                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = Mono.Fog)
            }
        }

        if (!hasLocation) item {
            PingCard(onClick = onRequestLocation, padding = 16.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.LocationOn, null, tint = Mono.Snow)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Show Wi-Fi name", style = MaterialTheme.typography.titleSmall, color = Mono.Snow)
                        Text("Android only reveals the network name (SSID) with location access. Nothing leaves your phone.", style = MaterialTheme.typography.bodySmall, color = Mono.Fog)
                    }
                }
            }
        }

        // ---------- Scan hero ----------
        item {
            PingCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(132.dp), contentAlignment = Alignment.Center) {
                        RadarPulse(active = scan.running, modifier = Modifier.size(132.dp))
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                if (scan.running) scan.found.toString() else online.toString(),
                                style = MaterialTheme.typography.displaySmall.merge(NumberStyle),
                                color = Mono.White,
                            )
                            Text(if (scan.running) "found" else "online", style = MaterialTheme.typography.labelMedium, color = Mono.Fog)
                        }
                    }
                    Spacer(Modifier.width(18.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (scan.running) scan.phase else "${devices.size} devices known",
                            style = MaterialTheme.typography.titleMedium, color = Mono.Snow,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            when {
                                scan.running -> "${(scan.progress * 100).toInt()}%"
                                scan.error != null -> scan.error!!
                                network?.lastScan != null && network!!.lastScanDurationMs > 0 -> "Last scan ${Format.relative(network!!.lastScan)} · $offline offline"
                                else -> "Tap scan to map your network"
                            },
                            style = MaterialTheme.typography.bodySmall, color = Mono.Fog,
                        )
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = { if (scan.running) vm.stopScan() else vm.startScan() },
                            enabled = wifi.connected || scan.running,
                            colors = ButtonDefaults.buttonColors(containerColor = Mono.White, contentColor = Mono.Black, disabledContainerColor = Mono.Graphite),
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                        ) {
                            Icon(if (scan.running) Icons.Rounded.Stop else Icons.Rounded.WifiFind, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (scan.running) "Stop" else "Scan network", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                AnimatedVisibility(scan.running) {
                    LinearProgressIndicator(
                        progress = { scan.progress },
                        modifier = Modifier.fillMaxWidth().padding(top = 18.dp).height(3.dp),
                        color = Mono.White,
                        trackColor = Mono.Graphite,
                        drawStopIndicator = {},
                    )
                }
            }
        }

        // ---------- Quick stats ----------
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile(
                    "Signal", wifi.rssi?.toString() ?: "—", "dBm", Modifier.weight(1f),
                    caption = wifi.rssi?.let { "${WifiMath.signalLabel(it)} · ${wifi.signalPercent}%" },
                )
                StatTile("Router", Format.ms(live.lastGatewayPing), "ms", Modifier.weight(1f), caption = "latency")
                StatTile("Internet", Format.ms(live.lastInternetPing), "ms", Modifier.weight(1f), caption = "loss ${live.packetLossPercent}%")
            }
        }

        // ---------- Live throughput ----------
        item {
            PingCard {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        Overline("Live traffic · this phone")
                        Spacer(Modifier.height(6.dp))
                        Text(Format.bps(live.rxBps.lastOrNull() ?: 0f), style = MaterialTheme.typography.headlineMedium.merge(NumberStyle), color = Mono.White)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Legend("Down", solid = true)
                        Legend("Up", solid = false)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text("Up ${Format.bps(live.txBps.lastOrNull() ?: 0f)}", style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = Mono.Fog)
                Spacer(Modifier.height(14.dp))
                LineChart(
                    listOf(
                        ChartSeries(live.rxBps, Mono.White),
                        ChartSeries(live.txBps, Mono.Fog, fill = false, dashed = true, strokeWidth = 1.8f),
                    ),
                    Modifier.fillMaxWidth().height(120.dp),
                    capacity = LiveMonitor.WINDOW,
                )
            }
        }

        // ---------- Latency ----------
        item {
            PingCard {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        Overline("Latency")
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(Format.ms(live.lastInternetPing), style = MaterialTheme.typography.headlineMedium.merge(NumberStyle), color = Mono.White)
                            Text(" ms internet", style = MaterialTheme.typography.bodySmall, color = Mono.Fog, modifier = Modifier.padding(bottom = 6.dp))
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Legend("Internet", solid = true)
                        Legend("Router", solid = false)
                    }
                }
                Spacer(Modifier.height(14.dp))
                LineChart(
                    listOf(
                        ChartSeries(live.internetPingMs, Mono.White),
                        ChartSeries(live.gatewayPingMs, Mono.Fog, fill = false, dashed = true, strokeWidth = 1.8f),
                    ),
                    Modifier.fillMaxWidth().height(100.dp),
                    capacity = LiveMonitor.WINDOW / 2,
                )
            }
        }

        // ---------- Recent devices ----------
        if (newest.isNotEmpty()) {
            item {
                SectionTitle("Recently joined") {
                    TextButton(onClick = onSeeAll) { Text("See all", color = Mono.Snow) }
                }
            }
            items(newest, key = { it.id }) { d ->
                DeviceRow(d, network?.firstSeen, onClick = { onOpenDevice(d.id) })
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
internal fun Legend(label: String, solid: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
        Box(
            Modifier.width(14.dp).height(if (solid) 3.dp else 2.dp)
                .background(if (solid) Mono.White else Mono.Fog, RoundedCornerShape(2.dp)),
        )
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = Mono.Fog)
    }
}
