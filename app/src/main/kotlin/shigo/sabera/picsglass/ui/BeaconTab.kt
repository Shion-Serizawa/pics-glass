package shigo.sabera.picsglass.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import shigo.sabera.picsglass.Engine
import shigo.sabera.picsglass.MainActivity
import shigo.sabera.picsglass.pics.TestBeacon
import kotlin.random.Random

@Composable
fun BeaconTab(engine: Engine, activity: MainActivity) {
    val status by engine.advertiser.status.collectAsState()
    val context = LocalContext.current
    val tag = remember { deviceTag(context) }
    var name by remember { mutableStateOf("テスト%04X".format(tag).take(8)) }
    val bytes = name.encodeToByteArray().size

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card {
            SectionLabel("テスト送信機")
            Spacer(Modifier.height(6.dp))
            Text(
                "このスマホから、高度化PICSと同じ形の信号データをBLEで出します。" +
                    "グラスをつないだもう1台のスマホで「受信を開始」すると、TESTの交差点として表示されます。",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "本物のPICSのメーカーID（0x01CE）は使わず、テスト用の 0xFFFF で出すので、" +
                    "近くの信GO!などに偽の信号が出ることはありません。",
                style = MaterialTheme.typography.bodySmall,
                color = Palette.Muted,
            )
        }

        Card {
            OutlinedTextField(
                value = if (status.running) status.name else name,
                onValueChange = { name = it },
                label = { Text("交差点名") },
                supportingText = {
                    Text(
                        "$bytes / ${TestBeacon.NAME_MAX_BYTES}バイト" + if (bytes > TestBeacon.NAME_MAX_BYTES) "（超えた分は切ります）" else "",
                        color = if (bytes > TestBeacon.NAME_MAX_BYTES) Palette.Amber else Palette.Muted,
                    )
                },
                singleLine = true,
                enabled = !status.running,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    activity.requestPermissionsIfNeeded()
                    if (status.running) engine.advertiser.stop() else engine.advertiser.start(name, tag)
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = if (status.running) {
                    ButtonDefaults.buttonColors(containerColor = Palette.SurfaceHigh, contentColor = Palette.Text)
                } else {
                    ButtonDefaults.buttonColors(containerColor = Palette.Test, contentColor = Palette.Background)
                },
            ) {
                Text(if (status.running) "送信を止める" else "送信を始める", fontWeight = FontWeight.Bold)
            }
            status.error?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, color = Palette.Red, style = MaterialTheme.typography.bodySmall)
            }
        }

        if (status.running) {
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionLabel("送信中の内容")
                    Spacer(Modifier.weight(1f))
                    Text("${status.sent}回更新", style = MaterialTheme.typography.labelSmall, color = Palette.Muted)
                }
                status.signals.forEachIndexed { index, signal ->
                    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("信号${index + 1}", color = Palette.Muted, modifier = Modifier.weight(1f))
                        Text(signal.state.label, color = signal.state.color(), fontSize = 28.sp, fontWeight = FontWeight.Black)
                        Text("  残り ${signal.remaining ?: "—"}/8", color = Palette.Muted)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "交差点ID ${status.intersectionId} · 250msごとに更新 · 約40秒で1周",
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.Muted,
                )
            }
        }
    }
}

/** 送信機ごとに交差点IDを変えて、2台以上で出しても別の交差点として見えるようにする */
private fun deviceTag(context: Context): Int {
    val prefs = context.getSharedPreferences("beacon", Context.MODE_PRIVATE)
    val existing = prefs.getInt("tag", -1)
    if (existing >= 0) return existing
    val tag = Random.nextInt(0x10000)
    prefs.edit().putInt("tag", tag).apply()
    return tag
}
