package shigo.sabera.picsglass.pics

/**
 * 動作確認用のテストビーコン。
 *
 * 本物の高度化PICS（メーカーID 0x01CE）と同じレイアウトのペイロードを、
 * Bluetooth SIG がテスト用に予約しているメーカーID 0xFFFF で出す。
 * 0x01CE を名乗らないので、近くで信GO!などを使っている人の画面に
 * 偽の信号情報が出ることはない。
 *
 * 0xFFFF は誰でも使えるIDなので、先頭2バイトにマジック "PG" を入れて
 * このアプリのテストビーコンだけを拾う（本物のPICSでは先頭2バイトの意味を解析していない）。
 */
object TestBeacon {
    const val MANUFACTURER_ID = 0xFFFF
    private val MAGIC = byteArrayOf(0x50, 0x47) // "PG"

    /** PICS の名称フィールドは14バイト */
    const val NAME_MAX_BYTES = 14

    fun isTestPayload(data: ByteArray): Boolean =
        data.size >= 10 && data[0] == MAGIC[0] && data[1] == MAGIC[1]

    fun namePacket(intersectionId: ByteArray, messageId: Int, name: String): ByteArray {
        val packet = header(type = 0, length = 24, intersectionId = intersectionId, messageId = messageId)
        truncateUtf8(name, NAME_MAX_BYTES).copyInto(packet, destinationOffset = 10)
        return packet
    }

    fun signalPacket(intersectionId: ByteArray, messageId: Int, signals: List<PedestrianSignal>): ByteArray {
        val packet = header(type = 2, length = 16, intersectionId = intersectionId, messageId = messageId)
        for (i in 0 until 6) {
            val signal = signals.getOrNull(i) ?: PedestrianSignal(SignalState.NONE, null)
            packet[10 + i] = encode(signal).toByte()
        }
        return packet
    }

    fun encode(signal: PedestrianSignal): Int {
        val state = when (signal.state) {
            SignalState.NO_SIGNAL -> 0
            SignalState.RED -> 1
            SignalState.BLINK_GREEN -> 2
            SignalState.GREEN -> 3
            SignalState.NONE, SignalState.UNKNOWN -> 4
        }
        val upper = signal.remaining?.let { (it - 1).coerceIn(0, 7) } ?: 8
        return (upper shl 4) or state
    }

    /** UTF-8 で maxBytes に収まるよう、文字の途中で切らずに詰める */
    fun truncateUtf8(text: String, maxBytes: Int): ByteArray {
        val out = StringBuilder()
        var size = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val chars = Character.charCount(cp)
            val bytes = text.substring(i, i + chars).encodeToByteArray().size
            if (size + bytes > maxBytes) break
            out.append(text, i, i + chars)
            size += bytes
            i += chars
        }
        return out.toString().encodeToByteArray()
    }

    private fun header(type: Int, length: Int, intersectionId: ByteArray, messageId: Int): ByteArray {
        require(intersectionId.size == 4) { "交差点IDは4バイト" }
        val packet = ByteArray(length)
        MAGIC.copyInto(packet)
        packet[2] = type.toByte()
        packet[3] = messageId.toByte()
        intersectionId.copyInto(packet, destinationOffset = 6)
        return packet
    }
}

/**
 * テストビーコンとデモで使う信号サイクル。
 * 信号1（東西）と信号2（南北）が交互に青になる、よくある2現示の交差点を模す。
 * 残り値は現示の残り割合を 1〜8 に割り当てる（本物の単位は未確定なので段階表示）。
 */
object TestSignalCycle {
    private data class Phase(val state: SignalState, val durationMs: Long)

    private val PRIMARY = listOf(
        Phase(SignalState.GREEN, 14_000),
        Phase(SignalState.BLINK_GREEN, 5_000),
        Phase(SignalState.RED, 21_000),
    )
    private val SECONDARY = listOf(
        Phase(SignalState.RED, 21_000),
        Phase(SignalState.GREEN, 12_000),
        Phase(SignalState.BLINK_GREEN, 5_000),
        Phase(SignalState.RED, 2_000),
    )
    val CYCLE_MS: Long = PRIMARY.sumOf { it.durationMs }

    fun signalsAt(elapsedMs: Long): List<PedestrianSignal> = listOf(
        signalOf(PRIMARY, elapsedMs),
        signalOf(SECONDARY, elapsedMs),
    )

    private fun signalOf(phases: List<Phase>, elapsedMs: Long): PedestrianSignal {
        var t = Math.floorMod(elapsedMs, CYCLE_MS)
        for ((index, phase) in phases.withIndex()) {
            if (t < phase.durationMs) {
                // 同じ色が次の現示に続くとき（最後の赤→最初の赤）は残りを合算する
                var left = phase.durationMs - t
                var total = phase.durationMs
                val next = phases[(index + 1) % phases.size]
                if (next.state == phase.state && index == phases.lastIndex) {
                    left += next.durationMs
                    total += next.durationMs
                }
                val level = ((left * PedestrianSignal.MAX_REMAINING + total - 1) / total).toInt()
                return PedestrianSignal(phase.state, level.coerceIn(1, PedestrianSignal.MAX_REMAINING))
            }
            t -= phase.durationMs
        }
        return PedestrianSignal(SignalState.UNKNOWN, null)
    }
}
