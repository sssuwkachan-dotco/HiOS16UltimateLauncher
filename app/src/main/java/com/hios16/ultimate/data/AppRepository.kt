package com.hios16.ultimate.data

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import com.hios16.ultimate.ui.icons.HairlineIconPack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AppRepository(private val context: Context) {

    private val appContext: Context = context.applicationContext

    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    val apps: StateFlow<List<AppEntry>> = _apps.asStateFlow()

    private val iconCache = LruCache<String, Drawable>(MAX_ICON_CACHE_ENTRIES)
    private val latestStyleIconCache = java.util.concurrent.ConcurrentHashMap<String, Drawable>()
    private var refreshJob: Job? = null

    fun refreshAsync(scope: CoroutineScope) {
        refreshJob?.cancel()
        refreshJob = scope.launch(Dispatchers.IO) {
            val loaded = loadAppsOnIo()
            _apps.value = loaded
        }
    }

    private fun loadAppsOnIo(): List<AppEntry> {
        val pm = appContext.packageManager
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolved = try {
            pm.queryIntentActivities(intent, 0)
        } catch (_: RuntimeException) {
            emptyList()
        }
        val selfPackage = appContext.packageName
        val seenPackages = HashSet<String>()
        val entries = ArrayList<AppEntry>(resolved.size)
        for (info in resolved) {
            val activityInfo = info.activityInfo ?: continue
            val pkg = activityInfo.packageName ?: continue
            if (pkg == selfPackage) continue
            if (!seenPackages.add(pkg)) continue
            val label = info.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
            val appInfo = activityInfo.applicationInfo
            entries += AppEntry(
                packageName = pkg,
                activityName = activityInfo.name ?: continue,
                label = label,
                category = classify(pkg, appInfo)
            )
        }
        return entries.sortedBy { it.sortKey }
    }

    private fun classify(packageName: String, appInfo: ApplicationInfo?): AppCategory {
        val pkg = packageName.lowercase()

        if (isSystemPackage(pkg)) return AppCategory.SYSTEM

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && appInfo != null) {
            when (appInfo.category) {
                ApplicationInfo.CATEGORY_SOCIAL -> return AppCategory.SOCIAL
                ApplicationInfo.CATEGORY_VIDEO,
                ApplicationInfo.CATEGORY_AUDIO,
                ApplicationInfo.CATEGORY_IMAGE -> return AppCategory.MEDIA
                ApplicationInfo.CATEGORY_PRODUCTIVITY,
                ApplicationInfo.CATEGORY_MAPS,
                ApplicationInfo.CATEGORY_ACCESSIBILITY -> return AppCategory.TOOLS
                ApplicationInfo.CATEGORY_GAME -> return AppCategory.MEDIA
                ApplicationInfo.CATEGORY_NEWS -> return AppCategory.MEDIA
                else -> Unit
            }
        }

        return when {
            SOCIAL_TOKENS.any { it in pkg } -> AppCategory.SOCIAL
            MEDIA_TOKENS.any { it in pkg } -> AppCategory.MEDIA
            SYSTEM_TOKENS.any { it in pkg } -> AppCategory.SYSTEM
            else -> AppCategory.TOOLS
        }
    }

    private fun isSystemPackage(pkg: String): Boolean =
        pkg.startsWith("com.android.systemui") ||
            pkg.startsWith("com.android.phone") ||
            pkg.startsWith("com.android.server")

    suspend fun loadNormalizedIcon(
        entry: AppEntry,
        iconStyle: IconStyle,
        sizePx: Int,
        accentColor: Int = DEFAULT_ACCENT
    ): Drawable {
        val key = cacheKey(entry, iconStyle, sizePx, accentColor)
        iconCache.get(key)?.let { return it }
        val created = withContext(Dispatchers.Default) {
            val source = loadSourceIcon(entry) ?: appContext.packageManager.defaultActivityIcon
            HairlineIconPack.createSquircleIcon(
                context = appContext,
                source = source,
                sizePx = sizePx,
                style = iconStyle,
                packageName = entry.packageName,
                accentColor = accentColor
            )
        }
        iconCache.put(key, created)
        latestStyleIconCache[styleKey(entry, iconStyle)] = created
        return created
    }

    fun getCachedIcon(
        entry: AppEntry,
        iconStyle: IconStyle,
        sizePx: Int = -1,
        accentColor: Int = DEFAULT_ACCENT
    ): Drawable? {
        if (sizePx > 0) {
            return iconCache.get(cacheKey(entry, iconStyle, sizePx, accentColor))
        }
        return latestStyleIconCache[styleKey(entry, iconStyle)]
    }

    private fun styleKey(entry: AppEntry, iconStyle: IconStyle): String =
        "${entry.componentKey}|${iconStyle.name}"

    private fun cacheKey(
        entry: AppEntry,
        iconStyle: IconStyle,
        sizePx: Int,
        accentColor: Int
    ): String = "${entry.componentKey}|${iconStyle.name}|$sizePx|$accentColor"

    fun clearIconCache() {
        iconCache.evictAll()
        latestStyleIconCache.clear()
    }

    private fun loadSourceIcon(entry: AppEntry): Drawable? {
        val pm = appContext.packageManager
        return try {
            pm.getActivityIcon(ComponentName(entry.packageName, entry.activityName))
        } catch (_: PackageManager.NameNotFoundException) {
            try {
                pm.getApplicationIcon(entry.packageName)
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        } catch (_: RuntimeException) {
            null
        }
    }

    fun launchApp(context: Context, entry: AppEntry): Boolean {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            component = ComponentName(entry.packageName, entry.activityName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    fun resolveDefaultDockPackages(allApps: List<AppEntry>): List<String> {
        if (allApps.isEmpty()) return emptyList()
        val picked = ArrayList<String>(MAX_DOCK_SIZE)

        fun pick(tokens: List<String>) {
            if (picked.size >= MAX_DOCK_SIZE) return
            for (token in tokens) {
                val match = allApps.firstOrNull { app ->
                    app.packageName !in picked && token in app.packageName.lowercase()
                }
                if (match != null) {
                    picked += match.packageName
                    return
                }
            }
        }

        pick(PHONE_TOKENS)
        pick(MESSAGE_TOKENS)
        pick(BROWSER_TOKENS)
        pick(CAMERA_TOKENS)

        if (picked.size < MAX_DOCK_SIZE) {
            for (app in allApps) {
                if (picked.size >= MAX_DOCK_SIZE) break
                if (app.packageName !in picked) picked += app.packageName
            }
        }
        return picked.take(MAX_DOCK_SIZE)
    }

    fun registerPackageReceiver(context: Context, scope: CoroutineScope): BroadcastReceiver {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receivedContext: Context?, intent: Intent?) {
                clearIconCache()
                refreshAsync(scope)
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                context.registerReceiver(receiver, filter)
            }
        } catch (_: RuntimeException) {
            // Registration is best-effort; refreshAsync can still be called manually.
        }
        return receiver
    }

    companion object {
        private const val MAX_ICON_CACHE_ENTRIES = 160
        private const val MAX_DOCK_SIZE = 4
        private const val DEFAULT_ACCENT = 0xFF63A4FF.toInt()

        private val SOCIAL_TOKENS = listOf(
            "facebook", "messenger", "instagram", "twitter", "whatsapp", "telegram",
            "snapchat", "tiktok", "discord", "linkedin", "reddit", "skype", "signal",
            "viber", "wechat", "social", "messaging", "chat"
        )
        private val MEDIA_TOKENS = listOf(
            "youtube", "spotify", "music", "video", "player", "gallery", "photos",
            "netflix", "twitch", "podcast", "audio", "media", "camera", "photo",
            "cinema", "stream", "hulu", "disney"
        )
        private val SYSTEM_TOKENS = listOf(
            "systemui", "android.settings", ".settings", "updater", "backup",
            "provision", "permissioncontroller", "packageinstaller"
        )

        private val PHONE_TOKENS = listOf("dialer", "telecom", "incallui", "phone", "incall")
        private val MESSAGE_TOKENS = listOf("messaging", ".sms", "mms", "conversation", "messenger", "messages")
        private val BROWSER_TOKENS = listOf("chrome", "browser", "firefox", "webkit", "opera", "brave")
        private val CAMERA_TOKENS = listOf("camera", "cameragoogle", "opencamera")
    }
}
