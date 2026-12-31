package io.github.lwnz71.reinschrift

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.lwnz71.reinschrift.dictation.FieldTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FieldTrackerTest {
    private val fields = FieldTracker()

    private fun info(type: Int, app: String = "chat") = EditorInfo().apply {
        packageName = app
        inputType = type
    }

    @Test
    fun istSchonVorDerVerbindungAktiv() {
        fields.onFocus("chat", isText = true)
        assertTrue(fields.active)
        assertNull(fields.field)

        // Ein Fenster ohne Eingabe und das Ende der vorigen App nehmen den Knopf nicht wieder weg
        fields.onConnected(info(InputType.TYPE_NULL))
        fields.onDisconnected()
        assertTrue(fields.active)

        fields.onConnected(info(InputType.TYPE_CLASS_TEXT))
        assertEquals("chat", fields.field?.app)
        assertNull(fields.expected)
        fields.onDisconnected()
        assertFalse(fields.active)
    }

    @Test
    fun gibtNachWarteZeitAuf() {
        fields.onFocus("chat", isText = true)
        fields.giveUp()
        assertFalse(fields.active)
    }

    @Test
    fun verwirftUngeeigneteFelder() {
        fields.onFocus("chat", isText = false)
        assertFalse(fields.active)

        fields.onFocus("chat", isText = true)
        fields.onConnected(info(InputType.TYPE_CLASS_NUMBER))
        assertFalse(fields.active)

        fields.onConnected(info(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        assertFalse(fields.active)
    }

    @Test
    fun wechseltVonEinerAppZurNaechsten() {
        fields.onConnected(info(InputType.TYPE_CLASS_TEXT, "notizen"))
        fields.onFocus("chat", isText = true)
        fields.onDisconnected()
        assertEquals("chat", fields.expected)
    }
}
