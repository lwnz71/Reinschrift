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
import android.text.InputType
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import io.github.lwnz71.reinschrift.App
import io.github.lwnz71.reinschrift.data.Kind
import io.github.lwnz71.reinschrift.engine.TextCleaner
import io.github.lwnz71.reinschrift.ui.MainActivity
import io.github.lwnz71.reinschrift.ui.copyText
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Blendet in Textfeldern den Diktierknopf ein und schreibt das Ergebnis neben jeder Tastatur ins Feld. */
class DictationService : AccessibilityService(), BubbleView.Listener {
    private data class Field(val app: String?, val id: Int)

    private val app get() = application as App
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private val recorder by lazy { Recorder(this, onLimit = ::finishRecording) }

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

    /** Beendet das Diktat beim Sperren, damit in der Tasche nichts weiterläuft. */
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (recorder.running) finishRecording()
        }
    }

    override fun onServiceConnected() {
        if (!running) registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), RECEIVER_NOT_EXPORTED)
        running = true
    }

    override fun onCreateInputMethod(): InputMethod = object : InputMethod(this) {
        override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
            field = if (isDictatable(attribute.inputType)) {
                Field(attribute.packageName, attribute.fieldId)
            } else {
                null
            }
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
        recorder.cancel()
        hideBubble()
        super.onDestroy()
    }

    // region Knopf

    private fun updateBubble() {
        val busy = bubble?.state.let { it != null && it != BubbleView.State.IDLE }
        if (field != null || busy) showBubble() else hideBubble()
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

    private fun setState(state: BubbleView.State) {
        val view = bubble ?: return
        view.state = state
        place(view)
        windows.updateViewLayout(view, layout)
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

    override fun level() = recorder.level

    override fun onTap() {
        when (bubble?.state) {
            BubbleView.State.IDLE -> startRecording()
            BubbleView.State.RECORDING -> finishRecording()
            else -> Unit
        }
    }

    override fun onCancel() {
        recorder.cancel()
        backToIdle()
    }

    private fun startRecording() {
        if (!app.settings.ready || checkSelfPermission(RECORD_AUDIO) != PERMISSION_GRANTED) {
            toast("Bitte zuerst die Einrichtung in Reinschrift abschließen.")
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        try {
            recorder.start()
        } catch (_: Exception) {
            toast("Das Mikrofon ist gerade nicht verfügbar.")
            return
        }
        target = field
        setState(BubbleView.State.RECORDING)
        if (app.settings.local) app.local.warmUp()
    }

    private fun finishRecording() {
        val file = recorder.stop() ?: return backToIdle()
        setState(BubbleView.State.WORKING)
        app.scope.launch {
            val entry = app.transcriber.process(Kind.DICTATION, listOf(file))
            if (entry.error.isEmpty()) insert(entry.text) else toast("${entry.error} Die Aufnahme liegt in Reinschrift.")
            backToIdle()
            // Das Netz ist gerade ohnehin aktiv, das kostet kaum Akku
            if (app.updater.checkDaily()) toast("Eine neue Version von Reinschrift ist da. Zum Installieren die App öffnen.")
        }
    }

    private fun backToIdle() {
        target = null
        setState(BubbleView.State.IDLE)
        updateBubble()
    }

    private fun insert(text: String) {
        val connection = inputMethod?.currentInputConnection
        if (connection != null && target != null && target == field) {
            val before = connection.getSurroundingText(1, 0, 0)?.let { it.text.subSequence(0, it.selectionStart) }
            connection.commitText(TextCleaner.joinTo(before, text), 1, null)
        } else {
            // Lieber in die Zwischenablage als in ein falsches Feld
            copyText(text)
            toast("Das Textfeld wurde gewechselt. Der Text ist in der Zwischenablage.")
        }
    }

    // endregion

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    companion object {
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
