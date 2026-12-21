package com.hios16.ultimate.ui.home

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.hios16.ultimate.R
import com.hios16.ultimate.data.AppEntry
import com.hios16.ultimate.data.AppRepository
import com.hios16.ultimate.data.LauncherConfig
import com.hios16.ultimate.data.SurfaceStyle
import com.hios16.ultimate.ui.motion.SpringMotion
import com.hios16.ultimate.ui.theme.LauncherTheme
import com.hios16.ultimate.ui.theme.ThemePalette
import com.hios16.ultimate.ui.widgets.SystemWidgetHostManager
import com.hios16.ultimate.ui.widgets.WidgetDeckView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * HiOS 16 home screen workspace: brand header, widget deck, pinned favorites
 * card and a swipe-up cue inside a smooth scroll surface.
 *
 * An upward drag past touch slop at the bottom of the scroll surface (or a
 * strong upward fling anywhere, or a drag starting on the swipe-up cue)
 * drives the app drawer 1:1 via [onDrawerDrag] and settles through
 * [onDrawerDragEnd]. The host Activity may also forward touches that the
 * inner [ScrollView] refused to let this view intercept (see
 * [handleExternalDragTouch]); both paths share one gesture state machine.
 */
class HomeWorkspaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    /** Built-in + pinned system widget deck shown under the brand header. */
    val widgetDeck: WidgetDeckView = WidgetDeckView(context)

    /** `(translationYPx, totalHeightPx)` while a drawer drag is in flight. */
    var onDrawerDrag: ((translationYPx: Float, totalHeightPx: Float) -> Unit)? = null

    /** Called once on release with whether the drawer should open. */
    var onDrawerDragEnd: ((shouldOpen: Boolean) -> Unit)? = null

    /** Set true when the host Activity drives [handleExternalDragTouch] in `dispatchTouchEvent`. */
    var useExternalDragArbitration: Boolean = false

    private val scrollView: ScrollView
    private val contentContainer: LinearLayout
    private val headerRow: LinearLayout
    private val brandTextView: TextView
    private val settingsButton: FrameLayout
    private val settingsIconView: ImageView

    private val favoritesCard: LinearLayout
    private val favoritesStarIconView: ImageView
    private val favoritesTitleView: TextView
    private val favoritesGrid: LinearLayout

    private val swipeCue: LinearLayout
    private val cueIconView: ImageView
    private val cueTextView: TextView

    private var currentPalette: ThemePalette =
        LauncherTheme.palette(SurfaceStyle.WALLPAPER_GLASS)

    private var onAppClickRef: ((AppEntry) -> Unit)? = null
    private var onAppLongClickRef: ((AppEntry) -> Unit)? = null
    private var onOpenSettingsRef: (() -> Unit)? = null
    private var onOpenDrawerRef: (() -> Unit)? = null

    private val favoriteIconJobs = mutableListOf<Job>()
    private var entrancePlayed: Boolean = false

    private var topInsetPx: Int = 0
    private var bottomClearancePx: Int = 0

    private val touchSlopPx: Int = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawY: Float = 0f
    private var draggingDrawer: Boolean = false
    private var velocityTracker: VelocityTracker? = null
    private var lastTrackerEventTime: Long = -1L
    private var dispatchingSyntheticCancel: Boolean = false
    private val cueRect: Rect = Rect()

    init {
        scrollView = ScrollView(context).apply {
            overScrollMode = View.OVER_SCROLL_ALWAYS
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            isFillViewport = true
        }
        addView(
            scrollView,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        contentContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val side = LauncherTheme.dp(context, 16f)
            setPadding(side, 0, side, 0)
        }
        scrollView.addView(
            contentContainer,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        // Long-press on empty home space opens launcher settings.
        contentContainer.setOnLongClickListener {
            SpringMotion.tickHaptic(contentContainer)
            onOpenSettingsRef?.invoke()
            true
        }

        headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        brandTextView = TextView(context).apply {
            text = "HiOS 16"
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        headerRow.addView(
            brandTextView,
            LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            )
        )

        settingsButton = FrameLayout(context).apply {
            isClickable = true
            isFocusable = true
            contentDescription = "Launcher settings"
            setOnClickListener { onOpenSettingsRef?.invoke() }
        }
        SpringMotion.attachPressSpring(settingsButton, pressedScale = 0.88f)
        settingsIconView = ImageView(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        settingsButton.addView(
            settingsIconView,
            LayoutParams(
                LauncherTheme.dp(context, 22f),
                LauncherTheme.dp(context, 22f),
                Gravity.CENTER
            )
        )
        headerRow.addView(
            settingsButton,
            LinearLayout.LayoutParams(
                LauncherTheme.dp(context, 44f),
                LauncherTheme.dp(context, 44f)
            )
        )
        contentContainer.addView(
            headerRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = LauncherTheme.dp(context, 18f) }
        )

        contentContainer.addView(
            widgetDeck,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = LauncherTheme.dp(context, 8f) }
        )

        favoritesCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val horizontal = LauncherTheme.dp(context, 16f)
            setPadding(
                horizontal,
                LauncherTheme.dp(context, 14f),
                horizontal,
                LauncherTheme.dp(context, 14f)
            )
        }
        val favoritesHeaderRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        favoritesStarIconView = ImageView(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        favoritesHeaderRow.addView(
            favoritesStarIconView,
            LinearLayout.LayoutParams(
                LauncherTheme.dp(context, 18f),
                LauncherTheme.dp(context, 18f)
            ).apply { marginEnd = LauncherTheme.dp(context, 8f) }
        )
        favoritesTitleView = TextView(context).apply {
            text = "Favorites"
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        favoritesHeaderRow.addView(
            favoritesTitleView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        favoritesCard.addView(
            favoritesHeaderRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = LauncherTheme.dp(context, 12f) }
        )

        favoritesGrid = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        favoritesCard.addView(
            favoritesGrid,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        contentContainer.addView(
            favoritesCard,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = LauncherTheme.dp(context, 8f) }
        )

        // Flexible spacer pins the cue to the bottom of a viewport-tall page.
        val spacer = View(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        contentContainer.addView(
            spacer,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        )

        swipeCue = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = "Open all apps"
            setPadding(
                LauncherTheme.dp(context, 16f),
                LauncherTheme.dp(context, 12f),
                LauncherTheme.dp(context, 16f),
                LauncherTheme.dp(context, 12f)
            )
            setOnClickListener { onOpenDrawerRef?.invoke() }
        }
        SpringMotion.attachPressSpring(swipeCue, pressedScale = 0.96f)
        cueIconView = ImageView(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        swipeCue.addView(
            cueIconView,
            LinearLayout.LayoutParams(
                LauncherTheme.dp(context, 18f),
                LauncherTheme.dp(context, 18f)
            ).apply { marginEnd = LauncherTheme.dp(context, 8f) }
        )
        cueTextView = TextView(context).apply {
            text = "Swipe up for all apps"
            textSize = 13f
            includeFontPadding = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        swipeCue.addView(
            cueTextView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        contentContainer.addView(
            swipeCue,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        applyPalette(currentPalette)
    }

    // ---- Binding -----------------------------------------------------------------

    fun bindState(
        allApps: List<AppEntry>,
        config: LauncherConfig,
        palette: ThemePalette,
        appRepository: AppRepository,
        hostManager: SystemWidgetHostManager,
        scope: CoroutineScope,
        onAppClick: (AppEntry) -> Unit,
        onAppLongClick: (AppEntry) -> Unit,
        onRemoveSystemWidget: (Int) -> Unit,
        onOpenSettings: () -> Unit,
        onOpenDrawer: () -> Unit
    ) {
        onAppClickRef = onAppClick
        onAppLongClickRef = onAppLongClick
        onOpenSettingsRef = onOpenSettings
        onOpenDrawerRef = onOpenDrawer

        cancelPendingJobs()
        currentPalette = palette
        applyPalette(palette)

        widgetDeck.bindConfig(
            config = config,
            palette = palette,
            hostManager = hostManager,
            onRemoveSystemWidget = onRemoveSystemWidget,
            onOpenSettings = onOpenSettings
        )

        rebuildFavorites(allApps, config, palette, appRepository, scope)
    }

    private fun rebuildFavorites(
        allApps: List<AppEntry>,
        config: LauncherConfig,
        palette: ThemePalette,
        appRepository: AppRepository,
        scope: CoroutineScope
    ) {
        val hidden = config.hiddenPackages
        val byPackage = HashMap<String, AppEntry>()
        for (app in allApps) {
            if (!byPackage.containsKey(app.packageName)) {
                byPackage[app.packageName] = app
            }
        }
        val pinned = config.homeFavoritePackages
            .mapNotNull { byPackage[it] }
            .filter { it.packageName !in hidden }
            .distinctBy { it.packageName }
        val visibleApps = allApps.filter { it.packageName !in hidden }
        val dockPackages = if (config.dockPackages.isNotEmpty()) {
            config.dockPackages.toSet()
        } else {
            appRepository.resolveDefaultDockPackages(visibleApps).toSet()
        }
        val displayed = if (pinned.isNotEmpty()) {
            pinned
        } else {
            visibleApps
                .filter { it.packageName !in dockPackages }
                .take(MAX_FALLBACK_FAVORITES)
        }

        favoritesCard.visibility =
            if (displayed.isEmpty()) View.GONE else View.VISIBLE
        favoritesGrid.removeAllViews()
        if (displayed.isEmpty()) return

        val columns = if (config.gridColumns >= 5) 5 else 4
        val iconSizePx = LauncherTheme.dp(context, 52f)
        displayed.chunked(columns).forEachIndexed { rowIndex, rowApps ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            for (entry in rowApps) {
                val tile = createFavoriteTile(
                    entry, config, palette, appRepository, scope, iconSizePx
                )
                row.addView(
                    tile,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                )
            }
            val missingSlots = columns - rowApps.size
            for (i in 0 until missingSlots) {
                row.addView(
                    View(context).apply {
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    },
                    LinearLayout.LayoutParams(0, 1, 1f)
                )
            }
            favoritesGrid.addView(
                row,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (rowIndex > 0) topMargin = LauncherTheme.dp(context, 4f)
                }
            )
        }
    }

    private fun createFavoriteTile(
        entry: AppEntry,
        config: LauncherConfig,
        palette: ThemePalette,
        appRepository: AppRepository,
        scope: CoroutineScope,
        iconSizePx: Int
    ): LinearLayout {
        val tile = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            tag = entry.componentKey
            isClickable = true
            isFocusable = true
            contentDescription = entry.label
            setPadding(
                LauncherTheme.dp(context, 4f),
                LauncherTheme.dp(context, 8f),
                LauncherTheme.dp(context, 4f),
                LauncherTheme.dp(context, 8f)
            )
            setOnClickListener { onAppClickRef?.invoke(entry) }
            setOnLongClickListener {
                onAppLongClickRef?.invoke(entry)
                true
            }
        }
        SpringMotion.attachPressSpring(tile, pressedScale = 0.92f)

        val iconView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            tag = entry.componentKey
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        tile.addView(
            iconView,
            LinearLayout.LayoutParams(iconSizePx, iconSizePx)
        )

        val labelView = TextView(context).apply {
            text = entry.label
            textSize = 11.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextColor(palette.textPrimary)
            setShadowLayer(4f, 0f, 1.5f, Color.BLACK)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        tile.addView(
            labelView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = LauncherTheme.dp(context, 6f) }
        )

        val cached = appRepository.getCachedIcon(entry, config.iconStyle, iconSizePx, palette.accent)
        if (cached != null) {
            iconView.setImageDrawable(cached)
        } else {
            val boundKey = entry.componentKey
            val job = scope.launch {
                val drawable = appRepository.loadNormalizedIcon(
                    entry = entry,
                    iconStyle = config.iconStyle,
                    sizePx = iconSizePx,
                    accentColor = palette.accent
                )
                if (tile.tag == boundKey) {
                    iconView.setImageDrawable(drawable)
                }
            }
            favoriteIconJobs += job
        }
        return tile
    }

    // ---- Insets / choreography / jobs ----------------------------------------------

    fun applySystemInsets(topInsetPx: Int, bottomDockClearancePx: Int) {
        this.topInsetPx = topInsetPx.coerceAtLeast(0)
        this.bottomClearancePx = bottomDockClearancePx.coerceAtLeast(0)
        val side = LauncherTheme.dp(context, 16f)
        contentContainer.setPadding(
            side, this.topInsetPx, side, this.bottomClearancePx
        )
    }

    fun scrollHomeToTop() {
        scrollView.smoothScrollTo(0, 0)
    }

    fun playEntranceChoreography() {
        if (entrancePlayed) return
        entrancePlayed = true
        val views = mutableListOf<View>()
        views += widgetDeck.getAnimatableCards()
        if (favoritesCard.visibility == View.VISIBLE) {
            views += favoritesCard
        }
        SpringMotion.revealStaggered(views)
    }

    fun cancelPendingJobs() {
        favoriteIconJobs.forEach { it.cancel() }
        favoriteIconJobs.clear()
    }

    override fun onDetachedFromWindow() {
        cancelPendingJobs()
        recycleTracker()
        draggingDrawer = false
        super.onDetachedFromWindow()
    }

    private fun applyPalette(palette: ThemePalette) {
        brandTextView.setTextColor(palette.textPrimary)
        settingsIconView.setImageDrawable(
            LauncherTheme.tintedIcon(context, R.drawable.ic_hl_settings, palette.textSecondary)
        )
        favoritesCard.background = LauncherTheme.glassCard(
            context = context, palette = palette, radiusDp = 28f
        )
        favoritesStarIconView.setImageDrawable(
            LauncherTheme.tintedIcon(context, R.drawable.ic_hl_star_solid, palette.accent)
        )
        favoritesTitleView.setTextColor(palette.textPrimary)
        cueIconView.setImageDrawable(
            LauncherTheme.tintedIcon(context, R.drawable.ic_hl_chevron_up, palette.textMuted)
        )
        cueTextView.setTextColor(palette.textMuted)
    }

    // ---- Swipe-up drawer gesture -----------------------------------------------------

    /**
     * Forwards touches the host Activity observed before dispatch (the inner
     * [ScrollView] may refuse to let this view intercept once it starts
     * scrolling). [forceAllowDragStart] is set by the host for touches that
     * began on the bottom dock, which always may drag the drawer up.
     * Returns true while a drawer drag owns the gesture.
     */
    fun handleExternalDragTouch(
        event: MotionEvent,
        forceAllowDragStart: Boolean = false
    ): Boolean {
        if (dispatchingSyntheticCancel) return false
        if (onDrawerDrag == null && onDrawerDragEnd == null) return false
        return updateDrawerDrag(event, external = true, forceAllow = forceAllowDragStart)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (useExternalDragArbitration || dispatchingSyntheticCancel) return false
        if (onDrawerDrag == null && onDrawerDragEnd == null) return false
        return updateDrawerDrag(event, external = false, forceAllow = false)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (useExternalDragArbitration || dispatchingSyntheticCancel) return super.onTouchEvent(event)
        if (onDrawerDrag == null && onDrawerDragEnd == null) {
            return super.onTouchEvent(event)
        }
        val handled = updateDrawerDrag(event, external = false, forceAllow = false)
        return handled || draggingDrawer || super.onTouchEvent(event)
    }

    private fun updateDrawerDrag(
        event: MotionEvent,
        external: Boolean,
        forceAllow: Boolean
    ): Boolean {
        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawY = event.rawY
                draggingDrawer = false
                resetTracker(event)
                false
            }
            MotionEvent.ACTION_MOVE -> {
                addToTracker(event)
                var justStarted = false
                if (!draggingDrawer) {
                    val dy = event.rawY - downRawY
                    if (dy < -touchSlopPx.toFloat() && shouldStartDrag(event, dy, forceAllow)) {
                        draggingDrawer = true
                        justStarted = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                }
                if (draggingDrawer) {
                    if (justStarted && external) {
                        dispatchCancelToChildren(event)
                    }
                    driveDrawerDrag(event.rawY - downRawY)
                    true
                } else {
                    false
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                addToTracker(event)
                val wasDragging = draggingDrawer
                if (wasDragging) {
                    val dy = event.rawY - downRawY
                    val velocityY = computeVelocityY()
                    val shouldOpen = event.actionMasked == MotionEvent.ACTION_UP &&
                        (-dy > openDistancePx() || velocityY < FLING_UP_VELOCITY_PX_PER_SEC)
                    draggingDrawer = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    recycleTracker()
                    onDrawerDragEnd?.invoke(shouldOpen)
                    true
                } else {
                    recycleTracker()
                    false
                }
            }
            else -> draggingDrawer
        }
    }

    private fun shouldStartDrag(event: MotionEvent, dy: Float, forceAllow: Boolean): Boolean {
        if (forceAllow) return true
        if (!scrollView.canScrollVertically(1)) return true
        if (isTouchInCue(event)) return true
        return computeVelocityY() < FLING_UP_VELOCITY_PX_PER_SEC && dy < -touchSlopPx.toFloat()
    }

    private fun isTouchInCue(event: MotionEvent): Boolean {
        if (swipeCue.visibility != View.VISIBLE || swipeCue.width <= 0) return false
        swipeCue.getGlobalVisibleRect(cueRect)
        return cueRect.contains(event.rawX.toInt(), event.rawY.toInt())
    }

    private fun driveDrawerDrag(dyTotal: Float) {
        val total = height.toFloat()
        if (total <= 0f) return
        val translationY = (total + dyTotal).coerceIn(0f, total)
        onDrawerDrag?.invoke(translationY, total)
    }

    private fun dispatchCancelToChildren(source: MotionEvent) {
        val cancel = MotionEvent.obtain(
            source.downTime,
            source.eventTime,
            MotionEvent.ACTION_CANCEL,
            source.x,
            source.y,
            source.metaState
        )
        dispatchingSyntheticCancel = true
        try {
            dispatchTouchEvent(cancel)
        } finally {
            dispatchingSyntheticCancel = false
            cancel.recycle()
        }
    }

    private fun resetTracker(event: MotionEvent) {
        velocityTracker?.recycle()
        velocityTracker = VelocityTracker.obtain()
        velocityTracker?.addMovement(event)
        lastTrackerEventTime = event.eventTime
    }

    private fun addToTracker(event: MotionEvent) {
        if (event.eventTime == lastTrackerEventTime) return
        lastTrackerEventTime = event.eventTime
        velocityTracker?.addMovement(event)
    }

    private fun computeVelocityY(): Float {
        val tracker = velocityTracker ?: return 0f
        tracker.computeCurrentVelocity(VELOCITY_UNITS_MS)
        return tracker.yVelocity
    }

    private fun recycleTracker() {
        velocityTracker?.recycle()
        velocityTracker = null
        lastTrackerEventTime = -1L
    }

    private fun openDistancePx(): Float = LauncherTheme.dpF(context, 110f)

    companion object {
        private const val MAX_FALLBACK_FAVORITES = 8
        private const val FLING_UP_VELOCITY_PX_PER_SEC = -1100f
        private const val VELOCITY_UNITS_MS = 1000
    }
}
