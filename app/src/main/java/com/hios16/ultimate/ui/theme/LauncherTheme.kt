package com.hios16.ultimate.ui.theme

import android.content.Context
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import com.hios16.ultimate.data.SurfaceStyle

data class ThemePalette(
    val backdropColor: Int,
    val backdropOverlayScrim: Int,
    val glassSurface: Int,
    val glassSurfaceElevated: Int,
    val hairlineStroke: Int,
    val hairlineStrokeStrong: Int,
    val accent: Int,
    val accentSoft: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val textMuted: Int,
    val statusGood: Int,
    val statusWarn: Int,
    val statusAlert: Int
)

object LauncherTheme {

    fun palette(style: SurfaceStyle): ThemePalette = when (style) {
        SurfaceStyle.WALLPAPER_GLASS -> ThemePalette(
            backdropColor = 0x00000000,
            backdropOverlayScrim = 0x4506080D,
            glassSurface = 0x8A0D111A,
            glassSurfaceElevated = 0xAA131926,
            hairlineStroke = 0x28FFFFFF,
            hairlineStrokeStrong = 0x38FFFFFF,
            accent = 0xFF63A4FF.toInt(),
            accentSoft = 0x2663A4FF,
            textPrimary = 0xFFF4F6FA.toInt(),
            textSecondary = 0xFFA9B4C7.toInt(),
            textMuted = 0xFF7A8699.toInt(),
            statusGood = 0xFF5BD08A.toInt(),
            statusWarn = 0xFFE8B84B.toInt(),
            statusAlert = 0xFFE8685C.toInt()
        )
        SurfaceStyle.OBSIDIAN_OLED -> ThemePalette(
            backdropColor = 0xFF05070B.toInt(),
            backdropOverlayScrim = 0xFF05070B.toInt(),
            glassSurface = 0xFF10141D.toInt(),
            glassSurfaceElevated = 0xFF161C26.toInt(),
            hairlineStroke = 0x20FFFFFF,
            hairlineStrokeStrong = 0x33FFFFFF,
            accent = 0xFF63A4FF.toInt(),
            accentSoft = 0x2663A4FF,
            textPrimary = 0xFFF4F6FA.toInt(),
            textSecondary = 0xFFA9B4C7.toInt(),
            textMuted = 0xFF748094.toInt(),
            statusGood = 0xFF5BD08A.toInt(),
            statusWarn = 0xFFE8B84B.toInt(),
            statusAlert = 0xFFE8685C.toInt()
        )
        SurfaceStyle.SLATE_FROSTED -> ThemePalette(
            backdropColor = 0xFF121722.toInt(),
            backdropOverlayScrim = 0x33121722,
            glassSurface = 0xE61B2333.toInt(),
            glassSurfaceElevated = 0xF01F2A3F.toInt(),
            hairlineStroke = 0x24FFFFFF,
            hairlineStrokeStrong = 0x3AFFFFFF,
            accent = 0xFF7AB8FF.toInt(),
            accentSoft = 0x267AB8FF,
            textPrimary = 0xFFF4F6FA.toInt(),
            textSecondary = 0xFFACBAD0.toInt(),
            textMuted = 0xFF7E8CA3.toInt(),
            statusGood = 0xFF62D295.toInt(),
            statusWarn = 0xFFE8B84B.toInt(),
            statusAlert = 0xFFEE7364.toInt()
        )
        SurfaceStyle.DEEP_MIDNIGHT -> ThemePalette(
            backdropColor = 0xFF0B1020.toInt(),
            backdropOverlayScrim = 0x400B1020,
            glassSurface = 0xFF141C33.toInt(),
            glassSurfaceElevated = 0xFF1A2440.toInt(),
            hairlineStroke = 0x24FFFFFF,
            hairlineStrokeStrong = 0x3AFFFFFF,
            accent = 0xFF8CE0D4.toInt(),
            accentSoft = 0x268CE0D4,
            textPrimary = 0xFFF2F5FB.toInt(),
            textSecondary = 0xFFA3B1CC.toInt(),
            textMuted = 0xFF76849F.toInt(),
            statusGood = 0xFF5BD08A.toInt(),
            statusWarn = 0xFFE8B84B.toInt(),
            statusAlert = 0xFFE8685C.toInt()
        )
    }

    fun dp(context: Context, value: Float): Int =
        (value * context.resources.displayMetrics.density).toInt().coerceAtLeast(0)

    fun dpF(context: Context, value: Float): Float =
        value * context.resources.displayMetrics.density

    fun spF(context: Context, value: Float): Float =
        value * context.resources.displayMetrics.scaledDensity

    fun glassCard(
        context: Context,
        palette: ThemePalette,
        radiusDp: Float = 24f,
        elevated: Boolean = false
    ): GradientDrawable {
        val strokePx = dpF(context, 1f).toInt().coerceAtLeast(1)
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpF(context, radiusDp)
            setColor(if (elevated) palette.glassSurfaceElevated else palette.glassSurface)
            setStroke(strokePx, palette.hairlineStroke)
        }
    }

    fun pillSurface(
        context: Context,
        palette: ThemePalette,
        fillColor: Int = palette.glassSurfaceElevated,
        strokeColor: Int = palette.hairlineStroke
    ): GradientDrawable {
        val strokePx = dpF(context, 1f).toInt().coerceAtLeast(1)
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpF(context, 999f)
            setColor(fillColor)
            setStroke(strokePx, strokeColor)
        }
    }

    fun tintedIcon(context: Context, resId: Int, color: Int): Drawable? {
        return try {
            ContextCompat.getDrawable(context, resId)?.mutate()?.let { raw ->
                DrawableCompat.wrap(raw).apply { DrawableCompat.setTint(this, color) }
            }
        } catch (_: RuntimeException) {
            null
        }
    }

    fun applyBackdropBlurIfSupported(view: View, radiusPx: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || radiusPx <= 0) return
        try {
            val radius = radiusPx.toFloat()
            view.setRenderEffect(
                RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
            )
        } catch (_: RuntimeException) {
            // Blur is decorative only; failure must never break the launcher surface.
        }
    }
}
