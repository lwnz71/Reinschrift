package io.github.lwnz71.reinschrift.dictation

import android.text.InputType
import android.view.inputmethod.EditorInfo

/** Ein Textfeld, in das diktiert werden kann. */
data class Field(val app: String?, val id: Int, val multiLine: Boolean) {
    constructor(info: EditorInfo) : this(
        info.packageName,
        info.fieldId,
        multiLine = info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0,
    )
}

/**
 * Weiß, ob gerade ein Textfeld aktiv ist. Dafür gibt es zwei Quellen: Der Fokus kommt sofort, die Verbindung
 * zum Schreiben erst, wenn Android die Tastatur gestartet hat, was einige Sekunden dauern kann.
 */
class FieldTracker {
    /** Das verbundene Feld, in das geschrieben werden kann. */
    var field: Field? = null
        private set

    /** App, deren Feld den Fokus hat, aber noch nicht verbunden ist. */
    var expected: String? = null
        private set

    val active get() = field != null || expected != null

    /** Ein Element hat den Fokus bekommen; [isText] nur bei Textfeldern ohne Passwort. */
    fun onFocus(app: String?, isText: Boolean) {
        expected = app.takeIf { isText && field?.app != app }
    }

    fun onConnected(info: EditorInfo) {
        field = if (isDictatable(info.inputType)) Field(info) else null
        // Ohne Eingabetyp meldet Android nur ein Fenster; das erwartete Feld kann noch folgen
        if (info.inputType != InputType.TYPE_NULL) expected = null
    }

    fun onDisconnected() {
        field = null
    }

    /** Das erwartete Feld hat sich zu lange nicht verbunden. */
    fun giveUp() {
        expected = null
    }

    companion object {
        /** Freitext ja, Zahlenfelder und Passwörter nein. */
        fun isDictatable(inputType: Int): Boolean {
            if (inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
            return when (inputType and InputType.TYPE_MASK_VARIATION) {
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                -> false
                else -> true
            }
        }
    }
}
