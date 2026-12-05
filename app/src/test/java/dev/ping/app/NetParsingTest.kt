package dev.ping.app

import dev.ping.app.net.DeviceClassifier
import dev.ping.app.net.DeviceType
import dev.ping.app.net.Fingerprint
import dev.ping.app.net.Subnet
import dev.ping.app.net.WifiMath
import dev.ping.app.net.scan.Dns
import dev.ping.app.net.scan.MdnsHost
import dev.ping.app.net.scan.NetBiosScanner
import dev.ping.app.net.scan.UpnpInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class NetParsingTest {

    @Test
    fun subnetMath() {
        val s = Subnet.of("192.168.1.37", 24)
        assertEquals("192.168.1.0/24", s.cidr)
        assertEquals("255.255.255.0", s.netmask)
        assertEquals("192.168.1.255", s.broadcastAddress)
        assertEquals(254, s.scanRange("192.168.1.37").size)
        assertEquals(1022, Subnet.of("10.0.5.9", 16).scanRange("10.0.5.9").size)
        assertTrue(s.contains("192.168.1.200"))
    }

    @Test
    fun wifiChannels() {
        assertEquals(6, WifiMath.channel(2437))
        assertEquals(36, WifiMath.channel(5180))
        assertEquals(1, WifiMath.channel(5955))
    }

    @Test
    fun dnsRoundTripWithCompression() {
        // Response: PTR _googlecast._tcp.local -> "TV._googlecast._tcp.local" (compressed), plus TXT and A.
        val out = ByteArrayOutputStream()
        fun u16(v: Int) { out.write(v shr 8); out.write(v and 0xFF) }
        fun name(n: String) { n.split('.').forEach { out.write(it.length); out.write(it.toByteArray()) }; out.write(0) }
        u16(0); u16(0x8400); u16(0); u16(3); u16(0); u16(0)
        val ptrNameOffset = out.size()
        name("_googlecast._tcp.local")
        u16(Dns.TYPE_PTR); u16(1); u16(0); u16(120)
        val rdata = byteArrayOf(2, 'T'.code.toByte(), 'V'.code.toByte(), (0xC0 or (ptrNameOffset shr 8)).toByte(), ptrNameOffset.toByte())
        u16(rdata.size); out.write(rdata)
        val instanceOffset = out.size() - 5
        // TXT
        out.write(0xC0); out.write(instanceOffset)
        u16(Dns.TYPE_TXT); u16(1); u16(0); u16(120)
        val txt = "md=Chromecast".toByteArray()
        u16(txt.size + 1); out.write(txt.size); out.write(txt)
        // A
        name("tv.local")
        u16(Dns.TYPE_A); u16(1); u16(0); u16(120); u16(4); out.write(byteArrayOf(192.toByte(), 168.toByte(), 1, 50))

        val records = Dns.parse(out.toByteArray())
        assertEquals(3, records.size)
        assertEquals("TV._googlecast._tcp.local", (records[0].data as Dns.Ptr).target)
        assertEquals("TV._googlecast._tcp.local", records[1].name)
        assertEquals("Chromecast", (records[1].data as Dns.Txt).toMap()["md"])
        assertEquals("192.168.1.50", (records[2].data as Dns.A).address)
    }

    @Test
    fun netbiosParsing() {
        val buf = ByteArray(57 + 2 * 18 + 6)
        buf[56] = 2
        "DESKTOP-AB12   ".toByteArray().copyInto(buf, 57)
        buf[57 + 15] = 0x00
        "WORKGROUP      ".toByteArray().copyInto(buf, 75)
        buf[75 + 15] = 0x00
        buf[75 + 16] = 0x80.toByte()
        byteArrayOf(0x10, 0x20, 0x30, 0x40, 0x50, 0x60).copyInto(buf, 93)
        val info = NetBiosScanner.parse(buf, buf.size)!!
        assertEquals("DESKTOP-AB12", info.name)
        assertEquals("WORKGROUP", info.workgroup)
        assertEquals("10:20:30:40:50:60", info.mac)
    }

    @Test
    fun classifiesCommonDevices() {
        val iphone = DeviceClassifier.classify(Fingerprint("192.168.1.10", mdns = MdnsHost("192.168.1.10", hostnames = mutableSetOf("Joaos-iPhone")), openPorts = setOf(62078)))
        assertEquals(DeviceType.PHONE, iphone.type)
        assertEquals("Apple", iphone.brand)

        val chromecast = DeviceClassifier.classify(
            Fingerprint("192.168.1.11", mdns = MdnsHost("192.168.1.11", serviceTypes = mutableSetOf("_googlecast._tcp"), txt = mutableMapOf("md" to "Chromecast", "fn" to "Living Room")))
        )
        assertEquals(DeviceType.STREAMER, chromecast.type)
        assertEquals("Living Room", chromecast.name)

        val router = DeviceClassifier.classify(
            Fingerprint("192.168.1.1", isGateway = true, upnp = UpnpInfo("192.168.1.1", deviceType = "urn:schemas-upnp-org:device:InternetGatewayDevice:1", manufacturer = "TP-Link", modelName = "Archer C6"))
        )
        assertEquals(DeviceType.ROUTER, router.type)
        assertEquals("Archer C6", router.model)

        val printer = DeviceClassifier.classify(Fingerprint("192.168.1.20", openPorts = setOf(80, 631, 9100)))
        assertEquals(DeviceType.PRINTER, printer.type)

        val windows = DeviceClassifier.classify(Fingerprint("192.168.1.30", reverseDns = "DESKTOP-9F3K2.lan", openPorts = setOf(135, 139, 445)))
        assertEquals(DeviceType.COMPUTER, windows.type)
        assertEquals("Windows", windows.os)
    }
}
