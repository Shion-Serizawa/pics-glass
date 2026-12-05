package shigo.sabera.picsglass.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** ライセンス画面の1項目。files は assets/licenses/ 以下 */
private data class Notice(val name: String, val license: String, val files: List<String>)

private val NOTICES = listOf(
    Notice(
        "PICS Glass（このアプリ）",
        "Apache License 2.0 · Copyright 2026 Shion-Serizawa",
        listOf("NOTICE.txt", "apache-2.0.txt"),
    ),
    Notice(
        "ble-pics-viewer",
        "MIT License · Copyright (c) 2025 Tsubasa Yumura\nPICSパケットの解析方法を移植",
        listOf("ble-pics-viewer-mit.txt"),
    ),
    Notice(
        "Sabera App SDK Samples",
        "Apache License 2.0 · Copyright 2026 株式会社jig.jp\nグラスへの接続手順を流用",
        listOf("sabera-sdk-samples-NOTICE.txt", "apache-2.0.txt"),
    ),
    Notice(
        "SABERA App SDK",
        "SABERA App SDK 利用規約 · 株式会社jig.jp",
        listOf("sabera-sdk.txt"),
    ),
    Notice(
        "Opus (libopus) 1.4",
        "BSD 3-Clause License · SABERA App SDK に同梱",
        listOf("opus-LICENSE.txt"),
    ),
    Notice(
        "SLF4J API 2.0.19",
        "MIT License · Copyright (c) 2004-2023 QOS.ch · SDK の依存（ktor）経由",
        listOf("slf4j-mit.txt"),
    ),
    Notice(
        "Kotlin · kotlinx · AndroidX · Jetpack Compose · Compose Multiplatform · Ktor · buffer ほか",
        "Apache License 2.0",
        listOf("dependencies.txt", "apache-2.0.txt"),
    ),
)

@Composable
fun InfoTab() {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card {
            SectionLabel("安全のために")
            Spacer(Modifier.height(6.dp))
            Bullet("グラスの表示は補助です。横断するときは、必ず現地の信号と周囲の安全を自分の目で確認してください。")
            Bullet("受信した信号値から「渡れる・渡れない」は判断していません。残りは段階（8段）で、秒数ではありません。")
            Bullet("5秒以上更新がないときは「更新なし」と表示し、点滅を止めます。")
            Bullet("歩きながら・運転しながらグラスやスマホを注視しないでください。")
        }
        Card {
            SectionLabel("このアプリについて")
            Spacer(Modifier.height(6.dp))
            Bullet("交差点の信号機が出している高度化PICSのBLE電波を受信して、SABERA に表示します。受信専用で、信号機への送信や操作は一切しません。")
            Bullet("PICS が見つからない場所では、周辺のBLE機器の数と電波の強さを表示します。")
            Bullet("「テスト送信」で、別のスマホから確認用の信号データ（メーカーID 0xFFFF）を出せます。")
        }
        Card {
            SectionLabel("プライバシー")
            Spacer(Modifier.height(6.dp))
            Bullet("受信したデータはこのスマホのメモリー内だけで扱い、外部へは送りません。アプリを終了すると消えます。")
            Bullet("位置情報の権限は、AndroidでBLEのビーコンを受信するために必要なもので、位置そのものは取得しません。")
            Bullet("周辺のBLE機器はアドレスと名前で数えるだけで、保存しません。")
        }
        Card {
            SectionLabel("オープンソースライセンス")
            NOTICES.forEach { NoticeRow(it) }
        }
    }
}

@Composable
private fun Bullet(text: String) {
    Row(Modifier.padding(vertical = 3.dp)) {
        Text("・", color = Palette.Accent)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun NoticeRow(notice: Notice) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(notice.name, fontWeight = FontWeight.Bold)
                Text(notice.license, style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
            }
            Text(if (open) "閉じる" else "全文", color = Palette.Accent, fontSize = 13.sp)
        }
        if (open) {
            val text = remember(notice) {
                notice.files.joinToString("\n\n----------------------------------------\n\n") { file ->
                    runCatching { context.assets.open("licenses/$file").bufferedReader().readText() }
                        .getOrDefault("（$file を読み込めません）")
                }
            }
            Text(
                text,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                lineHeight = 14.sp,
                color = Palette.Muted,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}
