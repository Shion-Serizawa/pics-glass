package shigo.sabera.picsglass.glass

/** グラスのキャンバスは 576x360。左上が原点 */
const val GLASS_WIDTH = 576
const val GLASS_HEIGHT = 360

/** グラス側の画像バッファ。置いてある画像の w*h*2 の合計がこれを超えると受け取れない */
const val GLASS_IMAGE_BUFFER_BYTES = 380_000

/** キャンバスに置く1枚の画像。pixels は1画素1バイトのグレースケール（左上から行優先） */
class GrayTile(
    val id: Int,
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val pixels: ByteArray,
) {
    init {
        require(id in 0..7) { "画像の id は 0..7" }
        require(x >= 0 && y >= 0 && x + width <= GLASS_WIDTH && y + height <= GLASS_HEIGHT) {
            "タイル $id がキャンバスからはみ出している: ($x,$y,$width,$height)"
        }
        require(pixels.size == width * height)
    }

    /** グラスに届く3bitに量子化した中身。これが同じなら送り直す必要はない */
    val signature: Int by lazy {
        var h = 31 * (31 * (31 * x + y) + width) + height
        for (p in pixels) h = 31 * h + ((p.toInt() and 0xFF) shr 5)
        h
    }

    val bufferBytes: Int get() = width * height * 2
}

/** SDK と同じ 3bit RLE（1バイトで同じ値を最大32画素）。転送量の見積もりに使う */
object Rle3 {
    fun compressedSize(pixels: ByteArray): Int {
        if (pixels.isEmpty()) return 0
        var size = 0
        var run = 0
        var current = -1
        for (p in pixels) {
            val v = (p.toInt() and 0xFF) shr 5
            if (v == current && run < 32) {
                run++
            } else {
                if (run > 0) size++
                current = v
                run = 1
            }
        }
        return size + 1
    }
}

/** 階調 0..7 を、量子化しても同じ段に落ちる 0..255 の値にする */
fun tone(level: Int): Int = if (level <= 0) 0 else (level.coerceAtMost(7) shl 5) or 0x10
