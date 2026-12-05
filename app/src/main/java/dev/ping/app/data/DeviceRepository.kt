package dev.ping.app.data

import dev.ping.app.data.db.DeviceEntity
import dev.ping.app.data.db.NetworkEntity
import dev.ping.app.data.db.PingDatabase
import dev.ping.app.data.db.SpeedTestEntity
import kotlinx.coroutines.flow.Flow

class DeviceRepository(private val db: PingDatabase) {

    fun observeDevices(networkId: String): Flow<List<DeviceEntity>> = db.devices().observeForNetwork(networkId)
    fun observeAllDevices(): Flow<List<DeviceEntity>> = db.devices().observeAll()
    fun observeDevice(id: String): Flow<DeviceEntity?> = db.devices().observe(id)
    fun observeNetwork(id: String): Flow<NetworkEntity?> = db.networks().observe(id)
    fun observeSpeedTests(): Flow<List<SpeedTestEntity>> = db.speedTests().observeRecent()

    suspend fun saveNetwork(network: NetworkEntity) {
        val existing = db.networks().get(network.id)
        db.networks().upsert(network.copy(firstSeen = existing?.firstSeen ?: network.firstSeen))
    }

    /**
     * Inserts or updates a scanned device, merging it with what we already know.
     * Devices are keyed by MAC address when Android lets us read it, otherwise by IP address.
     * User edits (custom name/type, notes, favorite) are always preserved.
     */
    suspend fun saveScanned(device: DeviceEntity) {
        val dao = db.devices()
        val existing = dao.get(device.id)
        // If we now know the MAC of a device that was previously stored by IP, migrate it.
        val ipKeyed = if (device.mac != null) dao.get(ipKey(device.networkId, device.ip)) else null
        val previous = existing ?: ipKeyed
        val merged = if (previous == null) device else device.copy(
            mac = device.mac ?: previous.mac,
            macRandomized = if (device.mac != null) device.macRandomized else previous.macRandomized,
            vendor = device.vendor ?: previous.vendor,
            hostname = device.hostname ?: previous.hostname,
            netbiosName = device.netbiosName ?: previous.netbiosName,
            friendlyName = device.friendlyName ?: previous.friendlyName,
            brand = device.brand ?: previous.brand,
            model = device.model ?: previous.model,
            os = device.os ?: previous.os,
            deviceType = if (device.deviceType == "UNKNOWN" || device.confidence < previous.confidence / 2) previous.deviceType else device.deviceType,
            confidence = maxOf(device.confidence, if (device.deviceType == "UNKNOWN") previous.confidence else 0),
            services = mergeCsv(previous.services, device.services),
            openPorts = mergeCsv(previous.openPorts, device.openPorts),
            evidence = device.evidence.ifBlank { previous.evidence },
            latencyMs = device.latencyMs ?: previous.latencyMs,
            isFavorite = previous.isFavorite,
            customName = previous.customName,
            customType = previous.customType,
            notes = previous.notes,
            firstSeen = minOf(previous.firstSeen, device.firstSeen),
        )
        if (ipKeyed != null && ipKeyed.id != device.id) dao.delete(ipKeyed.id)
        dao.upsert(merged)
    }

    suspend fun markOffline(networkId: String, scanStartedAt: Long) = db.devices().markOffline(networkId, scanStartedAt)
    suspend fun rename(id: String, name: String?) = db.devices().rename(id, name?.takeIf { it.isNotBlank() })
    suspend fun setCustomType(id: String, type: String?) = db.devices().setCustomType(id, type)
    suspend fun setFavorite(id: String, favorite: Boolean) = db.devices().setFavorite(id, favorite)
    suspend fun setNotes(id: String, notes: String?) = db.devices().setNotes(id, notes?.takeIf { it.isNotBlank() })
    suspend fun setOpenPorts(id: String, ports: List<Int>) = db.devices().setOpenPorts(id, ports.sorted().joinToString(","))
    suspend fun forget(id: String) = db.devices().delete(id)
    suspend fun forgetOffline(networkId: String) = db.devices().deleteOffline(networkId)
    suspend fun saveSpeedTest(test: SpeedTestEntity) = db.speedTests().insert(test)
    suspend fun clearSpeedTests() = db.speedTests().clear()

    companion object {
        fun macKey(networkId: String, mac: String) = "$networkId|mac:${mac.lowercase()}"
        fun ipKey(networkId: String, ip: String) = "$networkId|ip:$ip"

        private fun mergeCsv(a: String, b: String): String {
            if (b.isBlank()) return a
            if (a.isBlank()) return b
            return (a.split(',') + b.split(',')).map { it.trim() }.filter { it.isNotEmpty() }.distinct().let { list ->
                if (list.all { it.toIntOrNull() != null }) list.sortedBy { it.toInt() } else list
            }.joinToString(",")
        }
    }
}
