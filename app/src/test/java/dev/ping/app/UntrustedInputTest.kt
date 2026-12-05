package dev.ping.app

import dev.ping.app.net.Subnet
import dev.ping.app.net.scan.Dns
import dev.ping.app.net.scan.SsdpScanner
import dev.ping.app.net.scan.Untrusted
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/** Hostile input from devices on the LAN must be rejected, bounded or cleaned. */
class UntrustedInputTest {

    @Test
    fun ipv4Validation() {
        assertTrue(Untrusted.isIpv4("192.168.1.10"))
        assertTrue(Untrusted.isIpv4("0.0.0.0"))
        assertFalse(Untrusted.isIpv4("192.168.1.999"))
        assertFalse(Untrusted.isIpv4("+1.168.1.1"))
        assertFalse(Untrusted.isIpv4("a.b.c.d"))
        assertFalse(Untrusted.isIpv4("1.2.3"))
        assertFalse(Untrusted.isIpv4("01.2.3.4"))
        assertFalse(Untrusted.isIpv4("1.2.3.4/evil"))
    }

    @Test
    fun subnetContainsNeverThrows() {
        val s = Subnet.of("192.168.1.37", 24)
        assertFalse(s.contains("x.y.z.w"))
        assertFalse(s.contains("192.168.1.300"))
        assertTrue(s.contains("192.168.1.30"))
    }

    @Test
    fun textIsCleaned() {
        // Right-to-left override used to spoof names, control characters, newlines and huge lengths.
        assertEquals("Routergpj.exe", Untrusted.text("Router‮gpj.exe"))
        assertEquals("a b c", Untrusted.text("a\n\tb\u0000\u0007 c"))
        assertEquals(Untrusted.MAX_TEXT, Untrusted.text("x".repeat(10_000))!!.length)
        assertNull(Untrusted.text("​\u0001 "))
        assertEquals("Café 📺", Untrusted.text("Café 📺"))
    }

    @Test
    fun ssdpLocationMustPointAtTheSender() {
        val scanner = SsdpScanner(null, null)
        assertNotNull(scanner.safeLocation("http://192.168.1.5:49152/desc.xml", "192.168.1.5"))
        assertNull(scanner.safeLocation("http://example.com/desc.xml", "192.168.1.5"))
        assertNull(scanner.safeLocation("http://192.168.1.6/desc.xml", "192.168.1.5"))
        assertNull(scanner.safeLocation("file:///data/data/dev.ping.app/databases/ping.db", "192.168.1.5"))
        assertNull(scanner.safeLocation("http://user@192.168.1.5/desc.xml", "192.168.1.5"))
        assertNull(scanner.safeLocation("ftp://192.168.1.5/desc.xml", "192.168.1.5"))
    }

    @Test
    fun dnsRejectsOversizedCompressedNames() {
        // A label that points back to itself through a chain of pointers, building a name > 255 bytes.
        val out = ByteArrayOutputStream()
        fun u16(v: Int) { out.write(v shr 8); out.write(v and 0xFF) }
        u16(0); u16(0x8400); u16(0); u16(1); u16(0); u16(0)
        // Name at offset 12: 30 labels of 60 bytes each (1830 bytes) would exceed the limit even without pointers.
        repeat(30) { out.write(60); out.write(ByteArray(60) { 'a'.code.toByte() }) }
        out.write(0)
        u16(Dns.TYPE_A); u16(1); u16(0); u16(120); u16(4)
        out.write(byteArrayOf(10, 0, 0, 1))
        val bytes = out.toByteArray()
        assertTrue(Dns.parse(bytes).isEmpty())
    }

    @Test
    fun dnsTxtDoesNotReadPastThePacket() {
        val out = ByteArrayOutputStream()
        fun u16(v: Int) { out.write(v shr 8); out.write(v and 0xFF) }
        u16(0); u16(0x8400); u16(0); u16(1); u16(0); u16(0)
        out.write(1); out.write('x'.code); out.write(0)
        u16(Dns.TYPE_TXT); u16(1); u16(0); u16(120); u16(5)
        // The entry claims 10 bytes but the record only holds 4 more.
        out.write(byteArrayOf(10, 'a'.code.toByte(), '='.code.toByte(), '1'.code.toByte(), '2'.code.toByte()))
        val bytes = out.toByteArray()
        // Stale bytes after the packet in a reused receive buffer must not leak into the record.
        val buf = bytes + ByteArray(300) { 'Z'.code.toByte() }
        val txt = Dns.parse(buf, bytes.size).single().data as Dns.Txt
        assertTrue(txt.entries.isEmpty())
    }
}
