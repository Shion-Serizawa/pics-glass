/*
 * 高度化PICS のメーカー固有データの解析。
 *
 * バイトオフセットと信号状態の解釈は ble-pics-viewer（pics.mjs / process_pics()）を
 * Kotlin に移植したもの。
 *   ble-pics-viewer — Copyright (c) 2025 Tsubasa Yumura — MIT License
 *   https://github.com/yumu19/ble-pics-viewer
 * 全文はアプリのライセンス画面と THIRD_PARTY_NOTICES.md にある。
 */
package shigo.sabera.picsglass.pics

/** 高度化PICSのアドバタイズに使われているメーカーID。値の先頭にこの2バイトは含まれない */
const val PICS_MANUFACTURER_ID = 0x01CE

enum class SignalState(val label: String) {
    NO_SIGNAL("信号なし"),
    RED("赤"),
    BLINK_GREEN("青点滅"),
    GREEN("青"),
    NONE("対象なし"),
    UNKNOWN("不明"),
    ;

    /** 歩行者信号として表示する意味があるか（対象なし・信号なしは灯器として描かない） */
    val isLamp: Boolean get() = this == RED || this == BLINK_GREEN || this == GREEN

    companion object {
        fun fromNibble(value: Int): SignalState = when (value) {
            0 -> NO_SIGNAL
            1 -> RED
            2 -> BLINK_GREEN
            3 -> GREEN
            4 -> NONE
            else -> UNKNOWN
        }
    }
}

/**
 * 歩行者信号1灯ぶん。
 * remaining は上位4ビットが0〜7なら +1 した 1〜8、8以上なら null（不明）。
 * 単位は仕様上はっきりしないので、秒とは断定せず「残り段階」として扱う。
 */
data class PedestrianSignal(val state: SignalState, val remaining: Int?) {
    companion object {
        const val MAX_REMAINING = 8

        fun fromByte(byte: Int): PedestrianSignal {
            val upper = (byte shr 4) and 0x0F
            return PedestrianSignal(
                state = SignalState.fromNibble(byte and 0x0F),
                remaining = if (upper >= 8) null else upper + 1,
            )
        }
    }
}

sealed interface PicsMessage {
    val messageId: Int
    val intersectionId: String

    data class Name(
        override val messageId: Int,
        override val intersectionId: String,
        val name: String,
    ) : PicsMessage

    data class Position(
        override val messageId: Int,
        override val intersectionId: String,
        val latitude: Double,
        val longitude: Double,
    ) : PicsMessage

    data class Signals(
        override val messageId: Int,
        override val intersectionId: String,
        val signals: List<PedestrianSignal>,
    ) : PicsMessage

    data class Other(
        override val messageId: Int,
        override val intersectionId: String,
        val type: Int,
    ) : PicsMessage
}

class PicsParseException(message: String) : IllegalArgumentException(message)

object PicsParser {
    /** メーカー固有データ（メーカーIDを除いた値）を解析する */
    fun parse(data: ByteArray): PicsMessage {
        if (data.size < 10) throw PicsParseException("PICSヘッダーが短すぎます（${data.size}バイト）")
        val type = data[2].toInt() and 0xFF
        val minimum = when (type) {
            0 -> 24
            1 -> 18
            2 -> 11
            else -> 10
        }
        if (data.size < minimum) throw PicsParseException("Type $type が短すぎます（${data.size}/${minimum}バイト）")
        val messageId = data[3].toInt() and 0xFF
        val intersectionId = data.copyOfRange(6, 10).toHex()
        return when (type) {
            0 -> PicsMessage.Name(
                messageId,
                intersectionId,
                decodeName(data.copyOfRange(10, 24)),
            )
            1 -> PicsMessage.Position(
                messageId,
                intersectionId,
                latitude = data.int32BigEndian(10) / 1_000_000.0,
                longitude = data.int32BigEndian(14) / 1_000_000.0,
            )
            2 -> PicsMessage.Signals(
                messageId,
                intersectionId,
                // 最大6灯。短いパケットは届いた分だけ読む
                (10 until minOf(16, data.size)).map { PedestrianSignal.fromByte(data[it].toInt() and 0xFF) },
            )
            else -> PicsMessage.Other(messageId, intersectionId, type)
        }
    }

    /** UTF-8 の名称。14バイトで途中切れした文字と前後のNULは捨てる */
    internal fun decodeName(bytes: ByteArray): String =
        bytes.decodeToString().replace("�", "").trim('\u0000').trim()
}

fun ByteArray.toHex(separator: String = ""): String =
    joinToString(separator) { (it.toInt() and 0xFF).toString(16).padStart(2, '0').uppercase() }

private fun ByteArray.int32BigEndian(offset: Int): Int =
    ((this[offset].toInt() and 0xFF) shl 24) or
        ((this[offset + 1].toInt() and 0xFF) shl 16) or
        ((this[offset + 2].toInt() and 0xFF) shl 8) or
        (this[offset + 3].toInt() and 0xFF)
