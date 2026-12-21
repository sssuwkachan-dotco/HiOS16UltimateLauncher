package com.hios16.ultimate.ui.widgets

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent

/**
 * Real Android [AppWidgetHost] / [AppWidgetManager] wrapper so users can
 * pin genuine third-party home-screen widgets (Weather, Spotify,
 * Calendar, Keep, ...) directly into HiOS 16.
 *
 * HOST_ID is stable ([HOST_ID] = 16016) so the system keeps widget
 * bindings consistent across launcher restarts.
 *
 * Typical flow (driven by the host Activity):
 * 1. `val (id, pickIntent) = hostManager.createPickIntent()`
 * 2. `startActivityForResult(pickIntent, REQUEST_PICK_WIDGET)`
 * 3. On `RESULT_OK`, if `!manager.bindAppWidgetIdIfAllowed(id, provider)`,
 *    `startActivityForResult(hostManager.createBindIntent(id, provider), ...)`.
 * 4. Persist `id` via prefs, then `createHostView(id)` into the deck.
 */
class SystemWidgetHostManager(context: Context) {

    private val appContext: Context = context.applicationContext
    private val appWidgetHost: AppWidgetHost = AppWidgetHost(appContext, HOST_ID)
    private val appWidgetManager: AppWidgetManager =
        AppWidgetManager.getInstance(appContext)
    private var listening: Boolean = false

    /** Guarded: some OEM builds throw on double-start. Safe to call repeatedly. */
    fun startListening() {
        if (listening) return
        try {
            appWidgetHost.startListening()
            listening = true
        } catch (e: Exception) {
            // OEM quirk — widget views may still render from existing bindings.
        }
    }

    /** Guarded counterpart to [startListening]. Safe to call repeatedly. */
    fun stopListening() {
        if (!listening) return
        try {
            appWidgetHost.stopListening()
        } catch (e: Exception) {
            // Already stopped.
        }
        listening = false
    }

    /**
     * Allocates a fresh appWidgetId and returns the system picker intent
     * (`ACTION_APPWIDGET_PICK`) to present to the user.
     */
    fun createPickIntent(): Pair<Int, Intent> {
        val appWidgetId = appWidgetHost.allocateAppWidgetId()
        val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_PICK).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        }
        return Pair(appWidgetId, intent)
    }

    /**
     * Returns the bind-permission intent for [appWidgetId] /
     * [info] (EXTRA_APPWIDGET_PROVIDER carries the provider component).
     * Launch this only when `bindAppWidgetIdIfAllowed` returned false.
     */
    fun createBindIntent(appWidgetId: Int, info: AppWidgetProviderInfo): Intent {
        return Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
        }
    }

    /**
     * Creates the live host view for a bound [appWidgetId], or null when
     * the id is unknown / unbound / the provider view fails on this OEM.
     */
    fun createHostView(appWidgetId: Int): AppWidgetHostView? {
        return try {
            val info = appWidgetManager.getAppWidgetInfo(appWidgetId) ?: return null
            appWidgetHost.createView(appContext, appWidgetId, info)
        } catch (e: Exception) {
            null
        }
    }

    /** Deallocates [appWidgetId] and removes its binding from the host. */
    fun deleteWidgetId(appWidgetId: Int) {
        try {
            appWidgetHost.deleteAppWidgetId(appWidgetId)
        } catch (e: Exception) {
            // Id may already be gone; nothing else to clean up.
        }
    }

    /** Provider info for a bound id, or null if unknown/deleted. */
    fun getProviderInfo(appWidgetId: Int): AppWidgetProviderInfo? {
        return try {
            appWidgetManager.getAppWidgetInfo(appWidgetId)
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        /** Stable AppWidgetHost id for HiOS 16. */
        const val HOST_ID: Int = 16016
    }
}
