package io.github.lwnz71.reinschrift.engine

import java.io.File

/** Erkennt das Audioformat am Dateianfang, weil geteilte Dateien oft falsch benannt sind. */
object AudioFormat {
    /** MIME-Typ, den Gemini direkt annimmt, sonst null. */
    fun geminiMime(head: ByteArray): String? {
        fun at(offset: Int, magic: String) =
            head.size >= offset + magic.length && magic.indices.all { head[offset + it] == magic[it].code.toByte() }

        val b0 = head.getOrNull(0)?.toInt()?.and(0xFF)
        val b1 = head.getOrNull(1)?.toInt()?.and(0xFF)
        return when {
            at(0, "OggS") -> "audio/ogg"
            at(0, "RIFF") && at(8, "WAVE") -> "audio/wav"
            at(0, "fLaC") -> "audio/flac"
            at(0, "ID3") -> "audio/mp3"
            at(4, "ftyp") -> "audio/m4a"
            b0 == 0xFF && b1 != null && b1 and 0xF6 == 0xF0 -> "audio/aac"
            b0 == 0xFF && b1 != null && b1 and 0xE0 == 0xE0 -> "audio/mp3"
            else -> null
        }
    }

    fun geminiMime(file: File): String? =
        geminiMime(file.inputStream().use { input -> ByteArray(12).let { it.copyOf(input.read(it).coerceAtLeast(0)) } })
}
