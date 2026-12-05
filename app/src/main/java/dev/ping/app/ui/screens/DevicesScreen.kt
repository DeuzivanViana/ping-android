package dev.ping.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.ping.app.data.db.DeviceEntity
import dev.ping.app.net.DeviceType
import dev.ping.app.ui.DeviceFilter
import dev.ping.app.ui.NetworkViewModel
import dev.ping.app.ui.components.DeviceBadge
import dev.ping.app.ui.components.Format
import dev.ping.app.ui.components.Overline
import dev.ping.app.ui.components.SectionTitle
import dev.ping.app.ui.theme.Mono
import dev.ping.app.ui.theme.NumberStyle

@Composable
fun DevicesScreen(vm: NetworkViewModel, onOpenDevice: (String) -> Unit) {
    val list by vm.filteredDevices.collectAsStateWithLifecycle()
    val all by vm.devices.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val scan by vm.scan.collectAsStateWithLifecycle()
    val network by vm.network.collectAsStateWithLifecycle()

    val online = list.filter { it.isOnline }
    val offline = list.filter { !it.isOnline }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.windowInsetsPadding(WindowInsets.statusBars),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Overline("${all.count { it.isOnline }} online · ${all.count { !it.isOnline }} offline")
                        Spacer(Modifier.height(6.dp))
                        Text("Devices", style = MaterialTheme.typography.headlineLarge, color = Mono.Snow)
                    }
                    if (all.any { !it.isOnline }) {
                        IconButton(onClick = vm::forgetOffline) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = "Forget offline devices", tint = Mono.Fog)
                        }
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { vm.query.value = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Search name, IP, MAC, brand…", color = Mono.Steel) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, tint = Mono.Fog) },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { vm.query.value = "" }) { Icon(Icons.Rounded.Close, "Clear", tint = Mono.Fog) }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(20.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Mono.Mist, unfocusedBorderColor = Mono.Smoke,
                        focusedContainerColor = Mono.Coal, unfocusedContainerColor = Mono.Coal, cursorColor = Mono.White,
                    ),
                )
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(DeviceFilter.entries) { f ->
                        FilterChip(
                            selected = filter == f,
                            onClick = { vm.filter.value = f },
                            label = { Text(f.label) },
                            shape = RoundedCornerShape(50),
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Mono.Coal, labelColor = Mono.Mist,
                                selectedContainerColor = Mono.White, selectedLabelColor = Mono.Black,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true, selected = filter == f,
                                borderColor = Mono.Smoke, selectedBorderColor = Mono.White,
                            ),
                        )
                    }
                }
            }

            if (list.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (all.isEmpty()) "No devices yet" else "Nothing matches", style = MaterialTheme.typography.titleMedium, color = Mono.Snow)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (all.isEmpty()) "Run a scan to discover what is on your Wi-Fi." else "Try another filter or search.",
                        style = MaterialTheme.typography.bodySmall, color = Mono.Fog,
                    )
                }
            }

            if (online.isNotEmpty()) {
                item { SectionTitle("Online now · ${online.size}") }
                items(online, key = { it.id }) { DeviceRow(it, network?.firstSeen) { onOpenDevice(it.id) } }
            }
            if (offline.isNotEmpty()) {
                item { SectionTitle("Previously seen · ${offline.size}") }
                items(offline, key = { it.id }) { DeviceRow(it, network?.firstSeen) { onOpenDevice(it.id) } }
            }
        }

        ExtendedFloatingActionButton(
            onClick = { if (scan.running) vm.stopScan() else vm.startScan() },
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
            containerColor = Mono.White,
            contentColor = Mono.Black,
            shape = RoundedCornerShape(50),
            icon = {
                if (scan.running) Box(contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(progress = { scan.progress }, modifier = Modifier.size(24.dp), color = Mono.Black, trackColor = Mono.Mist, strokeWidth = 2.dp)
                    Icon(Icons.Rounded.Stop, null, Modifier.size(12.dp))
                } else Icon(Icons.Rounded.WifiFind, null)
            },
            text = { Text(if (scan.running) "${scan.found} found" else "Scan") },
        )
    }
}

/** "New" = joined in the last 30 minutes on a network we already knew before that. */
fun isNew(d: DeviceEntity, networkFirstSeen: Long?): Boolean =
    networkFirstSeen != null && d.isOnline && !d.isSelf &&
        System.currentTimeMillis() - d.firstSeen < 30 * 60_000 && d.firstSeen - networkFirstSeen > 5 * 60_000

fun DeviceEntity.displayName(): String =
    customName ?: friendlyName ?: hostname ?: listOfNotNull(brand, model).joinToString(" ").ifBlank { null }
    ?: vendor ?: DeviceType.from(effectiveType()).label

fun DeviceEntity.effectiveType(): String = customType ?: deviceType

fun DeviceEntity.subtitle(): String {
    val type = DeviceType.from(effectiveType())
    val what = listOfNotNull(brand, model?.takeUnless { m -> brand != null && m.contains(brand, true) && m.length < brand.length + 2 })
        .joinToString(" ").ifBlank { null }
    return listOfNotNull(
        when {
            isSelf -> "This phone"
            isGateway -> "Router · gateway"
            else -> type.label
        },
        what?.takeUnless { displayName().contains(it, true) },
    ).joinToString(" · ")
}

@Composable
internal fun DeviceRow(d: DeviceEntity, networkFirstSeen: Long? = null, onClick: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        color = Mono.Coal,
        border = BorderStroke(1.dp, Mono.Smoke),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            DeviceBadge(DeviceType.from(d.effectiveType()), d.isOnline, 44.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        d.displayName(),
                        style = MaterialTheme.typography.titleSmall,
                        color = if (d.isOnline) Mono.Snow else Mono.Fog,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (d.isFavorite) {
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Rounded.Star, null, tint = Mono.Mist, modifier = Modifier.size(14.dp))
                    }
                    if (isNew(d, networkFirstSeen)) {
                        Spacer(Modifier.width(6.dp))
                        Text("NEW", style = MaterialTheme.typography.labelSmall, color = Mono.Black,
                            modifier = Modifier.background(Mono.White, RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
                    }
                }
                Text(d.subtitle(), style = MaterialTheme.typography.bodySmall, color = Mono.Fog, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(d.ip, style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = if (d.isOnline) Mono.Mist else Mono.Steel)
                Text(
                    if (d.isOnline) d.latencyMs?.let { "${it} ms" } ?: "online" else Format.relative(d.lastSeen),
                    style = MaterialTheme.typography.labelSmall, color = Mono.Steel,
                )
            }
        }
    }
}
