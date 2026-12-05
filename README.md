# Ping

**Ping** is an open, ad-free Android app that maps every device on your Wi-Fi network and works out what each one is: phone, laptop, smart TV, printer, camera, console, smart plug and more. It also gives you live speed and latency charts and a full "stats for nerds" view of your connection.

The interface is fully monochrome: black, greys and white, nothing else.

<p align="center">
  <img src="docs/screenshots/home.png" width="19%" alt="Network dashboard" />
  <img src="docs/screenshots/devices.png" width="19%" alt="Device list" />
  <img src="docs/screenshots/device.png" width="19%" alt="Device details" />
  <img src="docs/screenshots/speed.png" width="19%" alt="Speed test" />
  <img src="docs/screenshots/nerd.png" width="19%" alt="Stats for nerds" />
</p>
<p align="center"><sub>Taken on an Android emulator with sample devices (an emulator's virtual network is empty). Speed test and live charts are real.</sub></p>

## Download

Get **`ping.apk`** from the [latest release](../../releases/latest) and open it on your phone (Android 8.0 or newer).
You may need to allow "Install unknown apps" for your browser or file manager.

Releases are signed with a private release key that is generated and used only inside GitHub Actions.
To keep the same key across releases (so updates install over the previous version), add these repository
secrets once: `PING_KEYSTORE_BASE64` (your keystore, base64), `PING_KEYSTORE_PASSWORD`, `PING_KEY_ALIAS`, `PING_KEY_PASSWORD`.
Without them, each release gets a fresh random key and you need to uninstall the old version before installing a new one.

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

## Security

Everything a device on the network announces about itself (mDNS names, UPnP descriptions, NetBIOS names, web page titles) is treated as untrusted input:

- Text is stripped of control and invisible formatting characters (such as right-to-left overrides that can disguise a name) and capped in length before it is stored or shown.
- UPnP descriptions are only fetched from the device that announced them, over plain HTTP(S), without following redirects. They are read with a narrow pattern, not an XML parser, so XXE-style attacks do not apply.
- Every network read has a size limit and a total time limit, and the number of replies kept from mDNS and SSDP is bounded, so a hostile device cannot freeze a scan or exhaust memory.
- Scan history is excluded from cloud backups and device-to-device transfers.

Device identification is best effort: any device on your Wi-Fi can claim any name over mDNS or UPnP, so a name alone is not proof of what a device is.

## Building

Requirements: JDK 17 and the Android SDK (API 35).

```bash
./gradlew testDebugUnitTest   # unit tests (DNS parser, subnet math, classifier…)
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
```

The release build is minified. It is signed with the keystore given by the `PING_KEYSTORE`, `PING_KEYSTORE_PASSWORD`,
`PING_KEY_ALIAS` and `PING_KEY_PASSWORD` environment variables, or with the debug key when they are not set.

Pushing a tag such as `v1.0.1`, or a commit to `main` whose message contains `[release]` (the version comes from `versionName`), builds, signs and publishes a release. Screenshots are regenerated on an emulator by the
`Screenshots` workflow (run it manually, or put `[screenshots]` in a commit message).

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
