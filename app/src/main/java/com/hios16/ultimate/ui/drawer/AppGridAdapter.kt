package com.hios16.ultimate.ui.drawer

import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.hios16.ultimate.data.AppEntry
import com.hios16.ultimate.data.AppRepository
import com.hios16.ultimate.data.IconStyle
import com.hios16.ultimate.ui.motion.SpringMotion
import com.hios16.ultimate.ui.theme.LauncherTheme
import com.hios16.ultimate.ui.theme.ThemePalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * High-performance, recycled app tile grid.
 *
 * Icon loading contract:
 * - The cached icon ([AppRepository.getCachedIcon]) is always checked first.
 * - On a cache miss a job is launched on [scope], stored on the ViewHolder,
 *   cancelled on rebind/recycle, and guarded by a stale-tag check
 *   ([AppViewHolder.boundKey]) so a recycled tile never shows another app's icon.
 * - No PackageManager work or icon decoding ever happens on the main thread here.
 */
class AppGridAdapter(
    private var appRepository: AppRepository,
    scope: CoroutineScope,
    palette: ThemePalette,
    iconStyle: IconStyle,
    private val onAppClick: (AppEntry) -> Unit,
    private val onAppLongClick: (AppEntry) -> Unit
) : ListAdapter<AppEntry, AppGridAdapter.AppViewHolder>(DIFF) {

    private var adapterScope: CoroutineScope = scope
    private var stylePalette: ThemePalette = palette
    private var styleIconStyle: IconStyle = iconStyle

    init {
        setHasStableIds(true)
    }

    /** Re-points async icon loads at a new scope (e.g. a fresh drawer bind). */
    fun setScope(scope: CoroutineScope) {
        adapterScope = scope
    }

    /** Re-points async icon loads at a shared repository (e.g. the host's instance). */
    fun updateRepository(appRepository: AppRepository) {
        this.appRepository = appRepository
        notifyDataSetChanged()
    }

    /** Applies a new palette / icon style, rebinding tiles only when something changed. */
    fun updateStyle(palette: ThemePalette, iconStyle: IconStyle) {
        if (stylePalette == palette && styleIconStyle == iconStyle) return
        stylePalette = palette
        styleIconStyle = iconStyle
        notifyDataSetChanged()
    }

    override fun getItemId(position: Int): Long =
        getItem(position).componentKey.hashCode().toLong()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppViewHolder {
        val context = parent.context
        val tile = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            isFocusable = true
            minimumHeight = LauncherTheme.dp(context, 88f)
            setPadding(
                LauncherTheme.dp(context, 4f),
                LauncherTheme.dp(context, 10f),
                LauncherTheme.dp(context, 4f),
                LauncherTheme.dp(context, 8f)
            )
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val iconView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        tile.addView(
            iconView,
            LinearLayout.LayoutParams(
                LauncherTheme.dp(context, ICON_SIZE_DP),
                LauncherTheme.dp(context, ICON_SIZE_DP)
            )
        )

        val labelView = TextView(context).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            textSize = LABEL_TEXT_SP
            includeFontPadding = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        tile.addView(
            labelView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = LauncherTheme.dp(context, 6f) }
        )

        // Attached once per created tile; SpringMotion never consumes the event,
        // so the click / long-click listeners below keep working.
        SpringMotion.attachPressSpring(tile, pressedScale = 0.92f)

        return AppViewHolder(tile, iconView, labelView)
    }

    override fun onBindViewHolder(holder: AppViewHolder, position: Int) {
        val entry = getItem(position)
        holder.iconJob?.cancel()
        holder.iconJob = null
        holder.boundKey = entry.componentKey
        holder.boundEntry = entry

        holder.labelView.text = entry.label
        holder.labelView.setTextColor(stylePalette.textPrimary)
        // Subtle dark shadow keeps labels readable over bright wallpapers.
        holder.labelView.setShadowLayer(4f, 0f, 1.5f, Color.BLACK)
        holder.itemView.contentDescription = entry.label

        holder.itemView.setOnClickListener { onAppClick(entry) }
        holder.itemView.setOnLongClickListener {
            onAppLongClick(entry)
            true
        }

        val iconSizePx = LauncherTheme.dp(holder.itemView.context, ICON_SIZE_DP)
        val cached = appRepository.getCachedIcon(entry, styleIconStyle, iconSizePx, stylePalette.accent)
        if (cached != null) {
            holder.iconView.setImageDrawable(cached)
        } else {
            holder.iconView.setImageDrawable(null)
            val boundKey = entry.componentKey
            val accent = stylePalette.accent
            val style = styleIconStyle
            holder.iconJob = adapterScope.launch {
                val drawable = appRepository.loadNormalizedIcon(
                    entry = entry,
                    iconStyle = style,
                    sizePx = iconSizePx,
                    accentColor = accent
                )
                if (holder.boundKey == boundKey) {
                    holder.iconView.setImageDrawable(drawable)
                }
            }
        }
    }

    override fun onViewRecycled(holder: AppViewHolder) {
        holder.iconJob?.cancel()
        holder.iconJob = null
        holder.boundKey = null
        holder.boundEntry = null
        holder.iconView.setImageDrawable(null)
        super.onViewRecycled(holder)
    }

    /**
     * Index of the first entry for [letter] (`#` for non A–Z labels), or the first
     * entry of the next available letter when there is no exact match. `-1` when
     * the list is empty or the letter is past the last available entry.
     */
    fun findFirstIndexForLetter(letter: Char): Int {
        if (currentList.isEmpty()) return -1
        val target = letter.uppercaseChar()
        fun initialOf(entry: AppEntry): Char {
            val c = entry.sortKey.firstOrNull()?.uppercaseChar() ?: return '#'
            return if (c in 'A'..'Z') c else '#'
        }
        if (target == '#') {
            val hashIndex = currentList.indexOfFirst { initialOf(it) == '#' }
            return if (hashIndex >= 0) hashIndex else 0
        }
        val exact = currentList.indexOfFirst { initialOf(it) == target }
        if (exact >= 0) return exact
        return currentList.indexOfFirst {
            val initial = initialOf(it)
            initial != '#' && initial > target
        }
    }

    class AppViewHolder(
        itemView: View,
        val iconView: ImageView,
        val labelView: TextView
    ) : RecyclerView.ViewHolder(itemView) {
        var boundKey: String? = null
        var boundEntry: AppEntry? = null
        var iconJob: Job? = null
    }

    companion object {
        private const val ICON_SIZE_DP = 52f
        private const val LABEL_TEXT_SP = 11.5f

        val DIFF: DiffUtil.ItemCallback<AppEntry> = object : DiffUtil.ItemCallback<AppEntry>() {
            override fun areItemsTheSame(oldItem: AppEntry, newItem: AppEntry): Boolean =
                oldItem.componentKey == newItem.componentKey

            override fun areContentsTheSame(oldItem: AppEntry, newItem: AppEntry): Boolean =
                oldItem == newItem
        }
    }
}
