package com.hios16.ultimate.ui.widgets

import android.app.Activity
import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.text.format.DateFormat
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.hios16.ultimate.R
import com.hios16.ultimate.ui.icons.HairlineIconPack
import com.hios16.ultimate.ui.motion.SpringMotion
import com.hios16.ultimate.ui.theme.LauncherTheme
import com.hios16.ultimate.ui.theme.ThemePalette
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Flagship HiOS 16 Hero Clock & At-a-Glance widget.
 *
 * Live updates come exclusively from [Intent.ACTION_TIME_TICK] /
 * [Intent.ACTION_TIME_CHANGED] / [Intent.ACTION_TIMEZONE_CHANGED] —
 * zero polling, zero battery drain while idle. The Next Alarm pill is
 * read from the real [AlarmManager.nextAlarmClock] and hidden cleanly
 * when no alarm is set (never faked).
 */
class ClockHeroWidget @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    private var palette: ThemePalette? = null
    private var isListening: Boolean = false

    // ---- Views -------------------------------------------------------------
    private val clockIconView = ImageView(context)
    private val eyebrowLabel = TextView(context)
    private val timeTextView = TextView(context)
    private val amPmTextView = TextView(context)
    private val calendarIconView = ImageView(context)
    private val dateTextView = TextView(context)
    private val dateRow = LinearLayout(context)
    private val alarmPill = LinearLayout(context)
    private val alarmIconView = ImageView(context)
    private val alarmTextView = TextView(context)

    // ---- Formatters (reused; time-zone refreshed on broadcast) -------------
    private var timeFormatter: SimpleDateFormat? = null
    private val dateFormatter = SimpleDateFormat("EEEE · d MMM", Locale.getDefault())
    private val alarmTimeFormatter = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val alarmTimeFormatter12 = SimpleDateFormat("h:mm a", Locale.getDefault())

    private val timeReceiver = object : BroadcastReceiver() {
        override fun onReceive(receivedContext: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_TIMEZONE_CHANGED -> {
                    val tz = TimeZone.getDefault()
                    dateFormatter.timeZone = tz
                    alarmTimeFormatter.timeZone = tz
                    alarmTimeFormatter12.timeZone = tz
                    timeFormatter = null
                }
            }
            refresh()
        }
    }

    init {
        orientation = LinearLayout.VERTICAL
        val pad = dp(20f)
        setPadding(pad, dp(18f), pad, dp(18f))
        isClickable = false

        // Eyebrow row: hairline clock icon + quiet label.
        clockIconView.layoutParams = LayoutParams(dp(16f), dp(16f))
        eyebrowLabel.apply {
            text = "AT A GLANCE"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            if (Build.VERSION.SDK_INT >= 26) letterSpacing = 0.14f
            setTextColor(Color.parseColor("#A9B4C7"))
        }
        val eyebrowRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(clockIconView)
            addView(eyebrowLabel, LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(7f) })
        }
        addView(eyebrowRow)

        // Hero time row: big time + smaller AM/PM anchored to baseline end.
        timeTextView.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 56f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setTextColor(Color.WHITE)
            includeFontPadding = false
            if (Build.VERSION.SDK_INT >= 21) {
                // Tabular numerals: digits never jitter as the minute changes.
                fontFeatureSettings = "tnum"
            }
            setOnClickListener {
                SpringMotion.tickHaptic(this@ClockHeroWidget)
                openClockApp()
            }
            contentDescription = "Clock. Tap to open clock app."
        }
        amPmTextView.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.parseColor("#A9B4C7"))
            if (Build.VERSION.SDK_INT >= 21) fontFeatureSettings = "tnum"
            setPadding(dp(6f), 0, 0, dp(10f))
        }
        SpringMotion.attachPressSpring(timeTextView)
        val timeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            addView(timeTextView, LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6f) })
            addView(amPmTextView, LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT
            ))
        }
        addView(timeRow)

        // Date row (tap -> system calendar).
        calendarIconView.layoutParams = LayoutParams(dp(15f), dp(15f))
        dateTextView.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.parseColor("#F4F6FA"))
        }
        dateRow.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            minimumHeight = dp(44f)
            addView(calendarIconView)
            addView(dateTextView, LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(7f) })
            setOnClickListener {
                SpringMotion.tickHaptic(this@ClockHeroWidget)
                openCalendarApp()
            }
            contentDescription = "Date. Tap to open calendar."
        }
        SpringMotion.attachPressSpring(dateRow)
        addView(dateRow, LayoutParams(
            LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(2f) })

        // Next-alarm pill (hidden entirely when no real alarm exists).
        alarmIconView.layoutParams = LayoutParams(dp(14f), dp(14f))
        alarmTextView.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.parseColor("#F4F6FA"))
            if (Build.VERSION.SDK_INT >= 21) fontFeatureSettings = "tnum"
        }
        alarmPill.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(8f), dp(14f), dp(8f))
            isClickable = true
            isFocusable = true
            minimumHeight = dp(44f)
            addView(alarmIconView)
            addView(alarmTextView, LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(7f) })
            setOnClickListener {
                SpringMotion.tickHaptic(this@ClockHeroWidget)
                openClockApp()
            }
            contentDescription = "Next alarm. Tap to open clock app."
        }
        SpringMotion.attachPressSpring(alarmPill)
        addView(alarmPill, LayoutParams(
            LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10f) })
        alarmPill.visibility = View.GONE

        refresh()
    }

    // ---- Palette -----------------------------------------------------------

    fun applyPalette(palette: ThemePalette) {
        this.palette = palette
        background = LauncherTheme.glassCard(context, palette, radiusDp = 24f)
        eyebrowLabel.setTextColor(palette.textSecondary)
        timeTextView.setTextColor(palette.textPrimary)
        amPmTextView.setTextColor(palette.textSecondary)
        dateTextView.setTextColor(palette.textPrimary)
        alarmTextView.setTextColor(palette.textPrimary)
        clockIconView.setImageDrawable(
            LauncherTheme.tintedIcon(context, R.drawable.ic_hl_clock, palette.textSecondary)
        )
        calendarIconView.setImageDrawable(
            LauncherTheme.tintedIcon(context, R.drawable.ic_hl_calendar, palette.textMuted)
        )
        alarmIconView.setImageDrawable(
            HairlineIconPack.dualStateDrawable(
                context, R.drawable.ic_hl_bell, R.drawable.ic_hl_bell_solid,
                true, palette.accent
            )
        )
        alarmPill.background = LauncherTheme.pillSurface(
            context, palette,
            fillColor = palette.accentSoft,
            strokeColor = palette.hairlineStroke
        )
        refresh()
    }

    // ---- Lifecycle (zero polling) ------------------------------------------

    fun startListening() {
        if (isListening) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        try {
            ContextCompat.registerReceiver(
                context, timeReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } catch (_: Exception) {
            try {
                @Suppress("DEPRECATION")
                context.registerReceiver(timeReceiver, filter)
            } catch (_: Exception) {
                return
            }
        }
        isListening = true
        refresh()
    }

    fun stopListening() {
        if (!isListening) return
        try {
            context.unregisterReceiver(timeReceiver)
        } catch (ignored: Exception) {
            // Already unregistered — receiver leaks are avoided either way.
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

    // ---- Rendering -----------------------------------------------------------

    /** Re-reads the wall clock and the real next alarm. Safe to call anytime. */
    fun refresh() {
        val now = Date()
        val is24Hour = DateFormat.is24HourFormat(context)
        val formatter = timeFormatter ?: SimpleDateFormat(
            if (is24Hour) "HH:mm" else "h:mm", Locale.getDefault()
        ).also {
            it.timeZone = TimeZone.getDefault()
            timeFormatter = it
        }
        val timeText = formatter.format(now)
        timeTextView.text = timeText
        timeTextView.contentDescription = "Time $timeText. Tap to open clock app."
        amPmTextView.text = if (is24Hour) "" else SimpleDateFormat("a", Locale.getDefault()).format(now)
        amPmTextView.visibility = if (is24Hour) View.GONE else View.VISIBLE
        dateTextView.text = dateFormatter.format(now)
        dateRow.contentDescription = "Date ${dateTextView.text}. Tap to open calendar."
        updateNextAlarmPill(now, is24Hour)
    }

    private fun updateNextAlarmPill(now: Date, is24Hour: Boolean) {
        val triggerTime = readNextAlarmTriggerTime()
        if (triggerTime <= 0L) {
            alarmPill.visibility = View.GONE
            return
        }
        val alarmDate = Date(triggerTime)
        val formatter = if (is24Hour) alarmTimeFormatter else alarmTimeFormatter12
        val timePart = formatter.format(alarmDate)
        val label = buildString {
            append("Alarm")
            val cal = Calendar.getInstance().apply { time = alarmDate }
            val today = Calendar.getInstance().apply { time = now }
            val tomorrow = Calendar.getInstance().apply {
                time = now
                add(Calendar.DAY_OF_YEAR, 1)
            }
            fun sameDay(a: Calendar, b: Calendar): Boolean =
                a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
                    a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
            when {
                sameDay(cal, today) -> append(" today")
                sameDay(cal, tomorrow) -> append(" tomorrow")
                else -> append(" ").append(
                    SimpleDateFormat("EEE", Locale.getDefault()).format(alarmDate)
                )
            }
            append(" · ").append(timePart)
        }
        alarmTextView.text = label
        alarmPill.contentDescription = "$label. Tap to open clock app."
        alarmPill.visibility = View.VISIBLE
    }

    private fun readNextAlarmTriggerTime(): Long {
        if (Build.VERSION.SDK_INT < 21) return 0L
        return try {
            val manager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            manager?.nextAlarmClock?.triggerTime ?: 0L
        } catch (e: Exception) {
            0L
        }
    }

    // ---- Intents -------------------------------------------------------------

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

    private fun openClockApp() {
        val showAlarms = listOf(
            Intent(AlarmClock.ACTION_SHOW_ALARMS),
            Intent("android.intent.action.SHOW_ALARMS")
        )
        for (candidate in showAlarms) {
            if (launchIntent(candidate)) return
        }
        // OEM fallbacks: well-known desk-clock packages.
        val packages = listOf(
            "com.google.android.deskclock",
            "com.android.deskclock",
            "com.samsung.android.deskclock",
            "com.htc.android.worldclock",
            "com.motorola.android.clockwork"
        )
        for (pkg in packages) {
            val launch = context.packageManager.getLaunchIntentForPackage(pkg)
            if (launch != null && launchIntent(launch)) return
        }
        launchIntent(Intent(AlarmClock.ACTION_SET_ALARM))
    }

    private fun openCalendarApp() {
        val nowMs = System.currentTimeMillis()
        val timedUri = CalendarContract.CONTENT_URI.buildUpon()
            .appendPath("time")
            .appendPath(nowMs.toString())
            .build()
        val attempts = listOf(
            Intent(Intent.ACTION_VIEW).apply { data = timedUri },
            Intent(Intent.ACTION_VIEW).apply { data = CalendarContract.CONTENT_URI },
            Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_APP_CALENDAR) }
        )
        for (candidate in attempts) {
            if (launchIntent(candidate)) return
        }
        val packages = listOf(
            "com.google.android.calendar",
            "com.android.calendar",
            "com.samsung.android.calendar"
        )
        for (pkg in packages) {
            val launch = context.packageManager.getLaunchIntentForPackage(pkg)
            if (launch != null && launchIntent(launch)) return
        }
    }

    private fun dp(value: Float): Int = LauncherTheme.dp(context, value)
}
