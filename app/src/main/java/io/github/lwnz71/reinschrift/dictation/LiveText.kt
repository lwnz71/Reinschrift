package io.github.lwnz71.reinschrift.dictation

import io.github.lwnz71.reinschrift.engine.TextCleaner

/** Die wenigen Eingriffe, die Android in ein fremdes Textfeld erlaubt, immer vom Cursor aus. */
interface Editor {
    /** Text vor dem Cursor oder null, wenn das Feld ihn nicht verrät. */
    fun before(length: Int): String?
    fun isEmpty(): Boolean
    fun delete(length: Int)
    fun insert(text: String)
}

/**
 * Hält den diktierten Text in einem Feld aktuell und ersetzt nur das geänderte Ende.
 * Hat jemand inzwischen getippt, den Cursor bewegt oder abgeschickt, wird nichts mehr angefasst.
 * Mehrere Diktate direkt hintereinander gehören zusammen und lassen sich gemeinsam entfernen.
 */
class LiveText {
    private var written = ""

    /** Der Teil von [written] aus früheren Diktaten, der sich nicht mehr ändert. */
    private var kept = ""
    private var lead: String? = null
    private var lost = false

    /** Setzt das vorige Diktat fort; false, wenn dessen Text nicht mehr direkt vor dem Cursor steht. */
    fun resume(editor: Editor): Boolean {
        if (lost || written.isEmpty() || !intact(editor)) return false
        kept = written
        lead = null
        return true
    }

    /** Ob das Feld nach dem Schreiben geleert wurde, also die Nachricht abgeschickt ist. */
    fun isSent(editor: Editor) = written.isNotEmpty() && editor.isEmpty()

    /** Entfernt alles Diktierte, auch aus den fortgesetzten Diktaten. */
    fun clear(editor: Editor) {
        if (!lost && intact(editor)) replace(editor, "")
    }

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
        if (!intact(editor)) {
            lost = true
            return false
        }
        replace(editor, kept + start + text)
        return true
    }

    private fun intact(editor: Editor) = written.isEmpty() || editor.before(written.length) == written

    private fun replace(editor: Editor, target: String) {
        val same = commonStart(written, target)
        if (same < written.length) editor.delete(written.length - same)
        if (same < target.length) editor.insert(target.substring(same))
        written = target
    }

    private fun commonStart(a: String, b: String): Int {
        val length = a.commonPrefixWith(b).length
        // Kein Emoji in der Mitte teilen
        return if (length > 0 && a[length - 1].isHighSurrogate()) length - 1 else length
    }
}
