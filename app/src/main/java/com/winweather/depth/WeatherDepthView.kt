package com.winweather.depth

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.*
import kotlin.random.Random

/**
 * 120fps Choreographer-synced Multi-Layer Z-Depth Photorealistic Weather Stage:
 * - Interactive horizontal drag parallax: dragging shifts foreground volumetric clouds
 *   faster than middle numerals and background celestial bodies, with damped spring return.
 * - Interactive tap atmospheric pulse.
 */
class WeatherDepthView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var onSwipeCity: ((delta: Int) -> Unit)? = null

    private var currentScene = "cloudy_day"
    private var prevScene = "cloudy_day"
    private var sceneBlend = 1f
    private var tempGlide = 0f

    private var tempText = "29°"
    private var conditionText = "Cerah Berawan"
    private var feelsText = "Terasa 32°"
    private var hiLoText = "T: 32°   R: 24°"

    private var phase = 0f
    private var breath = 0f
    private var wave2 = 0f
    private var lastFrameNanos = 0L

    // Interactive ColorOS 17 drag parallax & spring return state
    private var dragOffsetX = 0f
    private var dragVelocityX = 0f
    private var isDragging = false
    private var touchStartX = 0f
    private var touchStartY = 0f
    private var tapPulse = 0f

    private val clipPath = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private data class Star(
        val x: Float,
        val y: Float,
        val r: Float,
        val offset: Float,
        val rgb: IntArray,
        val hasGlint: Boolean
    )

    private data class ShootingStar(
        var x: Float,
        var y: Float,
        val vx: Float,
        val vy: Float,
        var life: Float,
        val maxLife: Float,
        val inFront: Boolean
    )

    private data class RainDrop(
        var x: Float,
        var y: Float,
        val len: Float,
        val speed: Float,
        val front: Boolean
    )

    private val stars: List<Star>
    private val shootingStars = mutableListOf<ShootingStar>()
    private var shootCooldown = 1.4f
    private val raindrops: MutableList<RainDrop>

    private var lightningAlpha = 0f
    private var lightningTimer = 3.2f
    private var lightningBolt: List<Pair<Float, Float>> = emptyList()

    init {
        val rng = Random(42)
        val starTints = listOf(
            intArrayOf(204, 224, 255),
            intArrayOf(242, 246, 255),
            intArrayOf(255, 242, 214),
            intArrayOf(220, 234, 255)
        )
        stars = List(44) { i ->
            Star(
                x = 0.04f + rng.nextFloat() * 0.92f,
                y = 0.05f + rng.nextFloat() * 0.63f,
                r = 0.75f + rng.nextFloat() * 1.15f,
                offset = rng.nextFloat() * (PI.toFloat() * 2f),
                rgb = starTints[i % starTints.size],
                hasGlint = (i % 7 == 0)
            )
        }

        raindrops = MutableList(52) { i ->
            RainDrop(
                x = -0.1f + rng.nextFloat() * 1.25f,
                y = rng.nextFloat(),
                len = 15f + rng.nextFloat() * 14f,
                speed = 0.026f + rng.nextFloat() * 0.022f,
                front = (i % 2 == 1)
            )
        }
    }

    private val choreographerCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            val dt = if (lastFrameNanos == 0L) {
                0.016f
            } else {
                ((frameTimeNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.004f, 0.040f)
            }
            lastFrameNanos = frameTimeNanos

            phase += dt
            breath = 0.5f + 0.5f * sin(phase * 1.25f)
            wave2 = sin(phase * 0.68f + 0.8f)

            if (tapPulse > 0f) {
                tapPulse = max(0f, tapPulse - dt * 2.1f)
            }

            // Critically damped spring return for drag parallax
            if (!isDragging && (abs(dragOffsetX) > 0.1f || abs(dragVelocityX) > 0.1f)) {
                val stiffness = 175f
                val damping = 22f
                val force = -stiffness * dragOffsetX - damping * dragVelocityX
                dragVelocityX += force * dt
                dragOffsetX += dragVelocityX * dt
                if (abs(dragOffsetX) < 0.2f && abs(dragVelocityX) < 1f) {
                    dragOffsetX = 0f
                    dragVelocityX = 0f
                }
            }

            if (currentScene == "clear_night" || currentScene == "cloudy_night") {
                shootCooldown -= dt
                if (shootCooldown <= 0f) {
                    shootCooldown = 2.6f + Random.nextFloat() * 2.6f
                    shootingStars.add(
                        ShootingStar(
                            x = 0.55f + Random.nextFloat() * 0.39f,
                            y = 0.06f + Random.nextFloat() * 0.20f,
                            vx = -(0.50f + Random.nextFloat() * 0.22f),
                            vy = 0.25f + Random.nextFloat() * 0.12f,
                            life = 0f,
                            maxLife = 0.75f + Random.nextFloat() * 0.30f,
                            inFront = Random.nextInt(3) != 0
                        )
                    )
                }
                val iter = shootingStars.iterator()
                while (iter.hasNext()) {
                    val s = iter.next()
                    s.life += dt
                    s.x += s.vx * dt
                    s.y += s.vy * dt
                    if (s.life >= s.maxLife) iter.remove()
                }
            }

            if (currentScene == "rain" || currentScene == "storm") {
                val scaleDt = dt / 0.016f
                for (d in raindrops) {
                    val speedMult = (if (d.front) 1.15f else 0.78f) * scaleDt
                    d.x -= d.speed * 0.28f * speedMult
                    d.y += d.speed * speedMult
                    if (d.y > 1.08f) {
                        d.y = -0.08f
                        d.x = Random.nextFloat() * 1.18f
                    }
                }
            }

            if (currentScene == "storm") {
                lightningTimer -= dt
                if (lightningTimer <= 0f) {
                    lightningAlpha = 0.88f
                    lightningBolt = generateLightningBolt()
                    lightningTimer = 3.8f + Random.nextFloat() * 3.8f
                } else if (lightningAlpha > 0f) {
                    lightningAlpha = max(0f, lightningAlpha - dt * 2.2f)
                }
            }

            invalidate()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lastFrameNanos = 0L
        Choreographer.getInstance().removeFrameCallback(choreographerCallback)
        Choreographer.getInstance().postFrameCallback(choreographerCallback)
    }

    override fun onDetachedFromWindow() {
        Choreographer.getInstance().removeFrameCallback(choreographerCallback)
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val d = resources.displayMetrics.density
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isDragging = true
                touchStartX = event.x
                touchStartY = event.y
                dragVelocityX = 0f
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - touchStartX
                val dy = event.y - touchStartY
                if (abs(dy) > abs(dx) * 1.6f && abs(dx) < 12f * d) {
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
                // Rubber-band resistance curve
                val maxDrag = 92f * d
                dragOffsetX = (dx * 0.55f).coerceIn(-maxDrag, maxDrag)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
                val rawDx = event.x - touchStartX
                if (abs(rawDx) > 46f * d) {
                    val delta = if (rawDx > 0f) -1 else 1
                    dragOffsetX = -delta * 42f * d
                    onSwipeCity?.invoke(delta)
                } else if (abs(rawDx) < 8f * d) {
                    tapPulse = 1f
                    if (currentScene == "storm") {
                        lightningAlpha = 0.92f
                        lightningBolt = generateLightningBolt()
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    fun updateState(scene: String, temp: String, cond: String, feels: String, hiLo: String) {
        if (scene != currentScene) {
            prevScene = currentScene
            currentScene = scene
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 650L
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    sceneBlend = it.animatedValue as Float
                }
                start()
            }
        }
        if (temp != tempText) {
            ValueAnimator.ofFloat(1f, 0f).apply {
                duration = 380L
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    tempGlide = it.animatedValue as Float
                }
                start()
            }
        }
        tempText = temp
        conditionText = cond
        feelsText = feels
        hiLoText = hiLo
        invalidate()
    }

    private fun generateLightningBolt(): List<Pair<Float, Float>> {
        var x = 0.56f + Random.nextFloat() * 0.28f
        var y = 0.16f
        val pts = mutableListOf(Pair(x, y))
        while (y < 0.78f) {
            y += 0.06f + Random.nextFloat() * 0.05f
            x += -0.045f + Random.nextFloat() * 0.09f
            pts.add(Pair(x, y))
        }
        return pts
    }

    private fun paletteFor(scene: String): IntArray {
        return when (scene) {
            "clear_day" -> intArrayOf(Color.rgb(22, 82, 148), Color.rgb(48, 122, 190), Color.rgb(24, 38, 58))
            "rain" -> intArrayOf(Color.rgb(23, 32, 44), Color.rgb(36, 48, 64), Color.rgb(17, 23, 33))
            "storm" -> intArrayOf(Color.rgb(16, 20, 30), Color.rgb(27, 34, 48), Color.rgb(14, 18, 28))
            "clear_night" -> intArrayOf(Color.rgb(8, 13, 26), Color.rgb(16, 26, 46), Color.rgb(12, 18, 30))
            "cloudy_night" -> intArrayOf(Color.rgb(14, 20, 34), Color.rgb(24, 34, 52), Color.rgb(14, 20, 32))
            else -> intArrayOf(Color.rgb(48, 68, 92), Color.rgb(72, 94, 120), Color.rgb(22, 30, 42))
        }
    }

    private fun lerpColor(c1: Int, c2: Int, t: Float): Int {
        val r = (Color.red(c1) + (Color.red(c2) - Color.red(c1)) * t).toInt()
        val g = (Color.green(c1) + (Color.green(c2) - Color.green(c1)) * t).toInt()
        val b = (Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * t).toInt()
        return Color.rgb(r, g, b)
    }

    private fun drawVolumetricCloud(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        scale: Float,
        themeKey: String,
        variant: Int,
        opacity: Float
    ) {
        val sprite = RealisticAtmosphericRenderer.generateRealisticCloudBitmap(themeKey, variant, 180, 100)
        val density = resources.displayMetrics.density
        val fluidScale = scale * (1.0f + (breath - 0.5f) * 0.032f + wave2 * 0.012f + tapPulse * 0.025f)
        val baseW = if (variant == 2) 215f else 198f
        val baseH = if (variant == 2) 108f else 112f
        val cw = baseW * density * fluidScale * 0.68f
        val ch = baseH * density * fluidScale * 0.68f

        val dst = RectF(cx - cw * 0.5f, cy - ch * 0.54f, cx + cw * 0.5f, cy + ch * 0.46f)
        bitmapPaint.alpha = (opacity.coerceIn(0f, 1f) * 255f).toInt()
        canvas.drawBitmap(sprite, null, dst, bitmapPaint)
        bitmapPaint.alpha = 255
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val d = resources.displayMetrics.density
        val radius = 22f * d
        clipPath.reset()
        clipPath.addRoundRect(RectF(0f, 0f, w, h), radius, radius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clipPath)

        val backParallax = dragOffsetX * 0.22f
        val midParallax = dragOffsetX * 0.48f
        val frontParallax = dragOffsetX * 0.90f

        // 1. ATMOSPHERIC SKY GRADIENT
        val pFrom = paletteFor(prevScene)
        val pTo = paletteFor(currentScene)
        val skyColors = intArrayOf(
            lerpColor(pFrom[0], pTo[0], sceneBlend),
            lerpColor(pFrom[1], pTo[1], sceneBlend),
            lerpColor(pFrom[2], pTo[2], sceneBlend)
        )
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(0f, 0f, w * 0.18f, h, skyColors, floatArrayOf(0f, 0.58f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        if (currentScene == "storm" && lightningAlpha > 0.02f) {
            val flashA = (min(0.28f, lightningAlpha * 0.30f) * 255f).toInt()
            paint.color = Color.argb(flashA, 195, 215, 255)
            canvas.drawRect(0f, 0f, w, h, paint)
        }

        // 2. BACK DEPTH LAYER
        when (currentScene) {
            "clear_day" -> {
                val sunX = w * 0.78f + sin(phase * 0.52f) * 3f * d + backParallax
                val sunY = h * 0.24f + cos(phase * 0.42f) * 2.4f * d
                val glowR = (135f + breath * 10f + tapPulse * 14f) * d

                paint.shader = RadialGradient(
                    sunX, sunY, glowR,
                    intArrayOf(
                        Color.argb((172 + breath * 20).toInt(), 255, 248, 214),
                        Color.argb(86, 255, 224, 148),
                        Color.argb(26, 165, 212, 255),
                        Color.argb(0, 120, 185, 255)
                    ),
                    floatArrayOf(0f, 0.28f, 0.62f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(sunX, sunY, glowR, paint)
                paint.shader = null

                canvas.save()
                canvas.translate(sunX, sunY)
                val raySpecs = listOf(
                    floatArrayOf(-148f, 11f, 22f),
                    floatArrayOf(-126f, 15f, 18f),
                    floatArrayOf(-102f, 10f, 15f)
                )
                for (rs in raySpecs) {
                    val ang = Math.toRadians((rs[0] + sin(phase * 0.42f) * 3.2f).toDouble()).toFloat()
                    val halfS = Math.toRadians((rs[1] * 0.5f).toDouble()).toFloat()
                    val rayLen = 210f * d
                    val rayPath = Path().apply {
                        moveTo(0f, 0f)
                        lineTo(cos(ang - halfS) * rayLen, sin(ang - halfS) * rayLen)
                        lineTo(cos(ang + halfS) * rayLen, sin(ang + halfS) * rayLen)
                        close()
                    }
                    paint.shader = RadialGradient(
                        0f, 0f, rayLen,
                        intArrayOf(
                            Color.argb(rs[2].toInt(), 255, 246, 208),
                            Color.argb(4, 255, 238, 190),
                            Color.argb(0, 255, 238, 190)
                        ),
                        floatArrayOf(0f, 0.75f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawPath(rayPath, paint)
                }
                paint.shader = null
                canvas.restore()

                val coreR = (21f + breath * 1.0f) * d
                paint.shader = RadialGradient(
                    sunX - 4f * d, sunY - 4f * d, coreR * 1.15f,
                    intArrayOf(
                        Color.argb(255, 255, 254, 242),
                        Color.argb(246, 255, 224, 134),
                        Color.argb(220, 252, 188, 86)
                    ),
                    floatArrayOf(0f, 0.72f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(sunX, sunY, coreR, paint)
                paint.shader = null

                val cirrusDrift = sin(phase * 0.36f) * 9f * d + backParallax * 1.3f
                drawVolumetricCloud(
                    canvas,
                    cx = w * 0.32f + cirrusDrift,
                    cy = h * 0.22f + cos(phase * 0.28f) * 1.8f * d,
                    scale = 1.05f,
                    themeKey = "day",
                    variant = 2,
                    opacity = 0.24f
                )
            }

            "cloudy_day" -> {
                val glowX = w * 0.74f + backParallax
                val glowY = h * 0.22f
                val glowR = (92f + breath * 8f + tapPulse * 10f) * d
                paint.shader = RadialGradient(
                    glowX, glowY, glowR,
                    intArrayOf(
                        Color.argb(120, 255, 244, 214),
                        Color.argb(44, 225, 236, 248),
                        Color.argb(0, 225, 236, 248)
                    ),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(glowX, glowY, glowR, paint)
                paint.shader = null

                val drift1 = sin(phase * 0.48f) * 8f * d + backParallax * 1.4f
                val bob1 = cos(phase * 0.36f) * 2f * d
                drawVolumetricCloud(canvas, w * 0.68f + drift1, h * 0.26f + bob1, 0.94f, "day", 1, 0.66f)
                drawVolumetricCloud(canvas, w * 0.24f - drift1 * 0.75f, h * 0.29f - bob1, 0.80f, "day", 2, 0.52f)
            }

            "rain", "storm" -> {
                val cloudTheme = if (currentScene == "storm") "storm" else "rain"
                val drift = sin(phase * 0.54f) * 7f * d + backParallax * 1.4f
                val bob = cos(phase * 0.40f) * 1.8f * d
                drawVolumetricCloud(canvas, w * 0.34f + drift, h * 0.23f + bob, 1.08f, cloudTheme, 0, 0.78f)
                drawVolumetricCloud(canvas, w * 0.76f - drift, h * 0.26f - bob, 0.96f, cloudTheme, 1, 0.74f)

                if (currentScene == "storm" && lightningAlpha > 0.05f && lightningBolt.size >= 2) {
                    drawLightningBolt(canvas, w, h, d, backParallax)
                }
                drawRainLayer(canvas, w, h, d, front = false, parallaxX = backParallax)
            }

            "clear_night", "cloudy_night" -> {
                if (currentScene == "clear_night") {
                    paint.shader = LinearGradient(
                        w * 0.1f, 0f, w * 0.85f, h * 0.85f,
                        intArrayOf(
                            Color.argb(0, 90, 125, 190),
                            Color.argb(22, 115, 148, 210),
                            Color.argb(0, 90, 125, 190)
                        ),
                        floatArrayOf(0f, 0.5f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawRect(0f, 0f, w, h * 0.8f, paint)
                    paint.shader = null
                }

                val starLimit = if (currentScene == "clear_night") 44 else 18
                for (i in 0 until starLimit) {
                    val s = stars[i]
                    val twinkle = 0.52f + 0.48f * sin(phase * 2.5f + s.offset)
                    val alpha = ((if (currentScene == "clear_night") 235 else 148) * twinkle).toInt()
                    val sx = s.x * w + backParallax * 0.7f
                    val sy = s.y * h
                    paint.style = Paint.Style.FILL
                    paint.color = Color.argb(alpha, s.rgb[0], s.rgb[1], s.rgb[2])
                    canvas.drawCircle(sx, sy, s.r * d, paint)

                    if (s.hasGlint && currentScene == "clear_night") {
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = 0.8f * d
                        paint.color = Color.argb((alpha * 0.45f).toInt(), s.rgb[0], s.rgb[1], s.rgb[2])
                        canvas.drawLine(sx - 3.2f * d, sy, sx + 3.2f * d, sy, paint)
                        canvas.drawLine(sx, sy - 3.2f * d, sx, sy + 3.2f * d, paint)
                    }
                }

                val moonX = w * 0.77f + sin(phase * 0.44f) * 2.4f * d + backParallax
                val moonY = h * 0.24f + cos(phase * 0.34f) * 1.8f * d
                val haloR = (68f + breath * 7f + tapPulse * 10f) * d
                paint.style = Paint.Style.FILL
                paint.shader = RadialGradient(
                    moonX, moonY, haloR,
                    intArrayOf(
                        Color.argb(if (currentScene == "clear_night") 100 else 66, 204, 224, 255),
                        Color.argb(34, 150, 182, 235),
                        Color.argb(0, 150, 182, 235)
                    ),
                    floatArrayOf(0f, 0.48f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(moonX, moonY, haloR, paint)
                paint.shader = null

                val moonBmp = RealisticAtmosphericRenderer.generateRealisticMoonBitmap(96)
                val mRad = 20f * d
                canvas.drawBitmap(
                    moonBmp,
                    null,
                    RectF(moonX - mRad, moonY - mRad, moonX + mRad, moonY + mRad),
                    bitmapPaint
                )

                drawShootingStars(canvas, w, h, d, front = false, parallaxX = backParallax)

                if (currentScene == "cloudy_night") {
                    val drift = sin(phase * 0.48f) * 7f * d + backParallax * 1.4f
                    drawVolumetricCloud(
                        canvas,
                        cx = w * 0.68f + drift,
                        cy = h * 0.25f + cos(phase * 0.36f) * 1.8f * d,
                        scale = 0.94f,
                        themeKey = "night",
                        variant = 1,
                        opacity = 0.70f
                    )
                }
            }
        }

        // 3. MIDDLE DEPTH LAYER: HERO TEMPERATURE NUMERALS (Occluded by Front Clouds!)
        val tempYOffset = ((breath - 0.5f) * 2.0f + tempGlide * 7.0f) * d
        val tempBaselineY = 92f * d + tempYOffset
        val tempX = 20f * d + midParallax

        textPaint.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        textPaint.textSize = 72f * d
        textPaint.letterSpacing = -0.04f

        textPaint.shader = null
        textPaint.color = Color.argb(86, 8, 14, 24)
        canvas.drawText(tempText, tempX, tempBaselineY + 3f * d, textPaint)

        textPaint.shader = LinearGradient(
            tempX, tempBaselineY - 62f * d, tempX, tempBaselineY + 10f * d,
            intArrayOf(
                Color.argb(252, 255, 255, 255),
                Color.argb(238, 236, 244, 255),
                Color.argb(196, 200, 218, 242)
            ),
            floatArrayOf(0f, 0.78f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawText(tempText, tempX, tempBaselineY, textPaint)
        textPaint.shader = null

        // 4. FRONT DEPTH LAYER: FOREGROUND CLOUDS, LENS FLARES, RAIN & SHOOTING STARS
        when (currentScene) {
            "clear_day" -> {
                val sunX = w * 0.78f + backParallax
                val sunY = h * 0.24f
                val axisX = (w * 0.36f) - sunX
                val axisY = (h * 0.56f) - sunY

                val streakX = sunX + axisX * 0.58f + sin(phase * 0.55f) * 3.5f * d + frontParallax * 0.4f
                val streakY = sunY + axisY * 0.58f
                paint.style = Paint.Style.FILL
                paint.shader = LinearGradient(
                    streakX - 60f * d, streakY + 20f * d,
                    streakX + 60f * d, streakY - 20f * d,
                    intArrayOf(
                        Color.argb(0, 255, 242, 195),
                        Color.argb(56, 255, 246, 210),
                        Color.argb(0, 255, 242, 195)
                    ),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawOval(
                    RectF(streakX - 64f * d, streakY - 8f * d, streakX + 64f * d, streakY + 8f * d),
                    paint
                )
                paint.shader = null

                val flares = listOf(
                    Triple(0.45f, 12f * d, Pair(Color.argb(36, 255, 236, 175), Color.argb(56, 255, 248, 220))),
                    Triple(0.72f, 19f * d, Pair(Color.argb(28, 190, 232, 255), Color.argb(48, 220, 244, 255))),
                    Triple(0.95f, 8f * d, Pair(Color.argb(44, 255, 218, 150), Color.argb(64, 255, 240, 200))),
                    Triple(1.15f, 24f * d, Pair(Color.argb(20, 255, 242, 200), Color.argb(36, 255, 246, 220)))
                )
                for ((factor, rad, cols) in flares) {
                    val fx = sunX + axisX * factor + frontParallax * 0.35f
                    val fy = sunY + axisY * factor
                    paint.style = Paint.Style.FILL
                    paint.color = cols.first
                    canvas.drawCircle(fx, fy, rad, paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 0.85f * d
                    paint.color = cols.second
                    canvas.drawCircle(fx, fy, rad, paint)
                }
            }

            "cloudy_day" -> {
                val driftF1 = sin(phase * 0.58f) * 9f * d + frontParallax
                val driftF2 = cos(phase * 0.48f) * 7.5f * d - frontParallax * 0.85f
                val bobF = sin(phase * 0.42f) * 2f * d

                drawVolumetricCloud(canvas, w * 0.25f + driftF1, h * 0.46f + bobF, 1.00f, "day", 0, 0.93f)
                drawVolumetricCloud(canvas, w * 0.56f - driftF2, h * 0.43f - bobF, 1.08f, "day", 1, 0.96f)
                drawVolumetricCloud(canvas, w * 0.42f + driftF2 * 1.1f, h * 0.53f + bobF * 0.7f, 1.16f, "day", 2, 0.66f)
            }

            "rain", "storm" -> {
                val cloudTheme = if (currentScene == "storm") "storm" else "rain"
                val driftR = sin(phase * 0.62f) * 8f * d + frontParallax
                val bobR = cos(phase * 0.44f) * 1.8f * d

                drawVolumetricCloud(canvas, w * 0.30f + driftR, h * 0.46f + bobR, 1.00f, cloudTheme, 0, 0.95f)
                drawVolumetricCloud(canvas, w * 0.64f - driftR * 0.9f, h * 0.44f - bobR, 1.06f, cloudTheme, 1, 0.97f)
                drawRainLayer(canvas, w, h, d, front = true, parallaxX = frontParallax)
            }

            "clear_night" -> {
                drawShootingStars(canvas, w, h, d, front = true, parallaxX = frontParallax * 0.5f)
            }

            "cloudy_night" -> {
                drawShootingStars(canvas, w, h, d, front = true, parallaxX = frontParallax * 0.5f)
                val driftN1 = sin(phase * 0.56f) * 8.5f * d + frontParallax
                val driftN2 = cos(phase * 0.46f) * 7.2f * d - frontParallax * 0.85f
                val bobN = sin(phase * 0.38f) * 1.8f * d

                drawVolumetricCloud(canvas, w * 0.27f + driftN1, h * 0.46f + bobN, 1.00f, "night", 0, 0.93f)
                drawVolumetricCloud(canvas, w * 0.58f - driftN2, h * 0.43f - bobN, 1.07f, "night", 1, 0.96f)
            }
        }

        // 5. BOTTOM EDITORIAL HUD GRADIENT & METADATA
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            0f, h * 0.56f, 0f, h,
            intArrayOf(
                Color.argb(0, 14, 19, 28),
                Color.argb(188, 14, 19, 28),
                Color.argb(246, 14, 19, 28)
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, h * 0.56f, w, h, paint)
        paint.shader = null

        textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        textPaint.textSize = 15f * d
        textPaint.letterSpacing = 0f
        textPaint.color = Color.argb(246, 246, 249, 255)
        canvas.drawText(conditionText, 20f * d, h - 40f * d, textPaint)

        textPaint.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        textPaint.textSize = 12.5f * d
        textPaint.color = Color.argb(198, 206, 218, 236)
        canvas.drawText(feelsText, 20f * d, h - 19f * d, textPaint)

        textPaint.color = Color.argb(224, 228, 236, 248)
        val hiLoW = textPaint.measureText(hiLoText)
        canvas.drawText(hiLoText, w - 20f * d - hiLoW, h - 19f * d, textPaint)

        canvas.restore()
    }

    private fun drawLightningBolt(canvas: Canvas, w: Float, h: Float, d: Float, parallaxX: Float) {
        val a = min(1f, lightningAlpha)
        val pts = lightningBolt.map { PointF(it.first * w + parallaxX, it.second * h) }
        val origin = pts.first()

        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            origin.x, origin.y, 68f * d,
            intArrayOf(
                Color.argb((175 * a).toInt(), 195, 220, 255),
                Color.argb((68 * a).toInt(), 140, 175, 255),
                Color.argb(0, 120, 155, 255)
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(origin.x, origin.y, 68f * d, paint)
        paint.shader = null

        val path = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
        }

        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND

        paint.color = Color.argb((148 * a).toInt(), 145, 190, 255)
        paint.strokeWidth = 4.5f * d
        canvas.drawPath(path, paint)

        paint.color = Color.argb((250 * a).toInt(), 248, 252, 255)
        paint.strokeWidth = 1.6f * d
        canvas.drawPath(path, paint)
    }

    private fun drawShootingStars(canvas: Canvas, w: Float, h: Float, d: Float, front: Boolean, parallaxX: Float) {
        for (s in shootingStars) {
            if (s.inFront != front) continue
            val progress = s.life / s.maxLife
            val fade = sin(progress * PI.toFloat())
            val hx = s.x * w + parallaxX
            val hy = s.y * h
            val tx = hx - s.vx * 68f * d
            val ty = hy - s.vy * 68f * d

            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = (if (front) 1.9f else 1.3f) * d
            paint.shader = LinearGradient(
                hx, hy, tx, ty,
                intArrayOf(
                    Color.argb((245 * fade).toInt(), 255, 255, 255),
                    Color.argb((155 * fade).toInt(), 180, 218, 255),
                    Color.argb(0, 140, 185, 255)
                ),
                floatArrayOf(0f, 0.35f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawLine(hx, hy, tx, ty, paint)
            paint.shader = null

            paint.style = Paint.Style.FILL
            paint.color = Color.argb((255 * fade).toInt(), 255, 255, 255)
            canvas.drawCircle(hx, hy, (if (front) 2.0f else 1.3f) * d, paint)
        }
    }

    private fun drawRainLayer(canvas: Canvas, w: Float, h: Float, d: Float, front: Boolean, parallaxX: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        for (drop in raindrops) {
            if (drop.front != front) continue
            val rx = drop.x * w + parallaxX
            val ry = drop.y * h
            val streakLen = drop.len * d * (if (front) 1.15f else 0.78f)
            val ex = rx - streakLen * 0.26f
            val ey = ry + streakLen

            val peakAlpha = if (front) 138 else 56
            paint.strokeWidth = (if (front) 1.45f else 0.85f) * d
            paint.shader = LinearGradient(
                rx, ry, ex, ey,
                intArrayOf(
                    Color.argb(10, 168, 204, 245),
                    Color.argb(peakAlpha, 196, 224, 255),
                    Color.argb((peakAlpha * 0.35f).toInt(), 225, 242, 255)
                ),
                floatArrayOf(0f, 0.65f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawLine(rx, ry, ex, ey, paint)
        }
        paint.shader = null
    }
}
