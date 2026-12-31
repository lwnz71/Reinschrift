package io.github.lwnz71.reinschrift

import android.app.Application
import io.github.lwnz71.reinschrift.data.History
import io.github.lwnz71.reinschrift.data.Settings
import io.github.lwnz71.reinschrift.engine.GeminiEngine
import io.github.lwnz71.reinschrift.engine.LocalEngine
import io.github.lwnz71.reinschrift.engine.LocalModel
import io.github.lwnz71.reinschrift.engine.Transcriber
import io.github.lwnz71.reinschrift.update.UpdateNotification
import io.github.lwnz71.reinschrift.update.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Hält die Bausteine, die sich App, Teilen-Fenster und Diktierknopf teilen. */
class App : Application() {
    /** Läuft weiter, auch wenn das Fenster geschlossen wird. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .build()
    }

    val settings by lazy { Settings(this) }
    val history by lazy { History(filesDir) }
    val localModel by lazy { LocalModel(this) }
    val gemini by lazy { GeminiEngine(http, settings) }
    val local by lazy { LocalEngine(localModel, scope) }
    val transcriber by lazy { Transcriber(settings, gemini, local, history, filesDir) }
    val updater by lazy { Updater(this, http, settings) }

    /**
     * Sucht nach Updates, während die App im Hintergrund etwas erledigt hat, und meldet jede Version einmal.
     * Das Netz ist dann ohnehin aktiv, das kostet kaum Akku.
     */
    fun checkForUpdate() {
        scope.launch {
            if (!updater.checkDaily()) return@launch
            val release = updater.available ?: return@launch
            if (release.version == settings.announcedVersion || !UpdateNotification.allowed(this@App)) return@launch
            UpdateNotification.show(this@App, release)
            settings.announcedVersion = release.version
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Das Entschlüsseln soll später nicht den Diktierknopf aufhalten
        scope.launch(Dispatchers.IO) { settings }
        // Reste abgebrochener Vorgänge entfernen
        val leftovers = cacheDir.listFiles().orEmpty()
        scope.launch(Dispatchers.IO) { leftovers.forEach { it.deleteRecursively() } }
    }
}

/** Fehler mit einer Meldung, die so angezeigt werden kann. */
class UserError(message: String, cause: Throwable? = null) : Exception(message, cause)

fun Throwable.userMessage(): String = when (this) {
    is UserError -> message.orEmpty()
    is java.net.SocketTimeoutException -> "Zeitüberschreitung. Bitte noch einmal versuchen."
    is java.io.IOException -> "Keine Verbindung oder Datei nicht lesbar."
    else -> "Unerwarteter Fehler: ${message ?: javaClass.simpleName}"
}
