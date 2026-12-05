package dev.ping.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.ping.app.net.speed.SpeedPhase
import dev.ping.app.ui.SpeedViewModel
import dev.ping.app.ui.components.ChartSeries
import dev.ping.app.ui.components.Format
import dev.ping.app.ui.components.Gauge
import dev.ping.app.ui.components.LineChart
import dev.ping.app.ui.components.Overline
import dev.ping.app.ui.components.PingCard
import dev.ping.app.ui.components.SectionTitle
import dev.ping.app.ui.components.StatTile
import dev.ping.app.ui.theme.Mono
import dev.ping.app.ui.theme.NumberStyle

@Composable
fun SpeedScreen(vm: SpeedViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()

    val gaugeMax = when {
        s.currentMbps > 500 || (s.downloadMbps ?: 0.0) > 500 -> 1000f
        s.currentMbps > 250 || (s.downloadMbps ?: 0.0) > 250 -> 500f
        s.currentMbps > 100 || (s.downloadMbps ?: 0.0) > 100 -> 250f
        else -> 100f
    }
    val shownValue = when (s.phase) {
        SpeedPhase.DOWNLOAD, SpeedPhase.UPLOAD -> s.currentMbps
        SpeedPhase.DONE -> s.downloadMbps ?: 0.0
        else -> 0.0
    }

    LazyColumn(
        Modifier.windowInsetsPadding(WindowInsets.statusBars),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(Modifier.padding(top = 8.dp, bottom = 6.dp)) {
                Overline(s.meta?.let { listOfNotNull(it.isp, it.colo?.let { c -> "via $c" }).joinToString(" · ") } ?: "Internet speed")
                Spacer(Modifier.height(6.dp))
                Text("Speed", style = MaterialTheme.typography.headlineLarge, color = Mono.Snow)
            }
        }

        item {
            PingCard {
                Gauge(shownValue.toFloat(), gaugeMax, Modifier.fillMaxWidth().height(260.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            when (s.phase) {
                                SpeedPhase.IDLE -> "Ready"
                                SpeedPhase.LATENCY -> "Measuring latency"
                                SpeedPhase.DOWNLOAD -> "Download"
                                SpeedPhase.UPLOAD -> "Upload"
                                SpeedPhase.DONE -> "Download"
                                SpeedPhase.ERROR -> "Failed"
                            },
                            style = MaterialTheme.typography.labelLarge, color = Mono.Fog,
                        )
                        Text(
                            if (s.phase == SpeedPhase.IDLE || s.phase == SpeedPhase.LATENCY || s.phase == SpeedPhase.ERROR) "—" else Format.mbps(shownValue),
                            style = MaterialTheme.typography.displayLarge.merge(NumberStyle), color = Mono.White,
                        )
                        Text("Mbps", style = MaterialTheme.typography.labelLarge, color = Mono.Fog)
                    }
                }
                if (s.error != null) {
                    Text(s.error!!, style = MaterialTheme.typography.bodySmall, color = Mono.Mist, modifier = Modifier.padding(bottom = 8.dp))
                }
                Button(
                    onClick = { if (s.running) vm.cancel() else vm.start() },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Mono.White, contentColor = Mono.Black),
                    shape = RoundedCornerShape(50),
                ) {
                    Icon(if (s.running) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (s.running) "Stop" else if (s.phase == SpeedPhase.DONE) "Test again" else "Start test", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile("Download", Format.mbps(s.downloadMbps), "Mbps", Modifier.weight(1f))
                StatTile("Upload", Format.mbps(s.uploadMbps), "Mbps", Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile("Ping", Format.ms(s.pingMs), "ms", Modifier.weight(1f))
                StatTile("Jitter", Format.ms(s.jitterMs), "ms", Modifier.weight(1f))
            }
        }

        if (s.downloadSamples.isNotEmpty()) item {
            PingCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Overline("This test", Modifier.weight(1f))
                    Legend("Down", true)
                    Spacer(Modifier.width(12.dp))
                    Legend("Up", false)
                }
                Spacer(Modifier.height(14.dp))
                LineChart(
                    listOf(
                        ChartSeries(s.downloadSamples, Mono.White),
                        ChartSeries(s.uploadSamples, Mono.Mist, fill = false, dashed = true, strokeWidth = 2f),
                    ),
                    Modifier.fillMaxWidth().height(140.dp),
                    capacity = 40,
                )
            }
        }

        if (history.isNotEmpty()) {
            item {
                val chronological = history.reversed()
                PingCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Overline("History · ${history.size} tests", Modifier.weight(1f))
                        Legend("Down", true)
                        Spacer(Modifier.width(12.dp))
                        Legend("Up", false)
                    }
                    Spacer(Modifier.height(14.dp))
                    LineChart(
                        listOf(
                            ChartSeries(chronological.map { it.downloadMbps.toFloat() }, Mono.White),
                            ChartSeries(chronological.map { it.uploadMbps.toFloat() }, Mono.Mist, fill = false, dashed = true, strokeWidth = 2f),
                        ),
                        Modifier.fillMaxWidth().height(140.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("avg ↓ ${Format.mbps(history.map { it.downloadMbps }.average())} Mbps", style = MaterialTheme.typography.labelMedium.merge(NumberStyle), color = Mono.Mist)
                        Text("best ↓ ${Format.mbps(history.maxOf { it.downloadMbps })} Mbps", style = MaterialTheme.typography.labelMedium.merge(NumberStyle), color = Mono.Mist)
                    }
                }
            }
            item {
                SectionTitle("Past results") {
                    TextButton(onClick = { vm.clearHistory() }) { Text("Clear", color = Mono.Fog) }
                }
            }
            items(history.take(30), key = { it.id }) { t ->
                PingCard(padding = 16.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(Format.dateTime(t.timestamp), style = MaterialTheme.typography.bodyMedium, color = Mono.Snow)
                            Text(listOfNotNull(t.ssid, t.server).joinToString(" · ").ifBlank { "Wi-Fi" }, style = MaterialTheme.typography.labelSmall, color = Mono.Steel)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("↓ ${Format.mbps(t.downloadMbps)}  ↑ ${Format.mbps(t.uploadMbps)}", style = MaterialTheme.typography.bodyMedium.merge(NumberStyle), color = Mono.Snow)
                            Text("${Format.ms(t.pingMs)} ms · jitter ${Format.ms(t.jitterMs)}", style = MaterialTheme.typography.labelSmall.merge(NumberStyle), color = Mono.Steel)
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}
