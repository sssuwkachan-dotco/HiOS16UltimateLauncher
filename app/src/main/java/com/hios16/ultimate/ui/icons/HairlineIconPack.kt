package com.hios16.ultimate.ui.icons

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import com.hios16.ultimate.R
import com.hios16.ultimate.data.IconStyle
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

object HairlineIconPack {

    fun createSquircleIcon(
        context: Context,
        source: Drawable,
        sizePx: Int,
        style: IconStyle,
        packageName: String,
        accentColor: Int
    ): Drawable {
        if (sizePx <= 0) return source

        val hairlineRes = if (style == IconStyle.HAIRLINE_MINIMAL) {
            getCoreHairlineIconRes(packageName)
        } else {
            null
        }
        if (hairlineRes != null) {
            renderHairlineTile(context, hairlineRes, sizePx, accentColor)?.let { return it }
        }

        val bitmap = try {
            Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            return source
        } catch (_: RuntimeException) {
            return source
        }
        val canvas = Canvas(bitmap)
        val hairlinePx = (context.resources.displayMetrics.density * 1f).toInt().coerceAtLeast(1)

        if (style == IconStyle.CIRCLE) {
            renderCircle(context, canvas, source, sizePx, hairlinePx)
        } else {
            renderSquircle(context, canvas, source, sizePx, hairlinePx)
        }
        return BitmapDrawable(context.resources, bitmap)
    }

    private fun renderHairlineTile(
        context: Context,
        @DrawableRes resId: Int,
        sizePx: Int,
        accentColor: Int
    ): Drawable? {
        val rawGlyph = ContextCompat.getDrawable(context, resId)?.mutate() ?: return null
        val glyph = DrawableCompat.wrap(rawGlyph)
        DrawableCompat.setTint(glyph, accentColor)
        val bitmap = try {
            Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            return null
        } catch (_: RuntimeException) {
            return null
        }
        val canvas = Canvas(bitmap)
        val strokePx = (context.resources.displayMetrics.density * 1f).coerceAtLeast(1f)
        val path = squirclePath(sizePx.toFloat(), insetPx = 0f)
        val rimPath = squirclePath(sizePx.toFloat(), insetPx = strokePx / 2f)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, sizePx.toFloat(),
                intArrayOf(TILE_TOP, TILE_BOTTOM),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(path, fillPaint)
        drawSheen(canvas, path, sizePx)
        strokeHairline(canvas, rimPath, strokePx)

        val inset = (sizePx * 0.22f).toInt()
        glyph.setBounds(inset, inset, sizePx - inset, sizePx - inset)
        glyph.draw(canvas)
        return BitmapDrawable(context.resources, bitmap)
    }

    private fun renderSquircle(
        context: Context,
        canvas: Canvas,
        source: Drawable,
        sizePx: Int,
        hairlinePx: Int
    ) {
        val strokePx = hairlinePx.toFloat().coerceAtLeast(1f)
        val path = squirclePath(sizePx.toFloat(), insetPx = 0f)
        val rimPath = squirclePath(sizePx.toFloat(), insetPx = strokePx / 2f)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, sizePx.toFloat(),
                intArrayOf(TILE_TOP, TILE_BOTTOM),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(path, fillPaint)

        val pristine = source.constantState?.newDrawable(context.resources)?.mutate() ?: source.mutate()
        canvas.save()
        @Suppress("DEPRECATION")
        canvas.clipPath(path)
        pristine.setBounds(0, 0, sizePx, sizePx)
        pristine.draw(canvas)
        drawSheen(canvas, path, sizePx)
        canvas.restore()

        strokeHairline(canvas, rimPath, strokePx)
    }

    private fun renderCircle(
        context: Context,
        canvas: Canvas,
        source: Drawable,
        sizePx: Int,
        hairlinePx: Int
    ) {
        val strokePx = hairlinePx.toFloat().coerceAtLeast(1f)
        val radius = sizePx / 2f
        val circle = Path().apply {
            addCircle(radius, radius, radius, Path.Direction.CW)
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TILE_BOTTOM }
        canvas.drawPath(circle, fillPaint)

        val pristine = source.constantState?.newDrawable(context.resources)?.mutate() ?: source.mutate()
        canvas.save()
        @Suppress("DEPRECATION")
        canvas.clipPath(circle)
        pristine.setBounds(0, 0, sizePx, sizePx)
        pristine.draw(canvas)
        canvas.restore()

        val rim = Path().apply {
            addCircle(radius, radius, radius - strokePx / 2f, Path.Direction.CW)
        }
        strokeHairline(canvas, rim, strokePx)
    }

    private fun drawSheen(canvas: Canvas, clip: Path, sizePx: Int) {
        canvas.save()
        @Suppress("DEPRECATION")
        canvas.clipPath(clip)
        val sheen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, sizePx * 0.55f,
                intArrayOf(0x1AFFFFFF, 0x00FFFFFF),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, sizePx.toFloat(), sizePx * 0.55f, sheen)
        canvas.restore()
    }

    private fun strokeHairline(canvas: Canvas, path: Path, strokePx: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = HAIRLINE_RIM
            strokeWidth = strokePx
        }
        canvas.drawPath(path, paint)
    }

    /**
     * True superellipse (Lamé curve, exponent 4.5): continuous curvature that
     * bulges toward the corners like a flagship squircle, unlike a rounded rect.
     */
    private fun squirclePath(size: Float, insetPx: Float): Path {
        val rect = RectF(insetPx, insetPx, size - insetPx, size - insetPx)
        val centerX = rect.centerX()
        val centerY = rect.centerY()
        val rx = rect.width() / 2f
        val ry = rect.height() / 2f
        val exponent = 2f / 4.5f
        val path = Path()
        val segments = 72
        for (i in 0..segments) {
            val theta = (Math.PI * 2.0 * i / segments).toFloat()
            val c = cos(theta)
            val s = sin(theta)
            val x = centerX + rx * sign(c) * abs(c).pow(exponent)
            val y = centerY + ry * sign(s) * abs(s).pow(exponent)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return path
    }

    fun getCoreHairlineIconRes(packageName: String): Int? {
        val pkg = packageName.lowercase()
        return when {
            listOf("dialer", "telecom", "incallui", "phone").any { it in pkg } ->
                R.drawable.ic_hl_phone
            listOf("messaging", "sms", "mms", "conversation", "messages").any { it in pkg } ->
                R.drawable.ic_hl_message
            "camera" in pkg -> R.drawable.ic_hl_camera
            listOf("chrome", "browser", "firefox", "webkit").any { it in pkg } ->
                R.drawable.ic_hl_globe
            "settings" in pkg -> R.drawable.ic_hl_settings
            listOf("deskclock", "clock", "alarmclock").any { it in pkg } ->
                R.drawable.ic_hl_clock
            "calendar" in pkg -> R.drawable.ic_hl_calendar
            listOf("music", "spotify", "audio").any { it in pkg } -> R.drawable.ic_hl_music
            listOf("photos", "gallery", "photo", "image", "mediaeditor").any { it in pkg } ->
                R.drawable.ic_hl_image
            listOf("files", "filebrowser", "documentsui", ".filemanager").any { it in pkg } ->
                R.drawable.ic_hl_folder
            "calculator" in pkg -> R.drawable.ic_hl_calculator
            listOf("gmail", "mail", "email", "outlook").any { it in pkg } -> R.drawable.ic_hl_mail
            listOf("maps", "compass").any { it in pkg } -> R.drawable.ic_hl_compass
            else -> null
        }
    }

    fun dualStateDrawable(
        context: Context,
        @DrawableRes outlineRes: Int,
        @DrawableRes solidRes: Int?,
        active: Boolean,
        tint: Int
    ): Drawable? {
        val resId = if (active && solidRes != null) solidRes else outlineRes
        return try {
            ContextCompat.getDrawable(context, resId)?.mutate()?.let { raw ->
                DrawableCompat.wrap(raw).apply { DrawableCompat.setTint(this, tint) }
            }
        } catch (_: RuntimeException) {
            null
        }
    }

    private const val TILE_TOP = 0xFF1A2233.toInt()
    private const val TILE_BOTTOM = 0xFF0D111A.toInt()
    private const val HAIRLINE_RIM = 0x26FFFFFF
}
