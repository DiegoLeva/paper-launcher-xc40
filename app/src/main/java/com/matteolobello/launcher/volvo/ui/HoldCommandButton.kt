package com.matteolobello.launcher.volvo.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import com.matteolobello.launcher.R
import kotlin.math.abs

/**
 * Pulsante di comando: parte solo tenendo premuto per [HOLD_MILLIS]. Un anello si riempie,
 * con una vibrazione all'inizio e una alla conferma. Un tocco breve chiama [onShortTap].
 * Con TalkBack il comando parte con l'azione «pressione prolungata» (doppio tocco e tieni premuto).
 */
class HoldCommandButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    private enum class State { IDLE, HOLDING, SENDING, RESULT }

    private val ring: RingView
    private val icon: ImageView
    private val spinner: ProgressBar
    private val label: TextView

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var primaryColor = ContextCompat.getColor(context, R.color.volvo_text_primary)

    private var state = State.IDLE
    private var baseLabel = ""
    private var accessibleName = ""
    private var downX = 0f
    private var downY = 0f
    private var animator: ValueAnimator? = null
    private val resetRunnable = Runnable { reset() }

    /** false: pulsante normale (per esempio «Altro»), il tocco chiama il click listener. */
    var holdToConfirm = true
        set(value) {
            field = value
            isLongClickable = value
        }

    var onConfirmed: (() -> Unit)? = null
    var onShortTap: (() -> Unit)? = null

    init {
        LayoutInflater.from(context).inflate(R.layout.item_volvo_command, this, true)
        ring = findViewById(R.id.command_ring)
        icon = findViewById(R.id.command_icon)
        spinner = findViewById(R.id.command_spinner)
        label = findViewById(R.id.command_label)
        isClickable = true
        isFocusable = true
        isLongClickable = true
        setBackgroundResource(R.drawable.bg_volvo_button)
    }

    /** Colori del widget (schermata di conferma): testo, anello, sfondo e carattere. */
    fun applyPalette(text: Int, accent: Int, track: Int, background: android.graphics.drawable.Drawable?, typeface: android.graphics.Typeface?) {
        primaryColor = text
        ring.setColors(track, accent)
        spinner.indeterminateTintList = ColorStateList.valueOf(accent)
        background?.let { this.background = it }
        typeface?.let { label.typeface = it }
        if (state == State.IDLE) showIdle()
    }

    fun bind(@DrawableRes iconRes: Int, text: String, accessible: String) {
        baseLabel = text
        accessibleName = accessible
        icon.setImageResource(iconRes)
        if (state == State.IDLE) showIdle()
        contentDescription = if (holdToConfirm) "$accessible. Tieni premuto per inviare" else accessible
        if (holdToConfirm) {
            ViewCompat.replaceAccessibilityAction(
                this, AccessibilityActionCompat.ACTION_LONG_CLICK, "Invia: $accessible", null
            )
        }
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        if (!enabled) cancelHold()
        alpha = if (enabled) 1f else 0.38f
    }

    /** Invio in corso: spinner al posto dell'icona. */
    fun showSending() {
        removeCallbacks(resetRunnable)
        cancelHold()
        state = State.SENDING
        icon.visibility = View.INVISIBLE
        spinner.visibility = View.VISIBLE
        label.text = "Invio…"
    }

    /** Esito: testo e colore per 4 secondi, poi torna normale. */
    fun showResult(text: String, color: Int) {
        removeCallbacks(resetRunnable)
        state = State.RESULT
        spinner.visibility = View.GONE
        icon.visibility = View.VISIBLE
        icon.imageTintList = ColorStateList.valueOf(color)
        label.text = text
        label.setTextColor(color)
        postDelayed(resetRunnable, RESULT_MILLIS)
    }

    fun reset() {
        removeCallbacks(resetRunnable)
        state = State.IDLE
        showIdle()
    }

    val isBusy: Boolean get() = state == State.SENDING

    private fun showIdle() {
        spinner.visibility = View.GONE
        icon.visibility = View.VISIBLE
        icon.imageTintList = ColorStateList.valueOf(primaryColor)
        label.text = baseLabel
        label.setTextColor(primaryColor)
        ring.progress = 0f
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!holdToConfirm) return super.onTouchEvent(event)
        if (!isEnabled || state == State.SENDING) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                if (state == State.RESULT) reset()
                startHold()
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop) cancelHold()
            }
            MotionEvent.ACTION_UP -> {
                if (state == State.HOLDING) {
                    cancelHold()
                    performClick()
                }
            }
            MotionEvent.ACTION_CANCEL -> cancelHold()
        }
        return true
    }

    /** Tocco breve (o doppio tocco di TalkBack): solo il suggerimento. */
    override fun performClick(): Boolean {
        val handled = super.performClick()
        if (holdToConfirm) onShortTap?.invoke()
        return handled
    }

    /** Pressione prolungata di TalkBack: invia senza animazione. */
    override fun performLongClick(): Boolean {
        if (!holdToConfirm || !isEnabled || state == State.SENDING) return super.performLongClick()
        Haptics.confirm(context)
        onConfirmed?.invoke()
        return true
    }

    private fun startHold() {
        cancelHold()
        state = State.HOLDING
        isPressed = true
        Haptics.start(context)
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = HOLD_MILLIS
            interpolator = LinearInterpolator()
            addUpdateListener { ring.progress = it.animatedValue as Float }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (cancelled || state != State.HOLDING) return
                    state = State.IDLE
                    isPressed = false
                    ring.progress = 0f
                    Haptics.confirm(context)
                    onConfirmed?.invoke()
                }
            })
            start()
        }
    }

    private fun cancelHold() {
        animator?.cancel()
        animator = null
        isPressed = false
        if (state == State.HOLDING) state = State.IDLE
        ring.progress = 0f
    }

    override fun onDetachedFromWindow() {
        cancelHold()
        removeCallbacks(resetRunnable)
        super.onDetachedFromWindow()
    }

    companion object {
        const val HOLD_MILLIS = 700L
        const val RESULT_MILLIS = 4_000L
    }
}

/** Anello di avanzamento attorno all'icona del comando. */
class RingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val stroke = 3f * resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = stroke
        color = ContextCompat.getColor(context, R.color.volvo_track)
    }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = stroke
        strokeCap = Paint.Cap.ROUND
        color = ContextCompat.getColor(context, R.color.colorAccent)
    }
    private val bounds = RectF()

    fun setColors(trackColor: Int, arcColor: Int) {
        track.color = trackColor
        arc.color = arcColor
        invalidate()
    }

    var progress = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val inset = stroke / 2f
        bounds.set(inset, inset, width - inset, height - inset)
        canvas.drawOval(bounds, track)
        if (progress > 0f) canvas.drawArc(bounds, -90f, 360f * progress, false, arc)
    }
}
