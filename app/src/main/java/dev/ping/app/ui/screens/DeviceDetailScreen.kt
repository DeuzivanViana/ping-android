package dev.ping.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.ping.app.net.DeviceType
import dev.ping.app.net.scan.Ports
import dev.ping.app.ui.DeviceViewModel
import dev.ping.app.ui.components.ChartSeries
import dev.ping.app.ui.components.DeviceBadge
import dev.ping.app.ui.components.Format
import dev.ping.app.ui.components.KeyValueRow
import dev.ping.app.ui.components.LineChart
import dev.ping.app.ui.components.Overline
import dev.ping.app.ui.components.PingCard
import dev.ping.app.ui.components.Pill
import dev.ping.app.ui.components.SectionTitle
import dev.ping.app.ui.components.icon
import dev.ping.app.ui.theme.Mono
import dev.ping.app.ui.theme.NumberStyle

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DeviceDetailScreen(vm: DeviceViewModel, onBack: () -> Unit) {
    val device by vm.device.collectAsStateWithLifecycle()
    val ping by vm.ping.collectAsStateWithLifecycle()
    val deep by vm.deep.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    var renaming by remember { mutableStateOf(false) }
    var pickingType by remember { mutableStateOf(false) }
    var confirmForget by remember { mutableStateOf(false) }

    val d = device
    Scaffold(
        containerColor = Mono.Black,
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Mono.Snow) } },
                actions = {
                    if (d != null) {
                        IconButton(onClick = { vm.toggleFavorite() }) {
                            Icon(if (d.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, "Favorite", tint = Mono.Snow)
                        }
                        IconButton(onClick = { confirmForget = true }) { Icon(Icons.Rounded.DeleteOutline, "Forget device", tint = Mono.Fog) }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Mono.Black),
            )
        },
    ) { padding ->
        if (d == null) return@Scaffold
        val type = DeviceType.from(d.effectiveType())
        val ports = d.openPorts.split(',').mapNotNull { it.trim().toIntOrNull() }
        val webPort = listOf(80, 8080, 443, 8443, 8000, 8123, 5000, 5001).firstOrNull { it in ports }
        val evidence = d.evidence.lines().mapNotNull { l -> l.split('\t', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }

        LazyColumn(
            Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // ---------- Hero ----------
            item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    DeviceBadge(type, d.isOnline, 96.dp)
                    Spacer(Modifier.height(16.dp))
                    Text(d.displayName(), style = MaterialTheme.typography.headlineMedium, color = Mono.Snow, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(4.dp))
                    Text(d.subtitle(), style = MaterialTheme.typography.bodyMedium, color = Mono.Fog, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(if (d.isOnline) "Online" else "Seen ${Format.relative(d.lastSeen)}", filled = d.isOnline)
                        Pill(d.ip)
                    }
                }
            }

            // ---------- Actions ----------
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionButton("Rename", Icons.Rounded.Edit, Modifier.weight(1f)) { renaming = true }
                    ActionButton("Type", Icons.Rounded.Category, Modifier.weight(1f)) { pickingType = true }
                    ActionButton("Copy IP", Icons.Rounded.ContentCopy, Modifier.weight(1f)) { clipboard.setText(AnnotatedString(d.ip)) }
                    if (webPort != null) ActionButton("Open", Icons.Rounded.OpenInBrowser, Modifier.weight(1f)) {
                        val scheme = if (webPort == 443 || webPort == 8443 || webPort == 5001) "https" else "http"
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$scheme://${d.ip}:$webPort"))) }
                    }
                }
            }

            // ---------- Identification ----------
            item {
                PingCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Overline("Identification", Modifier.weight(1f))
                        Text("${d.confidence}%", style = MaterialTheme.typography.labelMedium.merge(NumberStyle), color = Mono.Mist)
                    }
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { d.confidence / 100f },
                        modifier = Modifier.fillMaxWidth().height(4.dp),
                        color = Mono.White, trackColor = Mono.Graphite, drawStopIndicator = {},
                    )
                    Spacer(Modifier.height(6.dp))
                    KeyValueRow("Type", type.label + if (d.customType != null) " (set by you)" else "", mono = false)
                    KeyValueRow("Brand", d.brand, mono = false)
                    KeyValueRow("Model", d.model, mono = false)
                    KeyValueRow("System", d.os, mono = false)
                    KeyValueRow("Hostname", d.hostname)
                    KeyValueRow("NetBIOS", d.netbiosName, divider = false)
                }
            }

            // ---------- Network ----------
            item {
                PingCard {
                    Overline("Network")
                    KeyValueRow("IP address", d.ip, onClick = { clipboard.setText(AnnotatedString(d.ip)) })
                    KeyValueRow(
                        "MAC address",
                        d.mac?.let { if (d.macRandomized) "$it (private)" else it } ?: "Hidden by Android",
                        onClick = { d.mac?.let { clipboard.setText(AnnotatedString(it)) } },
                    )
                    KeyValueRow("Vendor", d.vendor ?: if (d.macRandomized) "Randomized MAC" else null, mono = false)
                    KeyValueRow("Latency", d.latencyMs?.let { "$it ms" })
                    KeyValueRow("First seen", Format.dateTime(d.firstSeen), mono = false)
                    KeyValueRow("Last seen", Format.dateTime(d.lastSeen), mono = false, divider = false)
                }
            }

            // ---------- Services ----------
            val services = d.services.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (services.isNotEmpty()) item {
                PingCard {
                    Overline("Services")
                    Spacer(Modifier.height(12.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        services.forEach { Pill(it) }
                    }
                }
            }

            // ---------- Ports ----------
            item {
                PingCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Overline("Open ports", Modifier.weight(1f))
                        TextButton(onClick = vm::deepScan, enabled = !deep.running && d.isOnline) {
                            Text(if (deep.running) "Scanning…" else "Deep scan", color = if (d.isOnline) Mono.Snow else Mono.Steel)
                        }
                    }
                    if (deep.running) {
                        LinearProgressIndicator(
                            progress = { deep.progress }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).height(3.dp),
                            color = Mono.White, trackColor = Mono.Graphite, drawStopIndicator = {},
                        )
                    }
                    val shown = deep.ports ?: ports
                    if (shown.isEmpty()) {
                        Text(
                            if (deep.ports != null) "No open TCP ports found." else "No common ports open. Run a deep scan to check ${Ports.deep.size} ports.",
                            style = MaterialTheme.typography.bodySmall, color = Mono.Fog,
                        )
                    } else {
                        shown.forEachIndexed { i, p ->
                            KeyValueRow(p.toString(), Ports.label(p), mono = false, divider = i != shown.lastIndex)
                        }
                    }
                }
            }

            // ---------- Ping test ----------
            item {
                PingCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Overline("Ping test", Modifier.weight(1f))
                        TextButton(onClick = vm::startPing, enabled = !ping.running) {
                            Text(if (ping.running) "Pinging ${ping.sent}/20" else "Ping 20×", color = Mono.Snow)
                        }
                    }
                    if (ping.sent > 0) {
                        Spacer(Modifier.height(8.dp))
                        LineChart(listOf(ChartSeries(ping.samples)), Modifier.fillMaxWidth().height(90.dp), capacity = 20)
                        Spacer(Modifier.height(12.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            MiniStat("min", ping.samples.minOrNull()?.let { Format.ms(it.toDouble()) })
                            MiniStat("avg", ping.samples.takeIf { it.isNotEmpty() }?.average()?.let { Format.ms(it) })
                            MiniStat("max", ping.samples.maxOrNull()?.let { Format.ms(it.toDouble()) })
                            MiniStat("loss", "${if (ping.sent == 0) 0 else ping.lost * 100 / ping.sent}%")
                        }
                    } else {
                        Text("Measure round-trip time and packet loss to this device.", style = MaterialTheme.typography.bodySmall, color = Mono.Fog)
                    }
                }
            }

            // ---------- Evidence ----------
            if (evidence.isNotEmpty()) item {
                PingCard {
                    Overline("How it was identified")
                    evidence.forEachIndexed { i, (k, v) -> KeyValueRow(k, v, mono = false, divider = i != evidence.lastIndex) }
                }
            }

            // ---------- Notes ----------
            item {
                var notes by remember(d.id) { mutableStateOf(d.notes.orEmpty()) }
                LaunchedEffect(notes) {
                    kotlinx.coroutines.delay(600)
                    if (notes != d.notes.orEmpty()) vm.setNotes(notes)
                }
                OutlinedTextField(
                    value = notes, onValueChange = { notes = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Notes") },
                    shape = RoundedCornerShape(20.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Mono.Mist, unfocusedBorderColor = Mono.Smoke,
                        focusedLabelColor = Mono.Mist, unfocusedLabelColor = Mono.Fog,
                        focusedContainerColor = Mono.Coal, unfocusedContainerColor = Mono.Coal, cursorColor = Mono.White,
                    ),
                )
            }
        }

        if (renaming) {
            var text by remember { mutableStateOf(d.customName ?: d.displayName()) }
            AlertDialog(
                onDismissRequest = { renaming = false },
                containerColor = Mono.Coal,
                title = { Text("Rename device", color = Mono.Snow) },
                text = {
                    OutlinedTextField(
                        text, { text = it }, singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Mono.Mist, unfocusedBorderColor = Mono.Smoke, cursorColor = Mono.White),
                    )
                },
                confirmButton = { TextButton(onClick = { vm.rename(text); renaming = false }) { Text("Save", color = Mono.White) } },
                dismissButton = {
                    TextButton(onClick = { vm.rename(""); renaming = false }) { Text("Reset", color = Mono.Fog) }
                },
            )
        }

        if (pickingType) {
            AlertDialog(
                onDismissRequest = { pickingType = false },
                containerColor = Mono.Coal,
                title = { Text("Device type", color = Mono.Snow) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        TypeOption("Automatic (${DeviceType.from(d.deviceType).label})", d.customType == null, DeviceType.from(d.deviceType)) {
                            vm.setType(null); pickingType = false
                        }
                        DeviceType.entries.forEach { t ->
                            TypeOption(t.label, d.customType == t.name, t) { vm.setType(t.name); pickingType = false }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { pickingType = false }) { Text("Close", color = Mono.White) } },
            )
        }

        if (confirmForget) {
            AlertDialog(
                onDismissRequest = { confirmForget = false },
                containerColor = Mono.Coal,
                title = { Text("Forget this device?", color = Mono.Snow) },
                text = { Text("Its history, name and notes will be removed. It will reappear if found in a future scan.", color = Mono.Fog) },
                confirmButton = { TextButton(onClick = { confirmForget = false; vm.forget(onBack) }) { Text("Forget", color = Mono.White) } },
                dismissButton = { TextButton(onClick = { confirmForget = false }) { Text("Cancel", color = Mono.Fog) } },
            )
        }
    }
}

@Composable
private fun ActionButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = Mono.Coal,
        border = BorderStroke(1.dp, Mono.Smoke),
    ) {
        Column(Modifier.padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, tint = Mono.Snow, modifier = Modifier.size(20.dp))
            Spacer(Modifier.height(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = Mono.Mist)
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value ?: "—", style = MaterialTheme.typography.titleMedium.merge(NumberStyle), color = Mono.Snow)
        Text(label, style = MaterialTheme.typography.labelSmall, color = Mono.Fog)
    }
}

@Composable
private fun TypeOption(label: String, selected: Boolean, type: DeviceType, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(type.icon(), null, tint = if (selected) Mono.White else Mono.Steel, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, color = if (selected) Mono.White else Mono.Mist, style = MaterialTheme.typography.bodyLarge)
    }
}
