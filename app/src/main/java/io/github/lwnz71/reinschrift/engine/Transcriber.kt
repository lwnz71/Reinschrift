package io.github.lwnz71.reinschrift.engine

import io.github.lwnz71.reinschrift.UserError
import io.github.lwnz71.reinschrift.data.Entry
import io.github.lwnz71.reinschrift.data.History
import io.github.lwnz71.reinschrift.data.Kind
import io.github.lwnz71.reinschrift.data.Settings
import io.github.lwnz71.reinschrift.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Wählt den Weg (Gemini oder lokal), führt den Verlauf und hebt Fehlversuche zum Wiederholen auf. */
class Transcriber(
    private val settings: Settings,
    private val gemini: GeminiEngine,
    private val local: LocalEngine,
    private val history: History,
    filesDir: File,
) {
    private val failedDir = File(filesDir, "failed")

    /** Übernimmt [files] und löscht sie; bei Fehlern bleibt eine Kopie für [retry]. */
    suspend fun process(kind: Kind, files: List<File>): Entry {
        return run(newEntry(kind), files)
    }

    /** Übernimmt einen Text, der schon live entstanden ist, und löscht die Aufnahme. */
    suspend fun keep(kind: Kind, text: String, recording: File): Entry =
        newEntry(kind).copy(text = text).also { store(it, listOf(recording)) }

    suspend fun retry(entry: Entry): Entry = run(entry, entry.audio.map(::File))

    private suspend fun run(entry: Entry, files: List<File>): Entry {
        val result = try {
            // Bei „Lokal arbeiten“ gibt es bewusst keinen Rückfall auf Gemini
            val transcript = if (settings.local) local.transcribe(files) else gemini.transcribe(entry.kind, files)
            if (transcript.text.isEmpty()) throw UserError("Es war nichts zu verstehen.")
            entry.copy(summary = transcript.summary, points = transcript.points, text = transcript.text, error = "", audio = emptyList())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            entry.copy(error = e.userMessage(), audio = preserve(files))
        }
        store(result, files)
        return result
    }

    private fun newEntry(kind: Kind) = Entry(UUID.randomUUID().toString(), System.currentTimeMillis(), kind)

    private suspend fun store(entry: Entry, files: List<File>) = withContext(Dispatchers.IO) {
        if (entry.error.isEmpty()) files.forEach(File::delete)
        // Fehlversuche immer merken, sonst wäre das Gesprochene verloren
        if (settings.keepHistory || entry.error.isNotEmpty()) history.put(entry) else history.remove(entry.id)
    }

    private suspend fun preserve(files: List<File>): List<String> = withContext(Dispatchers.IO) {
        failedDir.mkdirs()
        files.map { file ->
            if (file.parentFile == failedDir) return@map file.path
            val target = File(failedDir, UUID.randomUUID().toString())
            file.copyTo(target)
            file.delete()
            target.path
        }
    }
}
