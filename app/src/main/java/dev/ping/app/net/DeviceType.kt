package dev.ping.app.net

enum class DeviceType(val label: String) {
    ROUTER("Router"),
    ACCESS_POINT("Access point / mesh"),
    PHONE("Phone"),
    TABLET("Tablet"),
    COMPUTER("Computer"),
    LAPTOP("Laptop"),
    SERVER("Server"),
    NAS("Storage (NAS)"),
    TV("Smart TV"),
    STREAMER("Streaming device"),
    SPEAKER("Smart speaker"),
    CONSOLE("Game console"),
    PRINTER("Printer"),
    CAMERA("Camera"),
    WATCH("Wearable"),
    SMART_HOME("Smart home"),
    UNKNOWN("Unknown device");

    companion object {
        fun from(name: String?): DeviceType = entries.firstOrNull { it.name == name } ?: UNKNOWN
    }
}
