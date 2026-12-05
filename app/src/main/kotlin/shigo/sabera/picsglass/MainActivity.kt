/*
 * グラスへの接続手順（SDK の初期化・BleDeviceSelector・前回のグラスへの再接続）は
 * Sabera App SDK Samples（Copyright 2026 株式会社jig.jp, Apache License 2.0）の
 * KMP サンプルを元にしている。このアプリ向けに改変した（画面構成・権限の扱い・
 * デバッグ用の起動引数などを変更、追加）。
 */
package shigo.sabera.picsglass

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.content.ContextCompat
import app.jigglass.ble.BleCompanionDeviceService
import app.jigglass.ble.BleDeviceSelector
import app.jigglass.glass.SdkActivityHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import shigo.sabera.picsglass.glass.RenderMode
import shigo.sabera.picsglass.glass.ViewMode
import shigo.sabera.picsglass.ui.PicsGlassRoot

class MainActivity : ComponentActivity() {
    private lateinit var deviceSelector: BleDeviceSelector
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    /** adb から開くタブを指定するため */
    val requestedTab = MutableStateFlow<Int?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 接続まわりは Sabera SDK サンプル（Apache-2.0）と同じ手順
        deviceSelector = BleDeviceSelector(this)
        SdkActivityHost.showBleDeviceSelectionDialog = { _: Context, callback: (String?) -> Unit ->
            deviceSelector.showDialog(scope = scope, singleTarget = false, callback = callback)
        }
        BleCompanionDeviceService.connectToLastDevice(this)
        requestPermissionsIfNeeded()

        // デバッグビルドだけ、ロック中でも画面を出す（adb でスクリーンショットを撮って確認するため）
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }

        val engine = Engine.get(this)
        setContent { PicsGlassRoot(engine = engine, activity = this) }
        handleDebugIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDebugIntent(intent)
    }

    override fun onDestroy() {
        SdkActivityHost.showBleDeviceSelectionDialog = null
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    @Deprecated("Use Activity Result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (deviceSelector.onActivityResult(requestCode, resultCode, data, MainScope())) return
        super.onActivityResult(requestCode, resultCode, data)
    }

    fun setKeepScreenOn(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    fun requestPermissionsIfNeeded() {
        val missing = REQUIRED_PERMISSIONS.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1001)
    }

    /**
     * デバッグビルドだけ、adb から状態を切り替えられるようにする。
     *   adb shell am start -n shigo.sabera.picsglass/.MainActivity --ez demo true --es view radar --ei tab 0
     */
    private fun handleDebugIntent(intent: Intent?) {
        if (intent == null || applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        val engine = Engine.get(this)
        if (intent.hasExtra("scan")) {
            if (intent.getBooleanExtra("scan", false)) engine.startScan() else engine.stopScan()
        }
        if (intent.hasExtra("demo")) engine.setDemo(intent.getBooleanExtra("demo", false))
        if (intent.hasExtra("demoPause")) engine.demoPaused = intent.getBooleanExtra("demoPause", false)
        when (intent.getStringExtra("view")) {
            "auto" -> engine.setViewMode(ViewMode.AUTO)
            "radar" -> engine.setViewMode(ViewMode.RADAR)
        }
        if (intent.getBooleanExtra("swap", false)) engine.toggleSwap()
        if (intent.hasExtra("pause")) engine.link.paused = intent.getBooleanExtra("pause", false)
        if (intent.hasExtra("tab")) requestedTab.value = intent.getIntExtra("tab", 0)
        if (intent.hasExtra("beacon")) {
            if (intent.getBooleanExtra("beacon", false)) {
                engine.advertiser.start(intent.getStringExtra("beaconName") ?: "テスト送信", 0x0ADB)
            } else {
                engine.advertiser.stop()
            }
        }
        if (intent.hasExtra("settle")) engine.link.settleMs = intent.getIntExtra("settle", 150).toLong()
        if (intent.hasExtra("bps")) engine.link.bytesPerSecond = intent.getIntExtra("bps", 8000)
        when (intent.getStringExtra("mode")) {
            "frames" -> engine.setRenderMode(RenderMode.FRAMES)
            "tiles" -> engine.setRenderMode(RenderMode.TILES)
        }
    }

    companion object {
        val REQUIRED_PERMISSIONS = listOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS,
        )
    }
}
