package com.hios16.ultimate.ui.dock

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.hios16.ultimate.R
import com.hios16.ultimate.data.AppEntry
import com.hios16.ultimate.data.AppRepository
import com.hios16.ultimate.data.LauncherConfig
import com.hios16.ultimate.data.SurfaceStyle
import com.hios16.ultimate.ui.motion.SpringMotion
import com.hios16.ultimate.ui.theme.LauncherTheme
import com.hios16.ultimate.ui.theme.ThemePalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * HiOS 16 floating glass dock: a universal search pill above an elevated glass
 * dock bar with up to four pinned apps plus an All Apps button.
 *
 * Dock icons load asynchronously: the repository cache is checked first, and a
 * miss launches a job on the caller's [CoroutineScope] that is cancelled when
 * the dock rebinds or detaches. No icon decoding happens on the main thread.
 */
class FloatingDockView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    private var currentPalette: ThemePalette = LauncherTheme.palette(SurfaceStyle.WALLPAPER_GLASS)
    private var onAppClickCallback: ((AppEntry) -> Unit)? = null
    private var onAppLongClickCallback: ((AppEntry) -> Unit)? = null
    private var onSearchClickCallback: (() -> Unit)? = null
    private var onAllAppsClickCallback: (() -> Unit)? = null
    private var onSettingsClickCallback: (() -> Unit)? = null

    private val dockIconJobs = mutableListOf<Job>()
    private var baseBottomPaddingPx: Int = LauncherTheme.dp(context, 12f)

    private val searchPill: LinearLayout
    private val searchIconView: ImageView
    private val searchLabelView: TextView
    private val customizeButton: FrameLayout
    private val customizeIconView: ImageView
    private val dockBar: LinearLayout

    init {
        orientation = LinearLayout.VERTICAL
        val sidePadding = LauncherTheme.dp(context, 16f)
        setPadding(sidePadding, 0, sidePadding, baseBottomPaddingPx)

        searchPill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            contentDescription = "Search apps"
            setPadding(
                LauncherTheme.dp(context, 16f), 0,
                LauncherTheme.dp(context, 4f), 0
            )
            setOnClickListener { onSearchClickCallback?.invoke() }
        }
        SpringMotion.attachPressSpring(searchPill, pressedScale = 0.97f)
        addView(
            searchPill,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                LauncherTheme.dp(context, 46f)
            ).apply { bottomMargin = LauncherTheme.dp(context, 10f) }
        )

        searchIconView = ImageView(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        searchPill.addView(
            searchIconView,
            LayoutParams(
                LauncherTheme.dp(context, 20f),
                LauncherTheme.dp(context, 20f)
            ).apply { marginEnd = LauncherTheme.dp(context, 10f) }
        )

        searchLabelView = TextView(context).apply {
            text = "Search apps..."
            textSize = 15f
            includeFontPadding = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        searchPill.addView(
            searchLabelView,
            LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )

        customizeButton = FrameLayout(context).apply {
            isClickable = true
            isFocusable = true
            contentDescription = "Customize launcher"
            setOnClickListener { onSettingsClickCallback?.invoke() }
        }
        SpringMotion.attachPressSpring(customizeButton, pressedScale = 0.88f)
        customizeIconView = ImageView(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        customizeButton.addView(
            customizeIconView,
            FrameLayout.LayoutParams(
                LauncherTheme.dp(context, 20f),
                LauncherTheme.dp(context, 20f),
                Gravity.CENTER
            )
        )
        searchPill.addView(
            customizeButton,
            LayoutParams(
                LauncherTheme.dp(context, 44f),
                LauncherTheme.dp(context, 44f)
            )
        )

        dockBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            // CENTER keeps a lone fixed-width All Apps button centered on cold start.
            gravity = Gravity.CENTER
            val pad = LauncherTheme.dp(context, 10f)
            setPadding(pad, pad, pad, pad)
        }
        addView(
            dockBar,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        applyPalette(currentPalette)
    }

    /**
     * Binds dock contents, palette and callbacks. Rebinds cancel any in-flight
     * icon loads from the previous bind.
     */
    fun bindDock(
        dockApps: List<AppEntry>,
        config: LauncherConfig,
        palette: ThemePalette,
        appRepository: AppRepository,
        scope: CoroutineScope,
        onAppClick: (AppEntry) -> Unit,
        onAppLongClick: (AppEntry) -> Unit,
        onSearchClick: () -> Unit,
        onAllAppsClick: () -> Unit,
        onSettingsClick: () -> Unit
    ) {
        currentPalette = palette
        onAppClickCallback = onAppClick
        onAppLongClickCallback = onAppLongClick
        onSearchClickCallback = onSearchClick
        onAllAppsClickCallback = onAllAppsClick
        onSettingsClickCallback = onSettingsClick

        cancelIconJobs()
        applyPalette(palette)
        rebuildDockBar(dockApps.take(MAX_DOCK_APPS), config, palette, appRepository, scope)
    }

    /** Adds navigation-bar inset space below the dock bar. */
    fun applySystemInsets(bottomInsetPx: Int) {
        val bottom = baseBottomPaddingPx + bottomInsetPx.coerceAtLeast(0)
        setPadding(paddingLeft, paddingTop, paddingRight, bottom)
    }

    override fun onDetachedFromWindow() {
        cancelIconJobs()
        super.onDetachedFromWindow()
    }

    private fun rebuildDockBar(
        dockApps: List<AppEntry>,
        config: LauncherConfig,
        palette: ThemePalette,
        appRepository: AppRepository,
        scope: CoroutineScope
    ) {
        dockBar.removeAllViews()
        val iconSizePx = LauncherTheme.dp(context, DOCK_ICON_DP)

        dockApps.forEachIndexed { index, entry ->
            val tile = FrameLayout(context).apply {
                tag = entry.componentKey
                isClickable = true
                isFocusable = true
                contentDescription = entry.label
                setOnClickListener { onAppClickCallback?.invoke(entry) }
                setOnLongClickListener {
                    onAppLongClickCallback?.invoke(entry)
                    true
                }
            }
            SpringMotion.attachPressSpring(tile, pressedScale = 0.9f)

            val iconView = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            tile.addView(
                iconView,
                FrameLayout.LayoutParams(
                    LauncherTheme.dp(context, DOCK_ICON_DP),
                    LauncherTheme.dp(context, DOCK_ICON_DP),
                    Gravity.CENTER
                )
            )

            val cached = appRepository.getCachedIcon(entry, config.iconStyle, iconSizePx, palette.accent)
            if (cached != null) {
                iconView.setImageDrawable(cached)
            } else {
                val job = scope.launch {
                    val drawable = appRepository.loadNormalizedIcon(
                        entry = entry,
                        iconStyle = config.iconStyle,
                        sizePx = iconSizePx,
                        accentColor = palette.accent
                    )
                    if (tile.tag == entry.componentKey) {
                        iconView.setImageDrawable(drawable)
                    }
                }
                dockIconJobs += job
            }

            dockBar.addView(
                tile,
                LayoutParams(0, LauncherTheme.dp(context, 56f), 1f).apply {
                    if (index < dockApps.lastIndex) {
                        marginEnd = LauncherTheme.dp(context, 6f)
                    }
                }
            )
        }

        // All Apps button.
        val allAppsButton = FrameLayout(context).apply {
            isClickable = true
            isFocusable = true
            contentDescription = "All apps"
            setOnClickListener { onAllAppsClickCallback?.invoke() }
        }
        SpringMotion.attachPressSpring(allAppsButton, pressedScale = 0.9f)
        allAppsButton.background = LauncherTheme.pillSurface(
            context = context,
            palette = palette,
            fillColor = palette.accentSoft,
            strokeColor = palette.accent
        )
        val allAppsIcon = ImageView(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setImageDrawable(
                LauncherTheme.tintedIcon(context, R.drawable.ic_hl_grid_3x3, palette.accent)
            )
        }
        allAppsButton.addView(
            allAppsIcon,
            FrameLayout.LayoutParams(
                LauncherTheme.dp(context, 24f),
                LauncherTheme.dp(context, 24f),
                Gravity.CENTER
            )
        )
        // Fixed 56dp width: never stretches full-width during cold start (zero CLS).
        dockBar.addView(
            allAppsButton,
            LayoutParams(
                LauncherTheme.dp(context, 56f),
                LauncherTheme.dp(context, 56f)
            ).apply {
                if (dockApps.isNotEmpty()) {
                    marginStart = LauncherTheme.dp(context, 6f)
                }
            }
        )
    }

    private fun applyPalette(palette: ThemePalette) {
        searchPill.background = LauncherTheme.pillSurface(
            context = context,
            palette = palette
        )
        searchIconView.setImageDrawable(
            LauncherTheme.tintedIcon(context, R.drawable.ic_hl_search, palette.textSecondary)
        )
        searchLabelView.setTextColor(palette.textMuted)
        customizeIconView.setImageDrawable(
            LauncherTheme.tintedIcon(
                context,
                R.drawable.ic_hl_sliders_vertical,
                palette.accent
            )
        )
        dockBar.background = LauncherTheme.glassCard(
            context = context,
            palette = palette,
            radiusDp = 28f,
            elevated = true
        )
    }

    private fun cancelIconJobs() {
        dockIconJobs.forEach { it.cancel() }
        dockIconJobs.clear()
    }

    companion object {
        private const val MAX_DOCK_APPS = 4
        private const val DOCK_ICON_DP = 48f
    }
}
