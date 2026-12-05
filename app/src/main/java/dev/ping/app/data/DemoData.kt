package dev.ping.app.data

import dev.ping.app.data.db.DeviceEntity
import dev.ping.app.data.db.NetworkEntity
import dev.ping.app.data.db.SpeedTestEntity
import dev.ping.app.net.Subnet
import dev.ping.app.net.WifiSnapshot

/**
 * Sample devices used only by debug builds (launched with `--ez demo true`) to take the README
 * screenshots on an emulator, whose virtual network has almost nothing on it.
 */
object DemoData {

    suspend fun seed(repository: DeviceRepository, wifi: WifiSnapshot) {
        val networkId = wifi.networkId ?: return
        val subnet = wifi.subnet ?: return
        val now = System.currentTimeMillis()
        val hour = 3_600_000L
        val day = 24 * hour
        fun ip(host: Int) = Subnet.intToIp(subnet.network + host)

        repository.saveNetwork(NetworkEntity(networkId, wifi.ssid, wifi.bssid, wifi.gateway ?: ip(1), subnet.cidr, now - 40 * day, now - 2 * 60_000, 21_400))

        data class D(
            val host: Int, val name: String?, val hostname: String?, val type: String, val brand: String?, val model: String?,
            val os: String?, val vendor: String?, val services: String, val ports: String, val latency: Int?, val online: Boolean,
            val firstSeen: Long, val lastSeen: Long, val confidence: Int, val evidence: String, val fav: Boolean = false,
        )

        val gatewayHost = wifi.gateway?.let { Subnet.ipToInt(it) - subnet.network } ?: 1
        val devices = listOf(
            D(gatewayHost, "Archer C6", null, "ROUTER", "TP-Link", "Archer C6 v3.2", "Linux", "TP-Link", "UPnP,Web interface", "53,80,443,1900", 2, true, now - 40 * day, now, 100,
                "UPnP name\tArcher C6\nUPnP manufacturer\tTP-Link\nUPnP type\tInternetGatewayDevice:1\nHTTP server\tlighttpd\nWeb page title\tOpening...\nHint\tDefault gateway of this network"),
            D(23, "Ana's iPhone", "Anas-iPhone", "PHONE", "Apple", "iPhone 14 Pro", "iOS", null, "Apple Continuity,Apple Wi-Fi sync", "62078", 14, true, now - 31 * day, now, 100,
                "mDNS hostname\tAnas-iPhone\nTXT model\tiPhone15,2\nHint\tApple device sync port 62078\nHint\tHostname", fav = true),
            D(41, "Galaxy S23", "Galaxy-S23", "PHONE", "Samsung", "SM-S911B", "Android", null, "", "", 21, true, now - 12 * day, now, 55,
                "Reverse DNS\tGalaxy-S23.lan\nHint\tHostname"),
            D(52, "Living Room TV", "Samsung-TV", "TV", "Samsung", "QN55Q60C", "Tizen", "Samsung", "AirPlay,UPnP", "7000,8001,8002,9197", 6, true, now - 40 * day, now, 100,
                "UPnP name\t[TV] Living Room\nUPnP model\tQN55Q60C\nHint\tSamsung TV control port\nHint\tDIAL (cast to TV) support"),
            D(53, "Bedroom", "Chromecast-bedroom", "STREAMER", "Google", "Chromecast with Google TV", null, "Google", "Google Cast", "8008,8009", 9, true, now - 22 * day, now, 60,
                "TXT md\tChromecast\nTXT fn\tBedroom\nHint\tGoogle Cast: Chromecast"),
            D(60, "Kitchen Echo", "amazon-echo", "SPEAKER", "Amazon", "Echo Dot (5th gen)", null, "Amazon Technologies", "Spotify Connect", "4070", 18, true, now - 19 * day, now, 75,
                "MAC vendor\tAmazon Technologies\nHint\tAudio receiver"),
            D(77, "MacBook Air", "Anas-MacBook-Air", "LAPTOP", "Apple", "MacBook Air (M2)", "macOS", null, "AirPlay,SMB file sharing,SSH", "22,445,5000,7000", 4, true, now - 31 * day, now, 100,
                "mDNS hostname\tAnas-MacBook-Air\nTXT model\tMac14,2\nHint\tHostname"),
            D(81, "Desktop 7HQ2", "DESKTOP-7HQ2", "COMPUTER", "Intel", null, "Windows", "Intel Corporate", "NetBIOS,SMB", "135,139,445,3389", 3, true, now - 40 * day, now, 100,
                "NetBIOS name\tDESKTOP-7HQ2\nWorkgroup\tWORKGROUP\nHint\tRemote Desktop open"),
            D(90, "EPSON L3250", "EPSON-L3250", "PRINTER", "Epson", "L3250 Series", null, "Seiko Epson", "IPP printing,Scanner,Web interface", "80,443,631,9100", 11, true, now - 40 * day, now, 100,
                "TXT ty\tEPSON L3250 Series\nHint\tAdvertises printing services"),
            D(101, "Garage camera", "IPC-Garage", "CAMERA", "Intelbras", "iM5 SC", null, "Intelbras", "RTSP,Web interface", "80,554,37777", 7, true, now - 9 * day, now, 90,
                "MAC vendor\tIntelbras\nWeb page title\tWEB SERVICE\nHint\tCamera / DVR ports open"),
            D(115, "Smart plug", "ESP_3F1A2B", "SMART_HOME", "Espressif (ESP32/ESP8266)", null, null, "Espressif", "", "", 35, true, now - 15 * day, now, 50,
                "MAC vendor\tEspressif Inc.\nHint\tHostname"),
            D(120, "PS5", "PS5-7A3F", "CONSOLE", "Sony", "PlayStation 5", null, "Sony Interactive Entertainment", "UPnP", "9295", 5, true, now - 30 * 60_000, now, 100,
                "UPnP name\tPS5-7A3F\nHint\tPlayStation Remote Play"),
            D(34, "Ana's iPad", "Anas-iPad", "TABLET", "Apple", "iPad Air (5th gen)", "iPadOS", null, "Apple Continuity", "62078", null, false, now - 31 * day, now - 5 * hour, 100,
                "mDNS hostname\tAnas-iPad\nHint\tHostname"),
            D(46, "Redmi Note 12", "Redmi-Note-12", "PHONE", "Xiaomi", "Redmi Note 12", "Android", null, "", "", null, false, now - 6 * day, now - 2 * day, 55,
                "Reverse DNS\tRedmi-Note-12.lan\nHint\tHostname"),
            D(130, "Kindle", "kindle-7f2c", "TABLET", "Amazon", "Kindle Paperwhite", null, "Amazon Technologies", "", "", null, false, now - 25 * day, now - 9 * day, 60,
                "Reverse DNS\tkindle-7f2c.lan\nHint\tHostname"),
        )
        devices.forEach { d ->
            repository.saveScanned(
                DeviceEntity(
                    id = DeviceRepository.ipKey(networkId, ip(d.host)),
                    networkId = networkId,
                    ip = ip(d.host),
                    vendor = d.vendor,
                    hostname = d.hostname,
                    friendlyName = d.name,
                    brand = d.brand,
                    model = d.model,
                    os = d.os,
                    deviceType = d.type,
                    confidence = d.confidence,
                    services = d.services,
                    openPorts = d.ports,
                    evidence = d.evidence,
                    latencyMs = d.latency,
                    isGateway = d.host == gatewayHost,
                    isOnline = d.online,
                    firstSeen = d.firstSeen,
                    lastSeen = d.lastSeen,
                )
            )
            if (d.fav) repository.setFavorite(DeviceRepository.ipKey(networkId, ip(d.host)), true)
        }
        wifi.ipv4?.let { self ->
            repository.saveScanned(
                DeviceEntity(
                    id = DeviceRepository.ipKey(networkId, self), networkId = networkId, ip = self,
                    friendlyName = "This device", brand = "Google", model = "Pixel 8",
                    os = "Android", deviceType = "PHONE", confidence = 100, isSelf = true, latencyMs = 0,
                    firstSeen = now - 40 * day, lastSeen = now,
                )
            )
        }

        val history = listOf(
            Triple(312.4, 104.2, 9.8), Triple(298.1, 98.7, 11.2), Triple(355.0, 110.3, 8.9), Triple(241.6, 87.5, 14.6),
            Triple(330.2, 101.8, 9.1), Triple(347.9, 108.4, 8.4), Triple(289.3, 95.0, 10.7),
        )
        history.forEachIndexed { i, (down, up, ping) ->
            repository.saveSpeedTest(
                SpeedTestEntity(
                    timestamp = now - (history.size - i) * day - 3 * hour,
                    networkId = networkId, ssid = wifi.ssid, downloadMbps = down, uploadMbps = up,
                    pingMs = ping, jitterMs = ping / 6, server = "Cloudflare GRU",
                )
            )
        }
    }
}
