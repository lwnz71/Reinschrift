package io.github.lwnz71.reinschrift.dictation

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import io.github.lwnz71.reinschrift.R
import kotlin.math.hypot

/** Der schwebende Knopf mit seinen drei Zuständen und einem kleinen Abbrechen-Kreuz beim Aufnehmen. */
@SuppressLint("ViewConstructor")
class BubbleView(context: Context, private val listener: Listener) : View(context) {
    interface Listener {
        fun onTap()
        fun onCancel()
        fun onHide()
        fun onDrag(dx: Float, dy: Float)
        fun onDrop()
        fun level(): Float
    }

    private val density = resources.displayMetrics.density
    private val radius = 25 * density
    private val cancelRadius = 16 * density

    /** Nur so groß wie nötig, weil die Fläche Berührungen der App darunter abfängt. */
    val idleWidth = (68 * density).toInt()
    val viewHeight = idleWidth
    val viewWidth get() = if (state == DictationState.RECORDING) idleWidth + (40 * density).toInt() else idleWidth

    private val centerX get() = viewWidth - idleWidth / 2f
    private val centerY = viewHeight / 2f
    private val cancelX = 20 * density

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3 * density
        strokeCap = Paint.Cap.ROUND
        color = WHITE
    }
    private val mic = context.getDrawable(R.drawable.ic_mic)!!
    private val stop = context.getDrawable(R.drawable.ic_stop)!!
    private val close = context.getDrawable(R.drawable.ic_close)!!

    private var smoothLevel = 0f

    var state = DictationState.IDLE
        set(value) {
            field = value
            smoothLevel = 0f
            contentDescription = when (value) {
                DictationState.IDLE -> "Diktieren"
                DictationState.RECORDING -> "Diktat beenden"
                DictationState.WORKING -> "Text wird geschrieben"
            }
            // Sonst könnte das Display mitten im Diktat ausgehen
            keepScreenOn = value == DictationState.RECORDING
            requestLayout()
            invalidate()
        }

    init {
        state = DictationState.IDLE
        isClickable = true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(viewWidth, viewHeight)

    override fun onDraw(canvas: Canvas) {
        when (state) {
            DictationState.IDLE -> {
                circle(canvas, centerX, radius, INK)
                icon(canvas, mic, centerX, 13 * density)
            }
            DictationState.RECORDING -> {
                smoothLevel += (listener.level() - smoothLevel) * 0.3f
                circle(canvas, centerX, radius + 8 * density * smoothLevel.coerceAtMost(1f), RED_SOFT)
                circle(canvas, centerX, radius, RED)
                icon(canvas, stop, centerX, 13 * density)
                circle(canvas, cancelX, cancelRadius, INK)
                icon(canvas, close, cancelX, 9 * density)
                postInvalidateDelayed(FRAME_MS)
            }
            DictationState.WORKING -> {
                circle(canvas, centerX, radius, INK)
                val r = 11 * density
                val angle = (System.currentTimeMillis() % 1000) * 0.36f
                canvas.drawArc(centerX - r, centerY - r, centerX + r, centerY + r, angle, 270f, false, arc)
                postInvalidateDelayed(FRAME_MS)
            }
        }
    }

    private fun circle(canvas: Canvas, x: Float, r: Float, color: Int) {
        fill.color = color
        canvas.drawCircle(x, centerY, r, fill)
    }

    private fun icon(canvas: Canvas, icon: Drawable, x: Float, half: Float) {
        icon.setBounds((x - half).toInt(), (centerY - half).toInt(), (x + half).toInt(), (centerY + half).toInt())
        icon.draw(canvas)
    }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var onCross = false
    private var dragging = false
    private var held = false
    private val hold = Runnable {
        held = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        listener.onHide()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                onCross = state == DictationState.RECORDING && event.x < cancelX + cancelRadius + 6 * density
                downX = event.rawX
                downY = event.rawY
                dragging = false
                held = false
                if (state == DictationState.IDLE) postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (!held && (dragging || hypot(dx, dy) > slop)) {
                    removeCallbacks(hold)
                    dragging = true
                    listener.onDrag(dx, dy)
                    downX = event.rawX
                    downY = event.rawY
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(hold)
                when {
                    held -> Unit
                    dragging -> listener.onDrop()
                    onCross -> listener.onCancel()
                    else -> performClick()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(hold)
                if (dragging) listener.onDrop()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        listener.onTap()
        return true
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(hold)
        super.onDetachedFromWindow()
    }

    private companion object {
        const val FRAME_MS = 33L
        const val WHITE = 0xFFFFFFFF.toInt()
        const val INK = 0xFF1F3A5F.toInt()
        const val RED = 0xFFC0392B.toInt()
        const val RED_SOFT = 0x66C0392B
    }
}
