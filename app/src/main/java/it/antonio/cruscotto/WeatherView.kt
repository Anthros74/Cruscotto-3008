package it.antonio.cruscotto

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Live sky: colour follows the real sun (dawn, day, dusk, night from today's sunrise and sunset),
 * sun and moon travel along their arc, clouds drift with the wind, rain, snow, fog and lightning.
 * The bottom band alternates every 10 s between the next hours and the next days.
 */
class WeatherView(ctx: Context, private val font: Typeface) : View(ctx) {

    var weather: Weather? = null
        set(v) { field = v; invalidate() }

    var palette: Palette? = null
        set(v) { field = v; invalidate() }

    var skyAlpha = 255
        set(v) { field = v; invalidate() }

    /** 0 = next hours, 1 = next days; tap switches. */
    var page = 0
        private set
    private var pageChangedAt = 0L

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val start = System.currentTimeMillis()
    private val hm = SimpleDateFormat("HH:mm", Locale.ITALIAN)
    private val rnd = Random(7)
    private val stars = List(80) { floatArrayOf(rnd.nextFloat(), rnd.nextFloat() * 0.75f, rnd.nextFloat() * 1.5f + 0.5f, rnd.nextFloat() * 6f, 0.5f + rnd.nextFloat()) }
    private val clouds = List(7) { floatArrayOf(rnd.nextFloat(), 0.06f + it * 0.09f, 0.6f + rnd.nextFloat() * 0.7f, 10f + rnd.nextFloat() * 14f, 0.35f + rnd.nextFloat() * 0.45f) }
    private val drops = List(110) { floatArrayOf(rnd.nextFloat(), rnd.nextFloat(), 0.6f + rnd.nextFloat() * 0.5f) }
    private var boltSeed = 0

    fun nextPage() { page = 1 - page; pageChangedAt = System.currentTimeMillis(); invalidate() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        clip.reset()
        clip.addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 28 * d, 28 * d, Path.Direction.CW)
    }

    private fun nightLength(w: Weather) = (24 * 3600_000L - (w.sunset - w.sunrise)).coerceAtLeast(1L)

    private fun sinceSunset(w: Weather, now: Long) = if (now > w.sunset) now - w.sunset else now + 24 * 3600_000L - w.sunset

    /** -1 deep night … 0 horizon … 1 noon, from real sunrise and sunset. */
    private fun sunHeight(w: Weather?): Float {
        if (w == null) return 0.6f
        val now = System.currentTimeMillis()
        val len = (w.sunset - w.sunrise).coerceAtLeast(1L)
        return if (now in w.sunrise..w.sunset) sin(PI * (now - w.sunrise) / len).toFloat()
        else -sin(PI * sinceSunset(w, now).coerceIn(0, nightLength(w)) / nightLength(w)).toFloat()
    }

    private fun skyColors(w: Weather?, e: Float): IntArray {
        val kind = w?.kind ?: WxKind.CLOUD
        val day = when (kind) {
            WxKind.SUN -> intArrayOf(Color.rgb(58, 132, 214), Color.rgb(150, 198, 240))
            WxKind.CLOUD -> intArrayOf(Color.rgb(120, 136, 156), Color.rgb(176, 188, 202))
            WxKind.FOG -> intArrayOf(Color.rgb(150, 158, 166), Color.rgb(196, 201, 205))
            WxKind.RAIN -> intArrayOf(Color.rgb(84, 100, 120), Color.rgb(124, 140, 158))
            WxKind.STORM -> intArrayOf(Color.rgb(54, 60, 78), Color.rgb(92, 98, 116))
            WxKind.SNOW -> intArrayOf(Color.rgb(160, 176, 196), Color.rgb(214, 224, 236))
        }
        val dusk = intArrayOf(Color.rgb(64, 78, 140), Color.rgb(242, 150, 104))
        val night = if (kind == WxKind.SUN) intArrayOf(Color.rgb(10, 16, 44), Color.rgb(28, 38, 78))
        else intArrayOf(Color.rgb(22, 26, 38), Color.rgb(40, 46, 62))
        return when {
            e >= 0.35f -> day
            e >= 0f -> { val f = e / 0.35f; intArrayOf(blend(dusk[0], day[0], f), blend(dusk[1], day[1], f)) }
            e >= -0.25f -> { val f = -e / 0.25f; intArrayOf(blend(dusk[0], night[0], f), blend(dusk[1], night[1], f)) }
            else -> night
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val t = (System.currentTimeMillis() - start) / 1000f
        val wx = weather
        val e = sunHeight(wx)
        val kind = wx?.kind ?: WxKind.CLOUD
        val isNight = e < 0f
        val sky = skyColors(wx, e)
        val windK = 0.5f + (wx?.wind ?: 8) / 18f

        canvas.save()
        canvas.clipPath(clip)
        p.reset(); p.isAntiAlias = true
        p.shader = LinearGradient(0f, 0f, 0f, h, sky[0], sky[1], Shader.TileMode.CLAMP); p.alpha = skyAlpha
        canvas.drawRect(0f, 0f, w, h, p)
        p.shader = null; p.alpha = 255

        // stars fade in after dusk
        if (e < 0.05f) {
            val k = ((0.05f - e) / 0.3f).coerceIn(0f, 1f) * (if (kind == WxKind.SUN) 1f else 0.35f)
            p.color = Color.WHITE
            for (s in stars) {
                p.alpha = ((110 + 110 * sin(t * s[4] + s[3])) * k).toInt().coerceIn(0, 255)
                canvas.drawCircle(s[0] * w, s[1] * h, s[2] * d, p)
            }
            p.alpha = 255
        }

        // sun or moon along its arc (left = rising, right = setting)
        val now = System.currentTimeMillis()
        val arcFrac = when {
            wx == null -> 0.6f
            !isNight -> ((now - wx.sunrise).toFloat() / (wx.sunset - wx.sunrise).coerceAtLeast(1L)).coerceIn(0f, 1f)
            else -> (sinceSunset(wx, now).toFloat() / nightLength(wx)).coerceIn(0f, 1f)
        }
        // arc kept in the middle of the panel, clear of the temperature on the left and the figures on the right
        val bx = w * (0.36f + 0.3f * arcFrac)
        val by = h * 0.5f - sin(PI * arcFrac).toFloat() * h * 0.34f
        val br = min(w, h) * 0.07f
        val veiled = kind == WxKind.RAIN || kind == WxKind.STORM || kind == WxKind.FOG
        if (!isNight) {
            val pulse = 1f + 0.05f * sin(t * 1.2f)
            val a = if (veiled) 0.35f else 1f
            p.shader = RadialGradient(bx, by, br * 3.2f, Color.argb((90 * a).toInt(), 255, 214, 140), Color.argb(0, 255, 214, 140), Shader.TileMode.CLAMP)
            canvas.drawCircle(bx, by, br * 3.2f, p); p.shader = null
            p.color = Color.argb((240 * a).toInt(), 255, 222, 150)
            canvas.drawCircle(bx, by, br * pulse, p)
            if (kind == WxKind.SUN) {
                p.strokeWidth = 2.5f * d; p.strokeCap = Paint.Cap.ROUND; p.style = Paint.Style.STROKE
                for (i in 0 until 12) {
                    val ang = i * PI / 6 + t * 0.15
                    val r1 = br * 1.35f; val r2 = br * (1.7f + 0.12f * sin(t * 2 + i))
                    canvas.drawLine(bx + (r1 * cos(ang)).toFloat(), by + (r1 * sin(ang)).toFloat(), bx + (r2 * cos(ang)).toFloat(), by + (r2 * sin(ang)).toFloat(), p)
                }
                p.style = Paint.Style.FILL
            }
        } else if (!veiled) {
            p.shader = RadialGradient(bx, by, br * 2.6f, Color.argb(60, 243, 226, 176), Color.argb(0, 243, 226, 176), Shader.TileMode.CLAMP)
            canvas.drawCircle(bx, by, br * 2.6f, p); p.shader = null
            p.color = Color.rgb(243, 230, 190); canvas.drawCircle(bx, by, br * 0.9f, p)
            p.color = blend(sky[0], sky[1], 0.3f); canvas.drawCircle(bx + br * 0.42f, by - br * 0.28f, br * 0.8f, p)
        }

        // clouds drift with the wind
        val fewClouds = kind == WxKind.SUN && (wx?.label ?: "").contains("Poco")
        if (kind != WxKind.SUN || fewClouds) {
            val count = when (kind) { WxKind.SUN -> 2; WxKind.CLOUD, WxKind.FOG -> 7; else -> 6 }
            val tone = if (kind == WxKind.STORM || kind == WxKind.RAIN) Color.rgb(196, 202, 214) else Color.WHITE
            for (c in clouds.take(count)) {
                val span = w + 520 * d
                val x = ((c[0] * span + t * c[3] * d * windK) % span) - 260 * d
                val y = c[1] * h
                val s = c[2] * 58 * d
                p.color = tone
                p.alpha = ((if (isNight) 0.45f else 0.85f) * c[4] * 255).toInt()
                canvas.drawOval(RectF(x - s * 1.7f, y - s * 0.42f, x + s * 1.7f, y + s * 0.42f), p)
                canvas.drawOval(RectF(x - s * 0.6f, y - s * 0.9f, x + s * 0.8f, y + s * 0.25f), p)
                canvas.drawOval(RectF(x + s * 0.2f, y - s * 0.6f, x + s * 1.2f, y + s * 0.2f), p)
            }
            p.alpha = 255
        }

        if (kind == WxKind.FOG) {
            for (i in 0 until 5) {
                val y = h * (0.35f + i * 0.12f)
                val off = (t * 12 * d * (1 + i * 0.3f)) % (w * 0.5f)
                p.color = Color.argb(48, 255, 255, 255)
                canvas.drawRoundRect(RectF(-w * 0.5f + off, y, w * 0.8f + off, y + 18 * d), 9 * d, 9 * d, p)
            }
        }

        if (kind == WxKind.RAIN || kind == WxKind.STORM) {
            p.color = Color.argb(150, 210, 232, 255); p.strokeWidth = 1.5f * d; p.strokeCap = Paint.Cap.ROUND
            val slant = 0.08f * windK
            for (r in drops) {
                val y = ((r[1] * (h + 40 * d) + t * r[2] * 560 * d) % (h + 40 * d)) - 20 * d
                val x = r[0] * w - y * slant
                canvas.drawLine(x, y, x - 14 * d * slant * 4, y + 14 * d, p)
            }
            if (kind == WxKind.STORM) {
                val cyc = t % 6f
                if (cyc < 0.25f) {
                    if (cyc < 0.04f) boltSeed = (t * 1000).toInt()
                    p.color = Color.argb((90 * (1 - cyc / 0.25f)).toInt(), 255, 255, 255); canvas.drawRect(0f, 0f, w, h, p)
                    val r = Random(boltSeed)
                    var x = w * (0.25f + r.nextFloat() * 0.5f); var y = 0f
                    val path = Path(); path.moveTo(x, y)
                    while (y < h * 0.7f) { x += (r.nextFloat() - 0.5f) * 40 * d; y += 18 * d + r.nextFloat() * 22 * d; path.lineTo(x, y) }
                    p.style = Paint.Style.STROKE; p.strokeWidth = 3 * d; p.color = Color.argb(230, 255, 250, 210)
                    canvas.drawPath(path, p); p.style = Paint.Style.FILL
                }
            }
        }
        if (kind == WxKind.SNOW) {
            p.color = Color.argb(220, 255, 255, 255)
            for (r in drops) {
                val y = ((r[1] * (h + 20 * d) + t * r[2] * 42 * d) % (h + 20 * d)) - 10 * d
                val x = r[0] * w + sin(t + r[0] * 20) * 8 * d
                canvas.drawCircle(x, y, 2.2f * d * r[2], p)
            }
        }

        drawTexts(canvas, wx, w, h, t)
        canvas.restore()
        postInvalidateDelayed(33)
    }

    private fun txt(canvas: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, align: Paint.Align, tf: Typeface, bold: Boolean = false) {
        p.reset(); p.isAntiAlias = true; p.typeface = if (bold) Typeface.create(tf, Typeface.BOLD) else tf
        p.textSize = size; p.color = color; p.textAlign = align
        p.setShadowLayer(8 * d, 0f, 1 * d, Color.argb(70, 0, 0, 0))
        canvas.drawText(s, x, y, p)
    }

    private fun drawTexts(canvas: Canvas, wx: Weather?, w: Float, h: Float, t: Float) {
        val pad = 22 * d
        val white = Color.WHITE
        val soft = Color.argb(230, 255, 255, 255)
        if (wx == null) {
            txt(canvas, "Carico il meteo…", w / 2, h / 2, 20 * d, soft, Paint.Align.CENTER, Typeface.DEFAULT)
            return
        }
        txt(canvas, "${wx.place} · ${hm.format(Date(wx.updated))}", pad, pad + 12 * d, 14 * d, soft, Paint.Align.LEFT, Typeface.DEFAULT)
        val big = min(w * 0.17f, h * 0.27f)
        val ty = pad + 14 * d + big * 0.82f
        txt(canvas, "${wx.temp}°", pad - 4 * d, ty, big, white, Paint.Align.LEFT, font)
        txt(canvas, wx.label, pad, ty + 26 * d, 18 * d, white, Paint.Align.LEFT, Typeface.DEFAULT, true)
        txt(canvas, "percepita ${wx.feels}°", pad, ty + 46 * d, 13 * d, soft, Paint.Align.LEFT, Typeface.DEFAULT)

        val rx = w - pad
        var y = pad + 16 * d
        val rows = listOf(
            "${wx.max}° / ${wx.min}°" to "max / min", "${wx.rain}%" to "pioggia", "${wx.wind} km/h" to "vento ${wx.windDir}",
            "${hm.format(Date(wx.sunrise))} · ${hm.format(Date(wx.sunset))}" to "alba · tramonto"
        )
        for ((v, l) in rows) {
            txt(canvas, v, rx, y, 18 * d, white, Paint.Align.RIGHT, font)
            txt(canvas, l, rx, y + 16 * d, 12 * d, soft, Paint.Align.RIGHT, Typeface.DEFAULT)
            y += 42 * d
        }

        // bottom band, cross-fading between hours and days
        val since = System.currentTimeMillis() - pageChangedAt
        if (since > 10_000) { page = 1 - page; pageChangedAt = System.currentTimeMillis() }
        val fade = (since / 400f).coerceIn(0f, 1f)
        val cellH = min(84 * d, h * 0.28f)
        val top = h - 14 * d - cellH
        if (page == 0) drawHours(canvas, wx, w, top, cellH, fade, t) else drawDays(canvas, wx, w, top, cellH, fade, t)
        for (i in 0..1) {
            p.reset(); p.isAntiAlias = true; p.color = Color.argb(if (i == page) 230 else 90, 255, 255, 255)
            canvas.drawCircle(w / 2 - 6 * d + i * 12 * d, top - 9 * d, 2.6f * d, p)
        }
    }

    private fun cell(canvas: Canvas, x: Float, top: Float, cw: Float, ch: Float, alpha: Float) {
        p.reset(); p.isAntiAlias = true; p.color = Color.argb((46 * alpha).toInt(), 0, 0, 0)
        canvas.drawRoundRect(RectF(x, top, x + cw, top + ch), 18 * d, 18 * d, p)
    }

    private fun drawHours(canvas: Canvas, wx: Weather, w: Float, top: Float, ch: Float, a: Float, t: Float) {
        val n = wx.hours.size; if (n == 0) return
        val gap = 6 * d
        val cw = (w - 28 * d - gap * (n - 1)) / n
        val al = (255 * a).toInt()
        for ((i, hr) in wx.hours.withIndex()) {
            val x = 14 * d + i * (cw + gap)
            cell(canvas, x, top, cw, ch, a)
            val cx = x + cw / 2
            txt(canvas, String.format(Locale.ITALIAN, "%02d", hr.hour), cx, top + ch * 0.22f, 12 * d, Color.argb(al, 255, 255, 255), Paint.Align.CENTER, Typeface.DEFAULT)
            miniIcon(canvas, hr.kind, hr.day, cx, top + ch * 0.47f, ch * 0.12f, t, a)
            txt(canvas, "${hr.temp}°", cx, top + ch * 0.8f, 17 * d, Color.argb(al, 255, 255, 255), Paint.Align.CENTER, font)
            if (hr.rain >= 20) txt(canvas, "${hr.rain}%", cx, top + ch * 0.96f, 10 * d, Color.argb(al, 170, 215, 255), Paint.Align.CENTER, Typeface.DEFAULT)
        }
    }

    private fun drawDays(canvas: Canvas, wx: Weather, w: Float, top: Float, ch: Float, a: Float, t: Float) {
        val list = wx.days.take(5); val n = list.size; if (n == 0) return
        val gap = 6 * d
        val cw = (w - 28 * d - gap * (n - 1)) / n
        val al = (255 * a).toInt()
        for ((i, dd) in list.withIndex()) {
            val x = 14 * d + i * (cw + gap)
            cell(canvas, x, top, cw, ch, a)
            val cx = x + cw / 2
            txt(canvas, dd.name, cx, top + ch * 0.22f, 12 * d, Color.argb(al, 255, 255, 255), Paint.Align.CENTER, Typeface.DEFAULT, true)
            miniIcon(canvas, dd.kind, true, cx, top + ch * 0.47f, ch * 0.12f, t, a)
            txt(canvas, "${dd.max}°", cx - cw * 0.2f, top + ch * 0.82f, 16 * d, Color.argb(al, 255, 255, 255), Paint.Align.CENTER, font)
            txt(canvas, "${dd.min}°", cx + cw * 0.22f, top + ch * 0.82f, 13 * d, Color.argb((al * 0.7f).toInt(), 255, 255, 255), Paint.Align.CENTER, font)
        }
    }

    /** Small animated icons: turning sun, falling drops, drifting cloud. */
    private fun miniIcon(canvas: Canvas, kind: WxKind, day: Boolean, cx: Float, cy: Float, r: Float, t: Float, a: Float) {
        p.reset(); p.isAntiAlias = true
        val al = (255 * a).toInt()
        if (kind == WxKind.SUN) {
            if (day) {
                p.color = Color.argb(al, 255, 210, 122); canvas.drawCircle(cx, cy, r, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.2f; p.strokeCap = Paint.Cap.ROUND
                for (i in 0 until 8) {
                    val ang = i * PI / 4 + t * 0.6
                    canvas.drawLine(cx + (r * 1.35f * cos(ang)).toFloat(), cy + (r * 1.35f * sin(ang)).toFloat(), cx + (r * 1.75f * cos(ang)).toFloat(), cy + (r * 1.75f * sin(ang)).toFloat(), p)
                }
            } else {
                p.color = Color.argb(al, 243, 226, 176); canvas.drawCircle(cx, cy, r, p)
                p.color = Color.argb(al, 60, 70, 100); canvas.drawCircle(cx + r * 0.5f, cy - r * 0.35f, r * 0.85f, p)
            }
            return
        }
        val dx = sin(t * 0.8f) * r * 0.15f
        p.color = Color.argb(al, 255, 255, 255)
        canvas.drawOval(RectF(cx - r * 1.5f + dx, cy - r * 0.2f, cx + r * 1.5f + dx, cy + r * 0.7f), p)
        canvas.drawCircle(cx - r * 0.2f + dx, cy - r * 0.2f, r * 0.75f, p)
        if (kind == WxKind.RAIN || kind == WxKind.STORM) {
            p.color = Color.argb(al, 159, 208, 255); p.strokeWidth = r * 0.25f; p.strokeCap = Paint.Cap.ROUND
            for (k in -1..1) {
                val f = ((t * 1.5f + k * 0.33f) % 1f + 1f) % 1f
                val y0 = cy + r * (1.0f + f * 0.8f)
                canvas.drawLine(cx + k * r * 0.8f, y0, cx + k * r * 0.8f - r * 0.2f, y0 + r * 0.4f, p)
            }
        }
        if (kind == WxKind.SNOW) {
            for (k in -1..1) {
                val f = ((t * 0.7f + k * 0.33f) % 1f + 1f) % 1f
                canvas.drawCircle(cx + k * r * 0.8f, cy + r * (1.1f + f * 0.8f), r * 0.18f, p)
            }
        }
        if (kind == WxKind.FOG) {
            p.strokeWidth = r * 0.2f; p.strokeCap = Paint.Cap.ROUND
            canvas.drawLine(cx - r * 1.3f, cy + r * 1.2f, cx + r * 1.3f, cy + r * 1.2f, p)
        }
        if (kind == WxKind.STORM) {
            p.color = Color.argb(al, 255, 230, 120)
            val path = Path(); path.moveTo(cx + r * 0.2f, cy + r * 0.5f); path.lineTo(cx - r * 0.3f, cy + r * 1.3f)
            path.lineTo(cx + r * 0.1f, cy + r * 1.2f); path.lineTo(cx - r * 0.2f, cy + r * 1.9f); path.lineTo(cx + r * 0.5f, cy + r * 1.0f)
            path.lineTo(cx + r * 0.1f, cy + r * 1.1f); path.close(); canvas.drawPath(path, p)
        }
    }
}
