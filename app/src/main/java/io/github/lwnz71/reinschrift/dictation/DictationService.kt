package io.github.lwnz71.reinschrift.dictation

import android.Manifest.permission.RECORD_AUDIO
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import io.github.lwnz71.reinschrift.App
import io.github.lwnz71.reinschrift.data.Entry
import io.github.lwnz71.reinschrift.ui.MainActivity
import io.github.lwnz71.reinschrift.ui.copyText
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Blendet in Textfeldern den Diktierknopf ein und schreibt das Ergebnis neben jeder Tastatur ins Feld. */
class DictationService : AccessibilityService(), BubbleView.Listener, DictationSession.Listener {
    private data class Field(val app: String?, val id: Int, val multiLine: Boolean, val web: Boolean) {
        constructor(info: EditorInfo) : this(
            info.packageName,
            info.fieldId,
            multiLine = info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0,
            web = info.inputType and InputType.TYPE_MASK_VARIATION in WEB_VARIATIONS,
        )
    }

    private val app get() = application as App
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private val session by lazy { DictationSession(app, this) }

    private var bubble: BubbleView? = null
    private val layout = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.START }

    /** Das Textfeld, in dem der Cursor gerade steht. */
    private var field: Field? = null

    /** Das Feld, für das diktiert wird; nur dort wird eingefügt. */
    private var target: Field? = null
    private var liveText = LiveText()

    /** Beendet das Diktat beim Sperren, damit in der Tasche nichts weiterläuft. */
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            session.finish()
        }
    }

    override fun onServiceConnected() {
        if (!running) registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), RECEIVER_NOT_EXPORTED)
        running = true
    }

    override fun onCreateInputMethod(): InputMethod = object : InputMethod(this) {
        override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
            field = if (isDictatable(attribute.inputType)) Field(attribute) else null
            updateBubble()
        }

        override fun onFinishInput() {
            field = null
            updateBubble()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        bubble?.let {
            place(it)
            windows.updateViewLayout(it, layout)
        }
    }

    override fun onDestroy() {
        if (running) unregisterReceiver(screenOff)
        running = false
        session.cancel()
        hideBubble()
        super.onDestroy()
    }

    // region Knopf

    private fun updateBubble() {
        if (field != null || session.state != DictationState.IDLE) showBubble() else hideBubble()
    }

    private fun showBubble() {
        if (bubble != null) return
        val view = BubbleView(this, this)
        place(view)
        windows.addView(view, layout)
        bubble = view
    }

    private fun hideBubble() {
        bubble?.let(windows::removeView)
        bubble = null
    }

    private fun place(view: BubbleView) {
        val screen = windows.currentWindowMetrics.bounds
        val idleX = ((screen.width() - view.idleWidth) * app.settings.bubbleX).roundToInt()
        // Beim Aufnehmen wächst der Knopf nach links um das Abbrechen-Kreuz
        layout.x = (idleX - (view.viewWidth - view.idleWidth)).coerceAtLeast(0)
        layout.y = ((screen.height() - view.viewHeight) * app.settings.bubbleY).roundToInt()
    }

    override fun onDrag(dx: Float, dy: Float) {
        val view = bubble ?: return
        val screen = windows.currentWindowMetrics.bounds
        layout.x = (layout.x + dx.roundToInt()).coerceIn(0, screen.width() - view.viewWidth)
        layout.y = (layout.y + dy.roundToInt()).coerceIn(0, screen.height() - view.viewHeight)
        windows.updateViewLayout(view, layout)
    }

    override fun onDrop() {
        val view = bubble ?: return
        val screen = windows.currentWindowMetrics.bounds
        val idleX = layout.x + view.viewWidth - view.idleWidth
        app.settings.bubbleX = idleX.toFloat() / (screen.width() - view.idleWidth)
        app.settings.bubbleY = layout.y.toFloat() / (screen.height() - view.viewHeight)
    }

    override fun onHide() {
        toast("Der Knopf kommt im nächsten Textfeld wieder.")
        hideBubble()
    }

    // endregion

    // region Diktat

    override fun level() = session.level

    override fun onTap() = when (session.state) {
        DictationState.IDLE -> startDictation()
        DictationState.RECORDING -> session.finish()
        DictationState.WORKING -> Unit
    }

    override fun onCancel() {
        session.cancel()
        write("")
        target = null
    }

    private fun startDictation() {
        if (!app.settings.ready || checkSelfPermission(RECORD_AUDIO) != PERMISSION_GRANTED) {
            toast("Bitte zuerst die Einrichtung in Reinschrift abschließen.")
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        target = field
        liveText = LiveText()
        try {
            session.start()
        } catch (_: Exception) {
            toast("Das Mikrofon ist gerade nicht verfügbar.")
            return
        }
        openKeyboard()
    }

    override fun onState(state: DictationState) {
        bubble?.let { view ->
            view.state = state
            place(view)
            windows.updateViewLayout(view, layout)
        }
        updateBubble()
    }

    override fun onText(text: String) {
        write(text)
    }

    override fun onDone(entry: Entry) {
        if (entry.error.isNotEmpty()) {
            toast("${entry.error} Die Aufnahme liegt in Reinschrift.")
        } else if (!write(entry.text, final = true)) {
            // Lieber in die Zwischenablage als an eine falsche Stelle
            copyText(entry.text)
            toast("Das Textfeld wurde inzwischen geändert. Der ganze Text ist in der Zwischenablage.")
        }
        target = null
        app.scope.launch {
            // Das Netz ist gerade ohnehin aktiv, das kostet kaum Akku
            if (app.updater.checkDaily()) toast("Eine neue Version von Reinschrift ist da. Zum Installieren die App öffnen.")
        }
    }

    /** Bringt das Textfeld auf den Stand von [text]; false, wenn das nicht mehr gefahrlos geht. */
    private fun write(text: String, final: Boolean = false): Boolean {
        val connection = inputMethod?.currentInputConnection ?: return false
        val place = target?.takeIf { it == field } ?: return false
        val fitting = if (place.multiLine) text else text.replace(LINE_BREAKS, " ")
        return liveText.update(ConnectionEditor(connection), fitting, final)
    }

    /**
     * Öffnet die Tastatur, falls das Feld nur den Cursor hat (z. B. nach dem Öffnen eines Chats).
     * Webseiten verstünden die Taste als Eingabe, dort unterbleibt es.
     */
    private fun openKeyboard() {
        val connection = inputMethod?.currentInputConnection ?: return
        if (target?.web != false) return
        val now = SystemClock.uptimeMillis()
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            connection.sendKeyEvent(
                KeyEvent(
                    now, now, action, KeyEvent.KEYCODE_DPAD_CENTER, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                    KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE,
                ),
            )
        }
    }

    private class ConnectionEditor(private val connection: InputMethod.AccessibilityInputConnection) : Editor {
        override fun before(length: Int): String? =
            connection.getSurroundingText(length, 0, 0)?.let { it.text.substring(0, it.selectionStart) }

        override fun delete(length: Int) = connection.deleteSurroundingText(length, 0)

        override fun insert(text: String) = connection.commitText(text, 1, null)
    }

    // endregion

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    companion object {
        private val LINE_BREAKS = Regex("\\s*\\n\\s*")
        private val WEB_VARIATIONS = setOf(
            InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
        )

        /** Ob der Diktierknopf in den Android-Einstellungen eingeschaltet ist. */
        @Volatile
        var running = false
            private set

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
