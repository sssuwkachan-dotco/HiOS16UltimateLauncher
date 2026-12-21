package com.hios16.ultimate.ui.sheets

import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.dynamicanimation.animation.DynamicAnimation
import com.hios16.ultimate.R
import com.hios16.ultimate.data.AppEntry
import com.hios16.ultimate.data.AppRepository
import com.hios16.ultimate.data.IconStyle
import com.hios16.ultimate.data.LauncherConfig
import com.hios16.ultimate.data.LauncherPrefs
import com.hios16.ultimate.data.SurfaceStyle
import com.hios16.ultimate.ui.motion.SpringMotion
import com.hios16.ultimate.ui.theme.LauncherTheme
import com.hios16.ultimate.ui.theme.ThemePalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Flagship Hairline glass settings sheet. Every control writes through
 * [LauncherPrefs] immediately (and reflects the change locally at once, so
 * the sheet never waits for the host to echo a fresh config back).
 *
 * Hidden-apps icons load through an internal [AppRepository] on a sheet-owned
 * scope (cancelled on dismiss), starting from the repository cache.
 */
class LauncherSettingsSheet(
    private val context: Context,
    private val prefs: LauncherPrefs,
    private val onAddSystemWidget: () -> Unit = {},
    appRepository: AppRepository? = null
) {

    private val appRepository: AppRepository =
        appRepository ?: AppRepository(context.applicationContext)

    private var dialog: Dialog? = null
    private var cardView: LinearLayout? = null
    private var scrollView: ScrollView? = null
    private var contentContainer: LinearLayout? = null
    private var sheetScope: CoroutineScope? = null
    private val hiddenIconJobs = mutableListOf<Job>()

    private var currentConfig: LauncherConfig? = null
    private var currentPalette: ThemePalette =
        LauncherTheme.palette(SurfaceStyle.WALLPAPER_GLASS)
    private var currentAllApps: List<AppEntry> = emptyList()

    private val surfacePills = mutableListOf<Pair<SurfaceStyle, TextView>>()
    private val iconPills = mutableListOf<Pair<IconStyle, TextView>>()
    private val columnPills = mutableListOf<Pair<Int, TextView>>()
    private val toggleViews = mutableMapOf<String, HairlineToggle>()
    private var hiddenRowsContainer: LinearLayout? = null
    private var hiddenCountView: TextView? = null

    /** Builds and shows the sheet from the supplied live state. */
    fun show(config: LauncherConfig, palette: ThemePalette, allApps: List<AppEntry>) {
        dismiss()
        currentConfig = config
        currentPalette = palette
        currentAllApps = allApps

        val root = FrameLayout(context)
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = LauncherTheme.glassCard(
                context = context,
                palette = palette,
                radiusDp = 28f,
                elevated = true
            )
            isClickable = true
            setOnClickListener { }
        }
        cardView = card

        // Fixed header: handle + title + close.
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                LauncherTheme.dp(context, 20f),
                LauncherTheme.dp(context, 12f),
                LauncherTheme.dp(context, 12f),
                LauncherTheme.dp(context, 4f)
            )
        }
        val handleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val handle = View(context).apply {
            background = LauncherTheme.pillSurface(
                context = context,
                palette = palette,
                fillColor = palette.hairlineStrokeStrong,
                strokeColor = palette.hairlineStrokeStrong
            )
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        handleRow.addView(
            handle,
            LinearLayout.LayoutParams(
                LauncherTheme.dp(context, 36f),
                LauncherTheme.dp(context, 4f)
            )
        )
        header.addView(
            handleRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val titleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleView = TextView(context).apply {
            text = "Launcher Settings"
            textSize = 20f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(palette.textPrimary)
            includeFontPadding = false
        }
        titleRow.addView(
            titleView,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        val closeButton = FrameLayout(context).apply {
            isClickable = true
            isFocusable = true
            contentDescription = "Close settings"
            background = LauncherTheme.pillSurface(context = context, palette = palette)
            setOnClickListener { dismiss() }
        }
        SpringMotion.attachPressSpring(closeButton, pressedScale = 0.88f)
        val closeIcon = ImageView(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setImageDrawable(
                LauncherTheme.tintedIcon(context, R.drawable.ic_hl_x, palette.textSecondary)
            )
        }
        closeButton.addView(
            closeIcon,
            FrameLayout.LayoutParams(
                LauncherTheme.dp(context, 18f),
                LauncherTheme.dp(context, 18f),
                Gravity.CENTER
            )
        )
        titleRow.addView(
            closeButton,
            LinearLayout.LayoutParams(
                LauncherTheme.dp(context, 44f),
                LauncherTheme.dp(context, 44f)
            )
        )
        header.addView(
            titleRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = LauncherTheme.dp(context, 12f) }
        )
        card.addView(header)

        // Scrollable body.
        val createdScrollView = ScrollView(context).apply {
            isFillViewport = false
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_ALWAYS
            isVerticalScrollBarEnabled = false
        }
        scrollView = createdScrollView
        val createdContent = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val horizontal = LauncherTheme.dp(context, 20f)
            setPadding(
                horizontal,
                LauncherTheme.dp(context, 12f),
                horizontal,
                LauncherTheme.dp(context, 24f)
            )
        }
        contentContainer = createdContent
        createdScrollView.addView(createdContent)
        card.addView(
            createdScrollView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        )

        val side = LauncherTheme.dp(context, 12f)
        val cardHeightPx = (context.resources.displayMetrics.heightPixels * CARD_HEIGHT_FRACTION).toInt()
        val cardParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            cardHeightPx,
            Gravity.BOTTOM
        ).apply {
            leftMargin = side
            rightMargin = side
            bottomMargin = side
        }
        root.addView(card, cardParams)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val navBottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            cardParams.bottomMargin = side + navBottom
            card.layoutParams = cardParams
            insets
        }
        root.setOnClickListener { dismiss() }

        sheetScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        buildContent(createdContent, palette)

        val created = Dialog(context, android.R.style.Theme_Translucent_NoTitleBar).apply {
            setContentView(root)
            setCanceledOnTouchOutside(true)
            setOnDismissListener {
                cancelSheetWork()
                cardView = null
                scrollView = null
                contentContainer = null
                if (dialog === this) dialog = null
            }
            window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                attributes = attributes.apply {
                    dimAmount = SHEET_DIM_AMOUNT
                    gravity = Gravity.BOTTOM
                    width = WindowManager.LayoutParams.MATCH_PARENT
                    height = WindowManager.LayoutParams.MATCH_PARENT
                }
            }
        }
        dialog = created
        created.show()

        card.alpha = 0f
        card.translationY = LauncherTheme.dpF(context, 72f)
        SpringMotion.springTo(card, DynamicAnimation.ALPHA, 1f)
        SpringMotion.springTo(card, DynamicAnimation.TRANSLATION_Y, 0f)
    }

    /**
     * Re-syncs the sheet surgically without tearing down views or killing
     * active toggle spring animations unless the surface palette changed.
     */
    fun refresh(config: LauncherConfig, palette: ThemePalette, allApps: List<AppEntry>) {
        val prevConfig = currentConfig
        val prevApps = currentAllApps
        val paletteChanged = currentPalette != palette
        val hiddenChanged = prevConfig?.hiddenPackages != config.hiddenPackages ||
            prevConfig.iconStyle != config.iconStyle ||
            prevApps.size != allApps.size
        currentConfig = config
        currentPalette = palette
        currentAllApps = allApps
        val container = contentContainer ?: return

        if (paletteChanged) {
            val previousScrollY = scrollView?.scrollY ?: 0
            cardView?.background = LauncherTheme.glassCard(
                context = context,
                palette = palette,
                radiusDp = 28f,
                elevated = true
            )
            buildContent(container, palette)
            scrollView?.post { scrollView?.scrollTo(0, previousScrollY) }
            return
        }

        refreshSelections(animateToggles = true)
        if (hiddenChanged) {
            rebuildHiddenRows()
        }
    }

    fun dismiss() {
        dialog?.dismiss()
        dialog = null
    }

    fun isShowing(): Boolean = dialog?.isShowing == true

    // ---------------------------------------------------------------- sections

    private fun buildContent(container: LinearLayout, palette: ThemePalette) {
        cancelHiddenIconJobs()
        surfacePills.clear()
        iconPills.clear()
        columnPills.clear()
        toggleViews.clear()
        hiddenRowsContainer = null
        hiddenCountView = null
        container.removeAllViews()

        container.addView(sectionLabel("Surface Style", palette))

        // Two pills per row keeps the longer labels comfortably inside the card.
        SurfaceStyle.entries.chunked(2).forEach { rowStyles ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            rowStyles.forEachIndexed { index, style ->
                val pill = optionPill(style.label, palette) {
                    updateLocal { it.copy(surfaceStyle = style) }
                    prefs.updateSurfaceStyle(style)
                    // Instant in-sheet re-skin: palette + card surface update at 0ms.
                    currentPalette = LauncherTheme.palette(style)
                    cardView?.background = LauncherTheme.glassCard(
                        context = context,
                        palette = currentPalette,
                        radiusDp = 28f,
                        elevated = true
                    )
                    refreshSelections()
                }
                surfacePills += style to pill
                row.addView(
                    pill,
                    LinearLayout.LayoutParams(0, LauncherTheme.dp(context, 44f), 1f).apply {
                        if (index > 0) marginStart = LauncherTheme.dp(context, 8f)
                        topMargin = LauncherTheme.dp(context, 4f)
                    }
                )
            }
            container.addView(row)
        }

        container.addView(
            sectionLabel("Icon Style", palette),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = LauncherTheme.dp(context, 20f) }
        )
        val iconRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        IconStyle.entries.forEachIndexed { index, style ->
            val pill = optionPill(style.label, palette, textSizeSp = 12.5f) {
                updateLocal { it.copy(iconStyle = style) }
                prefs.updateIconStyle(style)
                refreshSelections()
            }
            iconPills += style to pill
            iconRow.addView(
                pill,
                LinearLayout.LayoutParams(0, LauncherTheme.dp(context, 44f), 1f).apply {
                    if (index > 0) marginStart = LauncherTheme.dp(context, 8f)
                    topMargin = LauncherTheme.dp(context, 4f)
                }
            )
        }
        container.addView(iconRow)

        container.addView(
            sectionLabel("App Grid Columns", palette),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = LauncherTheme.dp(context, 20f) }
        )
        val columnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        listOf(4, 5).forEachIndexed { index, columns ->
            val pill = optionPill("$columns Columns", palette) {
                updateLocal { it.copy(gridColumns = columns) }
                prefs.updateGridColumns(columns)
                refreshSelections()
            }
            columnPills += columns to pill
            columnRow.addView(
                pill,
                LinearLayout.LayoutParams(0, LauncherTheme.dp(context, 44f), 1f).apply {
                    if (index > 0) marginStart = LauncherTheme.dp(context, 8f)
                    topMargin = LauncherTheme.dp(context, 4f)
                }
            )
        }
        container.addView(columnRow)

        container.addView(
            sectionLabel("Widgets", palette),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = LauncherTheme.dp(context, 20f) }
        )
        container.addView(
            widgetToggleRow(
                key = "clock",
                iconRes = R.drawable.ic_hl_clock,
                title = "Hero Clock",
                subtitle = "Date and time at a glance",
                palette = palette
            )
        )
        container.addView(
            widgetToggleRow(
                key = "telemetry",
                iconRes = R.drawable.ic_hl_cpu,
                title = "Device Telemetry",
                subtitle = "Battery, memory and storage",
                palette = palette
            )
        )
        container.addView(
            widgetToggleRow(
                key = "controls",
                iconRes = R.drawable.ic_hl_sliders_vertical,
                title = "Quick Controls",
                subtitle = "Flashlight, sound, Wi-Fi and Bluetooth",
                palette = palette
            )
        )
        container.addView(
            widgetToggleRow(
                key = "focus",
                iconRes = R.drawable.ic_hl_zap,
                title = "Focus Timer",
                subtitle = "Countdown timer on Home",
                palette = palette
            )
        )
        container.addView(
            primaryActionButton(
                iconRes = R.drawable.ic_hl_plus,
                title = "Add Android System Widget",
                palette = palette
            ) {
                onAddSystemWidget.invoke()
                dismiss()
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                LauncherTheme.dp(context, 48f)
            ).apply { topMargin = LauncherTheme.dp(context, 12f) }
        )

        // Hidden apps.
        val hiddenHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val hiddenLabel = sectionLabel("Hidden Apps", palette)
        hiddenLabel.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        hiddenHeader.addView(hiddenLabel)
        val countView = TextView(context).apply {
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            includeFontPadding = false
            setPadding(LauncherTheme.dp(context, 8f), 0, 0, 0)
        }
        hiddenCountView = countView
        hiddenHeader.addView(countView)
        container.addView(
            hiddenHeader,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = LauncherTheme.dp(context, 20f) }
        )

        val rowsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        hiddenRowsContainer = rowsContainer
        container.addView(rowsContainer)
        rebuildHiddenRows()

        container.addView(
            primaryActionButton(
                iconRes = R.drawable.ic_hl_home,
                title = "Set as Default Home Launcher",
                palette = palette
            ) {
                openDefaultLauncherSettings()
                dismiss()
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                LauncherTheme.dp(context, 48f)
            ).apply { topMargin = LauncherTheme.dp(context, 20f) }
        )

        refreshSelections()
    }

    private fun sectionLabel(text: String, palette: ThemePalette): TextView =
        TextView(context).apply {
            this.text = text
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            setTextColor(palette.textSecondary)
            includeFontPadding = false
        }

    private fun optionPill(
        label: String,
        palette: ThemePalette,
        textSizeSp: Float = 13.5f,
        onClick: () -> Unit
    ): TextView {
        val pill = TextView(context).apply {
            text = label
            textSize = textSizeSp
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            includeFontPadding = false
            minimumHeight = LauncherTheme.dp(context, 44f)
            isClickable = true
            isFocusable = true
            contentDescription = label
            setPadding(
                LauncherTheme.dp(context, 10f), 0,
                LauncherTheme.dp(context, 10f), 0
            )
            setOnClickListener { onClick() }
        }
        SpringMotion.attachPressSpring(pill, pressedScale = 0.95f)
        pill.background = LauncherTheme.pillSurface(context = context, palette = palette)
        pill.setTextColor(palette.textSecondary)
        return pill
    }

    private fun widgetToggleRow(
        key: String,
        iconRes: Int,
        title: String,
        subtitle: String,
        palette: ThemePalette
    ): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = LauncherTheme.dp(context, 56f)
            isClickable = true
            isFocusable = true
            contentDescription = "$title, switch"
        }

        val iconView = ImageView(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setImageDrawable(LauncherTheme.tintedIcon(context, iconRes, palette.textSecondary))
        }
        row.addView(
            iconView,
            LinearLayout.LayoutParams(
                LauncherTheme.dp(context, 22f),
                LauncherTheme.dp(context, 22f)
            ).apply { marginEnd = LauncherTheme.dp(context, 14f) }
        )

        val textColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val titleView = TextView(context).apply {
            text = title
            textSize = 15f
            setTextColor(palette.textPrimary)
            includeFontPadding = false
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        textColumn.addView(titleView)
        val subtitleView = TextView(context).apply {
            text = subtitle
            textSize = 12.5f
            setTextColor(palette.textSecondary)
            includeFontPadding = false
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        textColumn.addView(
            subtitleView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = LauncherTheme.dp(context, 2f) }
        )
        row.addView(
            textColumn,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )

        val toggle = HairlineToggle(context, palette).apply {
            contentDescription = "Toggle $title"
            onCheckedChanged = { checked ->
                updateLocal { config ->
                    when (key) {
                        "clock" -> config.copy(showClockWidget = checked)
                        "telemetry" -> config.copy(showTelemetryWidget = checked)
                        "controls" -> config.copy(showQuickControls = checked)
                        else -> config.copy(showFocusTimer = checked)
                    }
                }
                prefs.setWidgetVisible(key, checked)
            }
        }
        toggleViews[key] = toggle
        row.addView(
            toggle,
            LinearLayout.LayoutParams(
                LauncherTheme.dp(context, 52f),
                LauncherTheme.dp(context, 32f)
            )
        )
        row.setOnClickListener { toggle.performToggle() }
        SpringMotion.attachPressSpring(row, pressedScale = 0.98f, haptic = false)

        row.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            LauncherTheme.dp(context, 56f)
        )
        return row
    }

    private fun primaryActionButton(
        iconRes: Int,
        title: String,
        palette: ThemePalette,
        onClick: () -> Unit
    ): LinearLayout {
        val button = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = title
            background = LauncherTheme.pillSurface(
                context = context,
                palette = palette,
                fillColor = palette.accentSoft,
                strokeColor = palette.accent
            )
            setOnClickListener { onClick() }
        }
        SpringMotion.attachPressSpring(button, pressedScale = 0.97f)
        val iconView = ImageView(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setImageDrawable(LauncherTheme.tintedIcon(context, iconRes, palette.accent))
        }
        button.addView(
            iconView,
            LinearLayout.LayoutParams(
                LauncherTheme.dp(context, 20f),
                LauncherTheme.dp(context, 20f)
            ).apply { marginEnd = LauncherTheme.dp(context, 10f) }
        )
        val titleView = TextView(context).apply {
            text = title
            textSize = 14.5f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(palette.accent)
            includeFontPadding = false
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        button.addView(titleView)
        return button
    }

    private fun rebuildHiddenRows() {
        val rowsContainer = hiddenRowsContainer ?: return
        val palette = currentPalette
        val config = currentConfig
        cancelHiddenIconJobs()
        rowsContainer.removeAllViews()

        val hiddenApps = currentAllApps
            .filter { config != null && it.packageName in config.hiddenPackages }
            .sortedBy { it.sortKey }

        hiddenCountView?.apply {
            text = hiddenApps.size.toString()
            setTextColor(palette.accent)
            background = LauncherTheme.pillSurface(
                context = context,
                palette = palette,
                fillColor = palette.accentSoft,
                strokeColor = palette.accent
            )
            val horizontal = LauncherTheme.dp(context, 8f)
            setPadding(horizontal, LauncherTheme.dp(context, 3f), horizontal, LauncherTheme.dp(context, 3f))
            visibility = if (hiddenApps.isEmpty()) View.GONE else View.VISIBLE
        }

        if (hiddenApps.isEmpty()) {
            val empty = TextView(context).apply {
                text = "No hidden apps"
                textSize = 13.5f
                setTextColor(palette.textMuted)
                includeFontPadding = false
            }
            rowsContainer.addView(
                empty,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = LauncherTheme.dp(context, 8f) }
            )
            return
        }

        val scope = sheetScope
        val iconStyle = config?.iconStyle ?: IconStyle.SQUIRCLE
        for (entry in hiddenApps) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = LauncherTheme.dp(context, 48f)
                isClickable = true
                isFocusable = true
                contentDescription = "Unhide ${entry.label}"
                tag = entry.componentKey
                setOnClickListener {
                    prefs.setAppHidden(entry.packageName, false)
                    updateLocal { it.copy(hiddenPackages = it.hiddenPackages - entry.packageName) }
                    rebuildHiddenRows()
                }
            }
            SpringMotion.attachPressSpring(row, pressedScale = 0.97f)

            val iconView = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                tag = entry.componentKey
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val iconSizePx = LauncherTheme.dp(context, 36f)
            val cached = appRepository.getCachedIcon(entry, iconStyle, iconSizePx, palette.accent)
            if (cached != null) {
                iconView.setImageDrawable(cached)
            } else if (scope != null) {
                val job = scope.launch {
                    val drawable = appRepository.loadNormalizedIcon(
                        entry = entry,
                        iconStyle = iconStyle,
                        sizePx = iconSizePx,
                        accentColor = palette.accent
                    )
                    if (iconView.tag == entry.componentKey) {
                        iconView.setImageDrawable(drawable)
                    }
                }
                hiddenIconJobs += job
            }
            row.addView(
                iconView,
                LinearLayout.LayoutParams(
                    LauncherTheme.dp(context, 36f),
                    LauncherTheme.dp(context, 36f)
                ).apply { marginEnd = LauncherTheme.dp(context, 12f) }
            )

            val labelView = TextView(context).apply {
                text = entry.label
                textSize = 14.5f
                setTextColor(palette.textPrimary)
                includeFontPadding = false
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            row.addView(
                labelView,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )

            val restoreView = TextView(context).apply {
                text = "Unhide"
                textSize = 13f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(palette.accent)
                includeFontPadding = false
            }
            row.addView(restoreView)

            rowsContainer.addView(
                row,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    LauncherTheme.dp(context, 48f)
                ).apply { topMargin = LauncherTheme.dp(context, 4f) }
            )
        }
    }

    // ---------------------------------------------------------------- state sync

    private fun refreshSelections(animateToggles: Boolean = false) {
        val config = currentConfig ?: return
        val palette = currentPalette

        fun stylePill(pill: TextView, selected: Boolean) {
            pill.background = LauncherTheme.pillSurface(
                context = context,
                palette = palette,
                fillColor = if (selected) palette.accentSoft else palette.glassSurfaceElevated,
                strokeColor = if (selected) palette.accent else palette.hairlineStroke
            )
            pill.setTextColor(if (selected) palette.accent else palette.textSecondary)
        }

        for ((style, pill) in surfacePills) stylePill(pill, style == config.surfaceStyle)
        for ((style, pill) in iconPills) stylePill(pill, style == config.iconStyle)
        for ((columns, pill) in columnPills) stylePill(pill, columns == config.gridColumns)

        toggleViews["clock"]?.setChecked(config.showClockWidget, animate = animateToggles)
        toggleViews["telemetry"]?.setChecked(config.showTelemetryWidget, animate = animateToggles)
        toggleViews["controls"]?.setChecked(config.showQuickControls, animate = animateToggles)
        toggleViews["focus"]?.setChecked(config.showFocusTimer, animate = animateToggles)
    }

    private fun updateLocal(transform: (LauncherConfig) -> LauncherConfig) {
        val current = currentConfig ?: return
        currentConfig = transform(current)
    }

    private fun openDefaultLauncherSettings() {
        val homeIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_HOME_SETTINGS)
        } else {
            Intent(Settings.ACTION_SETTINGS)
        }
        homeIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(homeIntent)
            return
        } catch (_: ActivityNotFoundException) {
            // Fall through to the general settings page.
        } catch (_: SecurityException) {
            // Fall through to the general settings page.
        }
        val fallback = Intent(Settings.ACTION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(fallback)
        } catch (_: ActivityNotFoundException) {
            // No settings app can handle this; nothing more to do.
        } catch (_: SecurityException) {
            // Best-effort only.
        }
    }

    private fun cancelHiddenIconJobs() {
        hiddenIconJobs.forEach { it.cancel() }
        hiddenIconJobs.clear()
    }

    private fun cancelSheetWork() {
        cancelHiddenIconJobs()
        sheetScope?.cancel()
        sheetScope = null
    }

    private companion object {
        const val SHEET_DIM_AMOUNT = 0.55f
        const val CARD_HEIGHT_FRACTION = 0.88f
    }
}

/**
 * Crisp Hairline toggle pill: a 52×32dp pill track with a 24dp thumb that
 * springs between its ends. Programmatic [setChecked] never fires the callback.
 */
private class HairlineToggle(
    context: Context,
    palette: ThemePalette
) : FrameLayout(context) {

    var onCheckedChanged: ((Boolean) -> Unit)? = null

    private var palette: ThemePalette = palette
    private var checked: Boolean = false

    private val thumbView: View = View(context).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    init {
        isClickable = true
        isFocusable = true
        setOnClickListener { performToggle() }
        addView(
            thumbView,
            LayoutParams(
                LauncherTheme.dp(context, 24f),
                LauncherTheme.dp(context, 24f),
                Gravity.START or Gravity.CENTER_VERTICAL
            ).apply {
                leftMargin = LauncherTheme.dp(context, 4f)
            }
        )
        applyStyle(animate = false)
    }

    fun performToggle() {
        checked = !checked
        applyStyle(animate = true)
        onCheckedChanged?.invoke(checked)
    }

    fun setChecked(value: Boolean, animate: Boolean = true) {
        if (checked == value && animate) {
            applyStyle(animate = true)
            return
        }
        checked = value
        applyStyle(animate = animate)
    }

    fun applyPalette(palette: ThemePalette) {
        this.palette = palette
        applyStyle(animate = false)
    }

    fun isChecked(): Boolean = checked

    private fun applyStyle(animate: Boolean) {
        background = LauncherTheme.pillSurface(
            context = context,
            palette = palette,
            fillColor = if (checked) palette.accentSoft else palette.glassSurfaceElevated,
            strokeColor = if (checked) palette.accent else palette.hairlineStroke
        )
        thumbView.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (checked) palette.accent else palette.textMuted)
        }
        val targetX = if (checked) LauncherTheme.dpF(context, THUMB_TRAVEL_DP) else 0f
        if (animate && !SpringMotion.isReducedMotion(context)) {
            SpringMotion.springTo(thumbView, DynamicAnimation.TRANSLATION_X, targetX)
        } else {
            thumbView.translationX = targetX
        }
    }

    private companion object {
        const val THUMB_TRAVEL_DP = 20f
    }
}
