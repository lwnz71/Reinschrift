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
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import io.github.lwnz71.reinschrift.App
import io.github.lwnz71.reinschrift.data.Entry
import io.github.lwnz71.reinschrift.ui.MainActivity
import io.github.lwnz71.reinschrift.ui.copyText
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Blendet in Textfeldern den Diktierknopf ein und schreibt das Ergebnis neben jeder Tastatur ins Feld. */
class DictationService : AccessibilityService(), BubbleView.Listener, DictationSession.Listener {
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

    private val fields = FieldTracker()
    private var connectTimeout: Job? = null

    /** Das Feld, für das diktiert wird; nur dort wird eingefügt. */
    private var target: Field? = null

    /** App, für die schon gesprochen wird, während die Verbindung zu ihrem Feld noch fehlt. */
    private var awaited: String? = null
    private var liveText = LiveText()

    /** Das Diktierte wurde schon abgeschickt; was noch nachkommt, wird nicht mehr gebraucht. */
    private var sent = false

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
            fields.onConnected(attribute)
            if (awaited != null && fields.field?.app == awaited) aimAtField()
            updateBubble()
            stopIfSent()
        }

        override fun onUpdateSelection(
            oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int,
        ) {
            if (newSelEnd == 0) stopIfSent()
        }

        override fun onFinishInput() {
            fields.onDisconnected()
            updateBubble()
        }
    }

    /** Zeigt den Knopf sofort, statt auf den Start der Tastatur zu warten. Der Inhalt des Felds wird nicht gelesen. */
    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_VIEW_FOCUSED) return
        val isText = event.className?.endsWith("EditText") == true && !event.isPassword
        fields.onFocus(event.packageName?.toString(), isText)
        updateBubble()
        connectTimeout?.cancel()
        if (fields.expected == null) return
        connectTimeout = app.scope.launch {
            delay(CONNECT_TIMEOUT_MS)
            fields.giveUp()
            updateBubble()
        }
    }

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
        connectTimeout?.cancel()
        session.cancel()
        hideBubble()
        super.onDestroy()
    }

    // region Knopf

    private fun updateBubble() {
        if (fields.active || session.state != DictationState.IDLE) showBubble() else hideBubble()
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
        editor()?.let(liveText::clear)
        target = null
        awaited = null
    }

    private fun startDictation() {
        if (!app.settings.ready || checkSelfPermission(RECORD_AUDIO) != PERMISSION_GRANTED) {
            toast("Bitte zuerst die Einrichtung in Reinschrift abschließen.")
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        sent = false
        target = null
        awaited = fields.expected
        if (awaited == null) aimAtField()
        try {
            session.start()
        } catch (_: Exception) {
            toast("Das Mikrofon ist gerade nicht verfügbar.")
        }
    }

    /** Beendet eine noch laufende Aufnahme, sobald die Nachricht abgeschickt ist. */
    private fun stopIfSent() {
        if (session.state == DictationState.IDLE || editor()?.let(liveText::isSent) != true) return
        sent = true
        session.cancel()
    }

    /** Legt das gerade verbundene Feld als Ziel des Diktats fest. */
    private fun aimAtField() {
        awaited = null
        target = fields.field
        if (editor()?.let(liveText::resume) != true) liveText = LiveText()
    }

    override fun onState(state: DictationState) {
        bubble?.let { view ->
            view.state = state
            place(view)
            windows.updateViewLayout(view, layout)
        }
        updateBubble()
        if (state == DictationState.IDLE) app.checkForUpdate()
    }

    override fun onText(text: String) {
        write(text)
    }

    override fun onDone(entry: Entry) {
        if (entry.error.isNotEmpty()) {
            toast("${entry.error} Die Aufnahme liegt in Reinschrift.")
        } else if (!sent && !write(entry.text, final = true)) {
            // Lieber in die Zwischenablage als an eine falsche Stelle
            copyText(entry.text)
            val reason = if (target == null) "Das Textfeld war nicht erreichbar." else "Das Textfeld wurde inzwischen geändert."
            toast("$reason Der ganze Text ist in der Zwischenablage.")
        }
        target = null
        awaited = null
    }

    /** Bringt das Textfeld auf den Stand von [text]; false, wenn das nicht mehr gefahrlos geht. */
    private fun write(text: String, final: Boolean = false): Boolean {
        val editor = editor() ?: return false
        val fitting = if (target?.multiLine == true) text else text.replace(LINE_BREAKS, " ")
        return liveText.update(editor, fitting, final)
    }

    /** Zugriff auf das Feld, für das diktiert wird, solange der Cursor noch dort steht. */
    private fun editor(): Editor? =
        inputMethod?.currentInputConnection?.takeIf { target != null && target == fields.field }?.let(::ConnectionEditor)

    private class ConnectionEditor(private val connection: InputMethod.AccessibilityInputConnection) : Editor {
        override fun before(length: Int): String? =
            connection.getSurroundingText(length, 0, 0)?.let { it.text.substring(0, it.selectionStart) }

        override fun isEmpty() = connection.getSurroundingText(1, 1, 0)?.text?.isEmpty() == true

        override fun delete(length: Int) = connection.deleteSurroundingText(length, 0)

        override fun insert(text: String) = connection.commitText(text, 1, null)
    }

    // endregion

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    companion object {
        private val LINE_BREAKS = Regex("\\s*\\n\\s*")

        /** Ob der Diktierknopf in den Android-Einstellungen eingeschaltet ist. */
        @Volatile
        var running = false
            private set

        /** So lange bleibt der Knopf ohne Verbindung zum Textfeld stehen. */
        private const val CONNECT_TIMEOUT_MS = 8000L
    }
}
