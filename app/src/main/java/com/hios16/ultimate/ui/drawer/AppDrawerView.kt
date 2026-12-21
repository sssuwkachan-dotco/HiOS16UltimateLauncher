package com.hios16.ultimate.ui.drawer

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.hios16.ultimate.R
import com.hios16.ultimate.data.AppCategory
import com.hios16.ultimate.data.AppEntry
import com.hios16.ultimate.data.AppRepository
import com.hios16.ultimate.data.LauncherConfig
import com.hios16.ultimate.data.SurfaceStyle
import com.hios16.ultimate.ui.motion.SpringMotion
import com.hios16.ultimate.ui.theme.LauncherTheme
import com.hios16.ultimate.ui.theme.ThemePalette
import kotlinx.coroutines.CoroutineScope
import androidx.dynamicanimation.animation.DynamicAnimation

/**
 * Full-screen, hardware-accelerated swipe-up app drawer.
 *
 * The host ([HomeWorkspaceView]) may drive [translationY] externally during a
 * swipe via [setDragProgress], or the drawer opens/closes itself with
 * [open]/[close] spring animations. A downward drag starting at the top of the
 * grid springs the drawer closed.
 */
class AppDrawerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    appRepository: AppRepository? = null
) : FrameLayout(context, attrs) {

    /** Tap handler for grid tiles. When null, taps launch the app directly. */
    var onAppClick: ((AppEntry) -> Unit)? = null

    /** Long-press handler for grid tiles (e.g. opens the app action sheet). */
    var onAppLongClick: ((AppEntry) -> Unit)? = null

    /** Notifies the host whenever the drawer opens or closes (for depth coupling). */
    var onDrawerStateChanged: ((isOpen: Boolean) -> Unit)? = null

    /** Notifies the host while dragging the drawer down so home/dock scale & alpha track 1:1. */
    var onDrawerTranslationChanged: ((translationYPx: Float, totalHeightPx: Float) -> Unit)? = null

    var isOpen: Boolean = false
        private set

    private val repository: AppRepository = appRepository ?: AppRepository(context.applicationContext)

    private var currentPalette: ThemePalette = LauncherTheme.palette(SurfaceStyle.WALLPAPER_GLASS)
    private var currentConfig: LauncherConfig? = null
    private var allApps: List<AppEntry> = emptyList()
    private var searchQuery: String = ""
    private var selectedCategory: AppCategory = AppCategory.ALL
    private var topInsetPx: Int = 0
    private var bottomInsetPx: Int = 0
    private var settledClosed = true
    private var lastRailLetter: Char? = null

    private val gridLayoutManager: GridLayoutManager = GridLayoutManager(context, DEFAULT_COLUMNS)
    private var adapter: AppGridAdapter? = null

    private val innerContainer: LinearLayout
    private val handleView: View
    private val searchPill: LinearLayout
    private val searchIconView: ImageView
    private val searchEditText: EditText
    private val clearSearchButton: FrameLayout
    private val clearSearchIconView: ImageView
    private val chipsScrollView: HorizontalScrollView
    private val chipsRow: LinearLayout
    private val chipViews = mutableListOf<Pair<AppCategory, TextView>>()
    private val contentContainer: FrameLayout
    private val recyclerView: RecyclerView
    private val fastScrollerRail: FastScrollerRail
    private val letterBubble: TextView
    private val emptyView: TextView

    private val touchSlopPx: Int = ViewConfiguration.get(context).scaledTouchSlop
    private var dragDownRawY: Float = 0f
    private var draggingDrawer: Boolean = false
    private var velocityTracker: VelocityTracker? = null

    private val hideWhenClosedRunnable: Runnable = object : Runnable {
        override fun run() {
            if (isOpen) return
            val h = height
            if (h > 0 && translationY >= h - 2f) {
                visibility = View.INVISIBLE
            } else if (h > 0) {
                postDelayed(this, 50L)
            }
        }
    }

    init {
        clipChildren = true

        innerContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setPadding(
                0,
                LauncherTheme.dp(context, 12f),
                0,
                0
            )
        }
        addView(innerContainer)

        // Drag handle pill.
        val handleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                LauncherTheme.dp(context, 32f)
            )
        }
        handleView = View(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        handleRow.addView(
            handleView,
            LinearLayout.LayoutParams(
                LauncherTheme.dp(context, 36f),
                LauncherTheme.dp(context, 4f)
            ).apply { gravity = Gravity.CENTER }
        )
        innerContainer.addView(handleRow)
        handleRow.setOnTouchListener { _, event -> handleDragTouch(event, requireAtTop = false) }

        // Search pill.
        searchPill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = LauncherTheme.dp(context, 48f)
            setPadding(
                LauncherTheme.dp(context, 16f),
                0,
                LauncherTheme.dp(context, 4f),
                0
            )
        }
        val searchPillParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            LauncherTheme.dp(context, 48f)
        ).apply {
            val margin = LauncherTheme.dp(context, 16f)
            leftMargin = margin
            rightMargin = margin
            topMargin = LauncherTheme.dp(context, 10f)
        }
        innerContainer.addView(searchPill, searchPillParams)

        searchIconView = ImageView(context).apply {
            contentDescription = null
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        searchPill.addView(
            searchIconView,
            LinearLayout.LayoutParams(
                LauncherTheme.dp(context, 20f),
                LauncherTheme.dp(context, 20f)
            ).apply { marginEnd = LauncherTheme.dp(context, 10f) }
        )

        searchEditText = EditText(context).apply {
            isSingleLine = true
            maxLines = 1
            textSize = 16f
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = null
            hint = "Search apps"
            setPadding(0, 0, 0, 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    searchQuery = s?.toString()?.trim().orEmpty()
                    clearSearchButton.visibility =
                        if (searchQuery.isEmpty()) View.GONE else View.VISIBLE
                    applyFilter()
                }
            })
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                    hideKeyboard()
                    true
                } else {
                    false
                }
            }
        }
        searchPill.addView(
            searchEditText,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        )

        clearSearchButton = FrameLayout(context).apply {
            isClickable = true
            isFocusable = true
            visibility = View.GONE
            contentDescription = "Clear search"
            setOnClickListener {
                searchEditText.text.clear()
                searchEditText.requestFocus()
            }
        }
        clearSearchIconView = ImageView(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        clearSearchButton.addView(
            clearSearchIconView,
            FrameLayout.LayoutParams(
                LauncherTheme.dp(context, 18f),
                LauncherTheme.dp(context, 18f),
                Gravity.CENTER
            )
        )
        SpringMotion.attachPressSpring(clearSearchButton, pressedScale = 0.88f)
        searchPill.addView(
            clearSearchButton,
            LinearLayout.LayoutParams(
                LauncherTheme.dp(context, 44f),
                LauncherTheme.dp(context, 44f)
            )
        )

        // Category chips.
        chipsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(
                LauncherTheme.dp(context, 16f),
                LauncherTheme.dp(context, 10f),
                LauncherTheme.dp(context, 16f),
                LauncherTheme.dp(context, 10f)
            )
        }
        chipsScrollView = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = true
        }
        chipsScrollView.addView(
            chipsRow,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        innerContainer.addView(
            chipsScrollView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                LauncherTheme.dp(context, 64f)
            )
        )
        buildChips()

        // Grid + rail + bubble.
        contentContainer = FrameLayout(context)
        innerContainer.addView(
            contentContainer,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        recyclerView = RecyclerView(context).apply {
            layoutManager = gridLayoutManager
            setHasFixedSize(true)
            setItemViewCacheSize(24)
            overScrollMode = View.OVER_SCROLL_ALWAYS
            clipToPadding = false
            isVerticalScrollBarEnabled = false
            // Start/end padding keeps the last column clear of the fast-scroller rail.
            setPaddingRelative(
                LauncherTheme.dp(context, 12f), 0,
                LauncherTheme.dp(context, 38f), LauncherTheme.dp(context, 16f)
            )
            setOnTouchListener { _, event -> handleDragTouch(event, requireAtTop = true) }
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    syncRailFromScroll()
                }
            })
        }
        contentContainer.addView(
            recyclerView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        emptyView = TextView(context).apply {
            gravity = Gravity.CENTER
            text = "No apps match"
            textSize = 15f
            visibility = View.GONE
        }
        contentContainer.addView(
            emptyView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        fastScrollerRail = FastScrollerRail(context).apply {
            onLetterSelected = { letter, yPx ->
                lastRailLetter = letter
                setActiveLetter(letter)
                showBubble(letter, yPx)
                val target = adapter?.findFirstIndexForLetter(letter) ?: -1
                if (target >= 0) gridLayoutManager.scrollToPositionWithOffset(target, 0)
            }
            onScrubEnd = { hideBubble() }
        }
        contentContainer.addView(
            fastScrollerRail,
            FrameLayout.LayoutParams(
                LauncherTheme.dp(context, 36f),
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.END or Gravity.CENTER_VERTICAL
            ).apply {
                topMargin = LauncherTheme.dp(context, 12f)
                bottomMargin = LauncherTheme.dp(context, 12f)
            }
        )

        letterBubble = TextView(context).apply {
            gravity = Gravity.CENTER
            textSize = 20f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            visibility = View.GONE
            isClickable = false
            elevation = LauncherTheme.dpF(context, 6f)
        }
        contentContainer.addView(
            letterBubble,
            FrameLayout.LayoutParams(
                LauncherTheme.dp(context, 56f),
                LauncherTheme.dp(context, 56f),
                Gravity.TOP or Gravity.END
            ).apply {
                marginEnd = LauncherTheme.dp(context, 36f) + LauncherTheme.dp(context, 10f)
            }
        )

        applyPalette(currentPalette)
        visibility = View.INVISIBLE
    }

    /** Binds the full app list, config, palette and coroutine scope, then re-filters. */
    fun bindData(
        apps: List<AppEntry>,
        config: LauncherConfig,
        palette: ThemePalette,
        scope: CoroutineScope
    ) {
        allApps = apps
        currentConfig = config
        currentPalette = palette

        if (gridLayoutManager.spanCount != config.gridColumns) {
            gridLayoutManager.spanCount = config.gridColumns
        }

        val existing = adapter
        if (existing == null) {
            val created = AppGridAdapter(
                appRepository = repository,
                scope = scope,
                palette = palette,
                iconStyle = config.iconStyle,
                onAppClick = { entry ->
                    val callback = onAppClick
                    if (callback != null) callback(entry) else repository.launchApp(context, entry)
                },
                onAppLongClick = { entry -> onAppLongClick?.invoke(entry) }
            )
            adapter = created
            recyclerView.adapter = created
        } else {
            existing.setScope(scope)
            existing.updateStyle(palette, config.iconStyle)
        }

        applyPalette(palette)
        applyFilter()
    }

    /** Opens the drawer with a spring and optionally focuses search with the keyboard up. */
    fun open(focusSearch: Boolean = false) {
        removeCallbacks(hideWhenClosedRunnable)
        isOpen = true
        settledClosed = false
        visibility = View.VISIBLE
        SpringMotion.springTo(this, DynamicAnimation.TRANSLATION_Y, 0f)
        onDrawerStateChanged?.invoke(true)
        if (focusSearch) {
            searchEditText.requestFocus()
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(searchEditText, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    /** Springs the drawer closed, clears search, and hides it once settled off-screen. */
    fun close() {
        isOpen = false
        settledClosed = true
        hideBubble()
        searchEditText.clearFocus()
        hideKeyboard()
        if (searchEditText.text.isNotEmpty()) searchEditText.text.clear()
        val target = if (height > 0) height.toFloat()
            else context.resources.displayMetrics.heightPixels.toFloat()
        visibility = View.VISIBLE
        SpringMotion.springTo(this, DynamicAnimation.TRANSLATION_Y, target)
        onDrawerStateChanged?.invoke(false)
        removeCallbacks(hideWhenClosedRunnable)
        post(hideWhenClosedRunnable)
    }

    /**
     * Drives the drawer from an external swipe (host workspace). [translationYPx]
     * is clamped to `[0, totalHeightPx]`; the drawer counts as open while it is
     * more than halfway revealed.
     */
    fun setDragProgress(translationYPx: Float, totalHeightPx: Float) {
        removeCallbacks(hideWhenClosedRunnable)
        SpringMotion.cancelSprings(this)
        val total = totalHeightPx.coerceAtLeast(0f)
        val clamped = translationYPx.coerceIn(0f, total)
        translationY = clamped
        when {
            total > 0f && clamped >= total -> {
                settledClosed = true
                isOpen = false
                visibility = View.INVISIBLE
            }
            total > 0f -> {
                settledClosed = false
                isOpen = clamped < total * 0.5f
                visibility = View.VISIBLE
            }
            else -> visibility = View.VISIBLE
        }
    }

    /** Applies system bar insets to the top chrome and the grid's bottom padding. */
    fun applySystemInsets(topInsetPx: Int, bottomInsetPx: Int) {
        this.topInsetPx = topInsetPx.coerceAtLeast(0)
        this.bottomInsetPx = bottomInsetPx.coerceAtLeast(0)
        innerContainer.setPadding(
            innerContainer.paddingLeft,
            this.topInsetPx + LauncherTheme.dp(context, 12f),
            innerContainer.paddingRight,
            innerContainer.paddingBottom
        )
        recyclerView.setPaddingRelative(
            LauncherTheme.dp(context, 12f),
            recyclerView.paddingTop,
            LauncherTheme.dp(context, 30f),
            this.bottomInsetPx + LauncherTheme.dp(context, 16f)
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (h > 0 && settledClosed && !isOpen) {
            translationY = h.toFloat()
            visibility = View.INVISIBLE
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(hideWhenClosedRunnable)
        velocityTracker?.recycle()
        velocityTracker = null
        super.onDetachedFromWindow()
    }

    private fun buildChips() {
        chipViews.clear()
        chipsRow.removeAllViews()
        for (category in AppCategory.entries) {
            val chip = TextView(context).apply {
                text = category.label
                textSize = 13.5f
                gravity = Gravity.CENTER
                minHeight = LauncherTheme.dp(context, 44f)
                includeFontPadding = false
                setPadding(
                    LauncherTheme.dp(context, 16f), 0,
                    LauncherTheme.dp(context, 16f), 0
                )
                isClickable = true
                isFocusable = true
                contentDescription = "Filter: ${category.label}"
                setOnClickListener {
                    if (selectedCategory != category) {
                        selectedCategory = category
                        refreshChips()
                        applyFilter()
                    }
                }
            }
            SpringMotion.attachPressSpring(chip, pressedScale = 0.94f)
            chipsRow.addView(
                chip,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    LauncherTheme.dp(context, 44f)
                ).apply { marginEnd = LauncherTheme.dp(context, 8f) }
            )
            chipViews += category to chip
        }
        refreshChips()
    }

    private fun refreshChips() {
        val palette = currentPalette
        for ((category, chip) in chipViews) {
            val selected = category == selectedCategory
            chip.background = LauncherTheme.pillSurface(
                context = context,
                palette = palette,
                fillColor = if (selected) palette.accentSoft else palette.glassSurfaceElevated,
                strokeColor = if (selected) palette.accent else palette.hairlineStroke
            )
            chip.setTextColor(if (selected) palette.accent else palette.textSecondary)
        }
    }

    private fun applyFilter() {
        val activeAdapter = adapter ?: return
        val config = currentConfig
        val hidden = config?.hiddenPackages.orEmpty()
        val favorites = config?.homeFavoritePackages?.toSet().orEmpty()
        val dock = config?.dockPackages?.toSet().orEmpty()
        val query = searchQuery

        val filtered = allApps.filter { entry ->
            if (entry.packageName in hidden) return@filter false
            val categoryMatches = when (selectedCategory) {
                AppCategory.ALL -> true
                AppCategory.PINNED ->
                    entry.packageName in favorites || entry.packageName in dock
                else -> entry.category == selectedCategory
            }
            if (!categoryMatches) return@filter false
            query.isEmpty() ||
                entry.label.contains(query, ignoreCase = true) ||
                entry.packageName.contains(query, ignoreCase = true)
        }.sortedWith(compareBy<AppEntry> { it.sortKey }.thenBy { it.label })

        activeAdapter.submitList(filtered)
        emptyView.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun applyPalette(palette: ThemePalette) {
        background = LauncherTheme.glassCard(
            context = context,
            palette = palette,
            radiusDp = 28f,
            elevated = true
        )
        handleView.background = LauncherTheme.pillSurface(
            context = context,
            palette = palette,
            fillColor = palette.hairlineStrokeStrong,
            strokeColor = palette.hairlineStrokeStrong
        )
        searchPill.background = LauncherTheme.pillSurface(
            context = context,
            palette = palette
        )
        searchIconView.setImageDrawable(
            LauncherTheme.tintedIcon(context, R.drawable.ic_hl_search, palette.textSecondary)
        )
        clearSearchIconView.setImageDrawable(
            LauncherTheme.tintedIcon(context, R.drawable.ic_hl_x, palette.textSecondary)
        )
        searchEditText.setTextColor(palette.textPrimary)
        searchEditText.setHintTextColor(palette.textMuted)
        letterBubble.background = LauncherTheme.pillSurface(
            context = context,
            palette = palette,
            fillColor = palette.accentSoft,
            strokeColor = palette.accent
        )
        letterBubble.setTextColor(palette.accent)
        emptyView.setTextColor(palette.textSecondary)
        fastScrollerRail.applyPalette(palette)
        refreshChips()
    }

    private fun showBubble(letter: Char, yPxInRail: Float) {
        letterBubble.text = letter.toString()
        letterBubble.alpha = 1f
        letterBubble.visibility = View.VISIBLE
        val halfBubble = LauncherTheme.dpF(context, 28f)
        val desiredTop = fastScrollerRail.top.toFloat() + yPxInRail - halfBubble
        val maxTop = (contentContainer.height - letterBubble.height).coerceAtLeast(0).toFloat()
        letterBubble.translationY = desiredTop.coerceIn(0f, maxTop)
    }

    private fun hideBubble() {
        if (letterBubble.visibility != View.VISIBLE) return
        letterBubble.animate()
            .alpha(0f)
            .setDuration(120L)
            .withEndAction {
                letterBubble.visibility = View.GONE
                letterBubble.alpha = 1f
            }
            .start()
    }

    private fun syncRailFromScroll() {
        val pos = gridLayoutManager.findFirstVisibleItemPosition()
        if (pos == RecyclerView.NO_POSITION) return
        val entry = adapter?.currentList?.getOrNull(pos) ?: return
        val first = entry.sortKey.firstOrNull()?.uppercaseChar() ?: '#'
        val letter = if (first in 'A'..'Z') first else '#'
        if (letter != lastRailLetter) {
            lastRailLetter = letter
            fastScrollerRail.setActiveLetter(letter)
        }
    }

    /**
     * Observes touches, consuming them only once a drawer drag is active. Once a downward drag at the top
     * of the grid (or anywhere on the handle) passes touch slop, the drawer
     * tracks the finger; release springs it back or flicks it closed.
     */
    private fun handleDragTouch(event: MotionEvent, requireAtTop: Boolean): Boolean {
        var consumed = false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragDownRawY = event.rawY
                draggingDrawer = false
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().also { it.addMovement(event) }
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                val dy = event.rawY - dragDownRawY
                if (!draggingDrawer && dy > touchSlopPx.toFloat()) {
                    val atTop = !requireAtTop || !recyclerView.canScrollVertically(-1)
                    if (atTop) {
                        draggingDrawer = true
                        SpringMotion.cancelSprings(this)
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                }
                if (draggingDrawer) {
                    val clampedY = dy.coerceAtLeast(0f)
                    translationY = clampedY
                    visibility = View.VISIBLE
                    if (height > 0) {
                        onDrawerTranslationChanged?.invoke(clampedY, height.toFloat())
                    }
                }
                consumed = draggingDrawer
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val tracker = velocityTracker
                tracker?.computeCurrentVelocity(1000)
                val velocityY = tracker?.yVelocity ?: 0f
                tracker?.recycle()
                velocityTracker = null

                if (draggingDrawer) {
                    val dy = event.rawY - dragDownRawY
                    val threshold = LauncherTheme.dpF(context, 110f)
                    val flungDown = velocityY > FLING_DOWN_PX_PER_SEC && dy > touchSlopPx.toFloat()
                    if (dy > threshold || flungDown) {
                        close()
                    } else {
                        isOpen = true
                        settledClosed = false
                        SpringMotion.springTo(this, DynamicAnimation.TRANSLATION_Y, 0f)
                        onDrawerStateChanged?.invoke(true)
                    }
                }
                consumed = draggingDrawer
                draggingDrawer = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return consumed
    }

    private fun hideKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(searchEditText.windowToken, 0)
    }

    companion object {
        private const val DEFAULT_COLUMNS = 4
        private const val FLING_DOWN_PX_PER_SEC = 1200f
    }
}
