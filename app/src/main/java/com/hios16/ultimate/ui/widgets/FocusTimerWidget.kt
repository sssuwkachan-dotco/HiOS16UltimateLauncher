package com.hios16.ultimate.ui.widgets

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.hios16.ultimate.R
import com.hios16.ultimate.ui.motion.SpringMotion
import com.hios16.ultimate.ui.theme.LauncherTheme
import com.hios16.ultimate.ui.theme.ThemePalette
import java.util.Locale

/**
 * Minimalist Hairline Focus / Pomodoro widget.
 *
 * The [Handler] ticks ONLY while [isRunning] is true — zero CPU work
 * and zero wakeups while paused or idle. Cleanly stopped via [stop]
 * and [onDetachedFromWindow].
 */
class FocusTimerWidget @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    private var palette: ThemePalette? = null

    /** Total selected duration in milliseconds. */
    var totalDurationMs: Long = 25L * 60L * 1000L
        private set

    /** Remaining time in milliseconds (exact while paused/idle). */
    var remainingMs: Long = totalDurationMs
        private set

    /** True only between play and pause/finish — the handler runs solely then. */
    var isRunning: Boolean = false
        private set

    private var endTimeMs: Long = 0L

    /** True only after a natural finish, until the next start/reset/preset. */
    private var wasFinished: Boolean = false

    private val handler = Handler(Looper.getMainLooper())

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!isRunning) return
            val remaining = endTimeMs - SystemClock.elapsedRealtime()
            if (remaining <= 0L) {
                remainingMs = 0L
                finishTimer()
                return
            }
            remainingMs = remaining
            updateTimerUI()
            handler.postDelayed(this, TICK_MS)
        }
    }

    // ---- Views ---------------------------------------------------------------
    private val ringView = TelemetryRingView(context)
    private val countdownTextView = TextView(context)
    private val statusTextView = TextView(context)
    private val presetButtons = mutableListOf<Pair<TextView, Long>>()
    private val playPauseButton = LinearLayout(context)
    private val playPauseIcon = ImageView(context)
    private val resetButton = LinearLayout(context)
    private val resetIcon = ImageView(context)

    init {
        orientation = LinearLayout.HORIZONTAL
        val pad = dp(16f)
        setPadding(pad, dp(14f), pad, dp(14f))
        gravity = Gravity.CENTER_VERTICAL

        // Ring with the countdown centered inside it.
        val ringSize = dp(84f)
        ringView.layoutParams = FrameLayout.LayoutParams(ringSize, ringSize)
        ringView.setStrokeWidthPx(LauncherTheme.dpF(context, 5f))
        countdownTextView.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            if (Build.VERSION.SDK_INT >= 21) fontFeatureSettings = "tnum"
        }
        val ringFrame = FrameLayout(context).apply {
            layoutParams = LayoutParams(ringSize, ringSize)
            addView(ringView)
            addView(countdownTextView, FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER
            ))
        }
        addView(ringFrame)

        // Right column: status, presets, transport buttons.
        val rightColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
        }

        statusTextView.apply {
            text = "Focus"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            if (Build.VERSION.SDK_INT >= 26) letterSpacing = 0.12f
            setTextColor(Color.parseColor("#A9B4C7"))
        }
        rightColumn.addView(statusTextView)

        val presetsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val presetDefs = listOf(
            "15m" to 15L * 60L * 1000L,
            "25m" to 25L * 60L * 1000L,
            "45m" to 45L * 60L * 1000L
        )
        presetDefs.forEachIndexed { index, (label, durationMs) ->
            val pill = TextView(context).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                minimumHeight = dp(44f)
                setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
                if (Build.VERSION.SDK_INT >= 21) fontFeatureSettings = "tnum"
                setOnClickListener {
                    SpringMotion.tickHaptic(this@FocusTimerWidget)
                    selectPreset(durationMs)
                }
                contentDescription = "Focus preset $label"
            }
            SpringMotion.attachPressSpring(pill)
            presetButtons += pill to durationMs
            presetsRow.addView(pill, LayoutParams(
                LayoutParams.WRAP_CONTENT, dp(44f)
            ).apply { if (index > 0) leftMargin = dp(8f) })
        }
        rightColumn.addView(presetsRow, LayoutParams(
            LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8f) })

        val transportRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        playPauseIcon.layoutParams = LayoutParams(dp(20f), dp(20f))
        playPauseButton.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            minimumWidth = dp(52f)
            minimumHeight = dp(48f)
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
            addView(playPauseIcon)
            setOnClickListener {
                SpringMotion.tickHaptic(this@FocusTimerWidget)
                togglePlayPause()
            }
            contentDescription = "Start focus timer."
        }
        SpringMotion.attachPressSpring(playPauseButton)
        transportRow.addView(playPauseButton, LayoutParams(
            LayoutParams.WRAP_CONTENT, dp(48f)
        ))

        resetIcon.layoutParams = LayoutParams(dp(19f), dp(19f))
        resetButton.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            minimumWidth = dp(48f)
            minimumHeight = dp(48f)
            setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
            addView(resetIcon)
            setOnClickListener {
                SpringMotion.tickHaptic(this@FocusTimerWidget)
                reset()
            }
            contentDescription = "Reset focus timer."
        }
        SpringMotion.attachPressSpring(resetButton)
        transportRow.addView(resetButton, LayoutParams(
            dp(48f), dp(48f)
        ).apply { leftMargin = dp(10f) })

        rightColumn.addView(transportRow, LayoutParams(
            LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10f) })

        addView(rightColumn, LayoutParams(
            0, LayoutParams.WRAP_CONTENT, 1f
        ).apply { leftMargin = dp(16f) })

        updateTimerUI()
    }

    // ---- Palette ---------------------------------------------------------------

    fun applyPalette(palette: ThemePalette) {
        this.palette = palette
        background = LauncherTheme.glassCard(context, palette, radiusDp = 24f)
        statusTextView.setTextColor(palette.textSecondary)
        countdownTextView.setTextColor(palette.textPrimary)
        ringView.setColors(palette.hairlineStrokeStrong, palette.accent)
        updatePresetStyles()
        updateTransportStyles()
    }

    private fun updatePresetStyles() {
        val p = palette ?: return
        for ((pill, durationMs) in presetButtons) {
            val selected = durationMs == totalDurationMs
            pill.background = LauncherTheme.pillSurface(
                context, p,
                fillColor = if (selected) p.accentSoft else p.glassSurfaceElevated,
                strokeColor = if (selected) p.accent else p.hairlineStroke
            )
            pill.setTextColor(if (selected) p.textPrimary else p.textSecondary)
        }
    }

    private fun updateTransportStyles() {
        val p = palette ?: return
        playPauseButton.background = LauncherTheme.pillSurface(
            context, p,
            fillColor = p.accentSoft,
            strokeColor = p.accent
        )
        val playRes = if (isRunning) R.drawable.ic_hl_pause_solid else R.drawable.ic_hl_play_solid
        playPauseIcon.setImageDrawable(
            LauncherTheme.tintedIcon(context, playRes, p.accent)
        )
        playPauseButton.contentDescription =
            if (isRunning) "Pause focus timer." else "Start focus timer."

        resetButton.background = LauncherTheme.pillSurface(
            context, p,
            fillColor = p.glassSurfaceElevated,
            strokeColor = p.hairlineStroke
        )
        resetIcon.setImageDrawable(
            LauncherTheme.tintedIcon(context, R.drawable.ic_hl_refresh, p.textSecondary)
        )
    }

    // ---- Timer control -----------------------------------------------------------

    private fun selectPreset(durationMs: Long) {
        stopInternal()
        wasFinished = false
        totalDurationMs = durationMs
        remainingMs = durationMs
        updatePresetStyles()
        updateTransportStyles()
        updateTimerUI()
    }

    private fun togglePlayPause() {
        if (isRunning) {
            pause()
        } else {
            start()
        }
    }

    private fun start() {
        if (remainingMs <= 0L) {
            remainingMs = totalDurationMs
        }
        wasFinished = false
        endTimeMs = SystemClock.elapsedRealtime() + remainingMs
        isRunning = true
        handler.removeCallbacks(tickRunnable)
        handler.post(tickRunnable)
        updateTransportStyles()
        updateTimerUI()
    }

    private fun pause() {
        if (isRunning) {
            remainingMs = (endTimeMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        }
        isRunning = false
        handler.removeCallbacks(tickRunnable)
        updateTransportStyles()
        updateTimerUI()
    }

    /** Pauses the timer and cancels all handler work. Safe to call anytime. */
    fun stop() {
        pause()
    }

    /** Stops the timer and restores the full selected duration. */
    fun reset() {
        stopInternal()
        wasFinished = false
        remainingMs = totalDurationMs
        updateTransportStyles()
        updateTimerUI()
    }

    private fun stopInternal() {
        isRunning = false
        handler.removeCallbacks(tickRunnable)
    }

    private fun finishTimer() {
        wasFinished = true
        isRunning = false
        handler.removeCallbacks(tickRunnable)
        SpringMotion.tickHaptic(this)
        updateTransportStyles()
        updateTimerUI()
    }

    override fun onDetachedFromWindow() {
        // Pause (not reset) so state survives while the view is off-screen,
        // but guarantee zero handler wakeups while detached.
        if (isRunning) {
            remainingMs = (endTimeMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        }
        isRunning = false
        handler.removeCallbacks(tickRunnable)
        super.onDetachedFromWindow()
    }

    // ---- Rendering -------------------------------------------------------------------

    private fun updateTimerUI() {
        val fraction = if (totalDurationMs > 0L) {
            (remainingMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        // Per-tick updates must not restart a 550ms animator every 250ms.
        ringView.setProgress(fraction, animate = false)

        val safeRemaining = remainingMs.coerceAtLeast(0L)
        countdownTextView.text = formatCountdown(safeRemaining)
        countdownTextView.contentDescription =
            "Focus timer ${countdownTextView.text}."

        statusTextView.text = when {
            wasFinished && safeRemaining == 0L -> "Done"
            isRunning -> "Focusing"
            remainingMs < totalDurationMs -> "Paused"
            else -> "Focus"
        }
    }

    private fun formatCountdown(ms: Long): String {
        val totalSeconds = (ms + 999L) / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.getDefault(), "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
        }
    }

    private fun dp(value: Float): Int = LauncherTheme.dp(context, value)

    private companion object {
        const val TICK_MS = 250L
    }
}
