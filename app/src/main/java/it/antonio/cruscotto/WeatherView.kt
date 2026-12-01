package it.antonio.cruscotto

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** The live sky panel: animated background for the current weather, big temperature, next six hours. */
class WeatherView(ctx: Context, private val font: Typeface) : View(ctx) {

    var weather: Weather? = null
        set(v) { field = v; shader = null; invalidate() }

    var palette: Palette = Themes.all[0]
        set(v) { field = v; invalidate() }

    var skyAlpha = 255
        set(v) { field = v; invalidate() }

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private var shader: Shader? = null
    private val start = System.currentTimeMillis()
    private val hm = SimpleDateFormat("HH:mm", Locale.ITALIAN)
    private val rnd = Random(7)
    private val stars = List(70) { floatArrayOf(rnd.nextFloat(), rnd.nextFloat() * 0.7f, rnd.nextFloat() * 1.6f + 0.5f, rnd.nextFloat() * 6f, 0.5f + rnd.nextFloat()) }
    private val clouds = List(5) { floatArrayOf(rnd.nextFloat(), 0.08f + it * 0.12f, 0.7f + rnd.nextFloat() * 0.6f, 14f + rnd.nextFloat() * 16f, 0.35f + rnd.nextFloat() * 0.4f) }
    private val drops = List(90) { floatArrayOf(rnd.nextFloat(), rnd.nextFloat(), 0.6f + rnd.nextFloat() * 0.5f) }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        clip.reset()
        clip.addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 28 * d, 28 * d, Path.Direction.CW)
        shader = null
    }

    private fun skyColors(): IntArray {
        val w = weather ?: return intArrayOf(Color.rgb(40, 48, 70), Color.rgb(20, 24, 36))
        if (!w.day) return when (w.kind) {
            WxKind.SUN -> intArrayOf(Color.rgb(29, 42, 90), Color.rgb(10, 15, 36))
            else -> intArrayOf(Color.rgb(38, 46, 70), Color.rgb(14, 17, 28))
        }
        return when (w.kind) {
            WxKind.SUN -> intArrayOf(Color.rgb(242, 164, 92), Color.rgb(214, 96, 70))
            WxKind.CLOUD, WxKind.FOG -> intArrayOf(Color.rgb(154, 166, 180), Color.rgb(98, 110, 126))
            WxKind.RAIN -> intArrayOf(Color.rgb(95, 113, 134), Color.rgb(52, 66, 84))
            WxKind.STORM -> intArrayOf(Color.rgb(70, 76, 96), Color.rgb(30, 32, 44))
            WxKind.SNOW -> intArrayOf(Color.rgb(176, 190, 208), Color.rgb(120, 136, 160))
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val t = (System.currentTimeMillis() - start) / 1000f
        val sky = skyColors()
        canvas.save()
        canvas.clipPath(clip)
        if (shader == null) shader = LinearGradient(0f, 0f, 0f, h, sky[0], sky[1], Shader.TileMode.CLAMP)
        p.reset(); p.isAntiAlias = true; p.shader = shader; p.alpha = skyAlpha
        canvas.drawRect(0f, 0f, w, h, p)
        p.shader = null

        val wx = weather
        val kind = wx?.kind ?: WxKind.CLOUD
        val day = wx?.day ?: true
        val bx = w * 0.56f; val by = h * 0.24f; val br = min(w, h) * 0.11f

        if (!day) {
            for (s in stars) {
                p.color = Color.WHITE
                p.alpha = (110 + 110 * sin(t * s[4] + s[3])).toInt().coerceIn(20, 255)
                canvas.drawCircle(s[0] * w, s[1] * h, s[2] * d, p)
            }
            p.alpha = 255
            if (kind == WxKind.SUN || kind == WxKind.CLOUD) {
                p.color = Color.rgb(243, 226, 176)
                canvas.drawCircle(bx, by, br * 0.85f, p)
                p.color = sky[0]
                canvas.drawCircle(bx + br * 0.4f, by - br * 0.25f, br * 0.8f, p)
            }
        } else if (kind == WxKind.SUN) {
            val pulse = 1f + 0.06f * sin(t * 1.1f)
            p.color = Color.argb(40, 255, 217, 138)
            canvas.drawCircle(bx, by, br * 1.9f * pulse, p)
            p.color = Color.argb(235, 255, 217, 138)
            canvas.drawCircle(bx, by, br * pulse, p)
        }

        if (kind != WxKind.SUN) {
            for (c in clouds) {
                val span = w + 500 * d
                val x = ((c[0] * span + t * c[3] * d) % span) - 250 * d
                val y = c[1] * h
                val s = c[2] * 60 * d
                p.color = Color.WHITE
                p.alpha = ((if (kind == WxKind.CLOUD || kind == WxKind.FOG) 0.9f else 0.55f) * c[4] * 255).toInt()
                canvas.drawOval(RectF(x - s * 1.6f, y - s * 0.45f, x + s * 1.6f, y + s * 0.45f), p)
                canvas.drawOval(RectF(x - s * 0.5f, y - s * 0.85f, x + s * 0.9f, y + s * 0.3f), p)
            }
            p.alpha = 255
        }

        if (kind == WxKind.RAIN || kind == WxKind.STORM) {
            p.color = Color.argb(150, 207, 230, 255); p.strokeWidth = 1.5f * d; p.strokeCap = Paint.Cap.ROUND
            for (r in drops) {
                val y = ((r[1] * (h + 40 * d) + t * r[2] * 520 * d) % (h + 40 * d)) - 20 * d
                val x = r[0] * w - y * 0.06f
                canvas.drawLine(x, y, x - 4 * d, y + 14 * d, p)
            }
            if (kind == WxKind.STORM && (t % 7f) < 0.12f) {
                p.color = Color.argb(70, 255, 255, 255); canvas.drawRect(0f, 0f, w, h, p)
            }
        }
        if (kind == WxKind.SNOW) {
            p.color = Color.argb(220, 255, 255, 255)
            for (r in drops) {
                val y = ((r[1] * (h + 20 * d) + t * r[2] * 40 * d) % (h + 20 * d)) - 10 * d
                val x = r[0] * w + sin(t + r[0] * 20) * 8 * d
                canvas.drawCircle(x, y, 2.2f * d * r[2], p)
            }
        }

        // ground band
        p.color = Color.argb(46, 0, 0, 0)
        val g = Path(); g.moveTo(0f, h * 0.93f); g.quadTo(w * 0.25f, h * 0.86f, w * 0.5f, h * 0.91f)
        g.quadTo(w * 0.75f, h * 0.96f, w, h * 0.89f); g.lineTo(w, h); g.lineTo(0f, h); g.close()
        canvas.drawPath(g, p)

        drawTexts(canvas, wx, w, h)
        canvas.restore()
        postInvalidateDelayed(33)
    }

    private fun txt(canvas: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, align: Paint.Align, tf: Typeface, bold: Boolean = false) {
        p.reset(); p.isAntiAlias = true; p.typeface = if (bold) Typeface.create(tf, Typeface.BOLD) else tf
        p.textSize = size; p.color = color; p.textAlign = align
        p.setShadowLayer(8 * d, 0f, 1 * d, Color.argb(60, 0, 0, 0))
        canvas.drawText(s, x, y, p)
    }

    private fun drawTexts(canvas: Canvas, wx: Weather?, w: Float, h: Float) {
        val pad = 24 * d
        val white = Color.WHITE
        val soft = Color.argb(225, 255, 255, 255)
        if (wx == null) {
            txt(canvas, "Carico il meteo…", w / 2, h / 2, 20 * d, soft, Paint.Align.CENTER, Typeface.DEFAULT)
            return
        }
        txt(canvas, "${wx.place} · aggiornato ${hm.format(Date(wx.updated))}", pad, pad + 14 * d, 15 * d, soft, Paint.Align.LEFT, Typeface.DEFAULT)
        val big = min(w * 0.19f, h * 0.3f)
        txt(canvas, "${wx.temp}°", pad - 4 * d, pad + 18 * d + big * 0.82f, big, white, Paint.Align.LEFT, font)
        txt(canvas, wx.label, pad, pad + 18 * d + big * 0.82f + 30 * d, 19 * d, white, Paint.Align.LEFT, Typeface.DEFAULT, true)

        val rx = w - pad
        var y = pad + 18 * d
        val rows = listOf("${wx.max}° / ${wx.min}°" to "max / min", "${wx.rain}%" to "pioggia", "${wx.wind} km/h" to "vento ${wx.windDir}")
        for ((v, l) in rows) {
            txt(canvas, v, rx, y, 20 * d, white, Paint.Align.RIGHT, font)
            txt(canvas, l, rx, y + 18 * d, 13 * d, soft, Paint.Align.RIGHT, Typeface.DEFAULT)
            y += 50 * d
        }

        if (wx.hours.isEmpty()) return
        val gap = 6 * d
        val n = wx.hours.size
        val cellW = (w - 32 * d - gap * (n - 1)) / n
        val cellH = min(86 * d, h * 0.3f)
        val top = h - 16 * d - cellH
        for ((i, hr) in wx.hours.withIndex()) {
            val x = 16 * d + i * (cellW + gap)
            p.reset(); p.isAntiAlias = true; p.color = Color.argb(40, 255, 255, 255)
            canvas.drawRoundRect(RectF(x, top, x + cellW, top + cellH), 16 * d, 16 * d, p)
            val cx = x + cellW / 2
            txt(canvas, String.format(Locale.ITALIAN, "%02d:00", hr.hour), cx, top + cellH * 0.24f, 13 * d, soft, Paint.Align.CENTER, Typeface.DEFAULT)
            miniIcon(canvas, hr.kind, hr.day, cx, top + cellH * 0.5f, cellH * 0.13f)
            txt(canvas, "${hr.temp}°", cx, top + cellH * 0.88f, 18 * d, white, Paint.Align.CENTER, font)
        }
    }

    private fun miniIcon(canvas: Canvas, kind: WxKind, day: Boolean, cx: Float, cy: Float, r: Float) {
        p.reset(); p.isAntiAlias = true
        if (kind == WxKind.SUN) {
            if (day) {
                p.color = Color.rgb(255, 210, 122); canvas.drawCircle(cx, cy, r, p)
            } else {
                p.color = Color.rgb(243, 226, 176); canvas.drawCircle(cx, cy, r, p)
                p.color = Color.argb(255, 70, 80, 110); canvas.drawCircle(cx + r * 0.5f, cy - r * 0.35f, r * 0.85f, p)
            }
            return
        }
        p.color = Color.WHITE
        canvas.drawOval(RectF(cx - r * 1.5f, cy - r * 0.2f, cx + r * 1.5f, cy + r * 0.7f), p)
        canvas.drawCircle(cx - r * 0.2f, cy - r * 0.2f, r * 0.75f, p)
        if (kind == WxKind.RAIN || kind == WxKind.STORM) {
            p.color = Color.rgb(159, 208, 255); p.strokeWidth = r * 0.25f; p.strokeCap = Paint.Cap.ROUND
            for (k in -1..1) canvas.drawLine(cx + k * r * 0.8f, cy + r * 1.1f, cx + k * r * 0.8f - r * 0.3f, cy + r * 1.7f, p)
        }
        if (kind == WxKind.SNOW) {
            p.color = Color.WHITE
            for (k in -1..1) canvas.drawCircle(cx + k * r * 0.8f, cy + r * 1.4f, r * 0.18f, p)
        }
    }
}
