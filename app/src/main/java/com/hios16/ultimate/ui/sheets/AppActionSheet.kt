package com.hios16.ultimate.ui.sheets

import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.dynamicanimation.animation.DynamicAnimation
import com.hios16.ultimate.R
import com.hios16.ultimate.data.AppEntry
import com.hios16.ultimate.data.AppRepository
import com.hios16.ultimate.data.LauncherConfig
import com.hios16.ultimate.data.LauncherPrefs
import com.hios16.ultimate.ui.icons.HairlineIconPack
import com.hios16.ultimate.ui.motion.SpringMotion
import com.hios16.ultimate.ui.theme.LauncherTheme
import com.hios16.ultimate.ui.theme.ThemePalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Hairline glass action sheet for a single app: pin/unpin (dock + home
 * favorites), hide/unhide, app info and uninstall. Pin/hide actions write
 * straight through [LauncherPrefs] and dismiss; info/uninstall launch the
 * standard Android intents.
 */
class AppActionSheet(
    private val context: Context,
    private val prefs: LauncherPrefs
) {

    private var dialog: Dialog? = null
    private var cardView: LinearLayout? = null
    private var iconJob: Job? = null

    /**
     * Shows the sheet for [entry] using the current [config]/[palette] to
     * render pin states, loading the app icon asynchronously via [appRepository].
     */
    fun show(
        entry: AppEntry,
        config: LauncherConfig,
        palette: ThemePalette,
        appRepository: AppRepository,
        scope: CoroutineScope
    ) {
        dismiss()

        val root = FrameLayout(context).apply {
            setOnClickListener { dismiss() }
        }
        val card = buildCard(entry, config, palette, appRepository, scope)
        cardView = card
        val side = LauncherTheme.dp(context, 12f)
        val cardParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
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

        val created = Dialog(context, android.R.style.Theme_Translucent_NoTitleBar).apply {
            setContentView(root)
            setCanceledOnTouchOutside(true)
            setOnDismissListener {
                iconJob?.cancel()
                iconJob = null
                cardView = null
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

    fun dismiss() {
        dialog?.dismiss()
        dialog = null
    }

    fun isShowing(): Boolean = dialog?.isShowing == true

    private fun buildCard(
        entry: AppEntry,
        config: LauncherConfig,
        palette: ThemePalette,
        appRepository: AppRepository,
        scope: CoroutineScope
    ): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = LauncherTheme.glassCard(
                context = context,
                palette = palette,
                radiusDp = 28f,
                elevated = true
            )
            val horizontal = LauncherTheme.dp(context, 20f)
            setPadding(
                horizontal,
                LauncherTheme.dp(context, 14f),
                horizontal,
                LauncherTheme.dp(context, 14f)
            )
            // Consume taps so they do not fall through to the dismiss root.
            isClickable = true
            setOnClickListener { }
        }

        // Drag handle.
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
        card.addView(
            handleRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        // Header: icon + title + package.
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val iconView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            tag = entry.componentKey
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        loadHeaderIcon(entry, config, palette, appRepository, scope, iconView)
        header.addView(
            iconView,
            LinearLayout.LayoutParams(
                LauncherTheme.dp(context, 52f),
                LauncherTheme.dp(context, 52f)
            ).apply { marginEnd = LauncherTheme.dp(context, 14f) }
        )

        val textColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val titleView = TextView(context).apply {
            text = entry.label
            textSize = 17f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(palette.textPrimary)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            includeFontPadding = false
        }
        textColumn.addView(titleView)
        val packageView = TextView(context).apply {
            text = entry.packageName
            textSize = 12.5f
            setTextColor(palette.textSecondary)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            includeFontPadding = false
        }
        textColumn.addView(
            packageView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = LauncherTheme.dp(context, 3f) }
        )
        header.addView(
            textColumn,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        card.addView(
            header,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = LauncherTheme.dp(context, 16f) }
        )

        // Hairline divider.
        val divider = View(context).apply {
            setBackgroundColor(palette.hairlineStroke)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        card.addView(
            divider,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                LauncherTheme.dp(context, 1f)
            ).apply {
                topMargin = LauncherTheme.dp(context, 16f)
                bottomMargin = LauncherTheme.dp(context, 8f)
            }
        )

        val inDock = entry.packageName in config.dockPackages
        val isFavorite = entry.packageName in config.homeFavoritePackages
        val isHidden = entry.packageName in config.hiddenPackages

        card.addView(
            actionRow(
                palette = palette,
                outlineRes = R.drawable.ic_hl_pin,
                solidRes = R.drawable.ic_hl_pin_solid,
                active = inDock,
                title = if (inDock) "Unpin from Dock" else "Pin to Dock",
                danger = false,
                onClick = {
                    prefs.toggleDockPackage(entry.packageName)
                    dismiss()
                }
            )
        )
        card.addView(
            actionRow(
                palette = palette,
                outlineRes = R.drawable.ic_hl_star,
                solidRes = R.drawable.ic_hl_star_solid,
                active = isFavorite,
                title = if (isFavorite) "Unpin from Home Favorites" else "Pin to Home Favorites",
                danger = false,
                onClick = {
                    prefs.toggleHomeFavorite(entry.packageName)
                    dismiss()
                }
            )
        )
        card.addView(
            actionRow(
                palette = palette,
                outlineRes = R.drawable.ic_hl_eye_off,
                solidRes = null,
                active = false,
                title = if (isHidden) "Unhide App" else "Hide App",
                danger = false,
                onClick = {
                    prefs.setAppHidden(entry.packageName, !isHidden)
                    dismiss()
                }
            )
        )
        card.addView(
            actionRow(
                palette = palette,
                outlineRes = R.drawable.ic_hl_info,
                solidRes = null,
                active = false,
                title = "App Info",
                danger = false,
                onClick = {
                    launchIntent(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.parse("package:${entry.packageName}")
                        }
                    )
                    dismiss()
                }
            )
        )
        card.addView(
            actionRow(
                palette = palette,
                outlineRes = R.drawable.ic_hl_trash,
                solidRes = null,
                active = false,
                title = "Uninstall",
                danger = true,
                onClick = {
                    launchIntent(
                        Intent(Intent.ACTION_DELETE).apply {
                            data = Uri.parse("package:${entry.packageName}")
                        }
                    )
                    dismiss()
                }
            )
        )

        return card
    }

    private fun loadHeaderIcon(
        entry: AppEntry,
        config: LauncherConfig,
        palette: ThemePalette,
        appRepository: AppRepository,
        scope: CoroutineScope,
        iconView: ImageView
    ) {
        val iconSizePx = LauncherTheme.dp(context, 52f)
        val cached = appRepository.getCachedIcon(entry, config.iconStyle, iconSizePx, palette.accent)
        if (cached != null) {
            iconView.setImageDrawable(cached)
            return
        }
        iconJob = scope.launch {
            val drawable = appRepository.loadNormalizedIcon(
                entry = entry,
                iconStyle = config.iconStyle,
                sizePx = iconSizePx,
                accentColor = palette.accent
            )
            if (iconView.tag == entry.componentKey) {
                iconView.setImageDrawable(drawable)
            }
        }
    }

    private fun actionRow(
        palette: ThemePalette,
        outlineRes: Int,
        solidRes: Int?,
        active: Boolean,
        title: String,
        danger: Boolean,
        onClick: () -> Unit
    ): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = LauncherTheme.dp(context, 52f)
            isClickable = true
            isFocusable = true
            contentDescription = title
            setPadding(
                LauncherTheme.dp(context, 8f), 0,
                LauncherTheme.dp(context, 8f), 0
            )
            setOnClickListener { onClick() }
        }
        SpringMotion.attachPressSpring(row, pressedScale = 0.97f)

        val iconTint = when {
            danger -> palette.statusAlert
            active -> palette.accent
            else -> palette.textPrimary
        }
        val iconView = ImageView(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setImageDrawable(
                HairlineIconPack.dualStateDrawable(
                    context = context,
                    outlineRes = outlineRes,
                    solidRes = solidRes,
                    active = active,
                    tint = iconTint
                )
            )
        }
        row.addView(
            iconView,
            LinearLayout.LayoutParams(
                LauncherTheme.dp(context, 22f),
                LauncherTheme.dp(context, 22f)
            ).apply { marginEnd = LauncherTheme.dp(context, 16f) }
        )

        val titleView = TextView(context).apply {
            text = title
            textSize = 15.5f
            includeFontPadding = false
            setTextColor(if (danger) palette.statusAlert else palette.textPrimary)
        }
        row.addView(
            titleView,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )

        row.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            LauncherTheme.dp(context, 52f)
        )
        return row
    }

    private fun launchIntent(intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            // Nothing on this device handles the intent; the sheet simply closes.
        } catch (_: SecurityException) {
            // Best-effort only.
        }
    }

    private companion object {
        const val SHEET_DIM_AMOUNT = 0.55f
    }
}
