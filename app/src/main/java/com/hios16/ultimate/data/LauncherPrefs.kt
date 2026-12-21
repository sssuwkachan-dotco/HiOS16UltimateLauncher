package com.hios16.ultimate.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class SurfaceStyle(val id: String, val label: String) {
    WALLPAPER_GLASS("wallpaper_glass", "Wallpaper Glass"),
    OBSIDIAN_OLED("obsidian_oled", "Obsidian OLED"),
    SLATE_FROSTED("slate_frosted", "Slate Frosted"),
    DEEP_MIDNIGHT("deep_midnight", "Deep Midnight");

    companion object {
        fun fromId(id: String?): SurfaceStyle =
            entries.firstOrNull { it.id == id } ?: WALLPAPER_GLASS
    }
}

enum class IconStyle(val id: String, val label: String) {
    SQUIRCLE("squircle", "Squircle"),
    CIRCLE("circle", "Circle"),
    HAIRLINE_MINIMAL("hairline_minimal", "Hairline Minimal");

    companion object {
        fun fromId(id: String?): IconStyle =
            entries.firstOrNull { it.id == id } ?: SQUIRCLE
    }
}

data class LauncherConfig(
    val surfaceStyle: SurfaceStyle,
    val iconStyle: IconStyle,
    val gridColumns: Int,
    val showClockWidget: Boolean,
    val showTelemetryWidget: Boolean,
    val showQuickControls: Boolean,
    val showFocusTimer: Boolean,
    val dockPackages: List<String>,
    val homeFavoritePackages: List<String>,
    val hiddenPackages: Set<String>,
    val systemWidgetIds: List<Int>
)

class LauncherPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    private val _config = MutableStateFlow(loadInitial())
    val config: StateFlow<LauncherConfig> = _config.asStateFlow()

    private fun loadInitial(): LauncherConfig = LauncherConfig(
        surfaceStyle = SurfaceStyle.fromId(prefs.getString(KEY_SURFACE, null)),
        iconStyle = IconStyle.fromId(prefs.getString(KEY_ICON, null)),
        gridColumns = prefs.getInt(KEY_GRID_COLUMNS, DEFAULT_GRID_COLUMNS)
            .coerceIn(MIN_GRID_COLUMNS, MAX_GRID_COLUMNS),
        showClockWidget = prefs.getBoolean(KEY_WIDGET_CLOCK, true),
        showTelemetryWidget = prefs.getBoolean(KEY_WIDGET_TELEMETRY, true),
        showQuickControls = prefs.getBoolean(KEY_WIDGET_CONTROLS, true),
        showFocusTimer = prefs.getBoolean(KEY_WIDGET_FOCUS, true),
        dockPackages = decodeList(prefs.getString(KEY_DOCK, null)),
        homeFavoritePackages = decodeList(prefs.getString(KEY_FAVORITES, null)),
        hiddenPackages = decodeSet(prefs.getString(KEY_HIDDEN, null)),
        systemWidgetIds = decodeIds(prefs.getString(KEY_SYSTEM_WIDGETS, null))
    )

    private fun commit(
        transform: (LauncherConfig) -> LauncherConfig,
        persist: SharedPreferences.Editor.(LauncherConfig) -> Unit
    ) {
        synchronized(lock) {
            val next = transform(_config.value)
            if (next == _config.value) return
            val editor = prefs.edit()
            editor.persist(next)
            editor.apply()
            _config.value = next
        }
    }

    fun updateSurfaceStyle(style: SurfaceStyle) {
        commit({ it.copy(surfaceStyle = style) }) { putString(KEY_SURFACE, style.id) }
    }

    fun updateIconStyle(style: IconStyle) {
        commit({ it.copy(iconStyle = style) }) { putString(KEY_ICON, style.id) }
    }

    fun updateGridColumns(cols: Int) {
        val clamped = cols.coerceIn(MIN_GRID_COLUMNS, MAX_GRID_COLUMNS)
        commit({ it.copy(gridColumns = clamped) }) { putInt(KEY_GRID_COLUMNS, clamped) }
    }

    fun setWidgetVisible(key: String, visible: Boolean) {
        when (key) {
            KEY_CLOCK -> commit({ it.copy(showClockWidget = visible) }) {
                putBoolean(KEY_WIDGET_CLOCK, visible)
            }
            KEY_TELEMETRY -> commit({ it.copy(showTelemetryWidget = visible) }) {
                putBoolean(KEY_WIDGET_TELEMETRY, visible)
            }
            KEY_CONTROLS -> commit({ it.copy(showQuickControls = visible) }) {
                putBoolean(KEY_WIDGET_CONTROLS, visible)
            }
            KEY_FOCUS -> commit({ it.copy(showFocusTimer = visible) }) {
                putBoolean(KEY_WIDGET_FOCUS, visible)
            }
            else -> Unit
        }
    }

    fun toggleDockPackage(pkg: String) {
        if (pkg.isBlank()) return
        commit({ current ->
            val next = if (pkg in current.dockPackages) {
                current.dockPackages - pkg
            } else {
                (current.dockPackages + pkg).take(MAX_DOCK_PACKAGES)
            }
            current.copy(dockPackages = next)
        }) { next -> putString(KEY_DOCK, encodeList(next.dockPackages)) }
    }

    fun toggleHomeFavorite(pkg: String) {
        if (pkg.isBlank()) return
        commit({ current ->
            val next = if (pkg in current.homeFavoritePackages) {
                current.homeFavoritePackages - pkg
            } else {
                current.homeFavoritePackages + pkg
            }
            current.copy(homeFavoritePackages = next)
        }) { next -> putString(KEY_FAVORITES, encodeList(next.homeFavoritePackages)) }
    }

    fun setAppHidden(pkg: String, hidden: Boolean) {
        if (pkg.isBlank()) return
        commit({ current ->
            val next = if (hidden) current.hiddenPackages + pkg else current.hiddenPackages - pkg
            current.copy(hiddenPackages = next)
        }) { next -> putString(KEY_HIDDEN, encodeSet(next.hiddenPackages)) }
    }

    fun addSystemWidgetId(id: Int) {
        commit({ current ->
            if (id in current.systemWidgetIds) current
            else current.copy(systemWidgetIds = current.systemWidgetIds + id)
        }) { next -> putString(KEY_SYSTEM_WIDGETS, encodeIds(next.systemWidgetIds)) }
    }

    fun removeSystemWidgetId(id: Int) {
        commit({ it.copy(systemWidgetIds = it.systemWidgetIds - id) }) { next ->
            putString(KEY_SYSTEM_WIDGETS, encodeIds(next.systemWidgetIds))
        }
    }

    private fun encodeList(values: List<String>): String = values.joinToString(SEPARATOR)
    private fun encodeSet(values: Set<String>): String = values.joinToString(SEPARATOR)
    private fun encodeIds(values: List<Int>): String = values.joinToString(SEPARATOR)

    private fun decodeList(raw: String?): List<String> =
        raw?.split(SEPARATOR)?.filter { it.isNotBlank() }?.distinct().orEmpty()

    private fun decodeSet(raw: String?): Set<String> =
        raw?.split(SEPARATOR)?.filter { it.isNotBlank() }?.distinct()?.toSet().orEmpty()

    private fun decodeIds(raw: String?): List<Int> =
        raw?.split(SEPARATOR)?.mapNotNull { it.trim().toIntOrNull() }?.distinct().orEmpty()

    companion object {
        private const val FILE_NAME = "launcher_prefs"
        private const val SEPARATOR = ","
        private const val DEFAULT_GRID_COLUMNS = 4
        private const val MIN_GRID_COLUMNS = 3
        private const val MAX_GRID_COLUMNS = 5
        private const val MAX_DOCK_PACKAGES = 4

        private const val KEY_SURFACE = "surface_style"
        private const val KEY_ICON = "icon_style"
        private const val KEY_GRID_COLUMNS = "grid_columns"
        private const val KEY_DOCK = "dock_packages"
        private const val KEY_FAVORITES = "home_favorite_packages"
        private const val KEY_HIDDEN = "hidden_packages"
        private const val KEY_SYSTEM_WIDGETS = "system_widget_ids"

        private const val KEY_WIDGET_CLOCK = "widget_clock"
        private const val KEY_WIDGET_TELEMETRY = "widget_telemetry"
        private const val KEY_WIDGET_CONTROLS = "widget_controls"
        private const val KEY_WIDGET_FOCUS = "widget_focus"

        private const val KEY_CLOCK = "clock"
        private const val KEY_TELEMETRY = "telemetry"
        private const val KEY_CONTROLS = "controls"
        private const val KEY_FOCUS = "focus"
    }
}
