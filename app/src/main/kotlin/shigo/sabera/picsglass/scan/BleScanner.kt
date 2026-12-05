package shigo.sabera.picsglass.scan

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.SystemClock
import android.util.Log
import shigo.sabera.picsglass.pics.PICS_MANUFACTURER_ID
import shigo.sabera.picsglass.pics.PicsParseException
import shigo.sabera.picsglass.pics.PicsParser
import shigo.sabera.picsglass.pics.TestBeacon

/**
 * 受信専用のBLEスキャナ。GATT接続や送信は一切しない。
 *
 * - PICS / テストビーコン: メーカーIDのフィルタ付き。画面オフでも止まらない
 * - 周辺BLE: フィルタなし。Androidは画面オフ中にフィルタなしスキャンを止めるので、
 *   その間は周辺の台数が減って見える
 */
class BleScanner(
    context: Context,
    private val onPics: (payload: ByteArray, isTest: Boolean, address: String, rssi: Int) -> Unit,
    private val onAdvertisement: (address: String, name: String?, rssi: Int, manufacturerId: Int?) -> Unit,
    private val onError: (String) -> Unit,
) {
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter

    /** 2本のスキャンで同じパケットを二重に数えないための直近の受信 */
    private val recent = LinkedHashMap<String, Long>()

    var running = false
        private set

    private val picsCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = handle(result, fromPicsScan = true)
        override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach { handle(it, true) }
        override fun onScanFailed(errorCode: Int) = onError("PICSスキャンを開始できません（code $errorCode）")
    }

    private val radarCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = handle(result, fromPicsScan = false)
        override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach { handle(it, false) }
        override fun onScanFailed(errorCode: Int) = onError("周辺スキャンを開始できません（code $errorCode）")
    }

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (running) return true
        val scanner = adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner
        if (scanner == null) {
            onError("Bluetoothがオフか、使えません")
            return false
        }
        val filters = listOf(
            ScanFilter.Builder().setManufacturerData(PICS_MANUFACTURER_ID, ByteArray(0)).build(),
            ScanFilter.Builder().setManufacturerData(TestBeacon.MANUFACTURER_ID, ByteArray(0)).build(),
        )
        val fast = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setReportDelay(0)
            .build()
        // 周辺の台数は多少遅れてもよいので、グラスとの通信を邪魔しにくいモードにする
        val radar = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_BALANCED)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setReportDelay(0)
            .build()
        return try {
            scanner.startScan(filters, fast, picsCallback)
            scanner.startScan(null, radar, radarCallback)
            running = true
            true
        } catch (e: SecurityException) {
            onError("Bluetoothスキャンの権限がありません")
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        if (!running) return
        running = false
        val scanner = adapter?.bluetoothLeScanner ?: return
        try {
            scanner.stopScan(picsCallback)
            scanner.stopScan(radarCallback)
        } catch (e: Exception) {
            Log.w(TAG, "stopScan", e)
        }
    }

    @SuppressLint("MissingPermission")
    private fun handle(result: ScanResult, fromPicsScan: Boolean) {
        val record = result.scanRecord
        val address = result.device.address
        val manufacturer = record?.manufacturerSpecificData
        val firstId = manufacturer?.takeIf { it.size() > 0 }?.keyAt(0)
        val name = record?.deviceName

        if (!fromPicsScan) onAdvertisement(address, name, result.rssi, firstId)

        val pics = manufacturer?.get(PICS_MANUFACTURER_ID)
        val test = manufacturer?.get(TestBeacon.MANUFACTURER_ID)?.takeIf { TestBeacon.isTestPayload(it) }
        val payload = pics ?: test ?: return
        if (isDuplicate(address, payload)) return
        onPics(payload, pics == null, address, result.rssi)
    }

    private fun isDuplicate(address: String, payload: ByteArray): Boolean {
        val now = SystemClock.elapsedRealtime()
        val key = address + payload.contentHashCode()
        val last = recent[key]
        recent[key] = now
        if (recent.size > 64) recent.remove(recent.keys.first())
        return last != null && now - last < DUPLICATE_WINDOW_MS
    }

    companion object {
        private const val TAG = "BleScanner"
        private const val DUPLICATE_WINDOW_MS = 200L

        fun parse(payload: ByteArray) = try {
            Result.success(PicsParser.parse(payload))
        } catch (e: PicsParseException) {
            Result.failure(e)
        }
    }
}
