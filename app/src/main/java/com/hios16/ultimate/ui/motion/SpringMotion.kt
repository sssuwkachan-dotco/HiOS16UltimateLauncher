package com.hios16.ultimate.ui.motion

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.hios16.ultimate.R

object SpringMotion {

    private class PressHolder(view: View) {
        val scaleX: SpringAnimation = SpringAnimation(view, DynamicAnimation.SCALE_X, 1f)
        val scaleY: SpringAnimation = SpringAnimation(view, DynamicAnimation.SCALE_Y, 1f)
    }

    private const val REDUCED_MOTION_TTL_MS = 2_000L

    @Volatile
    private var cachedReducedMotion: Boolean = false

    @Volatile
    private var cachedReducedMotionAtMs: Long = 0L

    /**
     * Reads [Settings.Global.ANIMATOR_DURATION_SCALE] with a short TTL cache
     * so 60-120 Hz touch-move gesture paths never perform Binder IPC per frame.
     */
    fun isReducedMotion(context: Context): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - cachedReducedMotionAtMs < REDUCED_MOTION_TTL_MS) {
            return cachedReducedMotion
        }
        val reduced = try {
            val scale = Settings.Global.getFloat(
                context.applicationContext.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
            scale == 0f
        } catch (_: Settings.SettingNotFoundException) {
            false
        } catch (_: RuntimeException) {
            false
        }
        cachedReducedMotion = reduced
        cachedReducedMotionAtMs = now
        return reduced
    }

    /**
     * Stores the [PressHolder] directly on [view] via a resource tag ID rather
     * than a static map, so recycled or discarded views are always GC-eligible
     * with zero memory leaks.
     */
    fun attachPressSpring(view: View, pressedScale: Float = 0.94f, haptic: Boolean = true) {
        val holder = (view.getTag(R.id.tag_press_holder) as? PressHolder)
            ?: PressHolder(view).also { view.setTag(R.id.tag_press_holder, it) }

        view.setOnTouchListener { touchedView, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (!isReducedMotion(touchedView.context)) {
                        animateScale(holder, pressedScale, stiffness = 650f, damping = 0.78f)
                        if (haptic) tickHaptic(touchedView)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!isReducedMotion(touchedView.context)) {
                        animateScale(holder, 1f, stiffness = 500f, damping = 0.62f)
                    } else {
                        holder.scaleX.cancel()
                        holder.scaleY.cancel()
                        touchedView.scaleX = 1f
                        touchedView.scaleY = 1f
                    }
                }
                else -> Unit
            }
            // Never consume the event: click / long-click listeners keep working.
            false
        }
    }

    private fun animateScale(holder: PressHolder, target: Float, stiffness: Float, damping: Float) {
        holder.scaleX.spring.setStiffness(stiffness).setDampingRatio(damping)
        holder.scaleY.spring.setStiffness(stiffness).setDampingRatio(damping)
        holder.scaleX.animateToFinalPosition(target)
        holder.scaleY.animateToFinalPosition(target)
    }

    @Suppress("UNCHECKED_CAST")
    private fun getOrCreateSpringMap(
        view: View
    ): MutableMap<DynamicAnimation.ViewProperty, SpringAnimation> {
        val existing = view.getTag(R.id.tag_active_springs)
            as? MutableMap<DynamicAnimation.ViewProperty, SpringAnimation>
        if (existing != null) return existing
        return mutableMapOf<DynamicAnimation.ViewProperty, SpringAnimation>().also {
            view.setTag(R.id.tag_active_springs, it)
        }
    }

    fun springTo(
        view: View,
        property: DynamicAnimation.ViewProperty,
        target: Float,
        damping: Float = SpringForce.DAMPING_RATIO_NO_BOUNCE,
        stiffness: Float = SpringForce.STIFFNESS_MEDIUM
    ) {
        if (isReducedMotion(view.context)) {
            @Suppress("UNCHECKED_CAST")
            val map = view.getTag(R.id.tag_active_springs)
                as? MutableMap<DynamicAnimation.ViewProperty, SpringAnimation>
            map?.remove(property)?.cancel()
            property.setValue(view, target)
            return
        }
        try {
            val map = getOrCreateSpringMap(view)
            val anim = map.getOrPut(property) { SpringAnimation(view, property, target) }
            anim.spring.setStiffness(stiffness).setDampingRatio(damping)
            anim.animateToFinalPosition(target)
        } catch (_: RuntimeException) {
            property.setValue(view, target)
        }
    }

    fun cancelSprings(view: View) {
        @Suppress("UNCHECKED_CAST")
        val map = view.getTag(R.id.tag_active_springs)
            as? MutableMap<DynamicAnimation.ViewProperty, SpringAnimation> ?: return
        map.values.forEach { it.cancel() }
        map.clear()
    }

    fun revealStaggered(
        views: List<View>,
        startDelayMs: Long = 0L,
        stepMs: Long = 22L
    ) {
        if (views.isEmpty()) return
        val context = views.first().context
        if (isReducedMotion(context)) {
            views.forEach { view ->
                view.alpha = 1f
                view.translationY = 0f
            }
            return
        }
        val risePx = 14f * context.resources.displayMetrics.density
        views.forEachIndexed { index, view ->
            view.alpha = 0f
            view.translationY = risePx
            view.setLayerType(View.LAYER_TYPE_HARDWARE, null)
            val delay = startDelayMs + index.toLong() * stepMs
            view.postDelayed({
                try {
                    val fade = SpringAnimation(view, DynamicAnimation.ALPHA, 1f).apply {
                        spring.stiffness = SpringForce.STIFFNESS_LOW
                        spring.dampingRatio = SpringForce.DAMPING_RATIO_NO_BOUNCE
                    }
                    val rise = SpringAnimation(view, DynamicAnimation.TRANSLATION_Y, 0f).apply {
                        spring.stiffness = SpringForce.STIFFNESS_LOW
                        spring.dampingRatio = SpringForce.DAMPING_RATIO_NO_BOUNCE
                    }
                    fade.addEndListener { _, _, _, _ ->
                        view.setLayerType(View.LAYER_TYPE_NONE, null)
                    }
                    fade.start()
                    rise.start()
                } catch (_: RuntimeException) {
                    view.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setDuration(240L)
                        .setInterpolator(DecelerateInterpolator())
                        .withEndAction { view.setLayerType(View.LAYER_TYPE_NONE, null) }
                        .start()
                }
            }, delay)
        }
    }

    fun tickHaptic(view: View) {
        try {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        } catch (_: RuntimeException) {
            // Haptics are best-effort feedback only.
        }
    }
}
