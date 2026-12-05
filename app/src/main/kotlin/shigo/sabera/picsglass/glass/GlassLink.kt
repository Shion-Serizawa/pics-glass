package shigo.sabera.picsglass.glass

import android.os.SystemClock
import android.util.Log
import app.jigglass.glass.CommandManager
import app.jigglass.glass.GestureType
import app.jigglass.glass.GlassClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * グラスのキャンバスへ画面を送る。描き方は [RenderMode] の2通り。
 *
 * コマ送り（既定）:
 * - startCanvasAnimation で枠を宣言し、中身が変わったときだけコマを1枚送る。グラスはコマを
 *   受け取り切ってから表示を切り替え、次が来るまで前のコマを出し続けるので、途中の絵が見えない
 * - コマの外の行はグラスの文字（テキスト要素）で出す。変わった行だけ送る
 *
 * タイル:
 * - 中身（3bit量子化後）が変わったタイルだけ送り直す
 * - どの画面も同じ7枚のタイル配置なので、画面が変わっても clearCanvas() せず差し替えるだけ
 * - SDK の送信は投げっぱなしで完了が返らないので、圧縮後のバイト数から
 *   送信にかかる時間を見積もり、送り切る前に次を積まないようにする（遅延が溜まらない）
 */
class GlassLink(
    private val scope: CoroutineScope,
    private val onGesture: (GestureType) -> Unit,
) {
    data class Stats(
        val connected: Boolean = false,
        val deviceName: String? = null,
        val tilesSent: Long = 0,
        val bytesSent: Long = 0,
        val skippedTicks: Long = 0,
        val lastSendBytes: Int = 0,
        val paused: Boolean = false,
    )

    private val _stats = MutableStateFlow(Stats())
    val stats: StateFlow<Stats> = _stats.asStateFlow()

    private var client: GlassClient? = null
    private var commands: CommandManager? = null
    private var jobs: List<Job> = emptyList()

    private var sentKind: Class<*>? = null
    private val sent = HashMap<Int, Int>() // id -> signature
    private var busyUntil = 0L

    // コマ送りの状態
    private var animationStarted = false
    private var sentFrame: Int? = null
    private val sentTexts = HashMap<Int, String>()

    /** 描き方。切り替えたらグラスの表示を作り直す */
    var mode: RenderMode = RenderMode.FRAMES
        set(value) {
            if (value == field) return
            stopAnimation()
            field = value
            resetSent()
        }

    /** 見積もりに使う実効スループット。グラスの見え方を見ながら調整する */
    var bytesPerSecond: Int = DEFAULT_BYTES_PER_SECOND

    /** 1枚送り終えてから次を送るまでの間。グラスが取り込み終えるのを待つ */
    var settleMs: Long = DEFAULT_SETTLE_MS

    fun attach(newClient: GlassClient?) {
        if (newClient === client) return
        jobs.forEach { it.cancel() }
        client = newClient
        commands = newClient?.createCommandManager()
        resetSent()
        val manager = commands
        _stats.value = _stats.value.copy(connected = manager != null, deviceName = newClient?.deviceName)
        if (manager == null) {
            jobs = emptyList()
            return
        }
        jobs = listOf(
            scope.launch { manager.gestureEvents.collect { onGesture(it) } },
            scope.launch {
                manager.connected.collect { connected ->
                    _stats.value = _stats.value.copy(connected = connected)
                    // つなぎ直したらグラス側の表示は消えているので全部送り直す
                    if (!connected) resetSent()
                }
            },
        )
    }

    var paused: Boolean
        get() = _stats.value.paused
        set(value) {
            if (value == paused) return
            _stats.value = _stats.value.copy(paused = value)
            if (value) {
                stopAnimation()
                commands?.closeCanvas()
                resetSent()
            }
        }

    /** 毎ティック呼ぶ。送ったら true。今の描き方のぶん（[tiles] か [frame]）だけ渡せばよい */
    fun present(scene: GlassScene, tiles: List<GrayTile>?, frame: GlassFrame?): Boolean {
        val manager = commands ?: return false
        if (paused || !manager.connected.value) return false
        val now = SystemClock.elapsedRealtime()
        if (now < busyUntil) {
            _stats.value = _stats.value.copy(skippedTicks = _stats.value.skippedTicks + 1)
            return false
        }
        return when (mode) {
            RenderMode.FRAMES -> frame?.let { presentFrame(manager, it, now) } ?: false
            RenderMode.TILES -> tiles?.let { presentTiles(manager, scene, it, now) } ?: false
        }
    }

    private fun presentFrame(manager: CommandManager, frame: GlassFrame, now: Long): Boolean {
        val image = frame.image
        var bytes = 0
        var what: String
        if (!animationStarted) {
            manager.clearCanvas()
            manager.startCanvasAnimation(image.x, image.y, image.width, image.height, ANIMATION_INTERVAL_MS)
            animationStarted = true
            sentTexts.clear()
            // 2枚たまってから再生が始まるので、最初は同じコマを2枚送る
            repeat(2) { manager.sendCanvasAnimationFrame(image.width, image.height, image.pixels) }
            sentFrame = image.signature
            bytes = 2 * transferBytes(image.pixels)
            what = "start"
        } else if (sentFrame != image.signature) {
            manager.sendCanvasAnimationFrame(image.width, image.height, image.pixels)
            sentFrame = image.signature
            bytes = transferBytes(image.pixels)
            what = "frame"
        } else {
            // コマが変わらないときだけ文字を1行ずつ送る
            val wanted = frame.texts.associateBy { it.id }
            val change = frame.texts.firstOrNull { sentTexts[it.id] != it.text }
                ?: sentTexts.keys.firstOrNull { it !in wanted }?.let { GlassText(it, 0, 0, 1, 1, "") }
                ?: return false
            // テキストが空の要素はその id を消す
            manager.sendCanvasElements(listOf(CommandManager.CanvasElement(change.id, change.x, change.y, change.width, change.height, change.text)))
            if (change.text.isEmpty()) sentTexts.remove(change.id) else sentTexts[change.id] = change.text
            bytes = change.text.encodeToByteArray().size + 3 * PACKET_OVERHEAD
            what = "text${change.id}"
        }
        // 文字は軽いので間を空けない。コマは取り込みを待つ
        busyUntil = now + bytes * 1000L / bytesPerSecond.coerceAtLeast(500) + if (what.startsWith("text")) 0 else settleMs
        val s = _stats.value
        _stats.value = s.copy(tilesSent = s.tilesSent + 1, bytesSent = s.bytesSent + bytes, lastSendBytes = bytes)
        Log.d(TAG, "send $what total=$bytes")
        return true
    }

    private fun transferBytes(pixels: ByteArray): Int {
        val compressed = Rle3.compressedSize(pixels)
        // 200バイトごとに分割されるのでヘッダぶんを足す
        return compressed + (compressed / 200 + 1) * PACKET_OVERHEAD
    }

    /** グラスの明るさ。null は自動。0..4 の5段で、大きいほど明るい */
    fun applyBrightness(level: Int?) {
        val manager = commands ?: return
        scope.launch {
            // 自動のままだと手動の値が効かないので、先に自動を切ってから段階を送る
            manager.sendSetting(CommandManager.SettingKey.BRIGHTNESS_AUTO, level == null)
            if (level != null) {
                delay(100)
                manager.sendSetting(CommandManager.SettingKey.BRIGHTNESS_LEVEL, level.coerceIn(0, 4))
            }
            // 設定は次に描き直したときに見た目へ反映されるので、コマを1枚送り直す
            sentFrame = null
            Log.d(TAG, "brightness ${level ?: "auto"}")
        }
    }

    private fun stopAnimation() {
        if (animationStarted) commands?.stopCanvasAnimation()
        animationStarted = false
    }

    private fun presentTiles(manager: CommandManager, scene: GlassScene, tiles: List<GrayTile>, now: Long): Boolean {
        // つないだ直後だけ消す。画面の種類が変わっても、タイルの配置はどの画面も同じなので
        // 消さずに中身だけ差し替える（消すと置き直しの途中で横線が出ることがある）
        if (sentKind == null) {
            manager.clearCanvas()
            sent.clear()
        }
        sentKind = scene.javaClass
        // 前の画面より枚数が減ったときは余った id を消す
        val removed = sent.keys.filter { id -> tiles.none { it.id == id } }
        // 1回に送るのは1枚だけ（並びが優先順）。続けて送ると、前の画像を取り込み切る前に
        // 次の画像が届いて横線が出ることがあるため、送り終わりの見積もりから間を空ける
        val changed = tiles.filter { sent[it.id] != it.signature }.take(1)
        if (changed.isEmpty() && removed.isEmpty()) return false

        var bytes = 0
        removed.forEach {
            manager.removeCanvasImage(it)
            sent.remove(it)
            bytes += PACKET_OVERHEAD
        }
        for (tile in changed) {
            manager.sendCanvasImage(tile.id, tile.x, tile.y, tile.width, tile.height, tile.pixels)
            sent[tile.id] = tile.signature
            bytes += transferBytes(tile.pixels)
        }
        busyUntil = now + bytes * 1000L / bytesPerSecond.coerceAtLeast(500) + settleMs
        val s = _stats.value
        _stats.value = s.copy(
            tilesSent = s.tilesSent + changed.size,
            bytesSent = s.bytesSent + bytes,
            lastSendBytes = bytes,
        )
        Log.d(TAG, "send ${changed.joinToString { "${it.id}:${Rle3.compressedSize(it.pixels)}" }} total=$bytes")
        return true
    }

    fun close() {
        stopAnimation()
        commands?.closeCanvas()
        resetSent()
    }

    private fun resetSent() {
        sent.clear()
        sentKind = null
        busyUntil = 0
        animationStarted = false
        sentFrame = null
        sentTexts.clear()
    }

    companion object {
        private const val TAG = "GlassLink"
        /** 実測: 200バイトのパケットが毎秒30個ほど（約6KB/秒）。余裕を見て少し下げる */
        const val DEFAULT_BYTES_PER_SECOND = 5_000
        const val DEFAULT_SETTLE_MS = 150L
        private const val PACKET_OVERHEAD = 12

        /** 1コマの表示時間。次のコマが来なければ前のコマを出し続ける */
        const val ANIMATION_INTERVAL_MS = 100
    }
}
