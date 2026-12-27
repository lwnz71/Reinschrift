package io.github.lwnz71.reinschrift.engine

/** Bereinigt lokal erkannten Text nach festen Regeln, ohne den Sinn anzutasten. */
object TextCleaner {
    private val ignoreCase = setOf(RegexOption.IGNORE_CASE)

    /** Füllwort samt umgebender Kommas, z. B. „Ich, äh, komme“. */
    private val filler = Regex("""(?<![\p{L}\d-])(?:[äö]+(?:h+m*|m+)|ehm+|h+m+|mh+m*)(?![\p{L}\d-])""", ignoreCase)
    private val fillerWithCommas = Regex(""",?\s*${filler.pattern}\s*(,?)""", ignoreCase)

    /** Nur Wörter, die ohne Komma nie sinnvoll doppelt stehen („die die“ und „ich, ich“ bleiben). */
    private val stutter = Regex(
        """(?<![\p{L}\d])(ich|du|wir|und|oder|aber|also|dann|weil|dass|wenn|ein|eine)(?:\s+\1)+(?![\p{L}\d])""",
        ignoreCase,
    )
    private val sentenceStart = Regex("""(^|[.!?…]\s+|\n)(\p{Ll})""")

    fun clean(raw: String): String {
        var text = fillerWithCommas.replace(raw) { m ->
            val before = raw.getOrNull(m.range.first - 1)
            val after = raw.getOrNull(m.range.last + 1)
            when {
                before == null || after == null || after in ".!?" -> ""
                // Ein einzelnes Komma gehört zum Satz, ein Paar umschloss nur das Füllwort
                m.value.startsWith(",") != (m.groupValues[1] == ",") && before !in ".!?" -> ", "
                else -> " "
            }
        }
        text = stutter.replace(text) { it.groupValues[1] }
        text = text.replace(Regex("""[ \t]{2,}"""), " ")
            .replace(Regex("""\s+([,.!?;:])"""), "$1")
            .replace(Regex("""([.!?])\s*[.,](?=\s|$)"""), "$1")
            .trim(' ', ',', '\n')
        text = sentenceStart.replace(text) { it.groupValues[1] + it.groupValues[2].uppercase() }
        return if (text.any(Char::isLetterOrDigit)) text else ""
    }

    /** Setzt nur dann ein Leerzeichen vor das Diktat, wenn dort schon Text steht. */
    fun joinTo(before: CharSequence?, text: String): String {
        val last = before?.lastOrNull() ?: return text
        val needsSpace = !last.isWhitespace() && last !in "([{„‚\"'/-"
        return if (needsSpace) " $text" else text
    }
}
