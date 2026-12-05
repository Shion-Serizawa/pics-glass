package shigo.sabera.picsglass.scan

import shigo.sabera.picsglass.pics.PedestrianSignal
import shigo.sabera.picsglass.pics.PicsMessage

/** どこから来たデータか。グラスにも出して、本物と取り違えないようにする */
enum class Source(val badge: String) {
    PICS("PICS"),
    TEST("TEST"),
    DEMO("DEMO"),
}

data class Intersection(
    val id: String,
    val source: Source,
    val name: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val signals: List<PedestrianSignal> = emptyList(),
    val signalAtMs: Long? = null,
    val lastSeenMs: Long = 0,
    val rssi: Int? = null,
    val packets: Int = 0,
) {
    val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: "交差点 $id"
}

data class BleDevice(
    val address: String,
    val name: String?,
    val rssi: Int,
    val manufacturerId: Int?,
    val lastSeenMs: Long,
    val events: Int,
)

data class ScanSnapshot(
    val intersections: Map<String, Intersection> = emptyMap(),
    val devices: Map<String, BleDevice> = emptyMap(),
    val totalEvents: Long = 0,
    val picsPackets: Long = 0,
    val rejectedPackets: Long = 0,
    val lastRejectReason: String? = null,
) {
    /** 直近 windowMs に見えた端末を電波の強い順に */
    fun activeDevices(nowMs: Long, windowMs: Long = DEVICE_WINDOW_MS): List<BleDevice> =
        devices.values.filter { nowMs - it.lastSeenMs <= windowMs }.sortedByDescending { it.rssi }

    /** 信号データが新しい順。信号を持たない交差点は後ろ */
    fun intersectionsBySignal(): List<Intersection> =
        intersections.values.sortedWith(
            compareByDescending<Intersection> { it.signalAtMs ?: Long.MIN_VALUE }.thenByDescending { it.lastSeenMs },
        )

    companion object {
        const val DEVICE_WINDOW_MS = 15_000L
        const val MAX_DEVICES = 200
        const val MAX_INTERSECTIONS = 100
    }
}

/** ScanSnapshot を更新する純粋関数群。スキャナとデモの両方から使う */
object ScanReducer {
    fun onPics(
        state: ScanSnapshot,
        message: PicsMessage,
        source: Source,
        rssi: Int?,
        nowMs: Long,
    ): ScanSnapshot {
        // 同じIDでも本物とテストは別の交差点として扱う
        val key = "${source.name}:${message.intersectionId}"
        val previous = state.intersections[key] ?: Intersection(id = message.intersectionId, source = source)
        val base = previous.copy(lastSeenMs = nowMs, rssi = rssi ?: previous.rssi, packets = previous.packets + 1)
        val updated = when (message) {
            is PicsMessage.Name -> base.copy(name = message.name)
            is PicsMessage.Position -> base.copy(latitude = message.latitude, longitude = message.longitude)
            is PicsMessage.Signals -> base.copy(signals = message.signals, signalAtMs = nowMs)
            is PicsMessage.Other -> base
        }
        var intersections = state.intersections + (key to updated)
        if (intersections.size > ScanSnapshot.MAX_INTERSECTIONS) {
            val oldest = intersections.values.minBy { it.lastSeenMs }
            intersections = intersections.filterValues { it !== oldest }
        }
        return state.copy(intersections = intersections, picsPackets = state.picsPackets + 1)
    }

    fun onRejected(state: ScanSnapshot, reason: String): ScanSnapshot =
        state.copy(rejectedPackets = state.rejectedPackets + 1, lastRejectReason = reason)

    fun onAdvertisement(
        state: ScanSnapshot,
        address: String,
        name: String?,
        rssi: Int,
        manufacturerId: Int?,
        nowMs: Long,
    ): ScanSnapshot {
        val previous = state.devices[address]
        val device = BleDevice(
            address = address,
            name = name ?: previous?.name,
            rssi = rssi,
            manufacturerId = manufacturerId ?: previous?.manufacturerId,
            lastSeenMs = nowMs,
            events = (previous?.events ?: 0) + 1,
        )
        var devices = state.devices + (address to device)
        if (devices.size > ScanSnapshot.MAX_DEVICES) {
            devices = devices.values.sortedByDescending { it.lastSeenMs }
                .take(ScanSnapshot.MAX_DEVICES).associateBy { it.address }
        }
        return state.copy(devices = devices, totalEvents = state.totalEvents + 1)
    }

    /** 古い端末を捨てる。表示用の窓より長めに残す */
    fun prune(state: ScanSnapshot, nowMs: Long): ScanSnapshot =
        state.copy(devices = state.devices.filterValues { nowMs - it.lastSeenMs <= ScanSnapshot.DEVICE_WINDOW_MS * 4 })
}

/** よく見かけるメーカーIDの短い名前。グラスに「誰の端末か」をざっくり出すため */
object CompanyNames {
    private val names = mapOf(
        0x0006 to "Microsoft",
        0x004C to "Apple",
        0x0075 to "Samsung",
        0x00E0 to "Google",
        0x0087 to "Garmin",
        0x012D to "Sony",
        0x0157 to "Huami",
        0x0171 to "Amazon",
        0x01CE to "PICS",
        0x02E5 to "Espressif",
        0x038F to "Xiaomi",
        0x0059 to "Nordic",
        0x000F to "Broadcom",
        0x0499 to "Ruuvi",
        0xFFFF to "Test",
    )

    fun of(id: Int?): String? = id?.let { names[it] }
}
