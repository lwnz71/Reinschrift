package io.github.lwnz71.reinschrift.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** Alle Einstellungen; Änderungen aktualisieren die Oberfläche von selbst. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Alles auf dem Gerät verarbeiten, nichts an Gemini senden. */
    var local by stored("local", false, SharedPreferences::getBoolean) { k, v -> putBoolean(k, v) }

    /** Gründlicheres, aber langsameres Gemini-Modell verwenden. */
    var precise by stored("precise", false, SharedPreferences::getBoolean) { k, v -> putBoolean(k, v) }

    /** Schon beim Sprechen mitschreiben (nur mit Gemini). */
    var live by stored("live", true, SharedPreferences::getBoolean) { k, v -> putBoolean(k, v) }

    /** Namen und Fachbegriffe, getrennt durch Kommas oder Zeilen. */
    var vocabulary by stored("vocabulary", "", { k, d -> getString(k, d).orEmpty() }) { k, v -> putString(k, v) }

    val vocabularyList
        get() = vocabulary.split(',', '\n').map(String::trim).filter(String::isNotEmpty).distinct().take(MAX_WORDS)

    var keepHistory by stored("history", true, SharedPreferences::getBoolean) { k, v -> putBoolean(k, v) }

    /** Lage des Diktierknopfs als Anteil der Bildschirmgröße. */
    var bubbleX by stored("bubbleX", 1f, SharedPreferences::getFloat) { k, v -> putFloat(k, v) }
    var bubbleY by stored("bubbleY", 0.4f, SharedPreferences::getFloat) { k, v -> putFloat(k, v) }

    var geminiKey by stored(
        "geminiKey", "",
        { k, _ -> SecretBox.decrypt(getString(k, "").orEmpty()) },
        { k, v -> putString(k, SecretBox.encrypt(v)) },
    )

    var autoUpdate by stored("autoUpdate", true, SharedPreferences::getBoolean) { k, v -> putBoolean(k, v) }

    /** Version, für die es schon eine Benachrichtigung gab. */
    var announcedVersion by stored("announcedVersion", "", { k, d -> getString(k, d).orEmpty() }) { k, v -> putString(k, v) }

    /** Android soll nur einmal von selbst nach Benachrichtigungen fragen. */
    var askedNotifications by stored("askedNotifications", false, SharedPreferences::getBoolean) { k, v -> putBoolean(k, v) }

    /** Zeitpunkt der letzten Prüfung, bei der die App aktuell war. */
    var upToDateAt by stored("upToDateAt", 0L, SharedPreferences::getLong) { k, v -> putLong(k, v) }

    val ready get() = local || geminiKey.isNotEmpty()

    private fun <T> stored(
        key: String,
        default: T,
        read: SharedPreferences.(String, T) -> T,
        write: SharedPreferences.Editor.(String, T) -> Unit,
    ) = object : ReadWriteProperty<Any?, T> {
        private var state by mutableStateOf(prefs.read(key, default))
        override fun getValue(thisRef: Any?, property: KProperty<*>) = state
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
            state = value
            prefs.edit { write(key, value) }
        }
    }

    private companion object {
        /** Mehr Begriffe verschlechtern laut Google die Erkennung. */
        const val MAX_WORDS = 100
    }
}
