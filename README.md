# Ping

**Ping** is an open, ad-free Android app that maps every device on your Wi-Fi network and works out what each one is: phone, laptop, smart TV, printer, camera, console, smart plug and more. It also gives you live speed and latency charts and a full "stats for nerds" view of your connection.

The interface is fully monochrome: black, greys and white, nothing else.

## Download

Every push to `main` is built by GitHub Actions. Grab `ping.apk` from the
[latest release](../../releases/tag/latest) and install it on your phone (Android 8.0 or newer).
You may need to allow "Install unknown apps" for your browser or file manager.

## Features

**Device discovery**
- Scans the whole subnet (up to 1,022 hosts) with ICMP echo plus TCP connect probes. A refused connection still proves the host is alive, so devices that ignore ping are found too.
- Identifies devices from many sources at once:
  - **mDNS / Bonjour / DNS-SD**: hostnames, services (AirPlay, Google Cast, HomeKit, printers…) and TXT records such as the Chromecast model or the Apple hardware id (`iPhone15,2` → "iPhone 14 Pro").
  - **SSDP / UPnP**: friendly name, manufacturer, model name and number from the device description XML (routers, smart TVs, consoles, media servers).
  - **NetBIOS**: Windows / Samba computer names, workgroup and MAC address.
  - **Reverse DNS** from your router.
  - **Port fingerprint** (about 40 telling ports: 62078 for iPhones, 8009 for Cast, 9100 for printers, 554 for cameras…).
  - **HTTP banners**: Server header, page title and auth realm of the device's web interface.
  - **MAC vendor** from the bundled IEEE OUI registry (about 35,000 vendors), whenever Android exposes the MAC.
- A scoring engine combines every signal into a device type, brand, model and OS, with a confidence score and a "how it was identified" list.

**Device history**
- Every device is saved in a local Room database, so you see what is **online now** and what was **seen before** (with first-seen and last-seen times).
- "New" badge for devices that just joined a network you already knew.
- Rename devices, override their type, mark favorites, add notes, or forget them.
- Per-device tools: 20× ping test with a chart and loss, deep port scan (about 100 ports), open the web interface, copy IP/MAC.

**Speed and live charts**
- Internet speed test (download, upload, ping, jitter) against Cloudflare's speed test servers, with a live gauge and chart.
- Speed test history with a trend chart.
- Live charts on the dashboard: this phone's throughput, router latency, internet latency and packet loss.

**Stats for nerds**
- SSID, BSSID, Wi-Fi standard (Wi-Fi 4/5/6/7), security, band, frequency, channel, link speed (tx/rx), RSSI with a live chart.
- IPv4/IPv6, CIDR, netmask, broadcast, gateway, DHCP server and lease, DNS servers, private DNS, MTU, interface.
- Public IP, ISP, ASN, location and edge server; validated, metered and VPN state.
- Tap any value to copy it.

## Android limitations (please read)

- **MAC addresses.** Since Android 10, apps can no longer read the ARP table (`/proc/net/arp`, `ip neigh`), so most MAC addresses (and therefore MAC vendors) are hidden. Ping still tries those sources and also gets MACs from NetBIOS, but it mainly relies on mDNS, UPnP, NetBIOS, ports and HTTP to identify devices. Devices that are only reachable by ARP may be harder to name.
- **Private (randomized) MACs.** Modern phones use a random MAC per network. Ping detects this and labels it, since the vendor lookup is meaningless for those.
- **Wi-Fi name.** Android only reveals the SSID/BSSID to apps with location permission. Ping asks for it once; nothing is sent anywhere.
- Devices are remembered by MAC when it is known, otherwise by IP address. If your router hands out a different IP to a device, it may show up as a new entry.

## Privacy

Scanning happens entirely on your local network. The only outside requests are to `speed.cloudflare.com` for the speed test and the public IP / ISP information on the Nerd screen. There are no ads, accounts, analytics or trackers.

## Building

Requirements: JDK 17 and the Android SDK (API 35).

```bash
./gradlew testDebugUnitTest   # unit tests (DNS parser, subnet math, classifier…)
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
```

The release build is minified and, for convenience, signed with the debug key. Configure your own signing key before publishing it anywhere.

## Tech stack

Kotlin 2.1, Jetpack Compose with Material 3, Navigation Compose, Room, Kotlin coroutines and Flow. Charts, gauge and radar animation are drawn directly on the Compose Canvas, with no chart library.

```
app/src/main/java/dev/ping/app
├── data/            Room entities, DAOs and the device repository
├── net/             Wi-Fi info, OUI vendor lookup, device classifier
│   ├── scan/        discovery, mDNS, SSDP, NetBIOS, ARP, port and HTTP probes, scan orchestration
│   └── speed/       speed test and live monitor
└── ui/              theme, reusable components and the five screens
```

## License

MIT. The bundled OUI data comes from the IEEE registry.
