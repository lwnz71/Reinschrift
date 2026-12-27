package io.github.lwnz71.reinschrift

import android.app.Notification
import android.app.NotificationManager
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.lwnz71.reinschrift.data.Entry
import io.github.lwnz71.reinschrift.data.Kind
import io.github.lwnz71.reinschrift.ui.HomeScreen
import io.github.lwnz71.reinschrift.ui.UpdateCard
import io.github.lwnz71.reinschrift.update.Release
import io.github.lwnz71.reinschrift.update.UpdateNotification
import org.junit.Assert.assertEquals
import io.github.lwnz71.reinschrift.ui.ReinschriftTheme
import io.github.lwnz71.reinschrift.ui.SettingsScreen
import io.github.lwnz71.reinschrift.ui.ShareSheet
import io.github.lwnz71.reinschrift.ui.ShareState
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Baut jede Ansicht einmal auf. Mit SCREENSHOTS=Ordner entstehen dabei Bilder. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "de-w411dp-h891dp-420dpi")
class ScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val app get() = rule.activity.application as App
    private val message = Entry(
        "1", System.currentTimeMillis() - 300_000, Kind.MESSAGE,
        summary = "• Treffen am Dienstag um 15 Uhr statt 14 Uhr.\n• Bitte die Unterlagen mitbringen.\n• Offen: Kommt Jana mit?",
        points = "Treffen:\n• Dienstag, 15 Uhr statt 14 Uhr\n• Grund: Der Raum ist vorher belegt\n• Ort bleibt gleich\n\n" +
            "Vorbereitung:\n• Unterlagen mitbringen, vor allem die Liste vom letzten Mal\n• Kopien macht sie selbst\n\n" +
            "Offene Frage:\n• Kommt Jana mit?",
        text = "Hallo, ich wollte dir nur kurz Bescheid geben, dass wir uns am Dienstag erst um 15 Uhr treffen. " +
            "Bring bitte die Unterlagen mit. Weißt du, ob Jana auch kommt?",
    )

    /** Tests sollen nicht ins Netz gehen. */
    @Before
    fun ohneNetz() {
        app.settings.autoUpdate = false
    }

    private fun show(name: String, content: @Composable () -> Unit) {
        rule.setContent { ReinschriftTheme(content) }
        rule.waitForIdle()
        capture(name)
    }

    private fun capture(name: String) {
        val dir = System.getenv("SCREENSHOTS") ?: return
        val image = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun startseite() {
        app.history.put(Entry("2", System.currentTimeMillis(), Kind.DICTATION, text = "Die Spracheingabe schreibt Substantive groß."))
        app.history.put(message)
        app.history.put(Entry("3", System.currentTimeMillis(), Kind.DICTATION, error = "Keine Verbindung.", audio = listOf("x")))
        show("start") { HomeScreen(app) { } }
        rule.onNodeWithText("• Treffen am Dienstag", substring = true).performClick()
        rule.onNodeWithText("Alles in Stichpunkten").assertExists()
        rule.onNodeWithText("Ganzer Text").assertDoesNotExist()
        rule.onNodeWithText("Ganzen Text anzeigen").performScrollTo().performClick()
        rule.onNodeWithText("Ganzer Text").assertExists()
        capture("start-offen")
    }

    @Test
    fun updateHinweisZeigtFehler() {
        show("update") { UpdateCard(Release("9.9.9", "")) { _, _ -> throw UserError("Download fehlgeschlagen.") } }
        rule.onNodeWithText("Version 9.9.9 installieren").performClick()
        rule.onNodeWithText("Download fehlgeschlagen.").assertExists()
    }

    @Test
    fun benachrichtigungNenntDieVersion() {
        UpdateNotification.show(app, Release("9.9.9", ""))
        val shown = app.getSystemService(NotificationManager::class.java).activeNotifications.single().notification
        assertEquals("Reinschrift 9.9.9 ist da", shown.extras.getString(Notification.EXTRA_TITLE))
    }

    @Test
    fun einstellungen() {
        show("einstellungen") { SettingsScreen(app) { } }
        rule.onNodeWithText("Lokal arbeiten").performClick()
        rule.onNodeWithText("Sprachmodell laden").assertExists()
        rule.onNodeWithText("Gemini").assertDoesNotExist()
        capture("einstellungen-lokal")
    }

    @Test
    fun geteilteNachricht() = show("teilen") { ShareSheet(ShareState.Done(message), {}, {}, {}) }

    @Test
    @Config(qualifiers = "+night")
    fun geteilteNachrichtDunkel() = show("teilen-dunkel") { ShareSheet(ShareState.Done(message), {}, {}, {}) }
}
