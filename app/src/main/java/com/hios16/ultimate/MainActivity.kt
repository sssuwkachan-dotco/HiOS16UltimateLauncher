package com.hios16.ultimate

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.hios16.ultimate.data.AppEntry
import com.hios16.ultimate.data.AppRepository
import com.hios16.ultimate.data.IconStyle
import com.hios16.ultimate.data.LauncherConfig
import com.hios16.ultimate.data.LauncherPrefs
import com.hios16.ultimate.data.SurfaceStyle
import com.hios16.ultimate.ui.dock.FloatingDockView
import com.hios16.ultimate.ui.drawer.AppDrawerView
import com.hios16.ultimate.ui.home.HomeWorkspaceView
import com.hios16.ultimate.ui.motion.SpringMotion
import com.hios16.ultimate.ui.sheets.AppActionSheet
import com.hios16.ultimate.ui.sheets.LauncherSettingsSheet
import com.hios16.ultimate.ui.theme.LauncherTheme
import com.hios16.ultimate.ui.theme.ThemePalette
import com.hios16.ultimate.ui.widgets.SystemWidgetHostManager
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Flagship HiOS 16 launcher host: edge-to-edge wallpaper-aware backdrop,
 * home workspace + floating dock + full-screen app drawer, reactive config
 * rebinding, and the real Android AppWidget pick / bind / configure flow.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var prefs: LauncherPrefs
    private lateinit var appRepository: AppRepository
    private lateinit var hostManager: SystemWidgetHostManager

    private lateinit var rootView: FrameLayout
    private lateinit var backdropScrimView: View
    private lateinit var homeWorkspaceView: HomeWorkspaceView
    private lateinit var floatingDockView: FloatingDockView
    private lateinit var appDrawerView: AppDrawerView

    private lateinit var appActionSheet: AppActionSheet
    private lateinit var settingsSheet: LauncherSettingsSheet
    private lateinit var packageReceiver: BroadcastReceiver

    private lateinit var pickWidgetLauncher: ActivityResultLauncher<Intent>
    private lateinit var bindWidgetLauncher: ActivityResultLauncher<Intent>
    private lateinit var configureWidgetLauncher: ActivityResultLauncher<Intent>

    private var pendingWidgetId: Int = INVALID_WIDGET_ID
    private var pendingBindWidgetId: Int = INVALID_WIDGET_ID
    private var pendingConfigureWidgetId: Int = INVALID_WIDGET_ID

    private var lastIconStyle: IconStyle? = null
    private var lastSurfaceStyle: SurfaceStyle? = null
    private var lastConfig: LauncherConfig? = null
    private var lastPalette: ThemePalette? = null
    private var lastAllApps: List<AppEntry> = emptyList()
    private var entrancePlayed: Boolean = false

    private var currentTopInsetPx: Int = 0
    private var currentNavInsetPx: Int = 0
    private var currentImeInsetPx: Int = 0
    private var touchSlopPx: Int = 0
    private var depthSpringsActive: Boolean = false

    private var externalDragActive: Boolean = false
    private var touchStartedInDock: Boolean = false
    private var dockDownRawY: Float = 0f
    private var dockCancelSent: Boolean = false
    private val dockRect: Rect = Rect()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        touchSlopPx = ViewConfiguration.get(this).scaledTouchSlop

        configureEdgeToEdge()

        prefs = LauncherPrefs(this)
        appRepository = AppRepository(this)
        hostManager = SystemWidgetHostManager(this)

        registerWidgetLaunchers()

        packageReceiver = appRepository.registerPackageReceiver(this, lifecycleScope)
        appRepository.refreshAsync(lifecycleScope)

        appActionSheet = AppActionSheet(this, prefs)
        settingsSheet = LauncherSettingsSheet(
            context = this,
            prefs = prefs,
            onAddSystemWidget = { launchSystemWidgetPicker() },
            appRepository = appRepository
        )

        backdropScrimView = View(this)
        homeWorkspaceView = HomeWorkspaceView(this)
        floatingDockView = FloatingDockView(this)
        appDrawerView = AppDrawerView(this, appRepository = appRepository)

        homeWorkspaceView.useExternalDragArbitration = true
        homeWorkspaceView.onDrawerDrag = { translationYPx, totalHeightPx ->
            driveDrawerDrag(translationYPx, totalHeightPx)
        }
        homeWorkspaceView.onDrawerDragEnd = { shouldOpen ->
            if (shouldOpen) {
                appDrawerView.open()
            } else {
                appDrawerView.close()
            }
        }
        appDrawerView.onAppClick = { entry -> launchEntry(entry) }
        appDrawerView.onAppLongClick = { entry -> showAppAction(entry) }
        appDrawerView.onDrawerStateChanged = { isOpen ->
            animateDepthCoupling(open = isOpen)
        }
        appDrawerView.onDrawerTranslationChanged = { translationYPx, totalHeightPx ->
            val closedFraction = if (totalHeightPx > 0f) {
                (translationYPx / totalHeightPx).coerceIn(0f, 1f)
            } else {
                1f
            }
            applyDepthImmediate(closedFraction)
        }

        rootView = FrameLayout(this).apply {
            addView(
                backdropScrimView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            addView(
                homeWorkspaceView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            addView(
                floatingDockView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM
                )
            )
            addView(
                appDrawerView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
        setContentView(rootView)

        ViewCompat.setOnApplyWindowInsetsListener(rootView) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            currentTopInsetPx = bars.top
            currentNavInsetPx = bars.bottom
            currentImeInsetPx = ime.bottom
            applyCurrentInsets()
            insets
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (::appDrawerView.isInitialized && appDrawerView.isOpen) {
                    closeDrawer()
                }
                // On the home screen Back is absorbed: a launcher never finishes.
            }
        })

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(prefs.config, appRepository.apps) { config, apps ->
                    config to apps
                }.collect { (config, apps) ->
                    bindCollectedState(config, apps)
                }
            }
        }
    }

    // ---- Edge-to-edge / insets ---------------------------------------------------

    @Suppress("DEPRECATION")
    private fun configureEdgeToEdge() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        // Transparent window background lets the system wallpaper show through
        // in WALLPAPER_GLASS mode; opaque surface styles cover it via the scrim.
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.isNavigationBarContrastEnforced = false
        }
    }

    private fun applyCurrentInsets() {
        if (!::floatingDockView.isInitialized || !::appDrawerView.isInitialized) return
        floatingDockView.applySystemInsets(currentNavInsetPx)
        appDrawerView.applySystemInsets(currentTopInsetPx, maxOf(currentNavInsetPx, currentImeInsetPx))
        if (::homeWorkspaceView.isInitialized && ::rootView.isInitialized) {
            val top = currentTopInsetPx
            rootView.post {
                homeWorkspaceView.applySystemInsets(top, floatingDockView.height)
            }
        }
    }

    // ---- Reactive binding ----------------------------------------------------------

    private fun bindCollectedState(config: LauncherConfig, apps: List<AppEntry>) {
        if (lastIconStyle != config.iconStyle || lastSurfaceStyle != config.surfaceStyle) {
            appRepository.clearIconCache()
            lastIconStyle = config.iconStyle
            lastSurfaceStyle = config.surfaceStyle
        }
        val palette = LauncherTheme.palette(config.surfaceStyle)
        lastConfig = config
        lastPalette = palette

        backdropScrimView.setBackgroundColor(
            if (config.surfaceStyle == SurfaceStyle.WALLPAPER_GLASS) {
                palette.backdropOverlayScrim
            } else {
                palette.backdropColor
            }
        )

        lastAllApps = apps
        val visibleApps = apps.filter { it.packageName !in config.hiddenPackages }

        homeWorkspaceView.bindState(
            allApps = apps,
            config = config,
            palette = palette,
            appRepository = appRepository,
            hostManager = hostManager,
            scope = lifecycleScope,
            onAppClick = { entry -> launchEntry(entry) },
            onAppLongClick = { entry -> showAppAction(entry) },
            onRemoveSystemWidget = { widgetId -> removeSystemWidget(widgetId) },
            onOpenSettings = { openSettingsSheet() },
            onOpenDrawer = { openDrawer() }
        )

        val dockPackages = if (config.dockPackages.isNotEmpty()) {
            config.dockPackages
        } else {
            appRepository.resolveDefaultDockPackages(visibleApps)
        }
        val dockApps = dockPackages.mapNotNull { pkg ->
            visibleApps.firstOrNull { it.packageName == pkg }
        }
        floatingDockView.bindDock(
            dockApps = dockApps,
            config = config,
            palette = palette,
            appRepository = appRepository,
            scope = lifecycleScope,
            onAppClick = { entry -> launchEntry(entry) },
            onAppLongClick = { entry -> showAppAction(entry) },
            onSearchClick = { openDrawer(focusSearch = true) },
            onAllAppsClick = { openDrawer() },
            onSettingsClick = { openSettingsSheet() }
        )

        appDrawerView.bindData(
            apps = apps,
            config = config,
            palette = palette,
            scope = lifecycleScope
        )

        if (settingsSheet.isShowing()) {
            settingsSheet.refresh(config, palette, apps)
        }

        applyCurrentInsets()

        if (!entrancePlayed) {
            entrancePlayed = true
            homeWorkspaceView.playEntranceChoreography()
        }
    }

    // ---- Drawer / depth coupling -----------------------------------------------------

    private fun openDrawer(focusSearch: Boolean = false) {
        appDrawerView.open(focusSearch)
    }

    private fun closeDrawer() {
        appDrawerView.close()
    }

    private fun driveDrawerDrag(translationYPx: Float, totalHeightPx: Float) {
        appDrawerView.setDragProgress(translationYPx, totalHeightPx)
        val closedFraction = if (totalHeightPx > 0f) {
            (translationYPx / totalHeightPx).coerceIn(0f, 1f)
        } else {
            1f
        }
        applyDepthImmediate(closedFraction)
    }

    private fun applyDepthImmediate(closedFraction: Float) {
        if (depthSpringsActive) {
            SpringMotion.cancelSprings(homeWorkspaceView)
            SpringMotion.cancelSprings(floatingDockView)
            depthSpringsActive = false
        }
        if (SpringMotion.isReducedMotion(this)) {
            homeWorkspaceView.scaleX = 1f
            homeWorkspaceView.scaleY = 1f
            homeWorkspaceView.alpha = 1f
            floatingDockView.alpha = 1f
            return
        }
        val openFraction = 1f - closedFraction
        val scale = 1f - 0.04f * openFraction
        homeWorkspaceView.scaleX = scale
        homeWorkspaceView.scaleY = scale
        homeWorkspaceView.alpha = 1f - 0.35f * openFraction
        floatingDockView.alpha = 1f - 0.5f * openFraction
    }

    private fun animateDepthCoupling(open: Boolean) {
        depthSpringsActive = true
        val targetScale = if (open) OPEN_HOME_SCALE else 1f
        val targetHomeAlpha = if (open) OPEN_HOME_ALPHA else 1f
        val targetDockAlpha = if (open) OPEN_DOCK_ALPHA else 1f
        SpringMotion.springTo(homeWorkspaceView, DynamicAnimation.SCALE_X, targetScale)
        SpringMotion.springTo(homeWorkspaceView, DynamicAnimation.SCALE_Y, targetScale)
        SpringMotion.springTo(homeWorkspaceView, DynamicAnimation.ALPHA, targetHomeAlpha)
        SpringMotion.springTo(floatingDockView, DynamicAnimation.ALPHA, targetDockAlpha)
    }

    // ---- Sheets / app actions ----------------------------------------------------------

    private fun launchEntry(entry: AppEntry) {
        appRepository.launchApp(this, entry)
    }

    private fun showAppAction(entry: AppEntry) {
        val config = lastConfig ?: prefs.config.value
        val palette = lastPalette ?: LauncherTheme.palette(config.surfaceStyle)
        appActionSheet.show(
            entry = entry,
            config = config,
            palette = palette,
            appRepository = appRepository,
            scope = lifecycleScope
        )
    }

    private fun openSettingsSheet() {
        val config = lastConfig ?: prefs.config.value
        val palette = lastPalette ?: LauncherTheme.palette(config.surfaceStyle)
        settingsSheet.show(config, palette, lastAllApps)
    }

    // ---- Swipe-up arbitration across home + dock -----------------------------------------

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (!::homeWorkspaceView.isInitialized || !::appDrawerView.isInitialized) {
            return super.dispatchTouchEvent(event)
        }
        val sheetsShowing =
            (::settingsSheet.isInitialized && settingsSheet.isShowing()) ||
                (::appActionSheet.isInitialized && appActionSheet.isShowing())
        val drawerOpen = appDrawerView.isOpen
        val shouldForward = externalDragActive || (!drawerOpen && !sheetsShowing)
        if (shouldForward) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    touchStartedInDock = isPointInDock(event)
                    dockDownRawY = event.rawY
                    dockCancelSent = false
                    externalDragActive = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val draggedUpFromDock = dockDownRawY - event.rawY > touchSlopPx.toFloat()
                    if (!dockCancelSent && touchStartedInDock && draggedUpFromDock &&
                        !appDrawerView.isOpen
                    ) {
                        dockCancelSent = true
                        dispatchCancelToDock(event)
                    }
                }
                else -> Unit
            }
            val handled = homeWorkspaceView.handleExternalDragTouch(
                event, forceAllowDragStart = touchStartedInDock
            )
            if (handled) {
                externalDragActive = event.actionMasked != MotionEvent.ACTION_UP &&
                    event.actionMasked != MotionEvent.ACTION_CANCEL
                return true
            }
            if (event.actionMasked == MotionEvent.ACTION_UP ||
                event.actionMasked == MotionEvent.ACTION_CANCEL
            ) {
                externalDragActive = false
                touchStartedInDock = false
                dockCancelSent = false
            }
        }
        return super.dispatchTouchEvent(event)
    }

    private fun isPointInDock(event: MotionEvent): Boolean {
        if (!::floatingDockView.isInitialized) return false
        floatingDockView.getGlobalVisibleRect(dockRect)
        return dockRect.contains(event.rawX.toInt(), event.rawY.toInt())
    }

    private fun dispatchCancelToDock(source: MotionEvent) {
        val location = IntArray(2)
        floatingDockView.getLocationOnScreen(location)
        val cancel = MotionEvent.obtain(
            source.downTime,
            source.eventTime,
            MotionEvent.ACTION_CANCEL,
            source.rawX - location[0].toFloat(),
            source.rawY - location[1].toFloat(),
            source.metaState
        )
        try {
            floatingDockView.dispatchTouchEvent(cancel)
        } finally {
            cancel.recycle()
        }
    }

    // ---- System widget pick / bind / configure --------------------------------------------

    private fun registerWidgetLaunchers() {
        pickWidgetLauncher = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            val pickedId = pendingWidgetId
            if (result.resultCode == Activity.RESULT_OK) {
                val returnedId = result.data?.getIntExtra(
                    AppWidgetManager.EXTRA_APPWIDGET_ID,
                    AppWidgetManager.INVALID_APPWIDGET_ID
                ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
                val widgetId = if (returnedId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    returnedId
                } else {
                    pickedId
                }
                pendingWidgetId = INVALID_WIDGET_ID
                if (widgetId != INVALID_WIDGET_ID) {
                    val manager = AppWidgetManager.getInstance(this)
                    val info = manager.getAppWidgetInfo(widgetId)
                    if (info == null) {
                        hostManager.deleteWidgetId(widgetId)
                    } else if (manager.bindAppWidgetIdIfAllowed(widgetId, info.provider)) {
                        proceedToConfigureOrPersist(widgetId, info)
                    } else {
                        pendingBindWidgetId = widgetId
                        try {
                            bindWidgetLauncher.launch(
                                hostManager.createBindIntent(widgetId, info)
                            )
                        } catch (_: ActivityNotFoundException) {
                            pendingBindWidgetId = INVALID_WIDGET_ID
                            hostManager.deleteWidgetId(widgetId)
                        }
                    }
                }
            } else {
                if (pickedId != INVALID_WIDGET_ID) {
                    hostManager.deleteWidgetId(pickedId)
                }
                pendingWidgetId = INVALID_WIDGET_ID
            }
        }

        bindWidgetLauncher = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            val bindId = pendingBindWidgetId
            pendingBindWidgetId = INVALID_WIDGET_ID
            if (result.resultCode == Activity.RESULT_OK && bindId != INVALID_WIDGET_ID) {
                val info = AppWidgetManager.getInstance(this).getAppWidgetInfo(bindId)
                if (info != null) {
                    proceedToConfigureOrPersist(bindId, info)
                } else {
                    hostManager.deleteWidgetId(bindId)
                }
            } else if (bindId != INVALID_WIDGET_ID) {
                hostManager.deleteWidgetId(bindId)
            }
        }

        configureWidgetLauncher = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            val configureId = pendingConfigureWidgetId
            pendingConfigureWidgetId = INVALID_WIDGET_ID
            if (configureId != INVALID_WIDGET_ID) {
                if (result.resultCode == Activity.RESULT_OK) {
                    prefs.addSystemWidgetId(configureId)
                } else {
                    hostManager.deleteWidgetId(configureId)
                }
            }
        }
    }

    private fun launchSystemWidgetPicker() {
        try {
            val (widgetId, pickIntent) = hostManager.createPickIntent()
            pendingWidgetId = widgetId
            pickWidgetLauncher.launch(pickIntent)
        } catch (_: Exception) {
            if (pendingWidgetId != INVALID_WIDGET_ID) {
                hostManager.deleteWidgetId(pendingWidgetId)
            }
            pendingWidgetId = INVALID_WIDGET_ID
        }
    }

    private fun proceedToConfigureOrPersist(
        widgetId: Int,
        info: AppWidgetProviderInfo
    ) {
        val configureComponent = info.configure
        if (configureComponent != null) {
            pendingConfigureWidgetId = widgetId
            val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).apply {
                component = configureComponent
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            }
            try {
                configureWidgetLauncher.launch(intent)
            } catch (_: ActivityNotFoundException) {
                pendingConfigureWidgetId = INVALID_WIDGET_ID
                prefs.addSystemWidgetId(widgetId)
            }
        } else {
            prefs.addSystemWidgetId(widgetId)
        }
    }

    private fun removeSystemWidget(widgetId: Int) {
        hostManager.deleteWidgetId(widgetId)
        prefs.removeSystemWidgetId(widgetId)
    }

    // ---- Lifecycle ---------------------------------------------------------------------------

    override fun onStart() {
        super.onStart()
        homeWorkspaceView.widgetDeck.startListening()
        hostManager.startListening()
    }

    override fun onStop() {
        if (::homeWorkspaceView.isInitialized) {
            homeWorkspaceView.widgetDeck.stopListening()
        }
        if (::hostManager.isInitialized) {
            hostManager.stopListening()
        }
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (::appDrawerView.isInitialized && appDrawerView.isOpen) {
            closeDrawer()
        }
        if (::appActionSheet.isInitialized) {
            appActionSheet.dismiss()
        }
        if (::settingsSheet.isInitialized) {
            settingsSheet.dismiss()
        }
        if (::homeWorkspaceView.isInitialized) {
            homeWorkspaceView.scrollHomeToTop()
        }
    }

    override fun onDestroy() {
        if (::homeWorkspaceView.isInitialized) {
            homeWorkspaceView.widgetDeck.release()
            homeWorkspaceView.cancelPendingJobs()
        }
        if (::appActionSheet.isInitialized) {
            appActionSheet.dismiss()
        }
        if (::settingsSheet.isInitialized) {
            settingsSheet.dismiss()
        }
        if (::packageReceiver.isInitialized) {
            try {
                unregisterReceiver(packageReceiver)
            } catch (_: IllegalArgumentException) {
                // Receiver was never successfully registered; nothing to undo.
            }
        }
        super.onDestroy()
    }

    companion object {
        private const val INVALID_WIDGET_ID = -1
        private const val OPEN_HOME_SCALE = 0.96f
        private const val OPEN_HOME_ALPHA = 0.65f
        private const val OPEN_DOCK_ALPHA = 0.5f
    }
}
