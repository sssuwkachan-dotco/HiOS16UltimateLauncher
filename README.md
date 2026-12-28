# HiOS 16 Ultimate Launcher (v2.0)

A flagship-grade, native Kotlin Android home launcher engineered with wallpaper-aware glass surfaces, 1dp hairline geometry, authentic MIT-licensed [Hairline Icons](https://hairlineui.com/icons), real device telemetry widgets, Android `AppWidgetHost` support, and spring-physics 60/120Hz motion.

- **Minimum Android:** 5.0 (API 21) · **Target/Compile SDK:** 35
- **Language:** Kotlin 2.0.21 · **JVM:** 17
- **UI Engine:** Native Android Views + AndroidX (`RecyclerView`, `DynamicAnimation` Spring Physics, Coroutines `StateFlow`, `WindowInsetsCompat`)

## Highlights

- **Hairline Icon System (`res/drawable/ic_hl_*.xml`)**: 51 validated MIT-licensed Hairline UI vector drawables (outline + dual-state solid variants) plus mathematical superellipse squircle icon normalization (`HairlineIconPack`) and optional Hairline Minimal monochrome tiles for core apps.
- **Modular Smart Widget Deck (`ui/widgets/`)**:
  - **Hero Clock & At-a-Glance**: Live ticking clock via `ACTION_TIME_TICK` (zero polling), tabular numerals (`tnum`), date, and real `AlarmManager.nextAlarmClock` pill.
  - **Real Device Telemetry**: Live Battery % / charging / temperature (`ACTION_BATTERY_CHANGED`), RAM usage (`ActivityManager.MemoryInfo`), and Storage (`StatFs`) rendered with zero-allocation custom `TelemetryRingView` arcs.
  - **Quick Controls Bar**: Real Camera2 flashlight torch toggle, Sound/Ringer cycling, Wi-Fi Settings Panel, Bluetooth settings, and Launcher Customize trigger.
  - **Focus Timer Widget**: Interactive 15m/25m/45m countdown with monotonic clock, play/pause/reset, and zero idle CPU wakeups.
  - **Android System Widget Host**: Pin, configure, and remove real third-party Android home screen widgets via `AppWidgetHost` / `AppWidgetManager`.
- **Floating Glass Dock & Swipe-Up App Drawer (`ui/dock/`, `ui/drawer/`)**:
  - Floating translucent dock with universal search pill, up to 4 customizable pinned apps, and fixed-size All Apps button.
  - 1:1 finger-tracking swipe-up drawer with spring depth coupling, live search, category filter chips (`All`, `Pinned`, `Social`, `Media`, `Tools`, `System`), `RecyclerView` (`ListAdapter` + `DiffUtil` + stable IDs), and an A–Z `FastScrollerRail` with floating letter bubble and haptic ticks.
- **Glass Sheets & Customization (`ui/sheets/`)**:
  - Long-press any app for Pin to Dock, Pin to Favorites, Hide/Unhide, App Info, or Uninstall.
  - Surface styles (`Wallpaper Glass`, `Obsidian OLED`, `Slate Frosted`, `Deep Midnight`), Icon styles (`Squircle`, `Circle`, `Hairline Minimal`), 4/5 column grid, widget toggles, hidden apps manager, and default-launcher setup.
- **Performance & Accessibility**:
  - All `PackageManager` queries and icon squircle rendering run asynchronously off the UI thread with size-keyed `LruCache`.
  - Respects `ANIMATOR_DURATION_SCALE == 0` reduced-motion settings and edge-to-edge system bar + IME insets.

## Build

Push to GitHub to run `.github/workflows/android.yml` (`gradle assembleDebug` on JDK 17) and download `HiOS16-Ultimate-Launcher-APK` from Actions Artifacts, or build locally with an Android 
SDK configured:

```bash
gradle assembleDebug
```
