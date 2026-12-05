package dev.ping.app.net

import dev.ping.app.net.scan.MdnsHost
import dev.ping.app.net.scan.NetBiosInfo
import dev.ping.app.net.scan.Probes
import dev.ping.app.net.scan.UpnpInfo

/** Everything we managed to learn about one IP address. */
data class Fingerprint(
    val ip: String,
    val mac: String? = null,
    val vendor: String? = null,
    val reverseDns: String? = null,
    val mdns: MdnsHost? = null,
    val upnp: UpnpInfo? = null,
    val netbios: NetBiosInfo? = null,
    val http: Probes.HttpInfo? = null,
    val openPorts: Set<Int> = emptySet(),
    val isGateway: Boolean = false,
    val isSelf: Boolean = false,
    val selfModel: String? = null,
    val selfBrand: String? = null,
)

data class Classification(
    val type: DeviceType,
    val confidence: Int,
    val name: String?,
    val hostname: String?,
    val brand: String?,
    val model: String?,
    val os: String?,
    val services: List<String>,
    val evidence: List<Pair<String, String>>,
)

/**
 * Heuristic engine that turns raw network evidence into "this is a Samsung Smart TV".
 * Every signal adds points to one or more device types; the highest score wins.
 */
object DeviceClassifier {

    private class Scores {
        val map = HashMap<DeviceType, Int>()
        val reasons = ArrayList<Pair<String, String>>()
        fun add(type: DeviceType, points: Int, reason: String? = null) {
            map[type] = (map[type] ?: 0) + points
            reason?.let { reasons += "Hint" to it }
        }
    }

    fun classify(fp: Fingerprint): Classification {
        val s = Scores()
        val evidence = ArrayList<Pair<String, String>>()
        var brand: String? = null
        var model: String? = null
        var os: String? = null

        val mdns = fp.mdns
        val upnp = fp.upnp
        val txt = mdns?.txt.orEmpty()
        val serviceTypes = mdns?.serviceTypes.orEmpty().map { it.lowercase() }
        val vendor = fp.vendor
        val v = vendor?.lowercase().orEmpty()
        val ports = fp.openPorts

        val hostname = pickHostname(fp)
        val h = hostname?.lowercase().orEmpty()

        // ---------- Self & gateway ----------
        if (fp.isSelf) {
            s.add(DeviceType.PHONE, 100, "This is your device")
            brand = fp.selfBrand; model = fp.selfModel; os = "Android"
        }
        if (fp.isGateway) s.add(DeviceType.ROUTER, 80, "Default gateway of this network")

        // ---------- mDNS services ----------
        fun has(service: String) = serviceTypes.any { it.startsWith(service) }
        if (has("_googlecast")) {
            val md = txt["md"].orEmpty()
            val mdl = md.lowercase()
            when {
                mdl.contains("chromecast") || mdl.contains("google tv streamer") -> s.add(DeviceType.STREAMER, 60, "Google Cast: $md")
                mdl.contains("nest") || mdl.contains("home") || mdl.contains("speaker") || mdl.contains("audio") -> s.add(DeviceType.SPEAKER, 60, "Google Cast: $md")
                mdl.contains("hub") || mdl.contains("display") -> s.add(DeviceType.SMART_HOME, 50, "Google Cast: $md")
                else -> s.add(DeviceType.TV, 45, "Google Cast receiver")
            }
            if (md.isNotBlank()) model = model ?: md
            if (mdl.contains("chromecast") || mdl.contains("nest") || mdl.contains("google")) brand = brand ?: "Google"
        }
        txt["model"]?.let { m -> appleModel(m)?.let { (type, nice) -> s.add(type, 70, "Apple model id $m"); brand = "Apple"; model = model ?: nice } }
        txt["am"]?.let { m -> appleModel(m)?.let { (type, nice) -> s.add(type, 70, "Apple model id $m"); brand = "Apple"; model = model ?: nice } }
        if (has("_companion-link") || has("_apple-mobdev2")) {
            brand = brand ?: "Apple"; s.add(DeviceType.PHONE, 15, "Apple Continuity service")
        }
        if (has("_airplay") || has("_raop")) {
            if (v.contains("apple") || brand == "Apple") s.add(DeviceType.STREAMER, 10) else s.add(DeviceType.TV, 30, "AirPlay receiver")
        }
        if (has("_sleep-proxy")) s.add(DeviceType.STREAMER, 15, "Bonjour sleep proxy (Apple TV / HomePod)")
        if (has("_ipp") || has("_printer") || has("_pdl-datastream") || has("_uscan") || has("_scanner")) {
            s.add(DeviceType.PRINTER, 80, "Advertises printing services")
            txt["ty"]?.let { model = model ?: it }
            txt["usb_mfg"]?.let { brand = brand ?: it }
            txt["usb_mdl"]?.let { model = model ?: it }
        }
        if (has("_smb") || has("_afpovertcp")) s.add(DeviceType.COMPUTER, 20, "File sharing")
        if (has("_adisk")) s.add(DeviceType.NAS, 25, "Time Machine disk")
        if (has("_workstation") || has("_ssh") || has("_sftp-ssh") || has("_rfb") || has("_nvstream")) s.add(DeviceType.COMPUTER, 25, "Workstation services")
        if (has("_spotify-connect") || has("_sonos")) s.add(DeviceType.SPEAKER, 30, "Audio receiver")
        if (has("_amzn-wplay")) s.add(DeviceType.TV, 50, "Amazon Fire TV")
        if (has("_androidtvremote")) s.add(DeviceType.TV, 60, "Android TV remote service")
        if (has("_lgsmarttv")) { s.add(DeviceType.TV, 70, "LG webOS TV"); brand = brand ?: "LG" }
        if (has("_viziocast")) { s.add(DeviceType.TV, 70, "Vizio TV"); brand = brand ?: "Vizio" }
        if (has("_hap") || has("_homekit") || has("_matter") || has("_hue") || has("_esphomelib") || has("_miio") ||
            has("_ewelink") || has("_shelly") || has("_nanoleafapi") || has("_meshcop") || has("_trel")
        ) s.add(DeviceType.SMART_HOME, 45, "Smart home protocol (HomeKit/Matter/Zigbee bridge)")
        if (has("_home-assistant")) s.add(DeviceType.SERVER, 50, "Home Assistant")
        if (has("_airport")) { s.add(DeviceType.ACCESS_POINT, 60, "Apple AirPort"); brand = "Apple" }

        // ---------- UPnP ----------
        if (upnp != null) {
            val dt = upnp.deviceType?.lowercase().orEmpty()
            val man = upnp.manufacturer
            val desc = listOfNotNull(upnp.modelName, upnp.modelDescription, upnp.friendlyName, upnp.server).joinToString(" ").lowercase()
            when {
                dt.contains("internetgatewaydevice") || dt.contains("wanconnection") -> s.add(if (fp.isGateway) DeviceType.ROUTER else DeviceType.ACCESS_POINT, 50, "UPnP Internet gateway")
                dt.contains("mediarenderer") -> s.add(DeviceType.TV, 25, "UPnP media renderer")
                dt.contains("mediaserver") -> s.add(DeviceType.NAS, 20, "UPnP media server")
                dt.contains("printer") -> s.add(DeviceType.PRINTER, 60, "UPnP printer")
                dt.contains("zoneplayer") -> s.add(DeviceType.SPEAKER, 70, "Sonos zone player")
                dt.contains("tvdevice") || dt.contains("screen") -> s.add(DeviceType.TV, 50, "UPnP TV")
                dt.contains("wfadevice") -> s.add(DeviceType.ACCESS_POINT, 25, "Wi-Fi Alliance device")
            }
            if (upnp.searchTargets.any { it.contains("dial", true) }) s.add(DeviceType.TV, 35, "DIAL (cast to TV) support")
            when {
                desc.contains("xbox") -> { s.add(DeviceType.CONSOLE, 80, "Xbox"); brand = "Microsoft" }
                desc.contains("playstation") || desc.contains("ps4") || desc.contains("ps5") -> { s.add(DeviceType.CONSOLE, 80, "PlayStation"); brand = "Sony" }
                desc.contains("roku") -> { s.add(DeviceType.TV, 60, "Roku"); brand = "Roku" }
                desc.contains("bravia") || desc.contains("smart tv") || desc.contains("smarttv") || desc.contains("tizen") || desc.contains("webos") -> s.add(DeviceType.TV, 50, "Smart TV software")
                desc.contains("synology") || desc.contains("diskstation") || desc.contains("qnap") -> s.add(DeviceType.NAS, 70, "NAS")
                desc.contains("camera") || desc.contains("ipc") || desc.contains("nvr") || desc.contains("dvr") -> s.add(DeviceType.CAMERA, 50, "Camera / recorder")
                desc.contains("echo") || desc.contains("alexa") -> s.add(DeviceType.SPEAKER, 50, "Amazon Echo")
                desc.contains("printer") || desc.contains("laserjet") || desc.contains("deskjet") || desc.contains("officejet") -> s.add(DeviceType.PRINTER, 50, "Printer")
                desc.contains("windows") -> s.add(DeviceType.COMPUTER, 25, "Windows")
                desc.contains("router") || desc.contains("gateway") || desc.contains("archer") || desc.contains("wireless") -> s.add(if (fp.isGateway) DeviceType.ROUTER else DeviceType.ACCESS_POINT, 30, "Networking gear")
            }
            if (!man.isNullOrBlank() && !man.contains("microsoft", true)) brand = brand ?: cleanBrand(man)
            val upnpModel = listOfNotNull(upnp.modelName, upnp.modelNumber?.takeIf { upnp.modelName?.contains(it) != true })
                .joinToString(" ").takeIf { it.isNotBlank() }
            if (upnpModel != null && upnpModel.length < 60) model = model ?: upnpModel
            if (upnp.server?.contains("windows", true) == true) os = os ?: "Windows"
            if (upnp.server?.contains("linux", true) == true) os = os ?: "Linux"
        }

        // ---------- NetBIOS ----------
        fp.netbios?.let { nb ->
            s.add(DeviceType.COMPUTER, 30, "Answers NetBIOS (Windows / Samba)")
            if (nb.isFileServer) s.add(DeviceType.COMPUTER, 10)
        }

        // ---------- Open ports ----------
        if (62078 in ports) { s.add(DeviceType.PHONE, 55, "Apple device sync port 62078"); brand = brand ?: "Apple"; os = os ?: "iOS / iPadOS" }
        if (3389 in ports) { s.add(DeviceType.COMPUTER, 50, "Remote Desktop open"); os = os ?: "Windows" }
        if (445 in ports || 139 in ports) s.add(DeviceType.COMPUTER, 25, "SMB file sharing open")
        if (135 in ports) { s.add(DeviceType.COMPUTER, 30, "MS RPC open"); os = os ?: "Windows" }
        if (548 in ports) { s.add(DeviceType.COMPUTER, 25, "AFP open (Mac)"); os = os ?: "macOS" }
        if (9100 in ports || 631 in ports || 515 in ports) s.add(DeviceType.PRINTER, 55, "Printer ports open")
        if (554 in ports || 8899 in ports || 34567 in ports || 37777 in ports) s.add(DeviceType.CAMERA, 45, "Camera / DVR ports open")
        if (8008 in ports || 8009 in ports) s.add(DeviceType.TV, 20, "Google Cast ports")
        if (8060 in ports) { s.add(DeviceType.TV, 60, "Roku control port"); brand = brand ?: "Roku" }
        if (8001 in ports || 8002 in ports) { s.add(DeviceType.TV, 50, "Samsung TV control port"); brand = brand ?: "Samsung" }
        if (3000 in ports && 3001 in ports) s.add(DeviceType.TV, 40, "LG webOS ports")
        if (6466 in ports) s.add(DeviceType.TV, 50, "Android TV remote port")
        if (5555 in ports) s.add(DeviceType.TV, 20, "ADB over network (often Android TV boxes)")
        if (1400 in ports) { s.add(DeviceType.SPEAKER, 60, "Sonos port"); brand = brand ?: "Sonos" }
        if (9295 in ports) { s.add(DeviceType.CONSOLE, 70, "PlayStation Remote Play"); brand = brand ?: "Sony" }
        if (32400 in ports) s.add(DeviceType.SERVER, 40, "Plex media server")
        if (8123 in ports) s.add(DeviceType.SERVER, 40, "Home Assistant")
        if (1883 in ports) s.add(DeviceType.SERVER, 20, "MQTT broker")
        if (5000 in ports && 5001 in ports) s.add(DeviceType.NAS, 30, "Synology DSM ports")
        if (22 in ports && ports.size <= 3 && !fp.isGateway) s.add(DeviceType.SERVER, 15, "SSH only")
        if (53 in ports) s.add(if (fp.isGateway) DeviceType.ROUTER else DeviceType.SERVER, 15, "Runs DNS")

        // ---------- HTTP ----------
        fp.http?.let { http ->
            val text = listOfNotNull(http.server, http.title, http.realm).joinToString(" ").lowercase()
            when {
                Regex("router|gateway|archer|deco|tp-link|tplink|mercusys|tenda|d-link|netgear|asus|huawei|zte|fiberhome|nokia|intelbras|multilaser|sagemcom|technicolor|mikrotik|ubiquiti|unifi|openwrt|luci").containsMatchIn(text) ->
                    s.add(if (fp.isGateway) DeviceType.ROUTER else DeviceType.ACCESS_POINT, 35, "Router web interface")
                Regex("camera|ipc|dvr|nvr|hikvision|dahua|webcam|netsurveillance|ezviz|imou").containsMatchIn(text) -> s.add(DeviceType.CAMERA, 55, "Camera web interface")
                Regex("printer|laserjet|officejet|epson|brother|canon|kyocera|ricoh|xerox").containsMatchIn(text) -> s.add(DeviceType.PRINTER, 55, "Printer web interface")
                Regex("synology|diskstation|qnap|truenas|openmediavault|unraid").containsMatchIn(text) -> s.add(DeviceType.NAS, 60, "NAS web interface")
                Regex("tasmota|shelly|esphome|wled|sonoff|tuya").containsMatchIn(text) -> s.add(DeviceType.SMART_HOME, 60, "Smart home firmware")
                Regex("home assistant|plex|jellyfin|pi-hole|portainer|proxmox").containsMatchIn(text) -> s.add(DeviceType.SERVER, 50, "Self-hosted server")
            }
        }

        // ---------- Hostname ----------
        if (h.isNotEmpty()) {
            fun hm(re: String) = Regex(re).containsMatchIn(h)
            when {
                hm("iphone") -> { s.add(DeviceType.PHONE, 70, "Hostname"); brand = brand ?: "Apple"; os = os ?: "iOS" }
                hm("ipad") -> { s.add(DeviceType.TABLET, 70, "Hostname"); brand = brand ?: "Apple"; os = os ?: "iPadOS" }
                hm("macbook") -> { s.add(DeviceType.LAPTOP, 70, "Hostname"); brand = brand ?: "Apple"; os = os ?: "macOS" }
                hm("imac|mac-?mini|mac-?pro|mac-?studio") -> { s.add(DeviceType.COMPUTER, 70, "Hostname"); brand = brand ?: "Apple"; os = os ?: "macOS" }
                hm("apple-?tv") -> { s.add(DeviceType.STREAMER, 70, "Hostname"); brand = brand ?: "Apple" }
                hm("homepod") -> { s.add(DeviceType.SPEAKER, 70, "Hostname"); brand = brand ?: "Apple" }
                hm("apple-?watch") -> { s.add(DeviceType.WATCH, 70, "Hostname"); brand = brand ?: "Apple" }
                hm("galaxy-?tab|sm-[tx]\\d|tab-|-tab|tablet|kindle|fire-?hd|lenovo-?tab|mipad|redmi-?pad") -> s.add(DeviceType.TABLET, 60, "Hostname")
                hm("galaxy-?watch|watch") -> s.add(DeviceType.WATCH, 50, "Hostname")
                hm("android|galaxy|sm-[asgmnfe]\\d|redmi|poco|xiaomi|^mi-|moto|motorola|pixel|oneplus|oppo|vivo|realme|huawei|honor|nokia|asus_|infinix|tecno|itel|lg-") -> {
                    s.add(DeviceType.PHONE, 55, "Hostname"); os = os ?: "Android"
                }
                hm("^desktop-|-pc$|^pc-|workstation") -> { s.add(DeviceType.COMPUTER, 55, "Windows-style hostname"); os = os ?: "Windows" }
                hm("^laptop-|notebook|thinkpad|-laptop|zenbook|vivobook|ideapad|inspiron|latitude|pavilion|aspire|xps") -> { s.add(DeviceType.LAPTOP, 55, "Hostname"); os = os ?: if (h.startsWith("laptop-")) "Windows" else null }
                hm("chromecast|google-?tv") -> { s.add(DeviceType.STREAMER, 60, "Hostname"); brand = brand ?: "Google" }
                hm("bravia|smart-?tv|samsung-?tv|lgwebos|webos|tizen|roku|fire-?tv|^aft[a-z]|tcl|hisense|philips-?tv|androidtv|android-tv|mibox|tv-?box|^tv") -> s.add(DeviceType.TV, 60, "Hostname")
                hm("echo|alexa|google-?home|nest-?(mini|audio|hub)|sonos|homepod") -> s.add(DeviceType.SPEAKER, 60, "Hostname")
                hm("playstation|ps[345]|xbox|nintendo|switch") -> s.add(DeviceType.CONSOLE, 65, "Hostname")
                hm("printer|epson|brother|canon|laserjet|officejet|deskjet|^hp[0-9a-f]{6}|^npi[0-9a-f]+") -> s.add(DeviceType.PRINTER, 65, "Hostname")
                hm("cam|ipc|hikvision|dahua|intelbras|ezviz|imou|yi-|wyze|reolink|dvr|nvr") -> s.add(DeviceType.CAMERA, 55, "Hostname")
                hm("esp[-_]?(32|8266)?|tasmota|shelly|sonoff|tuya|wled|smart-?(plug|bulb|lamp)|lamp|bulb|plug|yeelink|yeelight|broadlink|ring-|nest|tado|hue|switchbot|meross|govee") -> s.add(DeviceType.SMART_HOME, 50, "Hostname")
                hm("synology|diskstation|qnap|nas|truenas|unraid") -> s.add(DeviceType.NAS, 60, "Hostname")
                hm("raspberrypi|ubuntu|debian|fedora|arch|server|proxmox|docker|homeassistant|pihole|pi-hole") -> s.add(DeviceType.SERVER, 45, "Hostname")
                hm("router|gateway|modem|archer|deco|mesh|repeater|extender|eero|orbi|velop") -> s.add(if (fp.isGateway) DeviceType.ROUTER else DeviceType.ACCESS_POINT, 50, "Hostname")
            }
        }

        // ---------- MAC vendor ----------
        if (v.isNotEmpty()) {
            fun vm(re: String) = Regex(re).containsMatchIn(v)
            when {
                vm("espressif|tuya|shelly|itead|sonoff|lifx|signify|philips lighting|broadlink|wiz|ledvance|tp-link systems|chuango|meross|yeelink|govee|ring|nest labs|ecobee|ezviz|xiaomi communications|lumi") -> s.add(DeviceType.SMART_HOME, 25, "Vendor $vendor")
                vm("hikvision|dahua|intelbras|reolink|wyze|xiongmai|uniview|axis communications|hanwha|imou") -> s.add(DeviceType.CAMERA, 25, "Vendor $vendor")
                vm("sony interactive|nintendo") -> s.add(DeviceType.CONSOLE, 40, "Vendor $vendor")
                vm("roku|vizio|tcl|hisense|skyworth|tpv|funai|vestel") -> s.add(DeviceType.TV, 35, "Vendor $vendor")
                vm("sonos|bose|harman|denon|marantz|yamaha|bang") -> s.add(DeviceType.SPEAKER, 35, "Vendor $vendor")
                vm("amazon") -> s.add(DeviceType.SPEAKER, 15, "Vendor $vendor")
                vm("synology|qnap|western digital|seagate|buffalo|asustor") -> s.add(DeviceType.NAS, 35, "Vendor $vendor")
                vm("seiko epson|brother|canon|lexmark|kyocera|ricoh|xerox|zebra") -> s.add(DeviceType.PRINTER, 35, "Vendor $vendor")
                vm("raspberry") -> s.add(DeviceType.SERVER, 30, "Raspberry Pi")
                vm("intel corporate|liteon|azurewave|hon hai|foxconn|dell|lenovo|asustek|giga-byte|micro-star|quanta|compal|wistron|pegatron|chicony|clevo|realtek|rivet|killer|microsoft") -> s.add(DeviceType.COMPUTER, 20, "Vendor $vendor")
                vm("motorola|xiaomi|huawei device|oneplus|oppo|vivo|realme|guangdong oppo|zte mobile|tecno|transsion|hmd global|nothing") -> s.add(DeviceType.PHONE, 25, "Vendor $vendor")
                vm("samsung") -> { s.add(DeviceType.PHONE, 12); s.add(DeviceType.TV, 10) }
                vm("lg electronics|lg innotek") -> { s.add(DeviceType.TV, 15); s.add(DeviceType.PHONE, 5) }
                vm("google") -> { s.add(DeviceType.PHONE, 10); s.add(DeviceType.SPEAKER, 10) }
                vm("apple") -> s.add(DeviceType.PHONE, 10)
                vm("arris|technicolor|sagemcom|askey|mitrastar|zte|fiberhome|ubiquiti|mikrotik|netgear|d-link|tenda|mercusys|tp-link|cisco|aruba|ruckus|eero|huawei technologies|nokia|zyxel|draytek|cambium|commscope|actiontec|sercomm|shenzhen four seas") ->
                    s.add(if (fp.isGateway) DeviceType.ROUTER else DeviceType.ACCESS_POINT, 25, "Vendor $vendor")
            }
            if (brand == null) brand = cleanBrand(vendor!!)
        }

        // ---------- OS guesses ----------
        fp.http?.server?.let { srv ->
            when {
                srv.contains("Microsoft", true) -> os = os ?: "Windows"
                srv.contains("Ubuntu", true) || srv.contains("Debian", true) -> os = os ?: "Linux"
            }
        }
        if (fp.netbios != null && 22 !in ports && os == null) os = "Windows"
        if (brand == "Apple" && os == null) os = when (s.map.maxByOrNull { it.value }?.key) {
            DeviceType.PHONE -> "iOS"
            DeviceType.TABLET -> "iPadOS"
            DeviceType.COMPUTER, DeviceType.LAPTOP -> "macOS"
            DeviceType.STREAMER -> "tvOS"
            DeviceType.WATCH -> "watchOS"
            else -> null
        }

        val best = s.map.maxByOrNull { it.value }
        val type = if (best == null || best.value < 15) DeviceType.UNKNOWN else best.key
        val confidence = (best?.value ?: 0).coerceAtMost(100)

        // ---------- Display name ----------
        val friendly = upnp?.friendlyName?.takeUnless { it.contains("upnp", true) || it.matches(Regex("[0-9.:]+.*")) }
            ?: txt["fn"] ?: txt["n"]
            ?: mdns?.instanceNames?.firstOrNull { !it.matches(Regex("([0-9A-Fa-f]{2}[:-]?){6}.*")) && !it.contains("@") && it.length < 50 }
        val name = friendly ?: hostname?.let(::prettyHostname) ?: fp.netbios?.name

        // ---------- Services ----------
        val services = linkedSetOf<String>()
        serviceTypes.forEach { t -> serviceName(t)?.let(services::add) }
        if (upnp != null) services += "UPnP"
        if (fp.netbios != null) services += "NetBIOS"
        ports.forEach { p -> if (p == 80 || p == 443 || p == 22 || p == 445 || p == 554 || p == 3389) services += Probes_label(p) }

        // ---------- Evidence for the details screen ----------
        fp.mac?.let { evidence += "MAC address" to it }
        vendor?.let { evidence += "MAC vendor" to it }
        fp.reverseDns?.let { evidence += "Reverse DNS" to it }
        mdns?.hostnames?.forEach { evidence += "mDNS hostname" to it }
        mdns?.instanceNames?.take(6)?.forEach { evidence += "Bonjour name" to it }
        txt.filterKeys { it in INTERESTING_TXT }.forEach { (k, value) -> evidence += "TXT $k" to value }
        upnp?.let { u ->
            u.friendlyName?.let { evidence += "UPnP name" to it }
            u.manufacturer?.let { evidence += "UPnP manufacturer" to it }
            u.modelName?.let { evidence += "UPnP model" to it }
            u.modelNumber?.let { evidence += "UPnP model number" to it }
            u.modelDescription?.let { evidence += "UPnP description" to it }
            u.deviceType?.let { evidence += "UPnP type" to it.removePrefix("urn:schemas-upnp-org:device:") }
            u.server?.let { evidence += "UPnP server" to it }
        }
        fp.netbios?.let { nb ->
            nb.name?.let { evidence += "NetBIOS name" to it }
            nb.workgroup?.let { evidence += "Workgroup" to it }
        }
        fp.http?.let { hi ->
            hi.server?.let { evidence += "HTTP server" to it }
            hi.title?.let { evidence += "Web page title" to it }
            hi.realm?.let { evidence += "HTTP auth realm" to it }
        }
        evidence += s.reasons.distinct().take(8)

        return Classification(
            type = type,
            confidence = confidence,
            name = name,
            hostname = hostname,
            brand = brand,
            model = model,
            os = os,
            services = services.toList(),
            evidence = evidence,
        )
    }

    @Suppress("FunctionName")
    private fun Probes_label(port: Int) = when (port) {
        80 -> "HTTP"; 443 -> "HTTPS"; 22 -> "SSH"; 445 -> "SMB"; 554 -> "RTSP"; 3389 -> "RDP"; else -> port.toString()
    }

    private val INTERESTING_TXT = setOf("md", "fn", "model", "am", "ty", "usb_mfg", "usb_mdl", "manufacturer", "product", "osxvers", "srcvers", "deviceid", "rpmd", "ve", "note")

    private fun pickHostname(fp: Fingerprint): String? {
        val candidates = listOfNotNull(fp.mdns?.hostnames?.firstOrNull(), fp.reverseDns, fp.netbios?.name)
        return candidates.firstOrNull { c ->
            !c.matches(Regex("[0-9.]+")) && !c.matches(Regex("(?i)[0-9a-f]{8}-[0-9a-f]{4}-.*")) && !c.matches(Regex("(?i)[0-9a-f-]{32,}"))
        }?.substringBefore(".lan")?.substringBefore(".home")?.substringBefore(".local")
    }

    private fun prettyHostname(h: String): String = h.substringBefore('.').replace('-', ' ').replace('_', ' ').trim()
        .split(' ').joinToString(" ") { w -> if (w.length <= 3 && w.all { it.isLetter() } && w.lowercase() != w) w else w.replaceFirstChar { it.uppercase() } }

    private fun cleanBrand(raw: String): String {
        val s = raw.replace(Regex("(?i)\\b(electronics|electronic|technologies|technology|communications|corporation|corp|inc|ltd|co\\.?|international|mobile communication|device|devices|computer|digital|network|networks|systems)\\b\\.?"), "")
            .replace(Regex("[,.]+$"), "").replace(Regex("\\s+"), " ").trim()
        val known = mapOf(
            "hon hai precision ind" to "Foxconn", "guangdong oppo" to "OPPO", "samsung" to "Samsung", "apple" to "Apple",
            "xiaomi" to "Xiaomi", "huawei" to "Huawei", "tp-link" to "TP-Link", "intelbras" to "Intelbras", "lg" to "LG",
            "sony interactive" to "Sony", "motorola" to "Motorola", "amazon" to "Amazon", "google" to "Google",
            "espressif" to "Espressif (ESP32/ESP8266)", "raspberry pi" to "Raspberry Pi", "intel" to "Intel", "microsoft" to "Microsoft",
        )
        return known.entries.firstOrNull { s.lowercase().startsWith(it.key) }?.value
            ?: s.lowercase().split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }.ifBlank { raw }
    }

    fun serviceName(type: String): String? = when {
        type.startsWith("_googlecast") -> "Google Cast"
        type.startsWith("_airplay") -> "AirPlay"
        type.startsWith("_raop") -> "AirPlay audio"
        type.startsWith("_companion-link") -> "Apple Continuity"
        type.startsWith("_apple-mobdev2") -> "Apple Wi-Fi sync"
        type.startsWith("_sleep-proxy") -> "Bonjour Sleep Proxy"
        type.startsWith("_hap") || type.startsWith("_homekit") -> "HomeKit"
        type.startsWith("_matter") -> "Matter"
        type.startsWith("_ipp") -> "IPP printing"
        type.startsWith("_printer") -> "LPD printing"
        type.startsWith("_pdl-datastream") -> "Raw printing"
        type.startsWith("_uscan") || type.startsWith("_scanner") -> "Scanner"
        type.startsWith("_smb") -> "SMB file sharing"
        type.startsWith("_afpovertcp") -> "AFP file sharing"
        type.startsWith("_adisk") -> "Time Machine"
        type.startsWith("_ssh") || type.startsWith("_sftp") -> "SSH"
        type.startsWith("_rfb") -> "Screen sharing (VNC)"
        type.startsWith("_spotify-connect") -> "Spotify Connect"
        type.startsWith("_sonos") -> "Sonos"
        type.startsWith("_amzn-wplay") -> "Amazon Fire TV"
        type.startsWith("_androidtvremote") -> "Android TV remote"
        type.startsWith("_hue") -> "Philips Hue"
        type.startsWith("_esphomelib") -> "ESPHome"
        type.startsWith("_home-assistant") -> "Home Assistant"
        type.startsWith("_http.") || type == "_http._tcp" -> "Web interface"
        type.startsWith("_https") -> "Secure web interface"
        type.startsWith("_device-info") -> null
        type.startsWith("_workstation") -> "Workstation"
        type.startsWith("_nvstream") -> "NVIDIA GameStream"
        type.startsWith("_daap") -> "iTunes sharing"
        type.startsWith("_meshcop") || type.startsWith("_trel") -> "Thread border router"
        type.startsWith("_airport") -> "AirPort"
        type.startsWith("_mediaremotetv") -> "Apple TV remote"
        type.startsWith("_lgsmarttv") -> "LG webOS"
        else -> type.removePrefix("_").substringBefore("._").replaceFirstChar { it.uppercase() }
    }

    /** Maps Apple hardware identifiers (e.g. "iPhone15,2") to a device type and a human name. */
    fun appleModel(id: String): Pair<DeviceType, String>? {
        val known = mapOf(
            "AppleTV5,3" to "Apple TV HD", "AppleTV6,2" to "Apple TV 4K", "AppleTV11,1" to "Apple TV 4K (2nd gen)",
            "AppleTV14,1" to "Apple TV 4K (3rd gen)", "AudioAccessory1,1" to "HomePod", "AudioAccessory1,2" to "HomePod",
            "AudioAccessory5,1" to "HomePod mini", "AudioAccessory6,1" to "HomePod (2nd gen)",
            "iPhone12,1" to "iPhone 11", "iPhone12,3" to "iPhone 11 Pro", "iPhone12,5" to "iPhone 11 Pro Max", "iPhone12,8" to "iPhone SE (2nd gen)",
            "iPhone13,1" to "iPhone 12 mini", "iPhone13,2" to "iPhone 12", "iPhone13,3" to "iPhone 12 Pro", "iPhone13,4" to "iPhone 12 Pro Max",
            "iPhone14,4" to "iPhone 13 mini", "iPhone14,5" to "iPhone 13", "iPhone14,2" to "iPhone 13 Pro", "iPhone14,3" to "iPhone 13 Pro Max",
            "iPhone14,6" to "iPhone SE (3rd gen)", "iPhone14,7" to "iPhone 14", "iPhone14,8" to "iPhone 14 Plus", "iPhone15,2" to "iPhone 14 Pro",
            "iPhone15,3" to "iPhone 14 Pro Max", "iPhone15,4" to "iPhone 15", "iPhone15,5" to "iPhone 15 Plus", "iPhone16,1" to "iPhone 15 Pro",
            "iPhone16,2" to "iPhone 15 Pro Max", "iPhone17,3" to "iPhone 16", "iPhone17,4" to "iPhone 16 Plus", "iPhone17,1" to "iPhone 16 Pro",
            "iPhone17,2" to "iPhone 16 Pro Max", "iPhone17,5" to "iPhone 16e",
        )
        known[id]?.let { nice ->
            val type = when {
                id.startsWith("AppleTV") -> DeviceType.STREAMER
                id.startsWith("AudioAccessory") -> DeviceType.SPEAKER
                else -> DeviceType.PHONE
            }
            return type to nice
        }
        return when {
            id.startsWith("iPhone") -> DeviceType.PHONE to "iPhone ($id)"
            id.startsWith("iPad") -> DeviceType.TABLET to "iPad ($id)"
            id.startsWith("iPod") -> DeviceType.PHONE to "iPod touch ($id)"
            id.startsWith("MacBook") -> DeviceType.LAPTOP to id.replace(Regex("(\\d+),(\\d+)"), " ($1,$2)").replace("MacBookPro", "MacBook Pro").replace("MacBookAir", "MacBook Air")
            id.startsWith("Macmini") -> DeviceType.COMPUTER to "Mac mini ($id)"
            id.startsWith("iMac") -> DeviceType.COMPUTER to "iMac ($id)"
            id.startsWith("MacPro") -> DeviceType.COMPUTER to "Mac Pro ($id)"
            id.startsWith("Mac") -> DeviceType.COMPUTER to "Mac ($id)"
            id.startsWith("AppleTV") -> DeviceType.STREAMER to "Apple TV ($id)"
            id.startsWith("AudioAccessory") -> DeviceType.SPEAKER to "HomePod ($id)"
            id.startsWith("Watch") -> DeviceType.WATCH to "Apple Watch ($id)"
            id.startsWith("AirPort") -> DeviceType.ACCESS_POINT to "AirPort ($id)"
            else -> null
        }
    }
}
