package com.hios16.ultimate.ui.widgets

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.hios16.ultimate.ui.motion.SpringMotion
import com.hios16.ultimate.ui.theme.LauncherTheme

/**
 * Crisp Hairline circular progress ring.
 *
 * Performance contract: every [Paint] / [RectF] used by [onDraw] is a
 * pre-allocated field. [onDraw] performs only arithmetic on locals and
 * `drawArc` calls — zero object allocations per frame.
 */
class TelemetryRingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#24FFFFFF")
    }

    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.WHITE
    }

    /** Reused for every frame; sized in [onSizeChanged] / [onDraw]. */
    private val arcRect = RectF()

    private var currentProgress: Float = 0f
    private var animator: ValueAnimator? = null

    init {
        val strokePx = LauncherTheme.dpF(context, 5f)
        trackPaint.strokeWidth = strokePx
        activePaint.strokeWidth = strokePx
        // Sensible square default — hosts normally override via LayoutParams.
        setMinimumWidth(LauncherTheme.dp(context, 56f))
        setMinimumHeight(LauncherTheme.dp(context, 56f))
        contentDescription = "0%"
    }

    /** Current displayed fraction, 0f..1f. */
    fun getProgress(): Float = currentProgress

    /**
     * Sets the ring fraction (clamped 0f..1f). When [animate] is true and
     * reduced motion is off, transitions smoothly over ~550ms.
     */
    fun setProgress(fraction: Float, animate: Boolean = true) {
        val target = fraction.coerceIn(0f, 1f)
        contentDescription = "${(target * 100f).toInt()}%"

        animator?.cancel()
        animator = null

        if (!animate || SpringMotion.isReducedMotion(context) || target == currentProgress) {
            currentProgress = target
            invalidate()
            return
        }

        val from = currentProgress
        val newAnimator = ValueAnimator.ofFloat(from, target)
        newAnimator.duration = 550L
        newAnimator.interpolator = DecelerateInterpolator()
        newAnimator.addUpdateListener { animation ->
            currentProgress = (animation.animatedValue as Float).coerceIn(0f, 1f)
            invalidate()
        }
        animator = newAnimator
        newAnimator.start()
    }

    fun setColors(trackColor: Int, activeColor: Int) {
        trackPaint.color = trackColor
        activePaint.color = activeColor
        invalidate()
    }

    fun setStrokeWidthPx(px: Float) {
        val width = px.coerceAtLeast(1f)
        trackPaint.strokeWidth = width
        activePaint.strokeWidth = width
        updateArcRect(this.width, this.height)
        invalidate()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateArcRect(w, h)
    }

    private fun updateArcRect(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val inset = activePaint.strokeWidth / 2f
        val size = minOf(w, h).toFloat()
        val left = (w - size) / 2f + inset
        val top = (h - size) / 2f + inset
        val right = left + (size - inset * 2f)
        val bottom = top + (size - inset * 2f)
        arcRect.set(left, top, right, bottom)
    }

    override fun onDraw(canvas: Canvas) {
        // Zero allocations below this line: floats only, pre-allocated paints/rect.
        if (arcRect.width() <= 0f || arcRect.height() <= 0f) return
        canvas.drawArc(arcRect, -90f, 360f, false, trackPaint)
        val sweep = currentProgress * 360f
        if (sweep > 0f) {
            canvas.drawArc(arcRect, -90f, sweep, false, activePaint)
        }
    }
}
