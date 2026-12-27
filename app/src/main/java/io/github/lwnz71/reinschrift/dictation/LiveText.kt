package io.github.lwnz71.reinschrift.dictation

import io.github.lwnz71.reinschrift.engine.TextCleaner

/** Die wenigen Eingriffe, die Android in ein fremdes Textfeld erlaubt, immer vom Cursor aus. */
interface Editor {
    /** Text vor dem Cursor oder null, wenn das Feld ihn nicht verrät. */
    fun before(length: Int): String?
    fun delete(length: Int)
    fun insert(text: String)
}

/**
 * Hält den diktierten Text in einem Feld aktuell und ersetzt nur das geänderte Ende.
 * Hat jemand inzwischen getippt, den Cursor bewegt oder abgeschickt, wird nichts mehr angefasst.
 */
class LiveText {
    private var written = ""
    private var lead: String? = null
    private var lost = false

    /**
     * Liefert false, wenn der Text nicht in das Feld geschrieben werden konnte.
     * Felder, die ihren Inhalt nicht verraten, bekommen nur die Endfassung ([final]).
     */
    fun update(editor: Editor, text: String, final: Boolean = false): Boolean {
        if (lost) return false
        val start = lead ?: run {
            val before = editor.before(1)
            if (before == null && !final) return false
            TextCleaner.joinTo(before, "").also { lead = it }
        }
        if (written.isNotEmpty() && editor.before(written.length) != written) {
            lost = true
            return false
        }
        val target = if (text.isEmpty()) "" else start + text
        val same = commonStart(written, target)
        if (same < written.length) editor.delete(written.length - same)
        if (same < target.length) editor.insert(target.substring(same))
        written = target
        return true
    }

    private fun commonStart(a: String, b: String): Int {
        val length = a.commonPrefixWith(b).length
        // Kein Emoji in der Mitte teilen
        return if (length > 0 && a[length - 1].isHighSurrogate()) length - 1 else length
    }
}
