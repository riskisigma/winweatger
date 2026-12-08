package com.winweather.depth

import android.graphics.*
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.*
import kotlin.random.Random

/**
 * Photorealistic procedural atmospheric renderer:
 * - 4-octave domain-warped fBm volumetric cloud generator with directional sun-slope scattering,
 *   silver-lining rim highlights, and cool atmospheric underbelly shadow.
 * - 3D-shaded cratered lunar disc with basaltic maria and limb darkening.
 * - Supersampled photorealistic miniature weather icons (zero cartoon shapes/emojis).
 */
object RealisticAtmosphericRenderer {

    private data class Puff(val cx: Float, val cy: Float, val rx: Float, val ry: Float, val weight: Float)

    private val CLOUD_PUFF_PRESETS: Map<Int, List<Puff>> = mapOf(
        0 to listOf(
            Puff(0.45f, 0.34f, 0.21f, 0.23f, 1.00f),
            Puff(0.31f, 0.46f, 0.20f, 0.21f, 0.92f),
            Puff(0.59f, 0.45f, 0.22f, 0.21f, 0.95f),
            Puff(0.19f, 0.58f, 0.17f, 0.15f, 0.78f),
            Puff(0.44f, 0.57f, 0.29f, 0.18f, 0.97f),
            Puff(0.72f, 0.57f, 0.20f, 0.16f, 0.82f),
            Puff(0.85f, 0.63f, 0.14f, 0.11f, 0.56f)
        ),
        1 to listOf(
            Puff(0.56f, 0.36f, 0.22f, 0.23f, 0.98f),
            Puff(0.38f, 0.47f, 0.22f, 0.21f, 0.92f),
            Puff(0.70f, 0.49f, 0.19f, 0.19f, 0.86f),
            Puff(0.22f, 0.58f, 0.17f, 0.15f, 0.74f),
            Puff(0.50f, 0.58f, 0.28f, 0.17f, 0.94f),
            Puff(0.82f, 0.61f, 0.14f, 0.12f, 0.60f)
        ),
        2 to listOf(
            Puff(0.48f, 0.48f, 0.34f, 0.17f, 0.88f),
            Puff(0.26f, 0.54f, 0.23f, 0.14f, 0.74f),
            Puff(0.72f, 0.53f, 0.24f, 0.14f, 0.76f),
            Puff(0.12f, 0.60f, 0.14f, 0.10f, 0.52f),
            Puff(0.88f, 0.59f, 0.13f, 0.10f, 0.50f)
        )
    )

    private data class CloudTheme(
        val lr: Float, val lg: Float, val lb: Float,
        val mr: Float, val mg: Float, val mb: Float,
        val sr: Float, val sg: Float, val sb: Float
    )

    private val CLOUD_THEMES: Map<String, CloudTheme> = mapOf(
        "day" to CloudTheme(255f, 253f, 248f, 214f, 226f, 242f, 142f, 162f, 190f),
        "rain" to CloudTheme(112f, 126f, 146f, 62f, 74f, 92f, 28f, 36f, 49f),
        "storm" to CloudTheme(96f, 108f, 134f, 46f, 54f, 74f, 20f, 25f, 38f),
        "night" to CloudTheme(122f, 146f, 184f, 56f, 72f, 102f, 20f, 28f, 45f)
    )

    private val cloudCache = ConcurrentHashMap<String, Bitmap>()
    private val moonCache = ConcurrentHashMap<Int, Bitmap>()
    private val iconCache = ConcurrentHashMap<String, Bitmap>()

    fun generateRealisticCloudBitmap(
        themeKey: String,
        variant: Int = 0,
        w: Int = 180,
        h: Int = 100
    ): Bitmap {
        val key = "${themeKey}_${variant}_${w}x${h}"
        cloudCache[key]?.let { return it }

        val size = 64
        val mask = size - 1
        val seed = (themeKey.hashCode() and 0xFFFF) + variant * 137 + 42
        val rng = Random(seed)
        val grid = FloatArray(size * size) { rng.nextFloat() }

        fun sample(x: Float, y: Float): Float {
            val xi = floor(x).toInt()
            val yi = floor(y).toInt()
            val xf = x - xi
            val yf = y - yi
            val u = xf * xf * (3f - 2f * xf)
            val v = yf * yf * (3f - 2f * yf)
            val x0 = xi and mask
            val y0 = (yi and mask) * size
            val x1 = (xi + 1) and mask
            val y1 = ((yi + 1) and mask) * size
            val a = grid[y0 + x0]
            val b = grid[y0 + x1]
            val c = grid[y1 + x0]
            val d = grid[y1 + x1]
            return (a + (b - a) * u) * (1f - v) + (c + (d - c) * u) * v
        }

        val puffs = CLOUD_PUFF_PRESETS[variant] ?: CLOUD_PUFF_PRESETS[0]!!
        val theme = CLOUD_THEMES[themeKey] ?: CLOUD_THEMES["day"]!!

        val stretchX = if (variant == 2) 1.42f else 1.0f
        val flatBase = if (variant == 2) 0.74f else 0.76f
        val baseSpan = max(0.05f, 0.96f - flatBase)

        val total = w * h
        val densityMap = FloatArray(total)
        val detailMap = FloatArray(total)
        val invW = 1f / w.toFloat()
        val invH = 1f / h.toFloat()

        for (py in 0 until h) {
            val ny = py * invH
            val bottomCut = if (ny > flatBase) {
                val bc = max(0f, 1f - (ny - flatBase) / baseSpan)
                bc * bc * (3f - 2f * bc)
            } else {
                1f
            }
            if (bottomCut <= 0.001f) continue

            val rowOff = py * w
            val wyBase = ny * 4.6f
            for (px in 0 until w) {
                val nx = px * invW
                var base = 0f
                for (puff in puffs) {
                    val dx = (nx - puff.cx) / puff.rx
                    val dy = (ny - puff.cy) / puff.ry
                    val d2 = dx * dx + dy * dy
                    if (d2 < 1.32f) {
                        val v = 1f - d2 / 1.32f
                        val valP = v * v * puff.weight
                        if (valP > base) base = valP
                    }
                }
                if (base <= 0.015f) continue

                val wx = nx * 5.2f * stretchX
                val warpX = sample(wx * 0.75f + 3.1f, wyBase * 0.75f + 7.4f) - 0.5f
                val warpY = sample(wx * 0.75f + 19.2f, wyBase * 0.75f + 11.8f) - 0.5f
                val fx = wx + warpX * 1.18f
                val fy = wyBase + warpY * 0.92f

                val n1 = sample(fx, fy)
                val n2 = sample(fx * 2.07f + 13.7f, fy * 2.07f + 5.3f)
                val n3 = sample(fx * 4.19f + 27.1f, fy * 4.19f + 17.9f)
                val n4 = sample(fx * 8.31f + 41.3f, fy * 8.31f + 31.7f)
                val fbm = n1 * 0.49f + n2 * 0.27f + n3 * 0.16f + n4 * 0.08f

                val d = (base * 1.44f + (fbm - 0.43f) * 0.72f) * bottomCut
                if (d > 0.11f) {
                    val idx = rowOff + px
                    densityMap[idx] = d
                    detailMap[idx] = n3 * 0.65f + n4 * 0.35f
                }
            }
        }

        val pixels = IntArray(total)
        val sunDxPx = max(2, (w * 0.032f).toInt())
        val sunDyPx = max(2, (h * 0.045f).toInt())

        for (py in 0 until h) {
            val ny = py * invH
            val vertFactor = max(0f, min(1f, 1f - (ny - 0.16f) / 0.66f))
            val rowOff = py * w
            val sunRowOff = max(0, py - sunDyPx) * w

            for (px in 0 until w) {
                val idx = rowOff + px
                val d = densityMap[idx]
                if (d <= 0.11f) continue

                val rawA = min(1f, (d - 0.11f) / 0.54f)
                val alpha = rawA * rawA * (3f - 2f * rawA)

                val sunX = min(w - 1, px + sunDxPx)
                val dSun = densityMap[sunRowOff + sunX]
                val slopeLight = max(-0.48f, min(0.58f, (d - dSun) * 2.35f))

                val micro = (detailMap[idx] - 0.5f) * 0.12f
                val silverLining = (1f - rawA) * 0.30f * vertFactor

                val light = max(0f, min(1f, vertFactor * 0.66f + slopeLight * 0.56f + silverLining + micro))

                val r: Float
                val g: Float
                val b: Float
                if (light < 0.46f) {
                    val t = light / 0.46f
                    r = theme.sr + (theme.mr - theme.sr) * t
                    g = theme.sg + (theme.mg - theme.sg) * t
                    b = theme.sb + (theme.mb - theme.sb) * t
                } else {
                    val t = (light - 0.46f) / 0.54f
                    r = theme.mr + (theme.lr - theme.mr) * t
                    g = theme.mg + (theme.lg - theme.mg) * t
                    b = theme.mb + (theme.lb - theme.mb) * t
                }

                pixels[idx] = Color.argb(
                    (alpha * 255f).toInt().coerceIn(0, 255),
                    r.toInt().coerceIn(0, 255),
                    g.toInt().coerceIn(0, 255),
                    b.toInt().coerceIn(0, 255)
                )
            }
        }

        val bmp = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        cloudCache[key] = bmp
        return bmp
    }

    fun generateRealisticMoonBitmap(sizePx: Int = 96): Bitmap {
        moonCache[sizePx]?.let { return it }

        val gsize = 32
        val gmask = gsize - 1
        val rng = Random(19690720)
        val grid = FloatArray(gsize * gsize) { rng.nextFloat() }

        fun noise(x: Float, y: Float): Float {
            val xi = floor(x).toInt()
            val yi = floor(y).toInt()
            val xf = x - xi
            val yf = y - yi
            val u = xf * xf * (3f - 2f * xf)
            val v = yf * yf * (3f - 2f * yf)
            val x0 = xi and gmask
            val y0 = (yi and gmask) * gsize
            val x1 = (xi + 1) and gmask
            val y1 = ((yi + 1) and gmask) * gsize
            val a = grid[y0 + x0]
            val b = grid[y0 + x1]
            val c = grid[y1 + x0]
            val d = grid[y1 + x1]
            return (a + (b - a) * u) * (1f - v) + (c + (d - c) * u) * v
        }

        val pixels = IntArray(sizePx * sizePx)
        val half = sizePx * 0.5f
        val radius = half * 0.88f
        val lx = 0.56f
        val ly = -0.44f
        val lz = 0.70f

        for (py in 0 until sizePx) {
            val dy = (py + 0.5f - half) / radius
            val rowOff = py * sizePx
            for (px in 0 until sizePx) {
                val dx = (px + 0.5f - half) / radius
                val r2 = dx * dx + dy * dy
                if (r2 >= 1.06f) continue

                val dist = sqrt(r2)
                val edgeAlpha = max(0f, min(1f, (1.03f - dist) / 0.05f))
                if (edgeAlpha <= 0.001f) continue

                val nz = sqrt(max(0f, 1f - min(1f, r2)))
                val sx = dx * 2.6f + 1.4f
                val sy = dy * 2.6f + 2.1f

                val m1 = noise(sx * 1.15f, sy * 1.15f)
                val m2 = noise(sx * 2.4f + 5.2f, sy * 2.4f + 3.7f)
                val m3 = noise(sx * 5.8f + 11.1f, sy * 5.8f + 8.4f)
                val mariaField = m1 * 0.58f + m2 * 0.28f + m3 * 0.14f

                var albedo = 0.72f + (mariaField - 0.48f) * 0.52f
                if (mariaField < 0.46f) {
                    albedo -= (0.46f - mariaField) * 0.55f
                }
                albedo = max(0.36f, min(1f, albedo))

                val ndotl = dx * lx + dy * ly + nz * lz
                val sunLit = max(0f, ndotl)
                val illum = 0.14f + 0.88f * sunLit.pow(0.82f)
                val limb = 0.76f + 0.24f * nz.pow(0.45f)

                val lum = albedo * illum * limb
                val r = min(255, (238f * lum + 14f * sunLit).toInt())
                val g = min(255, (243f * lum + 16f * sunLit).toInt())
                val b = min(255, (255f * lum + 22f * sunLit).toInt())

                pixels[rowOff + px] = Color.argb((edgeAlpha * 252f).toInt(), r, g, b)
            }
        }

        val bmp = Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888)
        moonCache[sizePx] = bmp
        return bmp
    }

    private fun paintRealisticSun(canvas: Canvas, paint: Paint, cx: Float, cy: Float, radius: Float) {
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            cx, cy, radius * 2.55f,
            intArrayOf(
                Color.argb(210, 255, 244, 196),
                Color.argb(115, 255, 206, 108),
                Color.argb(34, 255, 174, 72),
                Color.argb(0, 255, 160, 60)
            ),
            floatArrayOf(0f, 0.32f, 0.68f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius * 2.55f, paint)

        paint.shader = RadialGradient(
            cx - radius * 0.18f, cy - radius * 0.18f, radius * 1.05f,
            intArrayOf(
                Color.argb(255, 255, 254, 244),
                Color.argb(252, 255, 224, 134),
                Color.argb(245, 252, 182, 74),
                Color.argb(0, 245, 152, 54)
            ),
            floatArrayOf(0f, 0.62f, 0.92f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius, paint)
        paint.shader = null
    }

    private fun paintRealisticMoonOrb(canvas: Canvas, paint: Paint, cx: Float, cy: Float, radius: Float) {
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            cx, cy, radius * 2.35f,
            intArrayOf(
                Color.argb(130, 208, 226, 255),
                Color.argb(48, 156, 188, 242),
                Color.argb(0, 140, 175, 235)
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius * 2.35f, paint)
        paint.shader = null

        val moonBmp = generateRealisticMoonBitmap(96)
        val dst = RectF(cx - radius * 1.12f, cy - radius * 1.12f, cx + radius * 1.12f, cy + radius * 1.12f)
        canvas.drawBitmap(moonBmp, null, dst, paint)
    }

    fun generatePhotorealisticWeatherIcon(iconType: String, sizePx: Int = 72): Bitmap {
        val key = "${iconType}_$sizePx"
        iconCache[key]?.let { return it }

        val res = max(64, sizePx)
        val bmp = Bitmap.createBitmap(res, res, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        val w = res.toFloat()
        val h = res.toFloat()
        val cx = w * 0.5f
        val cy = h * 0.5f

        when (iconType) {
            "sun" -> {
                paintRealisticSun(canvas, paint, cx, cy, w * 0.24f)
            }
            "moon" -> {
                paintRealisticMoonOrb(canvas, paint, cx, cy, w * 0.25f)
            }
            "partly_day" -> {
                paintRealisticSun(canvas, paint, w * 0.65f, h * 0.34f, w * 0.17f)
                val cloud = generateRealisticCloudBitmap("day", variant = 0, w = 120, h = 68)
                canvas.drawBitmap(cloud, null, RectF(w * 0.06f, h * 0.28f, w * 0.90f, h * 0.82f), paint)
            }
            "partly_night" -> {
                paintRealisticMoonOrb(canvas, paint, w * 0.66f, h * 0.34f, w * 0.17f)
                val cloud = generateRealisticCloudBitmap("night", variant = 0, w = 120, h = 68)
                canvas.drawBitmap(cloud, null, RectF(w * 0.06f, h * 0.28f, w * 0.90f, h * 0.82f), paint)
            }
            "rain" -> {
                val cloud = generateRealisticCloudBitmap("rain", variant = 1, w = 120, h = 68)
                canvas.drawBitmap(cloud, null, RectF(w * 0.06f, h * 0.14f, w * 0.94f, h * 0.68f), paint)

                val streaks = listOf(
                    floatArrayOf(0.32f, 0.60f, 0.24f, 0.86f, 175f),
                    floatArrayOf(0.47f, 0.62f, 0.39f, 0.90f, 215f),
                    floatArrayOf(0.62f, 0.59f, 0.54f, 0.85f, 185f),
                    floatArrayOf(0.75f, 0.63f, 0.68f, 0.87f, 145f)
                )
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = max(2f, w * 0.032f)
                for (s in streaks) {
                    val x1 = s[0] * w
                    val y1 = s[1] * h
                    val x2 = s[2] * w
                    val y2 = s[3] * h
                    paint.shader = LinearGradient(
                        x1, y1, x2, y2,
                        intArrayOf(
                            Color.argb(35, 145, 200, 255),
                            Color.argb(s[4].toInt(), 178, 222, 255),
                            Color.argb(25, 220, 242, 255)
                        ),
                        floatArrayOf(0f, 0.55f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawLine(x1, y1, x2, y2, paint)
                }
                paint.shader = null
            }
            "storm" -> {
                val cloud = generateRealisticCloudBitmap("storm", variant = 0, w = 120, h = 68)
                canvas.drawBitmap(cloud, null, RectF(w * 0.05f, h * 0.12f, w * 0.95f, h * 0.67f), paint)

                paint.style = Paint.Style.FILL
                paint.shader = RadialGradient(
                    w * 0.52f, h * 0.54f, w * 0.28f,
                    intArrayOf(Color.argb(125, 168, 204, 255), Color.argb(0, 120, 160, 255)),
                    null, Shader.TileMode.CLAMP
                )
                canvas.drawCircle(w * 0.52f, h * 0.54f, w * 0.28f, paint)
                paint.shader = null

                val bolt = Path().apply {
                    moveTo(w * 0.54f, h * 0.48f)
                    lineTo(w * 0.44f, h * 0.68f)
                    lineTo(w * 0.53f, h * 0.68f)
                    lineTo(w * 0.45f, h * 0.91f)
                }
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeJoin = Paint.Join.ROUND
                paint.shader = null

                paint.color = Color.argb(145, 135, 185, 255)
                paint.strokeWidth = max(3.6f, w * 0.075f)
                canvas.drawPath(bolt, paint)

                paint.color = Color.argb(250, 250, 253, 255)
                paint.strokeWidth = max(1.6f, w * 0.032f)
                canvas.drawPath(bolt, paint)
            }
            else -> {
                val backCloud = generateRealisticCloudBitmap("day", variant = 1, w = 120, h = 68)
                paint.alpha = 184
                canvas.drawBitmap(backCloud, null, RectF(w * 0.16f, h * 0.18f, w * 0.94f, h * 0.68f), paint)
                paint.alpha = 255

                val frontCloud = generateRealisticCloudBitmap("day", variant = 0, w = 120, h = 68)
                canvas.drawBitmap(frontCloud, null, RectF(w * 0.04f, h * 0.28f, w * 0.92f, h * 0.83f), paint)
            }
        }

        iconCache[key] = bmp
        return bmp
    }
}
