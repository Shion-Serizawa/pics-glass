package shigo.sabera.picsglass

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import app.jigglass.glass.GestureType
import app.jigglass.glass.GlassManager
import app.jigglass.glass.getGlassManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import shigo.sabera.picsglass.glass.GlassFrame
import shigo.sabera.picsglass.glass.GlassLink
import shigo.sabera.picsglass.glass.GlassPainter
import shigo.sabera.picsglass.glass.GlassScene
import shigo.sabera.picsglass.glass.GrayTile
import shigo.sabera.picsglass.glass.RenderMode
import shigo.sabera.picsglass.glass.SceneSelector
import shigo.sabera.picsglass.glass.ViewMode
import shigo.sabera.picsglass.pics.PicsParser
import shigo.sabera.picsglass.pics.TestBeacon
import shigo.sabera.picsglass.pics.TestSignalCycle
import shigo.sabera.picsglass.scan.BleScanner
import shigo.sabera.picsglass.scan.ScanReducer
import shigo.sabera.picsglass.scan.ScanSnapshot
import shigo.sabera.picsglass.scan.Source
import shigo.sabera.picsglass.scan.TestAdvertiser
import java.io.File

/**
 * アプリ全体で1つ。スキャン結果からグラスの画面を作り、送る。
 * Activity が閉じてもフォアグラウンドサービスが生きている間は動き続ける。
 */
class Engine private constructor(private val context: Context) {
    data class Controls(
        val scanning: Boolean = false,
        val demo: Boolean = false,
        val viewMode: ViewMode = ViewMode.AUTO,
        val swapSignals: Boolean = false,
        val error: String? = null,
        val renderMode: RenderMode = RenderMode.FRAMES,
        /** グラスの明るさ。null は自動、0..4 は手動の段階。グラス本体の設定を書き換える */
        val brightness: Int? = null,
        /** このアプリから明るさを送ったことがあるか。送っていなければ本体の設定に触らない */
        val brightnessSet: Boolean = false,
    ) {
        /** デモか実際の受信のどちらかが動いている */
        val active: Boolean get() = scanning || demo
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val glassManager: GlassManager = getGlassManager(context)

    private val _snapshot = MutableStateFlow(ScanSnapshot())
    val snapshot: StateFlow<ScanSnapshot> = _snapshot.asStateFlow()

    private val _controls = MutableStateFlow(Controls())
    val controls: StateFlow<Controls> = _controls.asStateFlow()

    private val _scene = MutableStateFlow<GlassScene?>(null)
    val scene: StateFlow<GlassScene?> = _scene.asStateFlow()

    /** グラスに出している（出すはずの）画面。8階調に量子化済み */
    private val _preview = MutableStateFlow<Bitmap?>(null)
    val preview: StateFlow<Bitmap?> = _preview.asStateFlow()

    val link = GlassLink(scope, ::onGesture)
    val advertiser = TestAdvertiser(context)

    private val scanner = BleScanner(
        context,
        onPics = { payload, isTest, _, rssi -> onPicsPayload(payload, if (isTest) Source.TEST else Source.PICS, rssi) },
        onAdvertisement = { address, name, rssi, manufacturerId ->
            _snapshot.update { ScanReducer.onAdvertisement(it, address, name, rssi, manufacturerId, now()) }
        },
        onError = { message -> _controls.update { it.copy(error = message) } },
    )

    /** デバッグ用: デモの送出だけ止めて「更新なし」を再現する */
    var demoPaused = false

    private var demoStartedAt = 0L
    private var demoStep = 0
    private var lastScene: GlassScene? = null
    private var lastTiles: List<GrayTile>? = null
    private var lastFrame: GlassFrame? = null
    private var paintedMode: RenderMode? = null
    private val prefs = context.getSharedPreferences("glass", Context.MODE_PRIVATE)
    private var previewDirty = false
    private var fileDirty = false
    private var lastPreviewSave = 0L
    private var radarUpdatedAt = 0L

    init {
        val mode = runCatching { RenderMode.valueOf(prefs.getString(KEY_MODE, null) ?: "") }.getOrDefault(RenderMode.FRAMES)
        val level = prefs.getInt(KEY_BRIGHTNESS, BRIGHTNESS_UNSET)
        _controls.update {
            it.copy(
                renderMode = mode,
                brightness = level.takeIf { l -> l >= 0 },
                brightnessSet = level != BRIGHTNESS_UNSET,
            )
        }
        link.mode = mode
        scope.launch { glassManager.connectedDevice.collect { link.attach(it) } }
        // つないだら、このアプリで選んだ明るさを送り直す（ほかのアプリで変えられていることがある）
        scope.launch {
            link.stats.map { it.connected }.distinctUntilChanged().collect { connected ->
                val c = _controls.value
                if (connected && c.brightnessSet) link.applyBrightness(c.brightness)
            }
        }
        scope.launch { tickLoop() }
    }

    fun setRenderMode(mode: RenderMode) {
        prefs.edit().putString(KEY_MODE, mode.name).apply()
        _controls.update { it.copy(renderMode = mode) }
        link.mode = mode
    }

    /** null は自動 */
    fun setBrightness(level: Int?) {
        prefs.edit().putInt(KEY_BRIGHTNESS, level ?: BRIGHTNESS_AUTO).apply()
        _controls.update { it.copy(brightness = level, brightnessSet = true) }
        link.applyBrightness(level)
    }

    fun startScan() {
        val ok = scanner.start()
        _controls.update { it.copy(scanning = ok, error = if (ok) null else it.error) }
        if (ok) PicsService.start(context)
    }

    fun stopScan() {
        scanner.stop()
        _controls.update { it.copy(scanning = false) }
        PicsService.stop(context)
    }

    fun setDemo(enabled: Boolean) {
        demoStartedAt = now()
        demoStep = 0
        _controls.update { it.copy(demo = enabled) }
        if (!enabled) {
            // デモの交差点は消す。本物と混ざらないように
            _snapshot.update { s -> s.copy(intersections = s.intersections.filterValues { it.source != Source.DEMO }) }
        }
    }

    fun setViewMode(mode: ViewMode) = _controls.update { it.copy(viewMode = mode) }

    fun toggleSwap() = _controls.update { it.copy(swapSignals = !it.swapSignals) }

    fun clearLog() = _snapshot.update { ScanSnapshot() }

    private fun onGesture(gesture: GestureType) {
        Log.d(TAG, "gesture $gesture")
        when (gesture) {
            // タップ: 自動 ⇄ 周辺BLE
            GestureType.SINGLE_TAP -> setViewMode(if (_controls.value.viewMode == ViewMode.AUTO) ViewMode.RADAR else ViewMode.AUTO)
            // ダブルタップ: 信号1と2を入れ替え
            GestureType.DOUBLE_TAP -> toggleSwap()
            // 長押し: グラスへの表示を止める / 再開
            GestureType.HOLD -> link.paused = !link.paused
        }
    }

    private fun onPicsPayload(payload: ByteArray, source: Source, rssi: Int?) {
        BleScanner.parse(payload)
            .onSuccess { message -> _snapshot.update { ScanReducer.onPics(it, message, source, rssi, now()) } }
            .onFailure { e -> _snapshot.update { ScanReducer.onRejected(it, e.message ?: "解析エラー") } }
    }

    /** デモは本物と同じ形のバイト列を作って、同じ解析経路に流す */
    private fun demoTick() {
        val id = byteArrayOf(0x00, 0x00, 0x00, 0x01)
        val step = demoStep++
        if (step % 8 == 0) {
            onPicsPayload(TestBeacon.namePacket(id, step, "デモ 駅前"), Source.DEMO, -58)
        }
        if (step % 2 == 0) {
            val signals = TestSignalCycle.signalsAt(now() - demoStartedAt)
            onPicsPayload(TestBeacon.signalPacket(id, step, signals), Source.DEMO, -58 - (step / 4) % 6)
        }
    }

    private suspend fun tickLoop() {
        while (true) {
            val started = now()
            val controls = _controls.value
            if (controls.demo && !demoPaused) demoTick()
            if (started % 5_000 < TICK_MS) _snapshot.update { ScanReducer.prune(it, started) }

            var scene = SceneSelector.select(
                _snapshot.value,
                started,
                controls.viewMode,
                controls.swapSignals,
                scanning = controls.active,
            )
            // 周辺BLEは電波強度が揺れて毎回変わるので、5秒に1回だけ更新する
            val previous = lastScene
            if (scene is GlassScene.Radar && previous is GlassScene.Radar && started - radarUpdatedAt < RADAR_REFRESH_MS) {
                scene = previous
            } else if (scene is GlassScene.Radar) {
                radarUpdatedAt = started
            }
            _scene.value = scene
            val mode = controls.renderMode
            if (scene != lastScene || mode != paintedMode) {
                lastScene = scene
                paintedMode = mode
                when (mode) {
                    RenderMode.FRAMES -> {
                        lastFrame = withContext(Dispatchers.Default) { GlassPainter.paintFrame(scene) }
                        lastTiles = null
                    }
                    RenderMode.TILES -> {
                        lastTiles = withContext(Dispatchers.Default) { GlassPainter.paint(scene) }
                        lastFrame = null
                    }
                }
                previewDirty = true
            }
            link.present(scene, lastTiles, lastFrame)
            if (previewDirty) updatePreview()
            if (fileDirty && now() - lastPreviewSave > PREVIEW_SAVE_MS) savePreview()
            delay((TICK_MS - (now() - started)).coerceAtLeast(20))
        }
    }

    private suspend fun updatePreview() {
        val tiles = lastTiles
        val frame = lastFrame
        val bitmap = withContext(Dispatchers.Default) {
            if (frame != null) GlassPainter.composeFrame(frame) else GlassPainter.compose(tiles.orEmpty())
        }
        _preview.value = bitmap
        previewDirty = false
        fileDirty = true
    }

    /** adb で取り出して確認するためのPNG。アプリの内部領域だけに置き、外部には出さない */
    private suspend fun savePreview() {
        val bitmap = _preview.value ?: return
        lastPreviewSave = now()
        fileDirty = false
        withContext(Dispatchers.IO) {
            runCatching {
                val tmp = File(context.filesDir, "glass_preview.png.tmp")
                tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                tmp.renameTo(File(context.filesDir, "glass_preview.png"))
            }
        }
    }

    private fun now() = SystemClock.elapsedRealtime()

    companion object {
        private const val TAG = "Engine"
        const val TICK_MS = 250L
        const val RADAR_REFRESH_MS = 5_000L
        private const val KEY_MODE = "render_mode"
        private const val KEY_BRIGHTNESS = "brightness"
        private const val BRIGHTNESS_UNSET = -2
        private const val BRIGHTNESS_AUTO = -1

        /** 点滅（0.5秒ごと）の両方のコマを adb で撮れるよう、ティックごとに保存する */
        const val PREVIEW_SAVE_MS = 200L

        @Volatile
        private var instance: Engine? = null

        fun get(context: Context): Engine = instance ?: synchronized(this) {
            instance ?: Engine(context.applicationContext).also { instance = it }
        }
    }
}
