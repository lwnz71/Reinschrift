package io.github.lwnz71.reinschrift.ui

import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import io.github.lwnz71.reinschrift.update.Release
import io.github.lwnz71.reinschrift.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Lädt eine neue Version und öffnet die Android-Installation; Fehler stehen darunter. */
@Composable
fun UpdateButton(release: Release, install: suspend (Release, (Int) -> Unit) -> Unit) {
    val scope = rememberCoroutineScope()
    var progress by remember { mutableIntStateOf(-1) }
    var error by remember { mutableStateOf("") }
    Button(
        onClick = {
            progress = 0
            error = ""
            scope.launch {
                try {
                    install(release) { progress = it }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = e.userMessage()
                } finally {
                    progress = -1
                }
            }
        },
        enabled = progress < 0,
    ) { Text(if (progress < 0) "Version ${release.version} installieren" else "Lädt: $progress %") }
    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
}
