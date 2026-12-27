package io.github.lwnz71.reinschrift.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.lwnz71.reinschrift.App
import io.github.lwnz71.reinschrift.BuildConfig
import io.github.lwnz71.reinschrift.R
import io.github.lwnz71.reinschrift.engine.LocalModel
import io.github.lwnz71.reinschrift.update.Release
import io.github.lwnz71.reinschrift.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(app: App, onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Einstellungen") },
                navigationIcon = { ActionIcon(R.drawable.ic_back, "Zurück", onBack) },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LocalSection(app)
            if (!app.settings.local) GeminiSection(app)
            Section("Verlauf") {
                CheckRow("Ergebnisse in der App merken", "Die letzten 50, nur auf diesem Gerät.", app.settings.keepHistory) {
                    app.settings.keepHistory = it
                }
                TextButton(app.history::clear) { Text("Verlauf löschen") }
            }
            UpdateSection(app)
            Section("Über Reinschrift ${BuildConfig.VERSION_NAME}") {
                Hint(
                    "Lokale Spracherkennung: sherpa-onnx (Apache 2.0) mit dem Modell Parakeet TDT 0.6B v3 " +
                        "von NVIDIA (CC BY 4.0).",
                )
            }
        }
    }
}

@Composable
private fun LocalSection(app: App) = Section("Verarbeitung") {
    var state by remember { mutableStateOf<LocalModel.State>(LocalModel.State.Missing) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        while (true) {
            val new = app.localModel.refresh()
            // Eine Fehlermeldung stehen lassen, bis neu geladen wird
            if (new != LocalModel.State.Missing || state !is LocalModel.State.Failed) state = new
            delay(1000)
        }
    }
    CheckRow(
        "Lokal arbeiten",
        "Nichts geht an Google. Füllwörter werden entfernt, eine Kurzfassung gibt es dann nicht.",
        app.settings.local,
    ) { app.settings.local = it }

    val current = state
    if (!app.settings.local && current == LocalModel.State.Missing) return@Section
    fun download() {
        scope.launch {
            state = try {
                app.localModel.download()
                LocalModel.State.Loading(0, waiting = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LocalModel.State.Failed(e.userMessage())
            }
        }
    }
    when (current) {
        LocalModel.State.Missing -> {
            Hint("Dafür wird einmalig ein Sprachmodell gebraucht (670 MB, nur über WLAN).")
            Button(::download) { Text("Sprachmodell laden") }
        }
        is LocalModel.State.Loading -> {
            Hint(if (current.waiting) "Wartet auf WLAN …" else "Sprachmodell wird geladen: ${current.percent} %")
            LinearProgressIndicator({ current.percent / 100f }, Modifier.fillMaxWidth())
        }
        is LocalModel.State.Failed -> {
            Text(current.message, color = MaterialTheme.colorScheme.error)
            Button(::download) { Text("Noch einmal laden") }
        }
        LocalModel.State.Ready -> {
            Hint("Das Sprachmodell ist geladen.")
            if (!app.settings.local) {
                TextButton({ scope.launch { app.localModel.delete() } }) { Text("Sprachmodell löschen (670 MB)") }
            }
        }
    }
}

@Composable
private fun GeminiSection(app: App) = Section("Gemini") {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf("") }
    SecretField("Gemini-Schlüssel", app.settings.geminiKey) {
        app.settings.geminiKey = it
        result = ""
    }
    Row {
        TextButton({ context.startActivity(Intent(Intent.ACTION_VIEW, "https://aistudio.google.com/apikey".toUri())) }) {
            Text("Schlüssel erstellen")
        }
        TextButton(
            onClick = {
                scope.launch {
                    result = "Wird geprüft …"
                    result = app.gemini.checkKey(app.settings.geminiKey)
                }
            },
            enabled = app.settings.geminiKey.isNotEmpty(),
        ) { Text("Prüfen") }
    }
    if (result.isNotEmpty()) Hint(result)
    CheckRow(
        "Gründlicher arbeiten",
        "Größeres Modell: genauer, aber langsamer und mit kleinerem Gratis-Kontingent.",
        app.settings.precise,
    ) { app.settings.precise = it }
}

@Composable
private fun UpdateSection(app: App) = Section("Updates") {
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    var release by remember { mutableStateOf<Release?>(null) }
    var progress by remember { mutableIntStateOf(-1) }

    fun attempt(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.userMessage()
            } finally {
                progress = -1
            }
        }
    }

    val found = release
    if (found == null) {
        Button({
            attempt {
                message = "Wird gesucht …"
                release = app.updater.check()
                message = if (release == null) "Die App ist aktuell." else ""
            }
        }) { Text("Nach Update suchen") }
    } else {
        Button({ attempt { app.updater.install(found) { progress = it } } }, enabled = progress < 0) {
            Text(if (progress < 0) "Version ${found.version} installieren" else "Lädt: $progress %")
        }
    }
    if (message.isNotEmpty()) Hint(message)
    SecretField("GitHub-Token (nur bei privatem Repository)", app.settings.githubToken) { app.settings.githubToken = it }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) =
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }

@Composable
private fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun CheckRow(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) =
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = onChange),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null)
        Column(Modifier.padding(vertical = 4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Hint(hint)
        }
    }

@Composable
private fun SecretField(label: String, saved: String, onChange: (String) -> Unit) {
    var text by remember { mutableStateOf(saved) }
    OutlinedTextField(
        text,
        onValueChange = {
            text = it
            onChange(it.trim())
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
}
