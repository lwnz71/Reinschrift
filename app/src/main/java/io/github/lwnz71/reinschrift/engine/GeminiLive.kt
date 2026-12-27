package io.github.lwnz71.reinschrift.engine

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

/**
 * Schreibt über eine Live-Verbindung zu Gemini schon während des Sprechens mit.
 * Bricht sie ab, meldet [finish] null und die Aufnahme wird auf dem üblichen Weg verarbeitet.
 */
class GeminiLive(http: OkHttpClient, key: String, vocabulary: List<String>, url: String = URL) : WebSocketListener() {
    /** Bisher erkannter Text; das Ende kann sich noch ändern. */
    private val _text = MutableStateFlow("")
    val text = _text.asStateFlow()

    /** true, sobald Gemini bereit ist, false nach einem Abbruch davor. */
    private val ready = CompletableDeferred<Boolean>()
    private val waiting = ArrayDeque<String>()

    @Volatile private var failed = false
    @Volatile private var document = ""
    @Volatile private var interim = ""
    @Volatile private var turnDone = false
    @Volatile private var lastNews = 0L

    private val socket = http.newWebSocket(Request.Builder().url(url).header("x-goog-api-key", key).build(), this)

    init {
        socket.send(setup(vocabulary))
    }

    /** Nimmt 16-Bit-Ton entgegen und hält ihn zurück, bis die Verbindung steht. */
    fun send(pcm: ByteArray) {
        val audio = JSONObject().put("data", Base64.getEncoder().encodeToString(pcm)).put("mimeType", "audio/pcm;rate=${Wav.RATE}")
        sendWhenReady(JSONObject().put("realtimeInput", JSONObject().put("audio", audio)).toString())
    }

    @Synchronized
    private fun sendWhenReady(message: String) {
        when {
            failed -> Unit
            ready.isCompleted -> socket.send(message)
            else -> waiting += message
        }
    }

    /** Schließt das Diktat ab; null, wenn kein vollständiger Text angekommen ist. */
    suspend fun finish(): String? {
        // Nach einem Abbruch fehlt das Ende, auch wenn schon Text da ist
        if (failed) return null
        // Ein früheres Schlusssignal gilt nur für den Abschnitt vor der letzten Pause
        turnDone = false
        sendWhenReady("""{"realtimeInput":{"audioStreamEnd":true}}""")
        lastNews = System.currentTimeMillis()
        val complete = withTimeoutOrNull(MAX_WAIT_MS) {
            if (!ready.await()) return@withTimeoutOrNull false
            // Google beschreibt kein eindeutiges Schlusssignal, deshalb zählt auch eine kurze Ruhe
            while (interim.isNotEmpty() || !turnDone && System.currentTimeMillis() - lastNews < QUIET_MS) {
                if (failed) return@withTimeoutOrNull false
                delay(50)
            }
            true
        }
        close()
        return document.trim().takeIf { complete == true && it.isNotEmpty() }
    }

    fun close() {
        failed = true
        socket.close(1000, null)
    }

    override fun onMessage(webSocket: WebSocket, text: String) = receive(text)

    override fun onMessage(webSocket: WebSocket, bytes: ByteString) = receive(bytes.utf8())

    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = fail()

    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
        webSocket.close(1000, null)
        fail()
    }

    private fun fail() {
        failed = true
        ready.complete(false)
    }

    private fun receive(message: String) {
        val json = runCatching { JSONObject(message) }.getOrNull() ?: return
        if (json.has("setupComplete")) release()
        val content = json.optJSONObject("serverContent") ?: return
        content.optJSONObject("interimInputTranscription")?.let {
            interim = it.optString("text").trim()
            if (interim.isNotEmpty()) turnDone = false
        }
        content.optJSONObject("inputTranscription")?.let {
            // Im Modus SMART kommt jedes Mal der ganze bisherige Text, samt nachträglicher Korrekturen
            document = it.optString("text")
            interim = ""
        }
        if (content.optBoolean("turnComplete") || content.optBoolean("generationComplete")) turnDone = true
        lastNews = System.currentTimeMillis()
        _text.value = joined(document, interim)
    }

    @Synchronized
    private fun release() {
        waiting.forEach(socket::send)
        waiting.clear()
        ready.complete(true)
    }

    private companion object {
        const val URL = "https://generativelanguage.googleapis.com/ws/" +
            "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
        const val MAX_WAIT_MS = 6000L
        const val QUIET_MS = 1500L

        fun joined(document: String, interim: String) = when {
            interim.isEmpty() -> document.trim()
            document.isBlank() -> interim
            document.last().isWhitespace() -> document + interim
            else -> "$document $interim"
        }

        fun setup(vocabulary: List<String>): String {
            val transcription = JSONObject().put("mode", "SMART").put("languageCodes", JSONArray().put("de-DE"))
            if (vocabulary.isNotEmpty()) transcription.put("customVocabulary", JSONArray(vocabulary))
            return JSONObject().put(
                "setup",
                JSONObject()
                    .put("model", "models/gemini-transcribe-live-1")
                    .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("TEXT")))
                    .put("inputAudioTranscription", transcription),
            ).toString()
        }
    }
}
