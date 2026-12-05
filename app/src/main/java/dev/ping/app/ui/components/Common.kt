package dev.ping.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.DevicesOther
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.TabletAndroid
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ping.app.net.DeviceType
import dev.ping.app.ui.theme.Mono
import dev.ping.app.ui.theme.NumberStyle
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PingCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(28.dp)
    Surface(
        modifier = modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it },
        shape = shape,
        color = Mono.Coal,
        border = BorderStroke(1.dp, Mono.Smoke),
    ) {
        Column(Modifier.padding(padding), content = content)
    }
}

@Composable
fun Overline(text: String, modifier: Modifier = Modifier, color: Color = Mono.Fog) {
    Text(text.uppercase(Locale.ROOT), modifier, style = MaterialTheme.typography.labelSmall, color = color)
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Overline(text, Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
fun StatTile(label: String, value: String, unit: String?, modifier: Modifier = Modifier, caption: String? = null) {
    Surface(modifier, shape = RoundedCornerShape(22.dp), color = Mono.Coal, border = BorderStroke(1.dp, Mono.Smoke)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Overline(label)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, style = MaterialTheme.typography.headlineSmall.merge(NumberStyle), color = Mono.Snow, maxLines = 1)
                if (unit != null) {
                    Spacer(Modifier.width(4.dp))
                    Text(unit, style = MaterialTheme.typography.labelMedium, color = Mono.Fog, modifier = Modifier.padding(bottom = 4.dp))
                }
            }
            if (caption != null) {
                Text(caption, style = MaterialTheme.typography.labelSmall, color = Mono.Steel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun KeyValueRow(key: String, value: String?, mono: Boolean = true, onClick: (() -> Unit)? = null, divider: Boolean = true) {
    Column(Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.Top) {
            Text(key, style = MaterialTheme.typography.bodyMedium, color = Mono.Fog, modifier = Modifier.weight(0.42f))
            Text(
                value ?: "—",
                style = if (mono) MaterialTheme.typography.bodyMedium.merge(NumberStyle) else MaterialTheme.typography.bodyMedium,
                color = if (value == null) Mono.Steel else Mono.Snow,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(0.58f),
            )
        }
        if (divider) HorizontalDivider(color = Mono.Smoke, thickness = 1.dp)
    }
}

fun DeviceType.icon(): ImageVector = when (this) {
    DeviceType.ROUTER -> Icons.Rounded.Router
    DeviceType.ACCESS_POINT -> Icons.Rounded.WifiTethering
    DeviceType.PHONE -> Icons.Rounded.Smartphone
    DeviceType.TABLET -> Icons.Rounded.TabletAndroid
    DeviceType.COMPUTER -> Icons.Rounded.DesktopWindows
    DeviceType.LAPTOP -> Icons.Rounded.Laptop
    DeviceType.SERVER -> Icons.Rounded.Dns
    DeviceType.NAS -> Icons.Rounded.Storage
    DeviceType.TV -> Icons.Rounded.Tv
    DeviceType.STREAMER -> Icons.Rounded.Cast
    DeviceType.SPEAKER -> Icons.Rounded.Speaker
    DeviceType.CONSOLE -> Icons.Rounded.SportsEsports
    DeviceType.PRINTER -> Icons.Rounded.Print
    DeviceType.CAMERA -> Icons.Rounded.Videocam
    DeviceType.WATCH -> Icons.Rounded.Watch
    DeviceType.SMART_HOME -> Icons.Rounded.Lightbulb
    DeviceType.UNKNOWN -> Icons.Rounded.DevicesOther
}

/** Online devices get a solid white disc; offline ones a hollow outline. */
@Composable
fun DeviceBadge(type: DeviceType, online: Boolean, size: Dp = 48.dp) {
    Box(
        Modifier
            .size(size)
            .background(if (online) Mono.White else Mono.Ink, CircleShape)
            .border(1.dp, if (online) Mono.White else Mono.Ash, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(type.icon(), contentDescription = type.label, tint = if (online) Mono.Black else Mono.Steel, modifier = Modifier.size(size * 0.48f))
    }
}

@Composable
fun StatusDot(online: Boolean) {
    Box(
        Modifier.size(8.dp)
            .background(if (online) Mono.White else Color.Transparent, CircleShape)
            .border(1.dp, if (online) Mono.White else Mono.Steel, CircleShape),
    )
}

@Composable
fun Pill(text: String, filled: Boolean = false, modifier: Modifier = Modifier) {
    Surface(
        modifier,
        shape = RoundedCornerShape(50),
        color = if (filled) Mono.White else Mono.Graphite,
        border = if (filled) null else BorderStroke(1.dp, Mono.Smoke),
    ) {
        Text(
            text,
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = if (filled) Mono.Black else Mono.Mist,
        )
    }
}

@Composable
fun SpacedColumn(modifier: Modifier = Modifier, gap: Dp = 12.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap), content = content)
}

object Format {
    fun bps(bps: Float): String = when {
        bps >= 1e9 -> "%.2f Gbps".format(Locale.US, bps / 1e9)
        bps >= 1e6 -> "%.1f Mbps".format(Locale.US, bps / 1e6)
        bps >= 1e3 -> "%.0f kbps".format(Locale.US, bps / 1e3)
        else -> "%.0f bps".format(Locale.US, bps)
    }

    fun mbps(v: Double?): String = when {
        v == null -> "—"
        v >= 100 -> "%.0f".format(Locale.US, v)
        else -> "%.1f".format(Locale.US, v)
    }

    fun ms(v: Double?): String = v?.let { if (it < 10) "%.1f".format(Locale.US, it) else "%.0f".format(Locale.US, it) } ?: "—"

    fun relative(ts: Long, now: Long = System.currentTimeMillis()): String {
        val d = (now - ts).coerceAtLeast(0) / 1000
        return when {
            d < 60 -> "just now"
            d < 3600 -> "${d / 60} min ago"
            d < 86_400 -> "${d / 3600} h ago"
            d < 86_400 * 30 -> "${d / 86_400} d ago"
            else -> date(ts)
        }
    }

    fun date(ts: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(ts))
    fun dateTime(ts: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ts))

    fun duration(seconds: Int): String = when {
        seconds >= 86_400 -> "${seconds / 86_400} d ${seconds % 86_400 / 3600} h"
        seconds >= 3600 -> "${seconds / 3600} h ${seconds % 3600 / 60} min"
        else -> "${seconds / 60} min"
    }
}
