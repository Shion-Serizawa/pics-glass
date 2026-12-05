package shigo.sabera.picsglass.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import shigo.sabera.picsglass.pics.SignalState

object Palette {
    val Background = Color(0xFF0B0F0D)
    val Surface = Color(0xFF141B18)
    val SurfaceHigh = Color(0xFF1C2521)
    val Outline = Color(0xFF2B3732)
    val Text = Color(0xFFE8F0EC)
    val Muted = Color(0xFF8FA39A)
    val Accent = Color(0xFF5BE3A6)
    val Red = Color(0xFFFF5D5D)
    val Green = Color(0xFF3FD8A0)
    val Amber = Color(0xFFF5C451)
    val Test = Color(0xFF8AB4FF)
}

fun SignalState.color(): Color = when (this) {
    SignalState.RED -> Palette.Red
    SignalState.GREEN, SignalState.BLINK_GREEN -> Palette.Green
    else -> Palette.Muted
}

@Composable
fun PicsGlassTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Accent,
            onPrimary = Color(0xFF00281A),
            secondary = Palette.Test,
            // 選択中のチップ
            secondaryContainer = Color(0xFF1D3A2E),
            onSecondaryContainer = Palette.Accent,
            background = Palette.Background,
            onBackground = Palette.Text,
            surface = Palette.Surface,
            onSurface = Palette.Text,
            surfaceVariant = Palette.SurfaceHigh,
            onSurfaceVariant = Palette.Muted,
            surfaceContainer = Palette.Surface,
            surfaceContainerHigh = Palette.SurfaceHigh,
            outline = Palette.Outline,
            error = Palette.Red,
        ),
        typography = Typography(
            titleLarge = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold),
            titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold),
            labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp),
        ),
        content = content,
    )
}
