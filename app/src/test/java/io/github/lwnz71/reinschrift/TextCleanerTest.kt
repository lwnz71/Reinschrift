package io.github.lwnz71.reinschrift

import io.github.lwnz71.reinschrift.engine.TextCleaner
import org.junit.Assert.assertEquals
import org.junit.Test

class TextCleanerTest {
    private fun check(raw: String, clean: String) = assertEquals(clean, TextCleaner.clean(raw))

    @Test
    fun entferntFuellwoerter() {
        check("Äh, ich komme morgen.", "Ich komme morgen.")
        check("Ich, äh, komme ähm morgen.", "Ich komme morgen.")
        check("Ich weiß, äh dass das geht.", "Ich weiß, dass das geht.")
        check("Ja äh, aber nicht heute.", "Ja, aber nicht heute.")
        check("Das ist gut, hm.", "Das ist gut.")
        check("Gut. Ähm, dann bis morgen.", "Gut. Dann bis morgen.")
        check("Mhm.", "")
    }

    @Test
    fun entferntStottern() {
        check("Ich ich habe und und und auch Zeit.", "Ich habe und auch Zeit.")
    }

    @Test
    fun laesstRichtigeSaetzeUnveraendert() {
        listOf(
            "Die, die das wissen, sagen nichts.",
            "Das mache ich, ich habe Zeit.",
            "Der Zug nach Öhringen hat 3,5 Stunden Verspätung.",
            "Alles hat ein Ende, nur die Wurst hat zwei.",
            "Hier ist die Spracheingabe: schön, groß und fließend!",
        ).forEach { check(it, it) }
    }

    @Test
    fun setztLeerzeichenNurWennNoetig() {
        assertEquals("Hallo", TextCleaner.joinTo(null, "Hallo"))
        assertEquals("Hallo", TextCleaner.joinTo("", "Hallo"))
        assertEquals("Hallo", TextCleaner.joinTo("\n", "Hallo"))
        assertEquals("Hallo", TextCleaner.joinTo("„", "Hallo"))
        assertEquals(" Hallo", TextCleaner.joinTo(".", "Hallo"))
    }
}
