package com.winweather.depth

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce

/**
 * ColorOS 17 Luminous Motion & Aqua Dynamics spring physics helper:
 * - Tactile press squish with damped spring rebound on buttons & cards.
 * - Staggered harmonic entrance cascades when switching cities.
 */
object FluidSpringPhysics {

    @SuppressLint("ClickableViewAccessibility")
    fun attachTactileSpring(view: View, pressedScale: Float = 0.93f) {
        val springX = SpringAnimation(view, DynamicAnimation.SCALE_X, 1f).apply {
            spring = SpringForce(1f).apply {
                stiffness = SpringForce.STIFFNESS_MEDIUM
                dampingRatio = SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY
            }
        }
        val springY = SpringAnimation(view, DynamicAnimation.SCALE_Y, 1f).apply {
            spring = SpringForce(1f).apply {
                stiffness = SpringForce.STIFFNESS_MEDIUM
                dampingRatio = SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY
            }
        }

        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    springX.cancel()
                    springY.cancel()
                    v.animate()
                        .scaleX(pressedScale)
                        .scaleY(pressedScale)
                        .alpha(0.88f)
                        .setDuration(90L)
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().cancel()
                    v.animate().alpha(1f).setDuration(140L).start()
                    springX.animateToFinalPosition(1f)
                    springY.animateToFinalPosition(1f)
                }
            }
            false
        }
    }

    fun pulseSpring(view: View, boostScale: Float = 1.045f) {
        view.scaleX = boostScale
        view.scaleY = boostScale
        SpringAnimation(view, DynamicAnimation.SCALE_X, 1f).apply {
            spring = SpringForce(1f).apply {
                stiffness = SpringForce.STIFFNESS_LOW
                dampingRatio = SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY
            }
            start()
        }
        SpringAnimation(view, DynamicAnimation.SCALE_Y, 1f).apply {
            spring = SpringForce(1f).apply {
                stiffness = SpringForce.STIFFNESS_LOW
                dampingRatio = SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY
            }
            start()
        }
    }

    fun cascadeEntrance(views: List<View>, directionSign: Int = 1) {
        val density = views.firstOrNull()?.resources?.displayMetrics?.density ?: 2.75f
        val offsetPx = 14f * density * directionSign
        views.forEachIndexed { idx, v ->
            v.translationY = offsetPx
            v.alpha = 0.65f
            v.postDelayed({
                v.animate().alpha(1f).setDuration(240L).start()
                SpringAnimation(v, DynamicAnimation.TRANSLATION_Y, 0f).apply {
                    spring = SpringForce(0f).apply {
                        stiffness = SpringForce.STIFFNESS_LOW
                        dampingRatio = SpringForce.DAMPING_RATIO_NO_BOUNCY
                    }
                    start()
                }
            }, idx * 38L)
        }
    }
}
