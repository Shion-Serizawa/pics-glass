package shigo.sabera.picsglass.glass

import shigo.sabera.picsglass.pics.PedestrianSignal
import shigo.sabera.picsglass.pics.SignalState
import shigo.sabera.picsglass.scan.BleDevice
import shigo.sabera.picsglass.scan.Intersection
import shigo.sabera.picsglass.scan.ScanSnapshot
import shigo.sabera.picsglass.scan.Source

/** グラスに出す画面。GlassPainter がこれを絵にする */
sealed interface GlassScene {
    /** 信号を受信している（または少し前まで受信していた） */
    data class Signal(
        val name: String,
        val source: Source,
        val primary: PedestrianSignal,
        val primaryIndex: Int,
        val secondary: PedestrianSignal?,
        val secondaryIndex: Int,
        val ageMs: Long,
        val stale: Boolean,
        val blinkOn: Boolean,
        val otherIntersections: Int,
    ) : GlassScene

    /** PICS が見つからないあいだは周辺のBLEを見せる */
    data class Radar(
        val total: Int,
        val top: List<RadarEntry>,
        val lastPicsName: String?,
        val lastPicsAgeMs: Long?,
    ) : GlassScene

    data class Message(val title: String, val body: String) : GlassScene
}

/** 周辺BLEの1行。受信回数などは入れず、見た目が変わるときだけ再描画されるようにする */
data class RadarEntry(val name: String?, val manufacturerId: Int?, val rssi: Int) {
    constructor(device: BleDevice) : this(device.name, device.manufacturerId, device.rssi)
}

enum class ViewMode { AUTO, RADAR }

object SceneSelector {
    /** 信号データがこれより古いと「更新なし」扱い（ble-pics-viewer と同じ5秒） */
    const val STALE_AFTER_MS = 5_000L

    /** これより古い信号は出さずに周辺表示へ戻る */
    const val FORGET_AFTER_MS = 30_000L

    /** 点滅の周期。ティックと合わせて 1回の点灯・消灯をそれぞれ1ティックにする */
    const val BLINK_PERIOD_MS = 1_000L

    fun select(
        snapshot: ScanSnapshot,
        nowMs: Long,
        mode: ViewMode,
        swapSignals: Boolean,
        scanning: Boolean,
    ): GlassScene {
        if (!scanning) {
            return GlassScene.Message("一時停止中", "スマホで受信を開始してください")
        }
        val active = snapshot.activeDevices(nowMs)
        val latest = snapshot.intersectionsBySignal().firstOrNull { it.signalAtMs != null }
        val latestAge = latest?.signalAtMs?.let { nowMs - it }

        if (mode == ViewMode.AUTO && latest != null && latestAge != null && latestAge <= FORGET_AFTER_MS) {
            signalScene(latest, latestAge, nowMs, swapSignals, active.size, snapshot)?.let { return it }
        }
        return GlassScene.Radar(
            total = active.size,
            top = active.take(5).map(::RadarEntry),
            lastPicsName = latest?.displayName,
            lastPicsAgeMs = latestAge?.let(::bucket),
        )
    }

    /** 表示は秒単位なので、秒が変わったときだけ画面が変わるように丸める */
    private fun bucket(ms: Long): Long = ms / 1000 * 1000

    private fun signalScene(
        intersection: Intersection,
        ageMs: Long,
        nowMs: Long,
        swap: Boolean,
        nearby: Int,
        snapshot: ScanSnapshot,
    ): GlassScene.Signal? {
        // 灯器として意味のある信号だけ。対象なし(None)の枠は詰める
        val lamps = intersection.signals.withIndex().filter { it.value.state.isLamp }
        if (lamps.isEmpty()) return null
        val ordered = if (swap && lamps.size >= 2) listOf(lamps[1], lamps[0]) + lamps.drop(2) else lamps
        val primary = ordered[0]
        val secondary = ordered.getOrNull(1)
        val stale = ageMs > STALE_AFTER_MS
        return GlassScene.Signal(
            name = intersection.displayName,
            source = intersection.source,
            primary = primary.value,
            primaryIndex = primary.index + 1,
            secondary = secondary?.value,
            secondaryIndex = (secondary?.index ?: -1) + 1,
            ageMs = bucket(ageMs),
            stale = stale,
            // 点滅は青点滅のときだけ切り替える。ほかの状態で画面が変わらないように
            blinkOn = stale || primary.value.state != SignalState.BLINK_GREEN ||
                (nowMs / (BLINK_PERIOD_MS / 2)) % 2 == 0L,
            otherIntersections = snapshot.intersections.values.count {
                it !== intersection && it.signalAtMs != null && nowMs - it.signalAtMs <= FORGET_AFTER_MS
            },
        )
    }
}

/** グラスに出す短い文言。状態から横断の可否は判断しない（現地の信号を見てもらう） */
val SignalState.glassWord: String
    get() = when (this) {
        SignalState.RED -> "赤"
        SignalState.GREEN -> "青"
        SignalState.BLINK_GREEN -> "青点滅"
        SignalState.NO_SIGNAL -> "信号なし"
        SignalState.NONE -> "対象なし"
        SignalState.UNKNOWN -> "不明"
    }
