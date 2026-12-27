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
        val entry = Entry(UUID.randomUUID().toString(), System.currentTimeMillis(), kind)
        return run(entry, files)
    }

    suspend fun retry(entry: Entry): Entry = run(entry, entry.audio.map(::File))

    private suspend fun run(entry: Entry, files: List<File>): Entry {
        val result = try {
            // Bei „Lokal arbeiten“ gibt es bewusst keinen Rückfall auf Gemini
            val transcript = if (settings.local) local.transcribe(files) else gemini.transcribe(entry.kind, files)
            if (transcript.text.isEmpty()) throw UserError("Es war nichts zu verstehen.")
            entry.copy(summary = transcript.summary, text = transcript.text, error = "", audio = emptyList())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            entry.copy(error = e.userMessage(), audio = keep(files))
        }
        withContext(Dispatchers.IO) {
            if (result.error.isEmpty()) files.forEach(File::delete)
            // Fehlversuche immer merken, sonst wäre das Gesprochene verloren
            if (settings.keepHistory || result.error.isNotEmpty()) history.put(result) else history.remove(result.id)
        }
        return result
    }

    private suspend fun keep(files: List<File>): List<String> = withContext(Dispatchers.IO) {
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
