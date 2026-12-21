# HiOS 16 Ultimate Launcher — Architecture & Engineering Contracts

## Design Principles (Derived from Hairline UI Skills)
1. **Zero AI Slop (`/fix-ai-tells`)**: No glowing purple blur blobs, no rainbow gradient headlines, no fake `99.9%` / `10x` / `AI Boost` stats, no buzzword copy. Every number shown in widgets is **real Android telemetry** (`BatteryManager`, `ActivityManager`, `StatFs`, `AlarmManager`).
2. **Zero UI Lag (`/fix-ui-lag`)**:
   - **Never** query `PackageManager` or decode icons on the main thread. All app enumeration and icon squircle rendering run on `Dispatchers.IO` / `Dispatchers.Default` with `LruCache`.
   - Use `RecyclerView` (`ListAdapter` + `DiffUtil` + `setHasFixedSize(true)` + stable IDs) for app grids — never `ScrollView` + `GridLayout`.
   - Animate **only** GPU-composited properties (`translationX`, `translationY`, `scaleX`, `scaleY`, `alpha`). Never mutate `LayoutParams` per frame during drags or gestures.
   - Zero idle polling loops: clock updates via `ACTION_TIME_TICK`; battery via sticky `ACTION_BATTERY_CHANGED`; focus timer runs only while active.
3. **Zero Dark-Mode Leaks (`/fix-dark-leaks`)**: Night-first dark theme (`Theme.AppCompat.DayNight.NoActionBar`), dark system bars, proper `WindowInsetsCompat` edge-to-edge padding, high-contrast ink tokens (`#F4F6FA` primary, `#A9B4C7` secondary), subtle 1dp hairline glass borders (`0x24FFFFFF`).
4. **Crisp Physical Feel (`/fix-buttons`, `/fix-scroll`)**:
   - Tactile `SpringAnimation` scale feedback (`0.94f` on press) + `HapticFeedbackConstants` on every button, tile, and pill.
   - Respect reduced motion (`Settings.Global.ANIMATOR_DURATION_SCALE == 0f`).
   - Minimum `44dp–48dp` touch targets for all interactive buttons and pills.
5. **Authentic Hairline Icons (`https://hairlineui.com/icons`)**:
   - All UI icons use validated MIT-licensed Android Vector Drawables in `res/drawable/ic_hl_*.xml` (20×20 viewport, `1.75` stroke weight, rounded caps/joins), supporting Outline ↔ Solid active state toggling.

## Exact Kotlin Contracts (Package: `com.hios16.ultimate`)

### `data/AppCategory.kt`
```kotlin
enum class AppCategory(val label: String) {
    ALL("All"), PINNED("Pinned"), SOCIAL("Social"), MEDIA("Media"), TOOLS("Tools"), SYSTEM("System")
}
```

### `data/AppEntry.kt`
```kotlin
data class AppEntry(
    val packageName: String,
    val activityName: String,
    val label: String,
    val category: AppCategory,
    val sortKey: String = label.lowercase()
) {
    val componentKey: String get() = "$packageName/$activityName"
}
```

### `data/LauncherPrefs.kt`
- `enum class SurfaceStyle(val id: String, val label: String) { WALLPAPER_GLASS(...), OBSIDIAN_OLED(...), SLATE_FROSTED(...), DEEP_MIDNIGHT(...) }`
- `enum class IconStyle(val id: String, val label: String) { SQUIRCLE(...), CIRCLE(...), HAIRLINE_MINIMAL(...) }`
- `data class LauncherConfig(val surfaceStyle: SurfaceStyle, val iconStyle: IconStyle, val gridColumns: Int, val showClockWidget: Boolean, val showTelemetryWidget: Boolean, val showQuickControls: Boolean, val showFocusTimer: Boolean, val dockPackages: List<String>, val homeFavoritePackages: List<String>, val hiddenPackages: Set<String>, val systemWidgetIds: List<Int>)`
- Class `LauncherPrefs(context: Context)`:
  - `val config: StateFlow<LauncherConfig>`
  - `fun updateSurfaceStyle(style: SurfaceStyle)`
  - `fun updateIconStyle(style: IconStyle)`
  - `fun updateGridColumns(cols: Int)`
  - `fun setWidgetVisible(key: String, visible: Boolean)` (`"clock"`, `"telemetry"`, `"controls"`, `"focus"`)
  - `fun toggleDockPackage(pkg: String)`
  - `fun toggleHomeFavorite(pkg: String)`
  - `fun setAppHidden(pkg: String, hidden: Boolean)`
  - `fun addSystemWidgetId(id: Int)`
  - `fun removeSystemWidgetId(id: Int)`

### `data/AppRepository.kt`
- Class `AppRepository(private val context: Context)`:
  - `val apps: StateFlow<List<AppEntry>>`
  - `fun refreshAsync(scope: CoroutineScope)`
  - `suspend fun loadNormalizedIcon(entry: AppEntry, iconStyle: IconStyle, sizePx: Int): Drawable`
  - `fun getCachedIcon(entry: AppEntry, iconStyle: IconStyle): Drawable?`
  - `fun clearIconCache()`
  - `fun launchApp(context: Context, entry: AppEntry): Boolean`
  - `fun resolveDefaultDockPackages(allApps: List<AppEntry>): List<String>`

### `ui/theme/LauncherTheme.kt`
- `data class ThemePalette(val backdropColor: Int, val backdropOverlayScrim: Int, val glassSurface: Int, val glassSurfaceElevated: Int, val hairlineStroke: Int, val hairlineStrokeStrong: Int, val accent: Int, val accentSoft: Int, val textPrimary: Int, val textSecondary: Int, val textMuted: Int, val statusGood: Int, val statusWarn: Int, val statusAlert: Int)`
- `object LauncherTheme`:
  - `fun palette(style: SurfaceStyle): ThemePalette`
  - `fun dp(context: Context, value: Float): Int` / `fun dpF(context: Context, value: Float): Float`
  - `fun glassCard(context: Context, palette: ThemePalette, radiusDp: Float = 24f, elevated: Boolean = false): GradientDrawable`
  - `fun pillSurface(context: Context, palette: ThemePalette, fillColor: Int = palette.glassSurfaceElevated, strokeColor: Int = palette.hairlineStroke): GradientDrawable`
  - `fun tintedIcon(context: Context, @DrawableRes resId: Int, color: Int): Drawable?`

### `ui/motion/SpringMotion.kt`
- `object SpringMotion`:
  - `fun isReducedMotion(context: Context): Boolean`
  - `fun attachPressSpring(view: View, pressedScale: Float = 0.94f, haptic: Boolean = true)`
  - `fun springTo(view: View, property: DynamicAnimation.ViewProperty, target: Float, damping: Float = SpringForce.DAMPING_RATIO_NO_BOUNCE, stiffness: Float = SpringForce.STIFFNESS_MEDIUM)`
  - `fun revealStaggered(views: List<View>, startDelayMs: Long = 0L, stepMs: Long = 22L)`
  - `fun tickHaptic(view: View)`

### `ui/icons/HairlineIconPack.kt`
- `object HairlineIconPack`:
  - `fun createSquircleIcon(context: Context, source: Drawable, sizePx: Int, style: IconStyle, packageName: String, accentColor: Int): Drawable`
  - `fun getCoreHairlineIconRes(packageName: String): Int?`
  - `fun dualStateDrawable(context: Context, @DrawableRes outlineRes: Int, @DrawableRes solidRes: Int?, active: Boolean, tint: Int): Drawable?`
