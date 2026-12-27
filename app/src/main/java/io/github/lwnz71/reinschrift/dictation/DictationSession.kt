package io.github.lwnz71.reinschrift.dictation

import io.github.lwnz71.reinschrift.App
import io.github.lwnz71.reinschrift.data.Entry
import io.github.lwnz71.reinschrift.data.Kind
import io.github.lwnz71.reinschrift.engine.GeminiLive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class DictationState { IDLE, RECORDING, WORKING }

/** Ablauf eines Diktats vom Mikrofon bis zum fertigen Text; gemeinsam für Diktierknopf und App. */
class DictationSession(private val app: App, private val listener: Listener) {
    /** Alle Aufrufe kommen auf dem Hauptthread. */
    interface Listener {
        fun onState(state: DictationState)

        /** Zwischenstand während des Sprechens. */
        fun onText(text: String)

        fun onDone(entry: Entry)
    }

    private val recorder = Recorder(app)
    private var live: GeminiLive? = null
    private var updates: Job? = null

    var state = DictationState.IDLE
        private set(value) {
            field = value
            listener.onState(value)
        }

    val level get() = recorder.level

    /** Wirft einen Fehler, wenn das Mikrofon nicht verfügbar ist. */
    fun start() {
        check(state == DictationState.IDLE)
        val session = if (app.settings.live && !app.settings.local) app.gemini.live() else null
        try {
            recorder.start(onChunk = { session?.send(it) }, onLimit = { app.scope.launch { finish() } })
        } catch (e: Exception) {
            session?.close()
            throw e
        }
        live = session
        state = DictationState.RECORDING
        if (app.settings.local) app.local.warmUp()
        updates = session?.let {
            app.scope.launch {
                it.text.collect { text ->
                    if (text.isNotEmpty()) listener.onText(text)
                    // Schnellere Wechsel würden nur flackern
                    delay(UPDATE_MS)
                }
            }
        }
    }

    fun finish() {
        if (state != DictationState.RECORDING) return
        state = DictationState.WORKING
        app.scope.launch {
            val file = withContext(Dispatchers.IO) { recorder.stop() }
            val text = if (file == null) null else live?.finish()
            endLive()
            if (file != null) {
                listener.onDone(
                    if (text != null) app.transcriber.keep(Kind.DICTATION, text, file)
                    else app.transcriber.process(Kind.DICTATION, listOf(file)),
                )
            }
            state = DictationState.IDLE
        }
    }

    fun cancel() {
        if (state != DictationState.RECORDING) return
        recorder.stop()?.delete()
        endLive()
        state = DictationState.IDLE
    }

    private fun endLive() {
        updates?.cancel()
        live?.close()
        live = null
    }

    private companion object {
        const val UPDATE_MS = 250L
    }
}
