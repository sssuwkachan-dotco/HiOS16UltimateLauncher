package com.hios16.ultimate.ui.widgets

import android.app.Activity
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.hios16.ultimate.R
import com.hios16.ultimate.ui.motion.SpringMotion
import com.hios16.ultimate.ui.theme.LauncherTheme
import com.hios16.ultimate.ui.theme.ThemePalette
import java.util.Locale

/**
 * Sleek 3-column bento card with 100% REAL device telemetry:
 * Battery ([Intent.ACTION_BATTERY_CHANGED]), RAM
 * ([ActivityManager.MemoryInfo]) and Storage ([StatFs]).
 *
 * Zero fake numbers, zero polling — battery updates arrive via the
 * sticky/system broadcast only. RAM/Storage refresh on listen-start
 * and on tap.
 */
class TelemetryWidget @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    private var palette: ThemePalette? = null
    private var isListening: Boolean = false

    // Battery column
    private val batteryRing = TelemetryRingView(context)
    private val batteryIconView = ImageView(context)
    private val batteryValueView = TextView(context)
    private val batterySubView = TextView(context)

    // Memory column
    private val memoryRing = TelemetryRingView(context)
    private val memoryIconView = ImageView(context)
    private val memoryValueView = TextView(context)
    private val memorySubView = TextView(context)

    // Storage column
    private val storageRing = TelemetryRingView(context)
    private val storageIconView = ImageView(context)
    private val storageValueView = TextView(context)
    private val storageSubView = TextView(context)

    private var batteryCharging: Boolean = false
    private val dividers = mutableListOf<View>()

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(receivedContext: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_BATTERY_CHANGED) {
                updateBattery(intent)
            }
        }
    }

    init {
        orientation = LinearLayout.HORIZONTAL
        val pad = dp(16f)
        setPadding(pad, dp(14f), pad, dp(14f))
        isClickable = true
        isFocusable = true
        contentDescription = "Device telemetry. Tap to refresh. Long press for battery settings."

        addColumn(
            batteryRing, batteryIconView, batteryValueView, batterySubView,
            label = "BATTERY"
        )
        addSpacer()
        addColumn(
            memoryRing, memoryIconView, memoryValueView, memorySubView,
            label = "MEMORY"
        )
        addSpacer()
        addColumn(
            storageRing, storageIconView, storageValueView, storageSubView,
            label = "STORAGE"
        )

        setOnClickListener {
            SpringMotion.tickHaptic(this)
            refreshMemoryAndStorage()
        }
        setOnLongClickListener {
            SpringMotion.tickHaptic(this)
            openBatterySettings()
            true
        }
        SpringMotion.attachPressSpring(this, pressedScale = 0.98f)

        applyPlaceholders()
    }

    // ---- Layout helpers ------------------------------------------------------

    private fun addColumn(
        ring: TelemetryRingView,
        iconView: ImageView,
        valueView: TextView,
        subView: TextView,
        label: String
    ) {
        val ringSize = dp(62f)
        ring.layoutParams = FrameLayout.LayoutParams(ringSize, ringSize)
        ring.setStrokeWidthPx(LauncherTheme.dpF(context, 4.5f))

        iconView.apply {
            layoutParams = FrameLayout.LayoutParams(dp(22f), dp(22f), Gravity.CENTER)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        val ringFrame = FrameLayout(context).apply {
            layoutParams = LayoutParams(ringSize, ringSize).apply { gravity = Gravity.CENTER_HORIZONTAL }
            addView(ring)
            addView(iconView)
        }

        val labelView = TextView(context).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            if (Build.VERSION.SDK_INT >= 26) letterSpacing = 0.12f
            setTextColor(Color.parseColor("#A9B4C7"))
            gravity = Gravity.CENTER
        }

        valueView.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            maxLines = 1
            if (Build.VERSION.SDK_INT >= 21) fontFeatureSettings = "tnum"
        }
        subView.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(Color.parseColor("#A9B4C7"))
            gravity = Gravity.CENTER
            maxLines = 1
            if (Build.VERSION.SDK_INT >= 21) fontFeatureSettings = "tnum"
        }

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(ringFrame)
            addView(labelView, LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8f) })
            addView(valueView, LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2f) })
            addView(subView, LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(1f) })
        }
        addView(column, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        // Retain label refs for palette updates via view tags on the column.
        column.tag = labelView
    }

    private fun addSpacer() {
        // 1dp hairline vertical divider between columns.
        val divider = View(context).apply {
            setBackgroundColor(Color.parseColor("#24FFFFFF"))
        }
        dividers += divider
        addView(divider, LayoutParams(dp(1f), dp(96f)).apply {
            leftMargin = dp(10f)
            rightMargin = dp(10f)
            gravity = Gravity.CENTER_VERTICAL
        })
    }

    private fun applyPlaceholders() {
        batteryValueView.text = "—"
        batterySubView.text = ""
        memoryValueView.text = "—"
        memorySubView.text = ""
        storageValueView.text = "—"
        storageSubView.text = ""
    }

    // ---- Palette -------------------------------------------------------------

    fun applyPalette(palette: ThemePalette) {
        this.palette = palette
        background = LauncherTheme.glassCard(context, palette, radiusDp = 24f)
        fun styleText(view: TextView, primary: Boolean) {
            view.setTextColor(if (primary) palette.textPrimary else palette.textSecondary)
        }
        styleText(batteryValueView, true); styleText(batterySubView, false)
        styleText(memoryValueView, true); styleText(memorySubView, false)
        styleText(storageValueView, true); styleText(storageSubView, false)
        // Column labels are tagged on their parent columns.
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            (child.tag as? TextView)?.setTextColor(palette.textSecondary)
        }
        for (divider in dividers) {
            divider.setBackgroundColor(palette.hairlineStroke)
        }
        applyRingColors()
        updateBatteryIcon()
        memoryIconView.setImageDrawable(
            LauncherTheme.tintedIcon(context, R.drawable.ic_hl_cpu, palette.textSecondary)
        )
        storageIconView.setImageDrawable(
            LauncherTheme.tintedIcon(context, R.drawable.ic_hl_hard_drive, palette.textSecondary)
        )
        refreshMemoryAndStorage()
    }

    private fun applyRingColors() {
        val p = palette ?: return
        batteryRing.setColors(p.hairlineStrokeStrong, batteryRingColor(null))
        memoryRing.setColors(p.hairlineStrokeStrong, currentMemoryRingColor())
        storageRing.setColors(p.hairlineStrokeStrong, p.accent)
    }

    // Ring fractions kept for recoloring on palette change.
    private var lastBatteryFraction: Float? = null
    private var lastMemoryFraction: Float? = null

    private fun batteryRingColor(fraction: Float?): Int {
        val p = palette ?: return Color.WHITE
        val f = fraction ?: lastBatteryFraction ?: return p.accent
        return when {
            f <= 0.15f -> p.statusAlert
            f <= 0.30f -> p.statusWarn
            else -> p.accent
        }
    }

    private fun currentMemoryRingColor(): Int {
        val p = palette ?: return Color.WHITE
        val f = lastMemoryFraction ?: return p.accent
        return if (f >= 0.90f) p.statusAlert else p.accent
    }

    // ---- Lifecycle -------------------------------------------------------------

    fun startListening() {
        if (isListening) return
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val sticky: Intent? = try {
            ContextCompat.registerReceiver(
                context, batteryReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } catch (_: Exception) {
            try {
                @Suppress("DEPRECATION")
                context.registerReceiver(batteryReceiver, filter)
            } catch (_: Exception) {
                null
            }
        }
        isListening = true
        // Sticky intent gives us current battery state immediately.
        val initial = sticky ?: readStickyBatteryIntent()
        if (initial != null) updateBattery(initial)
        refreshMemoryAndStorage()
    }

    fun stopListening() {
        if (!isListening) return
        try {
            context.unregisterReceiver(batteryReceiver)
        } catch (ignored: Exception) {
            // Already unregistered.
        }
        isListening = false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startListening()
    }

    override fun onDetachedFromWindow() {
        stopListening()
        super.onDetachedFromWindow()
    }

    private fun readStickyBatteryIntent(): Intent? {
        return try {
            @Suppress("DEPRECATION")
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (e: Exception) {
            null
        }
    }

    // ---- Real telemetry --------------------------------------------------------

    private fun updateBattery(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val status = intent.getIntExtra(
            BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN
        )
        val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)

        batteryCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        if (level >= 0 && scale > 0) {
            val fraction = (level.toFloat() / scale.toFloat()).coerceIn(0f, 1f)
            lastBatteryFraction = fraction
            batteryRing.setColors(
                palette?.hairlineStrokeStrong ?: Color.parseColor("#24FFFFFF"),
                batteryRingColor(fraction)
            )
            batteryRing.setProgress(fraction, animate = true)
            val pct = (fraction * 100f).toInt()
            batteryValueView.text = "$pct%"
            val tempText = if (tempTenths != Int.MIN_VALUE) {
                String.format(Locale.getDefault(), "%.1f°C", tempTenths / 10f)
            } else {
                ""
            }
            val stateText = when (status) {
                BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
                BatteryManager.BATTERY_STATUS_FULL -> "Full"
                BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
                else -> if (batteryCharging) "Charging" else ""
            }
            batterySubView.text = listOf(stateText, tempText)
                .filter { it.isNotEmpty() }
                .joinToString(" · ")
            contentDescription =
                "Battery $pct percent${if (batteryCharging) ", charging" else ""}. " +
                    "Tap to refresh. Long press for battery settings."
        }
        updateBatteryIcon()
    }

    private fun updateBatteryIcon() {
        val p = palette ?: return
        val resId = if (batteryCharging) {
            R.drawable.ic_hl_zap_solid
        } else {
            R.drawable.ic_hl_battery
        }
        val tint = if (batteryCharging) p.accent else p.textSecondary
        batteryIconView.setImageDrawable(
            LauncherTheme.tintedIcon(context, resId, tint)
        )
    }

    private fun refreshMemoryAndStorage() {
        updateMemory()
        updateStorage()
    }

    private fun updateMemory() {
        try {
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val info = ActivityManager.MemoryInfo()
            manager?.getMemoryInfo(info) ?: return
            val total = info.totalMem
            if (total <= 0L) return
            val used = (total - info.availMem).coerceAtLeast(0L)
            val fraction = (used.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            lastMemoryFraction = fraction
            memoryRing.setColors(
                palette?.hairlineStrokeStrong ?: Color.parseColor("#24FFFFFF"),
                currentMemoryRingColor()
            )
            memoryRing.setProgress(fraction, animate = true)
            memoryValueView.text = formatGb(used)
            memorySubView.text = "of ${formatGb(total)}"
        } catch (e: Exception) {
            // Telemetry is best-effort; keep last real values on screen.
        }
    }

    private fun updateStorage() {
        try {
            val statFs = StatFs(Environment.getDataDirectory().path)
            val total = statFs.totalBytes
            if (total <= 0L) return
            val free = statFs.availableBytes.coerceIn(0L, total)
            val used = total - free
            val fraction = (used.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            storageRing.setProgress(fraction, animate = true)
            storageValueView.text = formatGb(free)
            storageSubView.text = "free of ${formatGb(total)}"
        } catch (e: Exception) {
            // Keep last real values.
        }
    }

    private fun formatGb(bytes: Long): String {
        val gb = bytes / 1_000_000_000.0
        return if (gb >= 100.0) {
            String.format(Locale.getDefault(), "%.0f GB", gb)
        } else {
            String.format(Locale.getDefault(), "%.1f GB", gb)
        }
    }

    // ---- Intents -----------------------------------------------------------------

    private fun openBatterySettings() {
        val attempts = listOf(
            Intent(Intent.ACTION_POWER_USAGE_SUMMARY),
            Intent("android.settings.BATTERY_SAVER_SETTINGS"),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (candidate in attempts) {
            if (launchIntent(candidate)) return
        }
    }

    private fun launchIntent(intent: Intent): Boolean {
        if (context !is Activity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun dp(value: Float): Int = LauncherTheme.dp(context, value)
}
