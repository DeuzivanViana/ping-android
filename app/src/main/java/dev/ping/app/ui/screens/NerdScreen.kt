package dev.ping.app.ui.screens

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.ping.app.net.WifiMath
import dev.ping.app.net.speed.LiveMonitor
import dev.ping.app.ui.NetworkViewModel
import dev.ping.app.ui.components.ChartSeries
import dev.ping.app.ui.components.Format
import dev.ping.app.ui.components.KeyValueRow
import dev.ping.app.ui.components.LineChart
import dev.ping.app.ui.components.Overline
import dev.ping.app.ui.components.PingCard
import dev.ping.app.ui.theme.Mono
import dev.ping.app.ui.theme.NumberStyle

@Composable
fun NerdScreen(vm: NetworkViewModel, hasLocation: Boolean, onRequestLocation: () -> Unit) {
    val w by vm.wifi.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val pub by vm.publicInfo.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val copy: (String?) -> (() -> Unit)? = { v -> v?.let { { clipboard.setText(AnnotatedString(it)) } } }
    val subnet = w.subnet

    LazyColumn(
        Modifier.windowInsetsPadding(WindowInsets.statusBars),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(Modifier.padding(top = 8.dp, bottom = 6.dp)) {
                Overline("Stats for nerds · tap to copy")
                Spacer(Modifier.height(6.dp))
                Text("Nerd", style = MaterialTheme.typography.headlineLarge, color = Mono.Snow)
            }
        }

        // ---------- Signal ----------
        item {
            PingCard {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        Overline("Signal strength")
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(w.rssi?.toString() ?: "—", style = MaterialTheme.typography.headlineMedium.merge(NumberStyle), color = Mono.White)
                            Text(" dBm", style = MaterialTheme.typography.bodySmall, color = Mono.Fog, modifier = Modifier.padding(bottom = 6.dp))
                        }
                    }
                    Text(
                        w.rssi?.let { "${WifiMath.signalLabel(it)} · ${w.signalPercent}%" } ?: "",
                        style = MaterialTheme.typography.labelMedium, color = Mono.Mist,
                    )
                }
                Spacer(Modifier.height(14.dp))
                LineChart(listOf(ChartSeries(live.rssi)), Modifier.fillMaxWidth().height(90.dp), capacity = LiveMonitor.WINDOW, minY = -100f, maxY = -20f)
            }
        }

        // ---------- Wi-Fi ----------
        item {
            PingCard {
                Overline("Wi-Fi link")
                if (!hasLocation) {
                    TextButton(onClick = onRequestLocation) { Text("Allow location to reveal SSID / BSSID", color = Mono.Snow) }
                }
                KeyValueRow("SSID", w.ssid, onClick = copy(w.ssid))
                KeyValueRow("BSSID", w.bssid, onClick = copy(w.bssid))
                KeyValueRow("Standard", w.wifiStandard, mono = false)
                KeyValueRow("Security", w.security, mono = false)
                KeyValueRow("Band", w.band)
                KeyValueRow("Frequency", w.frequencyMhz?.let { "$it MHz" })
                KeyValueRow("Channel", w.channel?.toString())
                KeyValueRow("Link speed", w.linkSpeedMbps?.let { "$it Mbps" })
                KeyValueRow("Tx / Rx link", if (w.txLinkSpeedMbps != null || w.rxLinkSpeedMbps != null) "${w.txLinkSpeedMbps ?: "—"} / ${w.rxLinkSpeedMbps ?: "—"} Mbps" else null)
                KeyValueRow("Est. bandwidth", if (w.downstreamKbps != null) "↓ ${(w.downstreamKbps ?: 0) / 1000} · ↑ ${(w.upstreamKbps ?: 0) / 1000} Mbps" else null, divider = false)
            }
        }

        // ---------- IP ----------
        item {
            PingCard {
                Overline("IP configuration")
                KeyValueRow("IPv4", w.ipv4, onClick = copy(w.ipv4))
                KeyValueRow("Subnet", subnet?.cidr, onClick = copy(subnet?.cidr))
                KeyValueRow("Netmask", subnet?.netmask)
                KeyValueRow("Broadcast", subnet?.broadcastAddress)
                KeyValueRow("Usable hosts", subnet?.hostCount?.toString())
                KeyValueRow("Gateway", w.gateway, onClick = copy(w.gateway))
                KeyValueRow("DHCP server", w.dhcpServer)
                KeyValueRow("DHCP lease", w.dhcpLeaseSeconds?.let { Format.duration(it) }, mono = false)
                KeyValueRow("DNS", w.dnsServers.joinToString("\n").ifBlank { null }, onClick = copy(w.dnsServers.firstOrNull()))
                KeyValueRow("Private DNS", w.privateDns)
                KeyValueRow("Domain", w.domain)
                w.ipv6.forEachIndexed { i, a -> KeyValueRow(if (i == 0) "IPv6" else "", a, onClick = copy(a)) }
                KeyValueRow("Interface", w.interfaceName)
                KeyValueRow("MTU", w.mtu?.toString())
                KeyValueRow("Wi-Fi MAC", w.localMac ?: "Hidden by Android", divider = false)
            }
        }

        // ---------- Internet ----------
        item {
            PingCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Overline("Internet", Modifier.weight(1f))
                    TextButton(onClick = vm::loadPublicInfo) { Text("Refresh", color = Mono.Snow) }
                }
                KeyValueRow("Public IP", pub?.publicIp, onClick = copy(pub?.publicIp))
                KeyValueRow("Provider", pub?.isp, mono = false)
                KeyValueRow("ASN", pub?.asn)
                KeyValueRow("Location", listOfNotNull(pub?.city, pub?.country).joinToString(", ").ifBlank { null }, mono = false)
                KeyValueRow("Edge server", pub?.colo)
                KeyValueRow("Router latency", live.lastGatewayPing?.let { "${Format.ms(it)} ms" })
                KeyValueRow("Internet latency", live.lastInternetPing?.let { "${Format.ms(it)} ms" })
                KeyValueRow("Packet loss", "${live.packetLossPercent}%")
                KeyValueRow("Validated", if (w.isValidated) "Yes" else "No", mono = false)
                KeyValueRow("Metered", if (w.isMetered) "Yes" else "No", mono = false)
                KeyValueRow("VPN", if (w.vpnActive) "Active" else "Off", mono = false, divider = false)
            }
        }

        // ---------- Device ----------
        item {
            PingCard {
                Overline("This device")
                KeyValueRow("Model", "${Build.MANUFACTURER} ${Build.MODEL}", mono = false)
                KeyValueRow("Android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})", mono = false)
                KeyValueRow("Throughput ↓", Format.bps(live.rxBps.lastOrNull() ?: 0f))
                KeyValueRow("Throughput ↑", Format.bps(live.txBps.lastOrNull() ?: 0f), divider = false)
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}
