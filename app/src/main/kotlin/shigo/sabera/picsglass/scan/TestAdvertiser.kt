package shigo.sabera.picsglass.scan

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertisingSet
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import shigo.sabera.picsglass.pics.PedestrianSignal
import shigo.sabera.picsglass.pics.TestBeacon
import shigo.sabera.picsglass.pics.TestSignalCycle
import shigo.sabera.picsglass.pics.toHex

/**
 * 2台目のスマホから出す確認用ビーコン。
 * メーカーID 0xFFFF（テスト用）で、PICS と同じ形のペイロードを 250ms ごとに差し替えて出す。
 * 名称は約2秒に1回、残りは信号状態。
 */
class TestAdvertiser(context: Context) {
    data class Status(
        val running: Boolean = false,
        val name: String = "",
        val intersectionId: String = "",
        val signals: List<PedestrianSignal> = emptyList(),
        val sent: Long = 0,
        val error: String? = null,
    )

    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val handler = Handler(Looper.getMainLooper())
    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    private var set: AdvertisingSet? = null
    private var startedAt = 0L
    private var messageId = 0
    private var intersectionId = byteArrayOf(0x7E, 0x57, 0x00, 0x01)

    private val callback = object : AdvertisingSetCallback() {
        override fun onAdvertisingSetStarted(advertisingSet: AdvertisingSet?, txPower: Int, status: Int) {
            if (status != ADVERTISE_SUCCESS || advertisingSet == null) {
                _status.value = _status.value.copy(running = false, error = "送信を開始できません（code $status）")
                return
            }
            set = advertisingSet
            handler.post(tick)
        }

        override fun onAdvertisingDataSet(advertisingSet: AdvertisingSet?, status: Int) {
            if (status != ADVERTISE_SUCCESS) Log.w(TAG, "setAdvertisingData failed: $status")
        }
    }

    private val tick = object : Runnable {
        @SuppressLint("MissingPermission")
        override fun run() {
            val current = set ?: return
            val elapsed = SystemClock.elapsedRealtime() - startedAt
            val signals = TestSignalCycle.signalsAt(elapsed)
            messageId = (messageId + 1) and 0xFF
            val name = _status.value.name
            val payload = if (messageId % 8 == 0) {
                TestBeacon.namePacket(intersectionId, messageId, name)
            } else {
                TestBeacon.signalPacket(intersectionId, messageId, signals)
            }
            try {
                current.setAdvertisingData(data(payload))
                _status.value = _status.value.copy(signals = signals, sent = _status.value.sent + 1)
            } catch (e: SecurityException) {
                _status.value = _status.value.copy(error = "Bluetooth広告の権限がありません")
            }
            handler.postDelayed(this, INTERVAL_MS)
        }
    }

    @SuppressLint("MissingPermission")
    fun start(name: String, deviceTag: Int) {
        if (_status.value.running) return
        val advertiser = adapter?.takeIf { it.isEnabled }?.bluetoothLeAdvertiser
        if (advertiser == null) {
            _status.value = Status(error = "Bluetoothがオフか、この端末は広告を出せません")
            return
        }
        intersectionId = byteArrayOf(0x7E, 0x57, (deviceTag shr 8).toByte(), deviceTag.toByte())
        startedAt = SystemClock.elapsedRealtime()
        messageId = 0
        val sentName = TestBeacon.truncateUtf8(name, TestBeacon.NAME_MAX_BYTES).decodeToString()
        _status.value = Status(running = true, name = sentName, intersectionId = intersectionId.toHex())
        val parameters = AdvertisingSetParameters.Builder()
            .setLegacyMode(true) // 古い受信機でも拾えるように 31バイトのレガシー広告
            .setConnectable(false)
            .setScannable(false)
            .setInterval(AdvertisingSetParameters.INTERVAL_LOW)
            .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_MEDIUM)
            .build()
        val first = TestBeacon.namePacket(intersectionId, 0, name)
        try {
            advertiser.startAdvertisingSet(parameters, data(first), null, null, null, callback)
        } catch (e: SecurityException) {
            _status.value = Status(error = "Bluetooth広告の権限がありません")
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        handler.removeCallbacks(tick)
        set = null
        try {
            adapter?.bluetoothLeAdvertiser?.stopAdvertisingSet(callback)
        } catch (e: Exception) {
            Log.w(TAG, "stopAdvertisingSet", e)
        }
        _status.value = _status.value.copy(running = false)
    }

    private fun data(payload: ByteArray): AdvertiseData = AdvertiseData.Builder()
        .setIncludeDeviceName(false)
        .setIncludeTxPowerLevel(false)
        .addManufacturerData(TestBeacon.MANUFACTURER_ID, payload)
        .build()

    private companion object {
        const val TAG = "TestAdvertiser"
        const val INTERVAL_MS = 250L
    }
}
