package com.hios16.ultimate.ui.drawer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.hios16.ultimate.data.SurfaceStyle
import com.hios16.ultimate.ui.motion.SpringMotion
import com.hios16.ultimate.ui.theme.LauncherTheme
import com.hios16.ultimate.ui.theme.ThemePalette

/**
 * A–Z touch rail with pre-allocated paints: [onDraw] performs zero allocations.
 * Fires a haptic only when the scrubbed letter changes and reports the raw Y
 * position so the host can position a floating letter bubble.
 */
class FastScrollerRail @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    /** Invoked on down/move with the resolved letter and the touch Y inside this rail. */
    var onLetterSelected: ((letter: Char, yPx: Float) -> Unit)? = null

    /** Invoked when a scrub ends (up/cancel). */
    var onScrubEnd: (() -> Unit)? = null

    private val letters: List<Char> = listOf('#') + ('A'..'Z').toList()

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    private val activeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    private val activeBackgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fontMetrics = Paint.FontMetrics()
    private val pillRect = RectF()
    private val letterBuffer = CharArray(1)

    private var textColor: Int = 0
    private var activeTextColor: Int = 0
    private var activeBackgroundColor: Int = 0
    private var activeLetter: Char? = null
    private var scrubbing = false

    init {
        isFocusable = true
        contentDescription = "App fast scroll"
        applyPalette(LauncherTheme.palette(SurfaceStyle.WALLPAPER_GLASS))
    }

    /** Re-skins the rail. Call again whenever the surface palette changes. */
    fun applyPalette(palette: ThemePalette) {
        textColor = palette.textMuted
        activeTextColor = palette.accent
        activeBackgroundColor = palette.accentSoft
        val textSizePx = LauncherTheme.spF(context, 10f)
        textPaint.textSize = textSizePx
        activeTextPaint.textSize = textSizePx
        textPaint.color = textColor
        activeTextPaint.color = activeTextColor
        activeBackgroundPaint.color = activeBackgroundColor
        invalidate()
    }

    /** Highlights [letter] (or clears the highlight with `null`) without firing callbacks. */
    fun setActiveLetter(letter: Char?) {
        if (activeLetter == letter) return
        activeLetter = letter
        invalidate()
    }

    fun getActiveLetter(): Char? = activeLetter

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredWidth = LauncherTheme.dp(context, 36f)
        val desiredHeight = LauncherTheme.dp(context, 320f)
        val resolvedWidth = resolveSize(desiredWidth, widthMeasureSpec)
        val resolvedHeight = resolveSize(desiredHeight, heightMeasureSpec)
        setMeasuredDimension(resolvedWidth, resolvedHeight)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val slotHeight = h / letters.size.toFloat()
        val centerX = w / 2f
        textPaint.getFontMetrics(fontMetrics)
        val baselineOffset = (fontMetrics.ascent + fontMetrics.descent) / 2f
        val pillHalfWidth = w * 0.38f
        val pillHalfHeight = (slotHeight * 0.42f).coerceAtLeast(LauncherTheme.dpF(context, 7f))

        for (index in letters.indices) {
            val letter = letters[index]
            val centerY = slotHeight * (index + 0.5f)
            if (letter == activeLetter) {
                pillRect.set(
                    centerX - pillHalfWidth,
                    centerY - pillHalfHeight,
                    centerX + pillHalfWidth,
                    centerY + pillHalfHeight
                )
                canvas.drawRoundRect(pillRect, pillHalfHeight, pillHalfHeight, activeBackgroundPaint)
            }
            letterBuffer[0] = letter
            canvas.drawText(
                letterBuffer,
                0,
                1,
                centerX,
                centerY - baselineOffset,
                if (letter == activeLetter) activeTextPaint else textPaint
            )
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scrubbing = true
                parent?.requestDisallowInterceptTouchEvent(true)
                resolveAndDispatch(event.y)
                true
            }
            MotionEvent.ACTION_MOVE -> {
                if (scrubbing) resolveAndDispatch(event.y)
                true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasScrubbing = scrubbing
                scrubbing = false
                parent?.requestDisallowInterceptTouchEvent(false)
                if (wasScrubbing) onScrubEnd?.invoke()
                setActiveLetter(null)
                performClick()
                true
            }
            else -> super.onTouchEvent(event)
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun resolveAndDispatch(yPx: Float) {
        val h = height.toFloat()
        if (h <= 0f) return
        val slotHeight = h / letters.size.toFloat()
        if (slotHeight <= 0f) return
        val index = (yPx / slotHeight).toInt().coerceIn(0, letters.lastIndex)
        val letter = letters[index]
        if (letter != activeLetter) {
            activeLetter = letter
            SpringMotion.tickHaptic(this)
            invalidate()
        }
        onLetterSelected?.invoke(letter, yPx)
    }
}
