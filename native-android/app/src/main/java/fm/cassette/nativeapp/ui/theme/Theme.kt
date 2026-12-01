package fm.cassette.nativeapp.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val CassetteColorScheme = darkColorScheme(
    primary = Color.White,
    onPrimary = Color.Black,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color(0xFF0A0A0C),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF141418),
    onSurfaceVariant = Color(0xFFA1A1AA),
    outline = Color(0xFF27272A)
)

@Composable
fun CassetteTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CassetteColorScheme,
        content = content
    )
}
