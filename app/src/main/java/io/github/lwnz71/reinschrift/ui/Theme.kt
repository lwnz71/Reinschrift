package io.github.lwnz71.reinschrift.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource

private val Light = lightColorScheme(
    primary = Color(0xFF1F3A5F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE6F3),
    onPrimaryContainer = Color(0xFF12263F),
    secondaryContainer = Color(0xFFF6E7C5),
    onSecondaryContainer = Color(0xFF3D2E08),
    background = Color(0xFFFAF7F0),
    onBackground = Color(0xFF1C2026),
    surface = Color(0xFFFAF7F0),
    onSurface = Color(0xFF1C2026),
    onSurfaceVariant = Color(0xFF565C66),
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFF3EFE5),
    surfaceContainerHigh = Color(0xFFEDE8DC),
    outlineVariant = Color(0xFFD9D3C5),
    error = Color(0xFFB3261E),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFA9C7EE),
    onPrimary = Color(0xFF0F2740),
    primaryContainer = Color(0xFF29486F),
    onPrimaryContainer = Color(0xFFDCE6F3),
    secondaryContainer = Color(0xFF4A3B16),
    onSecondaryContainer = Color(0xFFF6E7C5),
    background = Color(0xFF14181E),
    onBackground = Color(0xFFE6E3DC),
    surface = Color(0xFF14181E),
    onSurface = Color(0xFFE6E3DC),
    onSurfaceVariant = Color(0xFFABB1BB),
    surfaceContainerLow = Color(0xFF1C222A),
    surfaceContainer = Color(0xFF222932),
    surfaceContainerHigh = Color(0xFF2A323C),
    outlineVariant = Color(0xFF3A434F),
)

@Composable
fun ReinschriftTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)

@Composable
fun ActionIcon(icon: Int, label: String, onClick: () -> Unit) = IconButton(onClick) {
    Icon(painterResource(icon), contentDescription = label)
}

fun Context.copyText(text: String) =
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Reinschrift", text))

fun Context.shareText(text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    startActivity(Intent.createChooser(send, null))
}
