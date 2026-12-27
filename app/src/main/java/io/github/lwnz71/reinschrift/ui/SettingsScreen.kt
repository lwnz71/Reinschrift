package io.github.lwnz71.reinschrift.ui

import android.content.Intent
import android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS
import android.provider.Settings.EXTRA_APP_PACKAGE
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.lwnz71.reinschrift.App
import io.github.lwnz71.reinschrift.BuildConfig
import io.github.lwnz71.reinschrift.R
import io.github.lwnz71.reinschrift.engine.LocalModel
import io.github.lwnz71.reinschrift.update.UpdateNotification
import io.github.lwnz71.reinschrift.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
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
    // Nur während eines Downloads und nur bei sichtbarer App regelmäßig nachsehen
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(state is LocalModel.State.Loading) {
        if (state is LocalModel.State.Failed) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            do {
                state = app.localModel.refresh()
                delay(1000)
            } while (state is LocalModel.State.Loading)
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
                TextButton({ scope.launch { app.localModel.delete(); state = app.localModel.refresh() } }) { Text("Sprachmodell löschen (670 MB)") }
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
        "Beim Diktieren mitschreiben",
        "Der Text erscheint schon beim Sprechen und wird laufend verbessert.",
        app.settings.live,
    ) { app.settings.live = it }
    CheckRow(
        "Gründlicher arbeiten",
        "Größeres Modell für Sprachnachrichten: genauer, aber langsamer und mit kleinerem Gratis-Kontingent.",
        app.settings.precise,
    ) { app.settings.precise = it }
    OutlinedTextField(
        app.settings.vocabulary,
        onValueChange = { app.settings.vocabulary = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Eigene Wörter") },
        supportingText = { Text("Namen und Fachbegriffe, mit Komma getrennt. Gemini schreibt sie dann genau so.") },
    )
}

@Composable
private fun UpdateSection(app: App) = Section("Updates") {
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    val found = app.updater.available
    if (found != null) {
        UpdateButton(found, app.updater::install)
    } else {
        Button({
            scope.launch {
                message = "Wird gesucht …"
                message = try {
                    app.updater.check()
                    "Die App ist aktuell."
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    e.userMessage()
                }
            }
        }) { Text("Nach Update suchen") }
        if (message.isNotEmpty()) Hint(message)
    }
    CheckRow(
        "Automatisch nach Updates suchen",
        "Höchstens einmal täglich, während du die App benutzt. Neue Versionen kommen als Benachrichtigung, installiert wird erst nach deiner Bestätigung.",
        app.settings.autoUpdate,
    ) { app.settings.autoUpdate = it }

    val context = LocalContext.current
    var allowed by remember { mutableStateOf(UpdateNotification.allowed(context)) }
    LifecycleResumeEffect(Unit) {
        allowed = UpdateNotification.allowed(context)
        onPauseOrDispose { }
    }
    if (app.settings.autoUpdate && !allowed) {
        TextButton({
            context.startActivity(
                Intent(ACTION_APP_NOTIFICATION_SETTINGS).putExtra(EXTRA_APP_PACKAGE, context.packageName),
            )
        }) { Text("Benachrichtigungen erlauben") }
    }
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
    val field = rememberTextFieldState(saved)
    LaunchedEffect(field) {
        snapshotFlow { field.text.trim().toString() }.drop(1).collect(onChange)
    }
    OutlinedSecureTextField(field, Modifier.fillMaxWidth(), label = { Text(label) })
}
