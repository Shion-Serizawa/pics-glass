package shigo.sabera.picsglass

import shigo.sabera.picsglass.glass.GlassScene
import shigo.sabera.picsglass.glass.Rle3
import shigo.sabera.picsglass.glass.SceneSelector
import shigo.sabera.picsglass.glass.ViewMode
import shigo.sabera.picsglass.pics.PedestrianSignal
import shigo.sabera.picsglass.pics.PicsMessage
import shigo.sabera.picsglass.pics.PicsParseException
import shigo.sabera.picsglass.pics.PicsParser
import shigo.sabera.picsglass.pics.SignalState
import shigo.sabera.picsglass.pics.TestBeacon
import shigo.sabera.picsglass.pics.TestSignalCycle
import shigo.sabera.picsglass.scan.ScanReducer
import shigo.sabera.picsglass.scan.ScanSnapshot
import shigo.sabera.picsglass.scan.Source
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PicsParserTest {
    private fun hex(s: String) = s.split(" ").map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun signals_sameAsBlePicsViewer() {
        // ble-pics-viewer のデモと同じ並び: 残り(上位4bit)+状態(下位4bit)
        val data = hex("00 00 02 05 00 00 00 00 00 01 73 01 84 84 84 84")
        val message = assertIs<PicsMessage.Signals>(PicsParser.parse(data))
        assertEquals("00000001", message.intersectionId)
        assertEquals(PedestrianSignal(SignalState.GREEN, 8), message.signals[0])
        assertEquals(PedestrianSignal(SignalState.RED, 1), message.signals[1])
        // 上位4bitが8以上は残り不明
        assertEquals(PedestrianSignal(SignalState.NONE, null), message.signals[2])
    }

    @Test
    fun position_isSignedBigEndianMicroDegrees() {
        val data = ByteArray(18)
        data[2] = 1
        java.nio.ByteBuffer.wrap(data, 10, 8).putInt(35_681_236).putInt(-139_767_125)
        val message = assertIs<PicsMessage.Position>(PicsParser.parse(data))
        assertEquals(35.681236, message.latitude, 1e-9)
        assertEquals(-139.767125, message.longitude, 1e-9)
    }

    @Test
    fun name_dropsBrokenUtf8AndNul() {
        val data = ByteArray(24)
        val name = "テスト交差点".encodeToByteArray() // 18バイト → 14バイトで途中切れ
        name.copyInto(data, 10, 0, 14)
        val message = assertIs<PicsMessage.Name>(PicsParser.parse(data))
        assertEquals("テスト交", message.name)
    }

    @Test
    fun shortPackets_areRejected() {
        assertFailsWith<PicsParseException> { PicsParser.parse(ByteArray(9)) }
        val type0 = ByteArray(20).also { it[2] = 0 }
        assertFailsWith<PicsParseException> { PicsParser.parse(type0) }
    }
}

class TestBeaconTest {
    private val id = byteArrayOf(0x7E, 0x57, 0x12, 0x34)

    @Test
    fun roundTrip_throughTheRealParser() {
        val signals = listOf(PedestrianSignal(SignalState.BLINK_GREEN, 3), PedestrianSignal(SignalState.RED, null))
        val packet = TestBeacon.signalPacket(id, 9, signals)
        assertTrue(TestBeacon.isTestPayload(packet))
        val message = assertIs<PicsMessage.Signals>(PicsParser.parse(packet))
        assertEquals("7E571234", message.intersectionId)
        assertEquals(signals, message.signals.take(2))
        assertEquals(SignalState.NONE, message.signals[5].state)
    }

    @Test
    fun name_isCutOnCharacterBoundary() {
        val packet = TestBeacon.namePacket(id, 0, "テスト交差点")
        val message = assertIs<PicsMessage.Name>(PicsParser.parse(packet))
        assertEquals("テスト交", message.name) // 12バイト。次の「差」で15バイトになるので切る
    }

    @Test
    fun advertisement_fitsLegacy31Bytes() {
        // flags(3) + AD長(1) + AD種別(1) + メーカーID(2) + 最長ペイロード
        val longest = TestBeacon.namePacket(id, 0, "ABCDEFGHIJKLMNOPQ").size
        assertTrue(3 + 1 + 1 + 2 + longest <= 31, "広告が $longest バイトで31を超える")
    }

    @Test
    fun cycle_alternatesAndCountsDown() {
        val start = TestSignalCycle.signalsAt(0)
        assertEquals(SignalState.GREEN, start[0].state)
        assertEquals(SignalState.RED, start[1].state)
        assertEquals(8, start[0].remaining)
        val later = TestSignalCycle.signalsAt(13_000)
        assertTrue(later[0].remaining!! < start[0].remaining!!)
        val blink = TestSignalCycle.signalsAt(16_000)
        assertEquals(SignalState.BLINK_GREEN, blink[0].state)
        val secondGreen = TestSignalCycle.signalsAt(25_000)
        assertEquals(SignalState.RED, secondGreen[0].state)
        assertEquals(SignalState.GREEN, secondGreen[1].state)
        // 同時に両方青にならない
        for (t in 0 until TestSignalCycle.CYCLE_MS step 250) {
            val s = TestSignalCycle.signalsAt(t)
            assertTrue(s.count { it.state != SignalState.RED } <= 1, "t=$t で両方青")
        }
    }
}

class SceneSelectorTest {
    private val id = byteArrayOf(0, 0, 0, 1)

    private fun withSignals(now: Long, signals: List<PedestrianSignal>): ScanSnapshot {
        var s = ScanSnapshot()
        s = ScanReducer.onPics(s, PicsParser.parse(TestBeacon.namePacket(id, 0, "東口")), Source.PICS, -60, now)
        s = ScanReducer.onPics(s, PicsParser.parse(TestBeacon.signalPacket(id, 1, signals)), Source.PICS, -60, now)
        return s
    }

    @Test
    fun liveSignal_thenStale_thenRadar() {
        val snapshot = withSignals(1_000, listOf(PedestrianSignal(SignalState.RED, 4), PedestrianSignal(SignalState.GREEN, 2)))
        val live = assertIs<GlassScene.Signal>(SceneSelector.select(snapshot, 1_500, ViewMode.AUTO, false, true))
        assertEquals("東口", live.name)
        assertEquals(SignalState.RED, live.primary.state)
        assertEquals(1, live.primaryIndex)
        assertEquals(2, live.secondaryIndex)

        val stale = assertIs<GlassScene.Signal>(SceneSelector.select(snapshot, 8_000, ViewMode.AUTO, false, true))
        assertTrue(stale.stale)
        assertEquals(7_000, stale.ageMs)

        assertIs<GlassScene.Radar>(SceneSelector.select(snapshot, 40_000, ViewMode.AUTO, false, true))
    }

    @Test
    fun swap_andNoneSignalsAreSkipped() {
        val snapshot = withSignals(0, listOf(PedestrianSignal(SignalState.NONE, null), PedestrianSignal(SignalState.RED, 1), PedestrianSignal(SignalState.GREEN, 5)))
        val normal = assertIs<GlassScene.Signal>(SceneSelector.select(snapshot, 0, ViewMode.AUTO, false, true))
        assertEquals(2, normal.primaryIndex)
        val swapped = assertIs<GlassScene.Signal>(SceneSelector.select(snapshot, 0, ViewMode.AUTO, true, true))
        assertEquals(3, swapped.primaryIndex)
        assertEquals(SignalState.GREEN, swapped.primary.state)
    }

    @Test
    fun radarMode_andStopped() {
        val snapshot = withSignals(0, listOf(PedestrianSignal(SignalState.RED, 1)))
        assertIs<GlassScene.Radar>(SceneSelector.select(snapshot, 0, ViewMode.RADAR, false, true))
        assertIs<GlassScene.Message>(SceneSelector.select(snapshot, 0, ViewMode.AUTO, false, false))
    }

    @Test
    fun sceneIsStableWithinOneSecond() {
        // 同じ秒の間は同じ画面になり、再描画・再送が起きない（点滅の切り替えを除く）
        var s = withSignals(0, listOf(PedestrianSignal(SignalState.RED, 3)))
        s = ScanReducer.onAdvertisement(s, "AA", null, -70, null, 0)
        val a = SceneSelector.select(s, 2_100, ViewMode.AUTO, false, true)
        val b = SceneSelector.select(s, 2_400, ViewMode.AUTO, false, true)
        assertEquals(a, b)
    }

    @Test
    fun testAndRealIntersectionsAreKeptApart() {
        var s = ScanSnapshot()
        val packet = PicsParser.parse(TestBeacon.signalPacket(id, 1, listOf(PedestrianSignal(SignalState.RED, 1))))
        s = ScanReducer.onPics(s, packet, Source.PICS, -60, 0)
        s = ScanReducer.onPics(s, packet, Source.TEST, -60, 0)
        assertEquals(2, s.intersections.size)
        assertNull(s.intersections.values.first().name)
    }
}

class Rle3Test {
    @Test
    fun matchesTheDocumentedExamples() {
        assertEquals(1, Rle3.compressedSize(ByteArray(4) { 0xFF.toByte() })) // E3
        assertEquals(1, Rle3.compressedSize(ByteArray(32) { 0xFF.toByte() })) // FF
        assertEquals(2, Rle3.compressedSize(ByteArray(33) { 0xFF.toByte() })) // FF E0
        // 量子化で同じ段（>>5）になる値は1つの連続区間
        assertEquals(1, Rle3.compressedSize(byteArrayOf(0x20, 0x3F, 0x30)))
        assertEquals(6480, Rle3.compressedSize(ByteArray(576 * 360)))
    }
}
