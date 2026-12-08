package com.winweather.depth

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import android.view.animation.OvershootInterpolator
import kotlin.math.max
import kotlin.math.min

class TempRangeBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var startRatio = 0.25f
    private var endRatio = 0.80f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun setRange(gMin: Int, gMax: Int, dMin: Int, dMax: Int) {
        val lo = gMin.toFloat()
        val hi = max(gMin + 1, gMax).toFloat()
        val span = hi - lo
        val targetStart = max(0f, min(1f, (dMin - lo) / span))
        val targetEnd = max(targetStart + 0.14f, min(1f, (dMax - lo) / span))

        val fromStart = startRatio
        val fromEnd = endRatio
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 420L
            interpolator = OvershootInterpolator(0.75f)
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                startRatio = fromStart + (targetStart - fromStart) * t
                endRatio = fromEnd + (targetEnd - fromEnd) * t
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val r = h * 0.5f
        paint.shader = null
        paint.color = Color.argb(24, 255, 255, 255)
        canvas.drawRoundRect(RectF(0f, 0f, w, h), r, r, paint)

        val x1 = startRatio * w
        val barW = max(h * 1.6f, (endRatio - startRatio) * w)
        paint.shader = LinearGradient(
            x1, 0f, x1 + barW, 0f,
            Color.rgb(115, 195, 255),
            Color.rgb(255, 198, 108),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(RectF(x1, 0f, min(w, x1 + barW), h), r, r, paint)
        paint.shader = null
    }
}
