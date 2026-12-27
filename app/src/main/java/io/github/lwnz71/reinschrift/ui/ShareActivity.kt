package io.github.lwnz71.reinschrift.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.AndroidViewModel
import io.github.lwnz71.reinschrift.App
import io.github.lwnz71.reinschrift.R
import io.github.lwnz71.reinschrift.UserError
import io.github.lwnz71.reinschrift.data.Entry
import io.github.lwnz71.reinschrift.data.Kind
import io.github.lwnz71.reinschrift.userMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Öffnet sich über das Teilen-Menü als Blatt über der sendenden App, z. B. WhatsApp. */
class ShareActivity : ComponentActivity() {
    private val model by viewModels<ShareModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        model.start(sharedUris(intent))
        setContent {
            ReinschriftTheme {
                ShareSheet(
                    state = model.state,
                    onRetry = model::retry,
                    onSetUp = {
                        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        finish()
                    },
                    onClose = ::finish,
                )
            }
        }
    }

    private fun sharedUris(intent: Intent): List<Uri> = when (intent.action) {
        Intent.ACTION_SEND_MULTIPLE ->
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        else -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
    }
}

sealed interface ShareState {
    data object NotReady : ShareState
    data class Working(val local: Boolean) : ShareState
    data class Done(val entry: Entry) : ShareState
}

class ShareModel(application: android.app.Application) : AndroidViewModel(application) {
    private val app = application as App
    private var started = false

    var state by mutableStateOf<ShareState>(ShareState.NotReady)
        private set

    fun start(uris: List<Uri>) {
        if (started || !app.settings.ready) return
        started = true
        work {
            try {
                app.transcriber.process(Kind.MESSAGE, copy(uris))
            } catch (e: Exception) {
                Entry("", 0, Kind.MESSAGE, error = e.userMessage())
            }
        }
    }

    fun retry(entry: Entry) = work { app.transcriber.retry(entry) }

    /** Läuft in der App weiter, falls das Blatt vorher geschlossen wird; das Ergebnis steht dann im Verlauf. */
    private fun work(block: suspend () -> Entry) {
        state = ShareState.Working(app.settings.local)
        app.scope.launch {
            state = ShareState.Done(block())
            app.checkForUpdate()
        }
    }

    /** Der Zugriff auf geteilte Dateien endet mit dem Fenster, deshalb sofort kopieren. */
    private suspend fun copy(uris: List<Uri>): List<File> = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) throw UserError("Es wurde keine Sprachnachricht übergeben.")
        uris.map { uri ->
            val target = File(app.cacheDir, UUID.randomUUID().toString())
            val source = app.contentResolver.openInputStream(uri) ?: throw UserError("Die Datei ist nicht lesbar.")
            source.use { input -> target.outputStream().use(input::copyTo) }
            target
        }
    }
}

@Composable
fun ShareSheet(state: ShareState, onRetry: (Entry) -> Unit, onSetUp: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.85f).dp
    Box(
        Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = onClose),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .clickable(remember { MutableInteractionSource() }, null) { },
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        ) {
            Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Sprachnachricht", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    ActionIcon(R.drawable.ic_close, "Schließen", onClose)
                }
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    when (state) {
                        ShareState.NotReady -> {
                            Text("Bitte zuerst einen Gemini-Schlüssel eintragen oder „Lokal arbeiten“ einschalten.")
                            Button(onSetUp) { Text("Einrichten") }
                        }
                        is ShareState.Working -> {
                            Text(if (state.local) "Wird auf dem Gerät verschriftlicht …" else "Gemini schreibt mit …")
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        is ShareState.Done -> if (state.entry.error.isEmpty()) {
                            EntryContent(state.entry)
                            Button(
                                onClick = {
                                    context.copyText(state.entry.summary.ifEmpty { state.entry.text })
                                    onClose()
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(if (state.entry.summary.isEmpty()) "Text kopieren" else "Kurzfassung kopieren") }
                        } else {
                            Text(state.entry.error, color = MaterialTheme.colorScheme.error)
                            if (state.entry.audio.isNotEmpty()) Button({ onRetry(state.entry) }) { Text("Noch einmal") }
                        }
                    }
                }
            }
        }
    }
}
