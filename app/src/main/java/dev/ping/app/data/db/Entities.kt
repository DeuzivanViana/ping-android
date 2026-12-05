package dev.ping.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** A Wi-Fi network (identified by its gateway and subnet) that has been scanned at least once. */
@Entity(tableName = "networks")
data class NetworkEntity(
    @PrimaryKey val id: String,
    val ssid: String?,
    val bssid: String?,
    val gatewayIp: String,
    val cidr: String,
    val firstSeen: Long,
    val lastScan: Long,
    val lastScanDurationMs: Long = 0,
)

/** Every device ever discovered, online or not. */
@Entity(
    tableName = "devices",
    indices = [Index("networkId"), Index("ip")],
)
data class DeviceEntity(
    @PrimaryKey val id: String,
    val networkId: String,
    val ip: String,
    val mac: String? = null,
    val macRandomized: Boolean = false,
    val vendor: String? = null,
    val hostname: String? = null,
    val netbiosName: String? = null,
    val friendlyName: String? = null,
    val brand: String? = null,
    val model: String? = null,
    val os: String? = null,
    val deviceType: String = "UNKNOWN",
    val confidence: Int = 0,
    /** Comma separated discovered services, e.g. "AirPlay,Google Cast,HTTP". */
    val services: String = "",
    /** Comma separated open TCP ports. */
    val openPorts: String = "",
    /** Extra evidence, one "key\tvalue" per line, shown in the details screen. */
    val evidence: String = "",
    val latencyMs: Int? = null,
    val isGateway: Boolean = false,
    val isSelf: Boolean = false,
    val isOnline: Boolean = true,
    val isFavorite: Boolean = false,
    val customName: String? = null,
    val customType: String? = null,
    val notes: String? = null,
    val firstSeen: Long,
    val lastSeen: Long,
)

@Entity(tableName = "speed_tests")
data class SpeedTestEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val networkId: String?,
    val ssid: String?,
    val downloadMbps: Double,
    val uploadMbps: Double,
    val pingMs: Double,
    val jitterMs: Double,
    val server: String?,
)
