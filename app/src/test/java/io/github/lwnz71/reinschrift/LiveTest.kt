package io.github.lwnz71.reinschrift

import io.github.lwnz71.reinschrift.dictation.Editor
import io.github.lwnz71.reinschrift.dictation.LiveText
import io.github.lwnz71.reinschrift.engine.GeminiLive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.encodeUtf8
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTest {
    /** Ein Textfeld mit Cursor am Ende. */
    private class FakeField(var text: String = "") : Editor {
        var deleted = 0
        var secretive = false
        override fun before(length: Int): String? = if (secretive) null else text.takeLast(length)
        override fun isEmpty() = !secretive && text.isEmpty()
        override fun delete(length: Int) {
            deleted += length
            text = text.dropLast(length)
        }
        override fun insert(text: String) {
            this.text += text
        }
    }

    @Test
    fun ersetztNurDasGeaenderteEnde() {
        val field = FakeField("Hallo.")
        val live = LiveText()
        live.update(field, "Wir treffen uns am")
        live.update(field, "Wir treffen uns am Dienst")
        assertEquals(0, field.deleted)
        live.update(field, "Wir treffen uns am Dienstag um 15 Uhr.")
        live.update(field, "Wir treffen uns am Mittwoch.")
        assertEquals("Hallo. Wir treffen uns am Mittwoch.", field.text)
        live.clear(field)
        assertEquals("Hallo.", field.text)
    }

    @Test
    fun entferntAlleEtappenGemeinsam() {
        val field = FakeField("Von Hand.")
        val live = LiveText()
        live.update(field, "Erste Etappe.", final = true)
        assertTrue(live.resume(field))
        live.update(field, "Zweite Etappe.", final = true)
        assertTrue(live.resume(field))
        live.update(field, "Dritte")
        live.update(field, "Dritter Teil")
        assertEquals("Von Hand. Erste Etappe. Zweite Etappe. Dritter Teil", field.text)
        live.clear(field)
        assertEquals("Von Hand.", field.text)
        assertFalse(live.resume(field))
    }

    @Test
    fun setztNachDemAbschickenNichtFort() {
        val field = FakeField()
        val live = LiveText()
        assertFalse(live.isSent(field))
        live.update(field, "Gesendet.", final = true)
        assertFalse(live.isSent(field))
        field.text = ""
        assertTrue(live.isSent(field))
        assertFalse(live.resume(field))
        live.clear(field)
        assertEquals("", field.text)
    }

    @Test
    fun teiltKeinEmoji() {
        val field = FakeField()
        val live = LiveText()
        live.update(field, "Gut 😀")
        live.update(field, "Gut 😁")
        assertEquals("Gut 😁", field.text)
    }

    @Test
    fun ruehrtFremdeAenderungenNichtAn() {
        val field = FakeField()
        val live = LiveText()
        assertTrue(live.update(field, "Erster Satz."))
        field.text = "Von Hand"
        assertFalse(live.update(field, "Erster Satz. Zweiter Satz."))
        assertEquals("Von Hand", field.text)
    }

    @Test
    fun schreibtInVerschlosseneFelderNurDieEndfassung() {
        val field = FakeField().apply { secretive = true }
        val live = LiveText()
        assertFalse(live.update(field, "Halb"))
        assertTrue(live.update(field, "Fertig.", final = true))
        assertEquals("Fertig.", field.text)
    }

    /** Spielt Gemini: bestätigt den Aufbau und antwortet auf jedes Tonstück und auf das Ende. */
    private fun withServer(onAudio: List<String>, onEnd: List<String>, test: suspend (GeminiLive, List<JSONObject>) -> Unit) {
        val received = java.util.concurrent.CopyOnWriteArrayList<JSONObject>()
        val server = MockWebServer()
        server.enqueue(
            MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val message = JSONObject(text).also(received::add)
                    val answers = when {
                        message.has("setup") -> listOf("""{"setupComplete":{}}""")
                        message.getJSONObject("realtimeInput").has("audio") -> onAudio
                        else -> onEnd
                    }
                    // Gemini schickt JSON in Binärnachrichten
                    answers.forEach { if (it == "ENDE") webSocket.close(1011, "Fehler") else webSocket.send(it.encodeUtf8()) }
                }
            }).build(),
        )
        server.start()
        val http = OkHttpClient()
        try {
            runBlocking { withTimeout(15_000) { test(GeminiLive(http, "test", listOf("Straubing"), server.url("/").toString()), received) } }
        } finally {
            server.close()
            http.dispatcher.executorService.shutdown()
        }
    }

    private fun interim(text: String) = """{"serverContent":{"interimInputTranscription":{"text":"$text"}}}"""
    private fun final(text: String) = """{"serverContent":{"inputTranscription":{"text":"$text"}}}"""

    @Test
    fun liefertZwischenstandUndEndfassung() = withServer(
        onAudio = listOf(final("Hallo Jana."), interim("wir sehen")),
        onEnd = listOf(final("Hallo Jana.\\n\\nWir sehen uns."), """{"serverContent":{"turnComplete":true}}"""),
    ) { live, received ->
        live.send(ByteArray(3200))
        assertEquals("Hallo Jana. wir sehen", live.text.first { it.endsWith("sehen") })
        assertEquals("Hallo Jana.\n\nWir sehen uns.", live.finish())

        val setup = received.first().getJSONObject("setup")
        assertEquals("models/gemini-transcribe-live-1", setup.getString("model"))
        assertEquals("SMART", setup.getJSONObject("inputAudioTranscription").getString("mode"))
        assertEquals("Straubing", setup.getJSONObject("inputAudioTranscription").getJSONArray("customVocabulary").getString(0))
    }

    @Test
    fun kommtOhneSchlusssignalAus() = withServer(listOf(final("Fertig.")), emptyList()) { live, _ ->
        live.send(ByteArray(3200))
        live.text.first { it == "Fertig." }
        assertEquals("Fertig.", live.finish())
    }

    @Test
    fun wartetAufDieLetztenWorteNachEinerPause() = withServer(
        onAudio = listOf(final("Erster Satz."), """{"serverContent":{"turnComplete":true}}"""),
        onEnd = listOf(interim("Und noch"), final("Erster Satz. Und noch einer.")),
    ) { live, _ ->
        live.send(ByteArray(3200))
        live.text.first { it.isNotEmpty() }
        delay(200)
        assertEquals("Erster Satz. Und noch einer.", live.finish())
    }

    @Test
    fun meldetAbbruchDamitDieAufnahmeVerarbeitetWird() = withServer(listOf(final("Halb"), "ENDE"), emptyList()) { live, _ ->
        live.send(ByteArray(3200))
        delay(500)
        assertNull(live.finish())
    }
}
