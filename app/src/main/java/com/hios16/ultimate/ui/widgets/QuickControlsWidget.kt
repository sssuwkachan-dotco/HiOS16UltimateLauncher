package com.hios16.ultimate.ui.widgets

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.RequiresApi
import com.hios16.ultimate.R
import com.hios16.ultimate.ui.icons.HairlineIconPack
import com.hios16.ultimate.ui.motion.SpringMotion
import com.hios16.ultimate.ui.theme.LauncherTheme
import com.hios16.ultimate.ui.theme.ThemePalette

/**
 * Tactile 5-pill Hairline Quick Controls bar.
 *
 * Real features only: camera torch (API 23+), ringer mode cycling,
 * Wi-Fi / Bluetooth settings panels. Every pill is a 48dp+ touch
 * target with spring press feedback.
 */
class QuickControlsWidget @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    /** Invoked when the Customize (sliders) pill is tapped. */
    var onOpenSettings: () -> Unit = {}

    private var palette: ThemePalette? = null

    private var torchOn: Boolean = false
    private var torchCameraId: String? = null
    private var torchCallbackRef: CameraManager.TorchCallback? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    // Pills: container, icon, label
    private val flashlightPill = LinearLayout(context)
    private val flashlightIcon = ImageView(context)
    private val flashlightLabel = TextView(context)

    private val soundPill = LinearLayout(context)
    private val soundIcon = ImageView(context)
    private val soundLabel = TextView(context)

    private val wifiPill = LinearLayout(context)
    private val wifiIcon = ImageView(context)
    private val wifiLabel = TextView(context)

    private val bluetoothPill = LinearLayout(context)
    private val bluetoothIcon = ImageView(context)
    private val bluetoothLabel = TextView(context)

    private val customizePill = LinearLayout(context)
    private val customizeIcon = ImageView(context)
    private val customizeLabel = TextView(context)

    init {
        orientation = LinearLayout.HORIZONTAL
        val pad = dp(10f)
        setPadding(pad, dp(10f), pad, dp(10f))

        flashlightPill.apply { setOnClickListener { toggleTorch() } }
        soundPill.apply { setOnClickListener { cycleRingerMode() } }
        wifiPill.apply { setOnClickListener { openWifiSettings() } }
        bluetoothPill.apply { setOnClickListener { openBluetoothSettings() } }
        customizePill.apply {
            setOnClickListener {
                SpringMotion.tickHaptic(this@QuickControlsWidget)
                onOpenSettings.invoke()
            }
        }

        listOf(
            flashlightPill to Triple(flashlightIcon, flashlightLabel, "Torch"),
            soundPill to Triple(soundIcon, soundLabel, "Sound"),
            wifiPill to Triple(wifiIcon, wifiLabel, "Wi-Fi"),
            bluetoothPill to Triple(bluetoothIcon, bluetoothLabel, "Bluetooth"),
            customizePill to Triple(customizeIcon, customizeLabel, "Customize")
        ).forEachIndexed { index, (pill, parts) ->
            val (icon, label, text) = parts
            setupPill(pill, icon, label, text)
            val params = LayoutParams(0, dp(56f), 1f).apply {
                if (index > 0) leftMargin = dp(8f)
            }
            addView(pill, params)
        }

        if (Build.VERSION.SDK_INT >= 23) {
            registerTorchCallback()
        }
        refreshStates()
    }

    private fun setupPill(
        pill: LinearLayout,
        icon: ImageView,
        label: TextView,
        text: String
    ) {
        pill.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            minimumHeight = dp(48f)
            setPadding(dp(4f), dp(6f), dp(4f), dp(6f))
        }
        icon.apply {
            layoutParams = LayoutParams(dp(22f), dp(22f))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        label.apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.parseColor("#A9B4C7"))
            gravity = Gravity.CENTER
            maxLines = 1
            layoutParams = LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(3f) }
        }
        pill.addView(icon)
        pill.addView(label)
        SpringMotion.attachPressSpring(pill)
    }

    // ---- Palette / state refresh ---------------------------------------------

    fun applyPalette(palette: ThemePalette) {
        this.palette = palette
        background = LauncherTheme.glassCard(context, palette, radiusDp = 24f)
        refreshStates()
    }

    /** Re-reads real torch / ringer / Wi-Fi / Bluetooth state into the pills. */
    fun refreshStates() {
        val p = palette
        val inactiveFill = p?.glassSurfaceElevated ?: Color.parseColor("#1A2233")
        val inactiveStroke = p?.hairlineStroke ?: Color.parseColor("#24FFFFFF")
        val inactiveTint = p?.textSecondary ?: Color.parseColor("#A9B4C7")
        val inactiveLabel = p?.textSecondary ?: Color.parseColor("#A9B4C7")
        val activeTint = p?.accent ?: Color.WHITE
        val activeLabel = p?.textPrimary ?: Color.WHITE

        // Flashlight
        flashlightPill.background = LauncherTheme.pillSurface(
            context, requirePalette(),
            fillColor = if (torchOn) (p?.accentSoft ?: inactiveFill) else inactiveFill,
            strokeColor = if (torchOn) (p?.accent ?: inactiveStroke) else inactiveStroke
        )
        flashlightIcon.setImageDrawable(
            HairlineIconPack.dualStateDrawable(
                context, R.drawable.ic_hl_flashlight, null,
                torchOn, if (torchOn) activeTint else inactiveTint
            )
        )
        flashlightLabel.setTextColor(if (torchOn) activeLabel else inactiveLabel)
        flashlightPill.contentDescription =
            if (torchOn) "Flashlight on. Tap to turn off." else "Flashlight off. Tap to turn on."

        // Sound / ringer
        val ringerMode = readRingerMode()
        val (soundOutline, soundSolid, soundActive, soundTint, soundText) = when (ringerMode) {
            AudioManager.RINGER_MODE_VIBRATE -> SoundVisual(
                R.drawable.ic_hl_bell, R.drawable.ic_hl_bell_solid, true,
                activeTint, "Vibrate"
            )
            AudioManager.RINGER_MODE_SILENT -> SoundVisual(
                R.drawable.ic_hl_volume, null, true,
                p?.statusWarn ?: inactiveTint, "Silent"
            )
            else -> SoundVisual(
                R.drawable.ic_hl_volume, R.drawable.ic_hl_volume_solid, false,
                inactiveTint, "Sound"
            )
        }
        val soundIsAlert = ringerMode == AudioManager.RINGER_MODE_SILENT
        soundPill.background = LauncherTheme.pillSurface(
            context, requirePalette(),
            fillColor = if (soundActive && !soundIsAlert) {
                p?.accentSoft ?: inactiveFill
            } else if (soundIsAlert) {
                p?.accentSoft ?: inactiveFill
            } else {
                inactiveFill
            },
            strokeColor = if (soundActive) {
                if (soundIsAlert) (p?.statusWarn ?: inactiveStroke)
                else (p?.accent ?: inactiveStroke)
            } else {
                inactiveStroke
            }
        )
        soundIcon.setImageDrawable(
            HairlineIconPack.dualStateDrawable(
                context, soundOutline, soundSolid, soundActive, soundTint
            )
        )
        soundLabel.text = soundText
        soundLabel.setTextColor(if (soundActive) activeLabel else inactiveLabel)
        soundPill.contentDescription = "Ringer $soundText. Tap to change ring mode."

        // Wi-Fi (best-effort real state; neutral if permission unavailable)
        val wifiEnabled = readWifiEnabledOrNull()
        wifiPill.background = LauncherTheme.pillSurface(
            context, requirePalette(),
            fillColor = if (wifiEnabled == true) (p?.accentSoft ?: inactiveFill) else inactiveFill,
            strokeColor = if (wifiEnabled == true) (p?.accent ?: inactiveStroke) else inactiveStroke
        )
        wifiIcon.setImageDrawable(
            HairlineIconPack.dualStateDrawable(
                context, R.drawable.ic_hl_wifi, null,
                wifiEnabled == true, if (wifiEnabled == true) activeTint else inactiveTint
            )
        )
        wifiLabel.setTextColor(if (wifiEnabled == true) activeLabel else inactiveLabel)
        wifiPill.contentDescription = "Wi-Fi settings."

        // Bluetooth (best-effort real state; neutral if permission unavailable)
        val btEnabled = readBluetoothEnabledOrNull()
        bluetoothPill.background = LauncherTheme.pillSurface(
            context, requirePalette(),
            fillColor = if (btEnabled == true) (p?.accentSoft ?: inactiveFill) else inactiveFill,
            strokeColor = if (btEnabled == true) (p?.accent ?: inactiveStroke) else inactiveStroke
        )
        bluetoothIcon.setImageDrawable(
            HairlineIconPack.dualStateDrawable(
                context, R.drawable.ic_hl_bluetooth, null,
                btEnabled == true, if (btEnabled == true) activeTint else inactiveTint
            )
        )
        bluetoothLabel.setTextColor(if (btEnabled == true) activeLabel else inactiveLabel)
        bluetoothPill.contentDescription = "Bluetooth settings."

        // Customize
        customizePill.background = LauncherTheme.pillSurface(
            context, requirePalette(),
            fillColor = inactiveFill,
            strokeColor = inactiveStroke
        )
        customizeIcon.setImageDrawable(
            HairlineIconPack.dualStateDrawable(
                context, R.drawable.ic_hl_sliders_vertical, null, false, inactiveTint
            )
        )
        customizeLabel.setTextColor(inactiveLabel)
        customizePill.contentDescription = "Customize launcher."
    }

    private data class SoundVisual(
        val outlineRes: Int,
        val solidRes: Int?,
        val active: Boolean,
        val tint: Int,
        val text: String
    )

    private fun requirePalette(): ThemePalette {
        palette?.let { return it }
        return LauncherTheme.palette(
            com.hios16.ultimate.data.SurfaceStyle.OBSIDIAN_OLED
        )
    }

    // ---- Torch (API 23+) --------------------------------------------------------

    private fun toggleTorch() {
        SpringMotion.tickHaptic(this)
        if (Build.VERSION.SDK_INT < 23) return
        val target = !torchOn
        if (setTorchModeCompat(target)) {
            torchOn = target
            refreshStates()
        }
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private fun setTorchModeCompat(enabled: Boolean): Boolean {
        val cameraId = findTorchCameraId() ?: return false
        return try {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                ?: return false
            manager.setTorchMode(cameraId, enabled)
            true
        } catch (e: Exception) {
            false
        }
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private fun findTorchCameraId(): String? {
        torchCameraId?.let { return it }
        return try {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                ?: return null
            var fallbackWithFlash: String? = null
            for (id in manager.cameraIdList) {
                val characteristics = manager.getCameraCharacteristics(id)
                val hasFlash = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                if (!hasFlash) continue
                val facing = characteristics.get(CameraCharacteristics.LENS_FACING)
                if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                    torchCameraId = id
                    return id
                }
                if (fallbackWithFlash == null) fallbackWithFlash = id
            }
            torchCameraId = fallbackWithFlash
            fallbackWithFlash
        } catch (e: Exception) {
            null
        }
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private fun registerTorchCallback() {
        if (torchCallbackRef != null) return
        try {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                ?: return
            val callback = object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                    super.onTorchModeChanged(cameraId, enabled)
                    val knownId = torchCameraId
                    if (knownId == null || cameraId == knownId) {
                        if (torchOn != enabled) {
                            torchOn = enabled
                            mainHandler.post { refreshStates() }
                        }
                    }
                }
            }
            manager.registerTorchCallback(callback, mainHandler)
            torchCallbackRef = callback
        } catch (e: Exception) {
            torchCallbackRef = null
        }
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private fun unregisterTorchCallback() {
        val callback = torchCallbackRef ?: return
        try {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            manager?.unregisterTorchCallback(callback)
        } catch (e: Exception) {
            // Best-effort cleanup.
        }
        torchCallbackRef = null
    }

    /** Turns the torch off (if we lit it) and unregisters the torch callback. */
    fun release() {
        if (Build.VERSION.SDK_INT >= 23) {
            unregisterTorchCallback()
            if (torchOn) {
                if (setTorchModeCompat(false)) {
                    torchOn = false
                }
            }
        }
        mainHandler.removeCallbacksAndMessages(null)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (Build.VERSION.SDK_INT >= 23) {
            registerTorchCallback()
        }
        refreshStates()
    }

    override fun onDetachedFromWindow() {
        if (Build.VERSION.SDK_INT >= 23) {
            unregisterTorchCallback()
        }
        super.onDetachedFromWindow()
    }

    // ---- Ringer -------------------------------------------------------------------

    private fun readRingerMode(): Int {
        return try {
            val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            manager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        } catch (e: Exception) {
            AudioManager.RINGER_MODE_NORMAL
        }
    }

    private fun cycleRingerMode() {
        SpringMotion.tickHaptic(this)
        val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return
        val current = readRingerMode()
        val next = when (current) {
            AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_VIBRATE
            AudioManager.RINGER_MODE_VIBRATE -> AudioManager.RINGER_MODE_SILENT
            else -> AudioManager.RINGER_MODE_NORMAL
        }
        try {
            manager.ringerMode = next
        } catch (e: SecurityException) {
            // DND access not granted for Silent (API 23+ policy): show real Volume UI.
            try {
                manager.adjustStreamVolume(
                    AudioManager.STREAM_RING,
                    AudioManager.ADJUST_SAME,
                    AudioManager.FLAG_SHOW_UI
                )
            } catch (ignored: Exception) {
                // Volume UI unavailable — state pill simply stays truthful.
            }
        } catch (e: Exception) {
            try {
                manager.adjustStreamVolume(
                    AudioManager.STREAM_RING,
                    AudioManager.ADJUST_SAME,
                    AudioManager.FLAG_SHOW_UI
                )
            } catch (ignored: Exception) {
                // No-op.
            }
        }
        refreshStates()
    }

    // ---- Connectivity state (best effort, permission-safe) -----------------------

    private fun readWifiEnabledOrNull(): Boolean? {
        return try {
            val manager = context.applicationContext
                .getSystemService(Context.WIFI_SERVICE) as? WifiManager
            manager?.isWifiEnabled
        } catch (e: Exception) {
            null
        }
    }

    private fun readBluetoothEnabledOrNull(): Boolean? {
        return try {
            if (Build.VERSION.SDK_INT < 18) return null
            val manager = context.getSystemService(Context.BLUETOOTH_SERVICE)
                as? android.bluetooth.BluetoothManager
            manager?.adapter?.isEnabled
        } catch (e: Exception) {
            null
        }
    }

    // ---- Settings intents ------------------------------------------------------------

    private fun openWifiSettings() {
        SpringMotion.tickHaptic(this)
        val attempts = mutableListOf<Intent>()
        if (Build.VERSION.SDK_INT >= 29) {
            attempts += Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
        }
        attempts += Intent(Settings.ACTION_WIFI_SETTINGS)
        attempts += Intent(Settings.ACTION_SETTINGS)
        for (candidate in attempts) {
            if (launchIntent(candidate)) return
        }
    }

    private fun openBluetoothSettings() {
        SpringMotion.tickHaptic(this)
        val attempts = listOf(
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS),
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
