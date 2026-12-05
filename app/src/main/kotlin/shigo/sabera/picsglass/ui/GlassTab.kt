package shigo.sabera.picsglass.ui

import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import shigo.sabera.picsglass.Engine
import shigo.sabera.picsglass.MainActivity
import shigo.sabera.picsglass.glass.GlassScene
import shigo.sabera.picsglass.glass.RenderMode
import shigo.sabera.picsglass.glass.ViewMode
import shigo.sabera.picsglass.pics.PedestrianSignal
import shigo.sabera.picsglass.scan.BleDevice
import shigo.sabera.picsglass.scan.CompanyNames
import shigo.sabera.picsglass.scan.Intersection
import shigo.sabera.picsglass.scan.Source

@Composable
fun GlassTab(engine: Engine, activity: MainActivity) {
    val controls by engine.controls.collectAsState()
    val snapshot by engine.snapshot.collectAsState()
    val preview by engine.preview.collectAsState()
    val scene by engine.scene.collectAsState()
    val stats by engine.link.stats.collectAsState()

    // 経過時間の表示を1秒ごとに進める
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(1000)
        }
    }
    LaunchedEffect(controls.active) { activity.setKeepScreenOn(controls.active) }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ConnectionCard(engine, activity, stats.connected, stats.deviceName)

        // ---- グラスのプレビュー
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("グラスの表示")
                Spacer(Modifier.weight(1f))
                Text(sceneLabel(scene), style = MaterialTheme.typography.labelSmall, color = Palette.Muted)
            }
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(576f / 360f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black)
                    .border(1.dp, Palette.Outline, RoundedCornerShape(10.dp)),
            ) {
                preview?.let {
                    Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = "グラスに表示している内容",
                        modifier = Modifier.fillMaxWidth().aspectRatio(576f / 360f),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                when {
                    !stats.connected -> "グラス未接続。ここに出ている内容が、接続するとそのまま表示されます"
                    stats.paused -> "グラスへの表示を一時停止中（グラス長押しで再開）"
                    else -> "送信 ${stats.tilesSent}枚 · ${stats.bytesSent / 1024}KB · 直近 ${stats.lastSendBytes}B"
                },
                style = MaterialTheme.typography.bodySmall,
                color = Palette.Muted,
            )
        }

        // ---- 操作
        Card {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        activity.requestPermissionsIfNeeded()
                        if (controls.scanning) engine.stopScan() else engine.startScan()
                    },
                    modifier = Modifier.weight(1f).height(48.dp),
                    colors = if (controls.scanning) {
                        ButtonDefaults.buttonColors(containerColor = Palette.SurfaceHigh, contentColor = Palette.Text)
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                ) {
                    Text(if (controls.scanning) "受信を停止" else "受信を開始", fontWeight = FontWeight.Bold)
                }
                FilterChip(
                    selected = controls.demo,
                    onClick = { engine.setDemo(!controls.demo) },
                    label = { Text("デモ") },
                )
            }
            controls.error?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, color = Palette.Red, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("表示", color = Palette.Muted, style = MaterialTheme.typography.bodyMedium)
                FilterChip(
                    selected = controls.viewMode == ViewMode.AUTO,
                    onClick = { engine.setViewMode(ViewMode.AUTO) },
                    label = { Text("自動") },
                )
                FilterChip(
                    selected = controls.viewMode == ViewMode.RADAR,
                    onClick = { engine.setViewMode(ViewMode.RADAR) },
                    label = { Text("周辺BLE") },
                )
                Spacer(Modifier.weight(1f))
                OutlinedButton(onClick = engine::toggleSwap) { Text(if (controls.swapSignals) "信号2⇄1" else "信号1⇄2") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("グラスへの表示", color = Palette.Muted, modifier = Modifier.weight(1f))
                Switch(checked = !stats.paused, onCheckedChange = { engine.link.paused = !it })
            }
            Text(
                "グラス操作: タップ=表示切替 / ダブルタップ=信号入替 / 長押し=一時停止",
                style = MaterialTheme.typography.bodySmall,
                color = Palette.Muted,
            )
        }

        // ---- グラスの見え方
        Card {
            SectionLabel("グラスの見え方")
            Spacer(Modifier.height(6.dp))
            Text("明るさ", color = Palette.Muted, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val current = controls.brightness.takeIf { controls.brightnessSet }
                FilterChip(
                    selected = controls.brightnessSet && controls.brightness == null,
                    onClick = { engine.setBrightness(null) },
                    label = { Text("自動") },
                )
                for (level in 0..4) {
                    FilterChip(
                        selected = current == level,
                        onClick = { engine.setBrightness(level) },
                        label = { Text("${level + 1}") },
                    )
                }
            }
            Text(
                "グラス本体の明るさの設定を書き換えます（ほかのアプリでもこの明るさになります）",
                style = MaterialTheme.typography.bodySmall,
                color = Palette.Muted,
            )
            Spacer(Modifier.height(8.dp))
            Text("描き方", color = Palette.Muted, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RenderMode.entries.forEach { mode ->
                    FilterChip(
                        selected = controls.renderMode == mode,
                        onClick = { engine.setRenderMode(mode) },
                        label = { Text(mode.label) },
                    )
                }
            }
            Text(
                when (controls.renderMode) {
                    RenderMode.FRAMES -> "画面を1枚のコマとして送ります。受け取り切ってから切り替わるので、途中の乱れが出ません"
                    RenderMode.TILES -> "変わった部分だけ画像を送ります。送っている間、その部分が乱れることがあります"
                },
                style = MaterialTheme.typography.bodySmall,
                color = Palette.Muted,
            )
        }

        // ---- 受信した交差点
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("受信した交差点")
                Spacer(Modifier.weight(1f))
                Text(
                    "PICS ${snapshot.picsPackets}件 · 破棄 ${snapshot.rejectedPackets}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.Muted,
                )
            }
            val intersections = snapshot.intersectionsBySignal()
            if (intersections.isEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "まだありません。高度化PICSの交差点に近づくか、別のスマホで「テスト送信」を動かしてください。",
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.Muted,
                )
            }
            intersections.take(6).forEach { IntersectionRow(it, now) }
            snapshot.lastRejectReason?.let {
                Text("直近の破棄理由: $it", style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
            }
        }

        // ---- 周辺BLE
        val devices = snapshot.activeDevices(now)
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("周辺のBLE")
                Spacer(Modifier.weight(1f))
                Text("${devices.size}台 · 受信 ${snapshot.totalEvents}", style = MaterialTheme.typography.labelSmall, color = Palette.Muted)
            }
            Spacer(Modifier.height(4.dp))
            if (devices.isEmpty()) {
                Text(
                    if (controls.scanning) "受信待ち…" else "受信を開始すると、近くのBLE機器が表示されます",
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.Muted,
                )
            }
            devices.take(10).forEach { DeviceRow(it) }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun ConnectionCard(engine: Engine, activity: MainActivity, connected: Boolean, name: String?) {
    val scope = rememberCoroutineScope()
    var connecting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(10.dp).clip(CircleShape)
                    .background(if (connected) Palette.Accent else Palette.Outline),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (connected) (name ?: "SABERA") else "グラス未接続",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    if (connected) "キャンバスに描画して送ります" else "前回のグラスがあれば自動でつながります",
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.Muted,
                )
            }
            if (!connected) {
                Button(
                    enabled = !connecting,
                    onClick = {
                        error = null
                        connecting = true
                        scope.launch {
                            try {
                                engine.glassManager.showAutomaticSelectionDialog(activity)
                            } catch (e: Throwable) {
                                error = e.message
                            } finally {
                                connecting = false
                            }
                        }
                    },
                ) { Text(if (connecting) "探しています…" else "接続") }
            }
        }
        error?.let { Text("接続エラー: $it", color = Palette.Red, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun IntersectionRow(intersection: Intersection, now: Long) {
    val age = intersection.signalAtMs?.let { (now - it) / 1000 }
    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SourceBadge(intersection.source)
            Spacer(Modifier.width(8.dp))
            Text(
                intersection.displayName,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                listOfNotNull(age?.let { "${it}秒前" }, intersection.rssi?.let { "${it}dBm" }).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = Palette.Muted,
            )
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            intersection.signals.forEachIndexed { index, signal ->
                if (signal.state.isLamp) SignalPill(index + 1, signal)
            }
            if (intersection.signals.none { it.state.isLamp }) {
                Text("信号データ待ち", style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
            }
        }
        val position = intersection.latitude?.let { lat -> "%.5f, %.5f".format(lat, intersection.longitude) }
        Text(
            listOfNotNull("ID ${intersection.id}", position, "${intersection.packets}件").joinToString(" · "),
            style = MaterialTheme.typography.labelSmall,
            color = Palette.Muted,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun SignalPill(number: Int, signal: PedestrianSignal) {
    val color = signal.state.color()
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("$number", color = Palette.Muted, fontSize = 11.sp)
        Spacer(Modifier.width(6.dp))
        Text(signal.state.label, color = color, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        signal.remaining?.let {
            Spacer(Modifier.width(6.dp))
            Text("$it/8", color = Palette.Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun DeviceRow(device: BleDevice) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        RssiBars(device.rssi)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                device.name ?: CompanyNames.of(device.manufacturerId)?.let { "$it の機器" } ?: "名前なし",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(
                    device.manufacturerId?.let { "0x%04X".format(it) },
                    "${device.events}回",
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = Palette.Muted,
                fontFamily = FontFamily.Monospace,
            )
        }
        Text("${device.rssi}", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun RssiBars(rssi: Int) {
    val bars = ((rssi + 100) / 12.5f).toInt().coerceIn(0, 4)
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for (i in 0 until 4) {
            Box(
                Modifier.width(4.dp).height((6 + i * 4).dp).clip(RoundedCornerShape(1.dp))
                    .background(if (i < bars) Palette.Accent else Palette.Outline),
            )
        }
    }
}

@Composable
fun SourceBadge(source: Source) {
    val color = when (source) {
        Source.PICS -> Palette.Accent
        Source.TEST -> Palette.Test
        Source.DEMO -> Palette.Amber
    }
    Text(
        source.badge,
        color = color,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

@Composable
fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Palette.Surface)
            .border(1.dp, Palette.Outline.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
            .padding(14.dp),
    ) { content() }
}

@Composable
fun SectionLabel(text: String) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = Palette.Accent)
}

private fun sceneLabel(scene: GlassScene?): String = when (scene) {
    is GlassScene.Signal -> if (scene.stale) "信号（更新なし）" else "信号"
    is GlassScene.Radar -> "周辺BLE"
    is GlassScene.Message -> scene.title
    null -> ""
}
