package com.winweather.depth

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class SunHorizonView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var dayProgress = 0.55f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arcRect = RectF()

    fun setProgress(progress: Float) {
        dayProgress = progress.coerceIn(0f, 1f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val d = resources.displayMetrics.density
        val padX = 12f * d
        val baseY = h - 6f * d
        val rx = (w - padX * 2f) * 0.5f
        val ry = h - 14f * d
        val cx = w * 0.5f

        // Horizon baseline
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f * d
        paint.color = Color.argb(38, 255, 255, 255)
        canvas.drawLine(4f * d, baseY, w - 4f * d, baseY, paint)

        // Dashed solar path arc
        arcRect.set(cx - rx, baseY - ry, cx + rx, baseY + ry)
        paint.color = Color.argb(72, 255, 214, 130)
        paint.strokeWidth = 1.6f * d
        canvas.drawArc(arcRect, 180f, 180f, false, paint)

        // Glowing solar orb along arc
        val theta = PI.toFloat() * (1f - dayProgress)
        val sx = cx + rx * cos(theta)
        val sy = baseY - ry * sin(theta)

        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            sx, sy, 11f * d,
            intArrayOf(Color.argb(180, 255, 224, 130), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawCircle(sx, sy, 11f * d, paint)
        paint.shader = null

        paint.color = Color.rgb(255, 236, 175)
        canvas.drawCircle(sx, sy, 3.8f * d, paint)
    }
}
