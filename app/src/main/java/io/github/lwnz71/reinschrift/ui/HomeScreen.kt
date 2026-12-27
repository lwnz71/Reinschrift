package io.github.lwnz71.reinschrift.ui

import android.Manifest.permission.RECORD_AUDIO
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import io.github.lwnz71.reinschrift.App
import io.github.lwnz71.reinschrift.R
import io.github.lwnz71.reinschrift.data.Entry
import io.github.lwnz71.reinschrift.data.Kind
import io.github.lwnz71.reinschrift.dictation.DictationService
import io.github.lwnz71.reinschrift.dictation.Recorder
import io.github.lwnz71.reinschrift.update.Release
import kotlinx.coroutines.launch

private enum class Dictation { IDLE, RECORDING, WORKING }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(app: App, onSettings: () -> Unit) {
    val context = LocalContext.current
    val entries by app.history.entries.collectAsState()
    var micAllowed by remember { mutableStateOf(context.micAllowed()) }
    var buttonOn by remember { mutableStateOf(DictationService.running) }
    LifecycleResumeEffect(Unit) {
        micAllowed = context.micAllowed()
        buttonOn = DictationService.running
        app.scope.launch { app.updater.checkDaily() }
        onPauseOrDispose { }
    }
    val askMic = rememberLauncherForActivityResult(RequestPermission()) { micAllowed = it }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Reinschrift") },
                actions = { ActionIcon(R.drawable.ic_tune, "Einstellungen", onSettings) },
            )
        },
        floatingActionButton = { if (app.settings.ready && micAllowed) DictateButton(app) },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            app.updater.available?.let { release ->
                item { UpdateCard(release, app.updater::install) }
            }
            if (!app.settings.ready || !micAllowed || !buttonOn) {
                item {
                    SetupCard(
                        ready = app.settings.ready,
                        micAllowed = micAllowed,
                        buttonOn = buttonOn,
                        onSettings = onSettings,
                        onMic = { askMic.launch(RECORD_AUDIO) },
                        onButton = { context.startActivity(Intent(ACTION_ACCESSIBILITY_SETTINGS)) },
                    )
                }
            }
            if (entries.isEmpty()) {
                item {
                    Text(
                        "Sprachnachricht in WhatsApp lange drücken, „Teilen“ wählen und dann „Als Text (Reinschrift)“. " +
                            "Die Ergebnisse stehen danach auch hier.",
                        Modifier.padding(8.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(entries, key = Entry::id) { entry ->
                EntryCard(
                    entry,
                    onDelete = { app.history.remove(entry.id) },
                    onRetry = { app.scope.launch { app.transcriber.retry(entry) } },
                )
            }
        }
    }
}

private fun Context.micAllowed() = checkSelfPermission(RECORD_AUDIO) == PERMISSION_GRANTED

@Composable
fun UpdateCard(release: Release, install: suspend (Release, (Int) -> Unit) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Neue Version verfügbar", style = MaterialTheme.typography.titleMedium)
            UpdateButton(release, install)
        }
    }
}

@Composable
fun SetupCard(
    ready: Boolean,
    micAllowed: Boolean,
    buttonOn: Boolean,
    onSettings: () -> Unit,
    onMic: () -> Unit,
    onButton: () -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Einrichtung", style = MaterialTheme.typography.titleMedium)
            SetupStep("Gemini-Schlüssel eintragen oder lokal arbeiten", ready, "Öffnen", onSettings)
            SetupStep("Mikrofon erlauben", micAllowed, "Erlauben", onMic)
            SetupStep("Diktierknopf unter „Installierte Apps“ einschalten", buttonOn, "Öffnen", onButton)
            if (!buttonOn) {
                Text(
                    "Ist der Schalter gesperrt: App-Info von Reinschrift öffnen, oben rechts auf ⋮ und " +
                        "„Eingeschränkte Einstellungen zulassen“ tippen.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun SetupStep(text: String, done: Boolean, action: String, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).padding(vertical = 8.dp))
        if (done) Text("Erledigt", Modifier.padding(horizontal = 12.dp)) else TextButton(onClick) { Text(action) }
    }
}

/** Diktieren direkt in der App; das Ergebnis landet in der Zwischenablage. */
@Composable
private fun DictateButton(app: App) {
    val context = LocalContext.current
    var state by remember { mutableStateOf(Dictation.IDLE) }
    lateinit var recorder: Recorder
    fun finish() {
        val file = recorder.stop()
        if (file == null) {
            state = Dictation.IDLE
            return
        }
        state = Dictation.WORKING
        app.scope.launch {
            val entry = app.transcriber.process(Kind.DICTATION, listOf(file))
            if (entry.error.isEmpty()) context.copyText(entry.text)
            state = Dictation.IDLE
        }
    }
    recorder = remember { Recorder(app, onLimit = ::finish) }
    // Im Hintergrund liefert das Mikrofon nur Stille, deshalb das Diktat dann abschließen
    LifecycleStartEffect(Unit) { onStopOrDispose { if (recorder.running) finish() } }

    ExtendedFloatingActionButton(
        onClick = {
            when (state) {
                Dictation.IDLE -> if (runCatching { recorder.start() }.isSuccess) {
                    state = Dictation.RECORDING
                    if (app.settings.local) app.local.warmUp()
                }
                Dictation.RECORDING -> finish()
                Dictation.WORKING -> Unit
            }
        },
        icon = {
            when (state) {
                Dictation.IDLE -> Icon(painterResource(R.drawable.ic_mic), null)
                Dictation.RECORDING -> Icon(painterResource(R.drawable.ic_stop), null)
                Dictation.WORKING -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        },
        text = {
            Text(
                when (state) {
                    Dictation.IDLE -> "Diktieren"
                    Dictation.RECORDING -> "Fertig"
                    Dictation.WORKING -> "Schreibt …"
                },
            )
        },
    )
}

@Composable
fun EntryCard(entry: Entry, onDelete: () -> Unit, onRetry: () -> Unit) {
    var open by rememberSaveable(entry.id) { mutableStateOf(false) }
    Card(
        Modifier.fillMaxWidth().clickable { open = !open },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val kind = if (entry.kind == Kind.MESSAGE) "Sprachnachricht" else "Diktat"
            Text(
                "$kind, ${DateUtils.getRelativeTimeSpanString(entry.time)}",
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ActionIcon(R.drawable.ic_delete, "Löschen", onDelete)
        }
        when {
            entry.error.isNotEmpty() -> Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
                Text(entry.error, color = MaterialTheme.colorScheme.error)
                TextButton(onRetry) { Text("Noch einmal") }
            }
            open -> EntryContent(entry, Modifier.padding(start = 2.dp, end = 4.dp, bottom = 16.dp))
            else -> Text(
                entry.summary.ifEmpty { entry.text },
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
