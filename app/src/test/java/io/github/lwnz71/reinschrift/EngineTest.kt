package io.github.lwnz71.reinschrift

import io.github.lwnz71.reinschrift.data.Entry
import io.github.lwnz71.reinschrift.data.History
import io.github.lwnz71.reinschrift.data.Kind
import io.github.lwnz71.reinschrift.engine.AudioFormat
import io.github.lwnz71.reinschrift.engine.ChunkSplitter
import io.github.lwnz71.reinschrift.engine.GeminiProtocol
import io.github.lwnz71.reinschrift.update.Updater
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.math.sin

class EngineTest {
    @get:Rule val folder = TemporaryFolder()

    private fun answer(text: String, reason: String = "STOP") =
        """{"candidates":[{"finishReason":"$reason","content":{"parts":[{"text":${JSONObject.quote(text)}}]}}]}"""

    @Test
    fun liestGeminiAntwort() {
        val result = GeminiProtocol.parse(answer("""{"kurzfassung":" Treffen um 15 Uhr. ","stichpunkte":"• Treffen","text":"Hallo!"}"""))
        assertEquals("Treffen um 15 Uhr.", result.summary)
        assertEquals("• Treffen", result.points)
        assertEquals("Hallo!", result.text)
    }

    @Test
    fun meldetUnbrauchbareAntworten() {
        assertThrows(UserError::class.java) { GeminiProtocol.parse("{}") }
        assertThrows(UserError::class.java) { GeminiProtocol.parse(answer("abgeschn")) }
        assertThrows(UserError::class.java) { GeminiProtocol.parse(answer("{}", "SAFETY")) }
        val error = GeminiProtocol.error(400, """{"error":{"message":"API key not valid."}}""")
        assertTrue("ungültig" in error.message!!)
    }

    @Test
    fun verlangtKurzfassungNurBeiNachrichten() {
        fun required(kind: Kind) = JSONObject(GeminiProtocol.request(kind, listOf("audio/ogg" to "AA==")))
            .getJSONObject("generationConfig").getJSONObject("responseSchema").getJSONArray("required").toString()
        assertEquals("""["text","stichpunkte","kurzfassung"]""", required(Kind.MESSAGE))
        assertEquals("""["text"]""", required(Kind.DICTATION))
    }

    @Test
    fun erkenntAudioformate() {
        fun mime(text: String) = AudioFormat.geminiMime(text.toByteArray(Charsets.ISO_8859_1))
        assertEquals("audio/ogg", mime("OggS\u0000\u0002"))
        assertEquals("audio/m4a", mime("\u0000\u0000\u0000\u0020ftypM4A "))
        assertEquals("audio/mp3", mime("\u00FF\u00FB\u0090"))
        assertEquals("audio/aac", mime("\u00FF\u00F1\u0050"))
        assertEquals(null, mime("#!AMR\n"))
        assertEquals(null, mime(""))
    }

    @Test
    fun teiltAnStillerStelleOhneVerlust() {
        val rate = 1000
        val input = FloatArray(60 * rate) { if (it in 18_000..18_400) 0f else sin(it * 0.3f) }
        val chunks = mutableListOf<FloatArray>()
        val splitter = ChunkSplitter { samples, sampleRate ->
            assertEquals(rate, sampleRate)
            chunks += samples
        }
        input.toList().chunked(777).forEach { splitter.add(it.toFloatArray(), rate) }
        splitter.finish()

        assertArrayEquals(input, chunks.reduce(FloatArray::plus), 0f)
        assertTrue(chunks.all { it.size <= 25 * rate })
        assertTrue("geteilt bei ${chunks[0].size}", chunks[0].size in 18_000..18_400)
    }

    @Test
    fun verlaufBleibtErhaltenUndRaeumtAufnahmenAuf() {
        val audio = folder.newFile()
        val failed = Entry("1", 5, Kind.DICTATION, error = "Fehler", audio = listOf(audio.path))
        History(folder.root).put(failed)

        val history = History(folder.root)
        assertEquals(listOf(failed), history.entries.value)
        history.put(failed.copy(error = "", text = "Fertig", audio = emptyList()))
        assertEquals("Fertig", history.entries.value.single().text)
        assertFalse(audio.exists())
    }

    @Test
    fun liestVerlaufAusAelterenVersionen() {
        folder.newFile("history.json")
            .writeText("""[{"id":"1","time":5,"kind":"MESSAGE","summary":"Kurz","text":"Lang","error":"","audio":[]}]""")
        assertEquals(Entry("1", 5, Kind.MESSAGE, summary = "Kurz", text = "Lang"), History(folder.root).entries.value.single())
    }

    @Test
    fun vergleichtVersionen() {
        assertTrue(Updater.isNewer("0.10.0", "0.9.9"))
        assertTrue(Updater.isNewer("1.0", "0.9.9"))
        assertFalse(Updater.isNewer("0.1.0", "0.1.0"))
        assertFalse(Updater.isNewer("0.1.0", "0.2.0"))
    }
}
