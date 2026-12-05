package shigo.sabera.picsglass.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import shigo.sabera.picsglass.Engine
import shigo.sabera.picsglass.MainActivity

@Composable
fun PicsGlassRoot(engine: Engine, activity: MainActivity) {
    PicsGlassTheme {
        var tab by remember { mutableIntStateOf(0) }
        val requested by activity.requestedTab.collectAsState()
        LaunchedEffect(requested) {
            requested?.let { tab = it.coerceIn(0, 2) }
        }
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                PrimaryTabRow(selectedTabIndex = tab, containerColor = Palette.Background) {
                    listOf("グラス", "テスト送信", "情報").forEachIndexed { index, title ->
                        Tab(selected = tab == index, onClick = { tab = index }, text = { Text(title) })
                    }
                }
                when (tab) {
                    0 -> GlassTab(engine, activity)
                    1 -> BeaconTab(engine, activity)
                    else -> InfoTab()
                }
            }
        }
    }
}
