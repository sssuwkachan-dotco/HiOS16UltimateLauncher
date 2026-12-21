package com.hios16.ultimate.ui.widgets

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import com.hios16.ultimate.data.LauncherConfig
import com.hios16.ultimate.ui.motion.SpringMotion
import com.hios16.ultimate.ui.theme.LauncherTheme
import com.hios16.ultimate.ui.theme.ThemePalette

/**
 * Vertical deck hosting the built-in HiOS widgets plus any pinned real
 * Android [android.appwidget.AppWidgetHostView]s, each wrapped in a
 * crisp Hairline glass frame with long-press-to-remove.
 *
 * The host Activity calls [bindConfig] whenever config/palette changes,
 * [startListening] from `onStart` and [stopListening] from `onStop`.
 * Attach/detach also drives listening so nothing leaks if the Activity
 * forgets. [getAnimatableCards] feeds the staggered entrance choreography.
 */
class WidgetDeckView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    val clockWidget: ClockHeroWidget = ClockHeroWidget(context)
    val telemetryWidget: TelemetryWidget = TelemetryWidget(context)
    val quickControlsWidget: QuickControlsWidget = QuickControlsWidget(context)
    val focusTimerWidget: FocusTimerWidget = FocusTimerWidget(context)

    private val systemContainer = LinearLayout(context)

    // appWidgetId -> glass wrapper holding the host view.
    private val systemWrappers = LinkedHashMap<Int, FrameLayout>()
    private var hostManagerRef: SystemWidgetHostManager? = null
    private var onRemoveSystemWidgetRef: ((Int) -> Unit)? = null
    private var currentPalette: ThemePalette? = null
    private var deckListening: Boolean = false
    private var bound: Boolean = false

    init {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL

        systemContainer.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        addCard(clockWidget)
        addCard(telemetryWidget)
        addCard(quickControlsWidget)
        addCard(focusTimerWidget)
        // System widgets container: full width, no bottom margin of its own —
        // each wrapper carries the spacing.
        addView(systemContainer, LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT
        ))
    }

    private fun addCard(card: View) {
        addView(card, LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(16f) })
    }

    // ---- Binding -----------------------------------------------------------------

    /**
     * Applies visibility + palette to the built-in widgets and reconciles
     * pinned system widgets against [LauncherConfig.systemWidgetIds]
     * (existing host views are reused, never recreated unnecessarily).
     */
    fun bindConfig(
        config: LauncherConfig,
        palette: ThemePalette,
        hostManager: SystemWidgetHostManager,
        onRemoveSystemWidget: (Int) -> Unit,
        onOpenSettings: () -> Unit
    ) {
        bound = true
        currentPalette = palette
        hostManagerRef = hostManager
        onRemoveSystemWidgetRef = onRemoveSystemWidget

        clockWidget.visibility =
            if (config.showClockWidget) View.VISIBLE else View.GONE
        telemetryWidget.visibility =
            if (config.showTelemetryWidget) View.VISIBLE else View.GONE
        quickControlsWidget.visibility =
            if (config.showQuickControls) View.VISIBLE else View.GONE
        focusTimerWidget.visibility =
            if (config.showFocusTimer) View.VISIBLE else View.GONE

        if (config.showClockWidget && deckListening) clockWidget.startListening()
        else if (!config.showClockWidget) clockWidget.stopListening()

        if (config.showTelemetryWidget && deckListening) telemetryWidget.startListening()
        else if (!config.showTelemetryWidget) telemetryWidget.stopListening()

        if (!config.showFocusTimer) focusTimerWidget.stop()

        clockWidget.applyPalette(palette)
        telemetryWidget.applyPalette(palette)
        quickControlsWidget.onOpenSettings = onOpenSettings
        quickControlsWidget.applyPalette(palette)
        focusTimerWidget.applyPalette(palette)

        reconcileSystemWidgets(config.systemWidgetIds, palette, hostManager, onRemoveSystemWidget)
    }

    private fun reconcileSystemWidgets(
        desiredIds: List<Int>,
        palette: ThemePalette,
        hostManager: SystemWidgetHostManager,
        onRemoveSystemWidget: (Int) -> Unit
    ) {
        // Remove wrappers that are no longer desired.
        val staleIds = systemWrappers.keys.filter { it !in desiredIds }
        for (staleId in staleIds) {
            val wrapper = systemWrappers.remove(staleId)
            wrapper?.let { systemContainer.removeView(it) }
        }

        // Refresh palette on surviving wrappers and add missing ones in order.
        for (appWidgetId in desiredIds) {
            val existing = systemWrappers[appWidgetId]
            if (existing != null) {
                existing.background =
                    LauncherTheme.glassCard(context, palette, radiusDp = 24f)
                continue
            }
            val hostView = hostManager.createHostView(appWidgetId) ?: continue
            val info = hostManager.getProviderInfo(appWidgetId)
            val heightPx = when {
                info != null && info.minHeight > 0 -> info.minHeight
                else -> dp(120f)
            }.coerceIn(dp(80f), dp(320f))

            val wrapper = FrameLayout(context).apply {
                background = LauncherTheme.glassCard(context, palette, radiusDp = 24f)
                val pad = dp(12f)
                setPadding(pad, pad, pad, pad)
                isClickable = true
                isFocusable = true
                contentDescription = "Home screen widget. Long press to remove."
                clipChildren = true
                clipToPadding = true
                setOnLongClickListener {
                    SpringMotion.tickHaptic(this@WidgetDeckView)
                    removeSystemWidget(appWidgetId, this)
                    true
                }
            }
            hostView.layoutParams = FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                heightPx
            )
            wrapper.addView(hostView)
            systemWrappers[appWidgetId] = wrapper
            systemContainer.addView(wrapper, LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(16f)
            })
        }

        // Keep visual order aligned with config order.
        var expectedIndex = 0
        for (appWidgetId in desiredIds) {
            val wrapper = systemWrappers[appWidgetId] ?: continue
            val currentIndex = systemContainer.indexOfChild(wrapper)
            if (currentIndex != expectedIndex) {
                systemContainer.removeView(wrapper)
                systemContainer.addView(wrapper, expectedIndex)
            }
            expectedIndex++
        }
    }

    private fun removeSystemWidget(appWidgetId: Int, wrapper: FrameLayout) {
        systemWrappers.remove(appWidgetId)
        systemContainer.removeView(wrapper)
        try {
            Toast.makeText(context, "Widget removed", Toast.LENGTH_SHORT).show()
        } catch (ignored: Exception) {
            // Toast is cosmetic; removal callback is the source of truth.
        }
        onRemoveSystemWidgetRef?.invoke(appWidgetId)
    }

    // ---- Listening lifecycle -------------------------------------------------------

    fun startListening() {
        if (deckListening) return
        deckListening = true
        if (clockWidget.visibility == View.VISIBLE) clockWidget.startListening()
        if (telemetryWidget.visibility == View.VISIBLE) telemetryWidget.startListening()
        if (quickControlsWidget.visibility == View.VISIBLE) quickControlsWidget.refreshStates()
        try {
            hostManagerRef?.startListening()
        } catch (e: Exception) {
            // Manager already guards internally; belt-and-braces for OEMs.
        }
    }

    fun stopListening() {
        if (!deckListening) return
        deckListening = false
        clockWidget.stopListening()
        telemetryWidget.stopListening()
        focusTimerWidget.stop()
        try {
            hostManagerRef?.stopListening()
        } catch (e: Exception) {
            // Already stopped.
        }
    }

    fun release() {
        stopListening()
        quickControlsWidget.release()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (bound) startListening()
    }

    override fun onDetachedFromWindow() {
        stopListening()
        super.onDetachedFromWindow()
    }

    // ---- Entrance choreography -------------------------------------------------------

    /**
     * Visible cards in deck order (built-ins first, then system-widget
     * wrappers) for [SpringMotion.revealStaggered]. Hidden widgets are
     * excluded so the stagger never animates GONE views.
     */
    fun getAnimatableCards(): List<View> {
        val cards = mutableListOf<View>()
        if (clockWidget.visibility == View.VISIBLE) cards += clockWidget
        if (telemetryWidget.visibility == View.VISIBLE) cards += telemetryWidget
        if (quickControlsWidget.visibility == View.VISIBLE) cards += quickControlsWidget
        if (focusTimerWidget.visibility == View.VISIBLE) cards += focusTimerWidget
        for ((_, wrapper) in systemWrappers) {
            if (wrapper.visibility == View.VISIBLE) cards += wrapper
        }
        return cards
    }

    private fun dp(value: Float): Int = LauncherTheme.dp(context, value)
}
