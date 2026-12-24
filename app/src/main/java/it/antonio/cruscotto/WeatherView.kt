package it.antonio.cruscotto

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Weather on the Lavagna board, still most of the time to save battery.
 * Every 5 minutes, or when touched, NiNo plays for about 8 seconds: he drives his car along the track
 * (or hops, during a trip), the weather icon moves with rain, snow, fog or lightning, and the band
 * shows the next days while he passes. During navigation a second track shows the trip from A to B.
 */
@Suppress("UNUSED_PARAMETER")
class WeatherView(ctx: Context, private val font: Typeface) : View(ctx) {

    var weather: Weather? = null
        set(v) { field = v; invalidate() }
    var palette: Palette? = null
        set(v) { field = v; invalidate() }
    var trip: Trip? = null
        set(v) { field = v; invalidate() }
    /** Weather at the trip destination, shown next to B. */
    var destWeather: Weather? = null
        set(v) { field = v; invalidate() }
    /** Kept for the settings slider: the board has no cards any more. */
    var skyAlpha = 255

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hm = SimpleDateFormat("HH:mm", Locale.ITALIAN)
    private val rnd = Random(11)
    private val drops = List(26) { floatArrayOf(rnd.nextFloat(), rnd.nextFloat(), 0.7f + rnd.nextFloat() * 0.5f) }

    private var animStart = 0L
    private val animLen = 8000L
    private val every = 5 * 60_000L
    private val scheduler = object : Runnable {
        override fun run() { play(); postDelayed(this, every) }
    }

    fun play() { animStart = System.currentTimeMillis(); invalidate() }
    @Suppress("unused") fun nextPage() = play()

    override fun onAttachedToWindow() { super.onAttachedToWindow(); postDelayed(scheduler, 4000) }
    override fun onDetachedFromWindow() { removeCallbacks(scheduler); super.onDetachedFromWindow() }

    private fun icon(kind: WxKind, day: Boolean, label: String = ""): Int = when (kind) {
        WxKind.SUN -> if (label.startsWith("Poco")) (if (day) R.drawable.wx_2 else R.drawable.wx_2n) else (if (day) R.drawable.wx_1 else R.drawable.wx_1n)
        WxKind.CLOUD -> when {
            label.startsWith("Parzialmente") -> if (day) R.drawable.wx_2 else R.drawable.wx_2n
            label.startsWith("Coperto") -> R.drawable.wx_4
            else -> R.drawable.wx_3
        }
        WxKind.RAIN -> if (label.contains("forte") || label.contains("forti")) R.drawable.wx_6 else R.drawable.wx_5
        WxKind.STORM -> R.drawable.wx_7
        WxKind.SNOW -> R.drawable.wx_8
        WxKind.FOG -> R.drawable.wx_9
    }

    private fun drawIcon(c: Canvas, res: Int, cx: Float, cy: Float, size: Float, rot: Float = 0f) {
        val b = Lav.bitmap(context, res) ?: return
        c.save(); c.rotate(rot, cx, cy)
        c.drawBitmap(b, null, RectF(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2), null)
        c.restore()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val pl = palette ?: return
        val ctx = context
        val since = System.currentTimeMillis() - animStart
        val anim = since in 0 until animLen
        val f = if (anim) since / animLen.toFloat() else 0f
        val t = since / 1000f
        val wx = weather
        val pad = 18 * d

        if (wx == null) {
            Lav.text(canvas, ctx, "Carico il meteo…", w / 2, h / 2, 20 * d, Lav.SUB, Paint.Align.CENTER, p)
            return
        }

        // header and current conditions
        Lav.text(canvas, ctx, "${wx.place} · ${hm.format(Date(wx.updated))}", pad, pad + 12 * d, 16 * d, Lav.SUB, Paint.Align.LEFT, p)
        val big = min(w * 0.19f, h * 0.22f)
        val ty = pad + 18 * d + big * 0.78f
        Lav.patata(canvas, ctx, "${wx.temp}°", pad - 2 * d, ty, big, pl.orange, Paint.Align.LEFT, p)
        Lav.text(canvas, ctx, wx.label.lowercase(Locale.ITALIAN), pad, ty + 28 * d, 22 * d, Lav.CREAM, Paint.Align.LEFT, p)
        Lav.text(canvas, ctx, "percepita ${wx.feels}° · vento ${wx.wind} km/h ${wx.windDir}", pad, ty + 52 * d, 15 * d, Lav.SUB, Paint.Align.LEFT, p)

        // weather icon, alive only during the animation
        val isz = min(w * 0.28f, h * 0.3f)
        val icx = w * 0.62f; var icy = pad + isz * 0.5f
        var rot = 0f
        // a clear sunny day: the sun keeps turning slowly (light redraw, about 12 times a second)
        val sunny = wx.kind == WxKind.SUN && wx.day && !wx.label.startsWith("Poco")
        if (anim) { icy += sin(t * 3.2f) * 5 * d; rot = sin(t * 2.4f) * 5f }
        if (sunny) rot = (System.currentTimeMillis() % 30_000L) / 30_000f * 360f
        val sunScale = if (sunny) 1f + 0.03f * sin(System.currentTimeMillis() / 700f) else 1f
        drawIcon(canvas, icon(wx.kind, wx.day, wx.label), icx, icy, isz * sunScale, rot)
        if (anim) particles(canvas, wx.kind, icx, icy + isz * 0.35f, isz, t, f)

        // figures on the right
        val rx = w - pad
        Lav.text(canvas, ctx, "${wx.max}° / ${wx.min}°", rx, pad + 22 * d, 22 * d, Lav.CREAM, Paint.Align.RIGHT, p)
        Lav.text(canvas, ctx, "max / min", rx, pad + 40 * d, 15 * d, Lav.SUB, Paint.Align.RIGHT, p)
        Lav.text(canvas, ctx, "${wx.rain}%", rx, pad + 70 * d, 22 * d, Lav.CREAM, Paint.Align.RIGHT, p)
        Lav.text(canvas, ctx, "pioggia", rx, pad + 88 * d, 15 * d, Lav.SUB, Paint.Align.RIGHT, p)

        val car = Lav.bitmap(ctx, R.drawable.nino_car)
        val carH = min(52 * d, h * 0.14f); val carW = car?.let { carH * it.width / it.height } ?: 0f

        // trip from A to B (Waze or Maps), NiNo at the point reached
        val tr = trip
        val yTrip = h * 0.56f
        val x0 = pad + 6 * d; val x1 = w - pad - 6 * d
        if (tr != null) {
            val dest = tr.destination?.let { if (it.length > 24) it.take(23) + "…" else it }
            val title = (dest?.let { "verso $it" } ?: "in viaggio") + " · " + tr.app
            Lav.text(canvas, ctx, title, x0 - 6 * d, yTrip - carH - 8 * d, 18 * d, Lav.CREAM, Paint.Align.LEFT, p)
            Lav.track(canvas, x0, yTrip, x1, yTrip, pl.track, 7 * d, p)
            val px = x0 + (x1 - x0) * tr.progress
            p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = 3 * d; p.strokeCap = Paint.Cap.ROUND
            p.color = withAlpha(Lav.CREAM, 150); p.pathEffect = android.graphics.DashPathEffect(floatArrayOf(2 * d, 9 * d), 0f)
            canvas.drawLine(x0, yTrip, px, yTrip, p); p.pathEffect = null
            Lav.pad(canvas, x0, yTrip, Lav.CREAM, 11 * d, p); Lav.pad(canvas, x1, yTrip, Lav.CREAM, 11 * d, p)
            Lav.text(canvas, ctx, "A", x0, yTrip + 26 * d, 14 * d, Lav.SUB, Paint.Align.CENTER, p)
            Lav.text(canvas, ctx, "B", x1, yTrip + 26 * d, 14 * d, Lav.SUB, Paint.Align.CENTER, p)
            val parts = mutableListOf<String>()
            tr.km?.let { parts.add(if (it >= 10) "${it.toInt()} km" else String.format(Locale.ITALIAN, "%.1f km", it)) }
            tr.minutes?.let { parts.add(if (it >= 60) "${it / 60} h ${it % 60} min" else "$it min") }
            val etaTxt = (tr.eta?.let { "arrivo $it" } ?: "") + (if (parts.isNotEmpty()) (if (tr.eta != null) " · " else "") + parts.joinToString(" · ") else "")
            Lav.text(canvas, ctx, etaTxt, x1 - 16 * d, yTrip + 26 * d, 16 * d, Lav.CREAM, Paint.Align.RIGHT, p)
            destWeather?.let { dw ->
                // weather at B: icon, temperature, place
                val tx = x1
                val iy = yTrip - carH * 0.5f - 12 * d
                Lav.patata(canvas, ctx, "${dw.temp}°", tx, iy + 9 * d, 24 * d, Lav.CREAM, Paint.Align.RIGHT, p)
                p.reset(); p.typeface = Lav.fill(ctx); p.textSize = 24 * d
                val tw = p.measureText("${dw.temp}°")
                drawIcon(canvas, icon(dw.kind, dw.day, dw.label), tx - tw - 22 * d, iy, 36 * d)
                Lav.text(canvas, ctx, "a ${dw.place}".take(22), tx, iy - 20 * d, 14 * d, Lav.SUB, Paint.Align.RIGHT, p)
            }
            if (car != null) {
                val hop = if (anim) abs(sin(t * 5f)) * 10 * d else 0f
                val cx = px.coerceIn(x0 + carW * 0.3f, x1 - carW * 0.3f)
                canvas.drawBitmap(car, null, RectF(cx - carW * 0.55f, yTrip - carH - 2 * d - hop, cx + carW * 0.45f, yTrip - 2 * d - hop), null)
            }
        }

        // next hours (or next days while NiNo passes by)
        val yH = h * 0.70f
        p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = 5 * d; p.strokeCap = Paint.Cap.ROUND
        p.color = withAlpha(Lav.SUB, 70); canvas.drawLine(x0, yH, x1, yH, p)
        val showDays = anim && f in 0.25f..0.9f && wx.days.isNotEmpty()
        val items: List<Triple<String, Int, String>> = if (showDays)
            wx.days.take(5).map { Triple(it.name.lowercase(Locale.ITALIAN), icon(it.kind, true), "${it.max}°") }
        else wx.hours.take(6).map { Triple(String.format(Locale.ITALIAN, "%02d:00", it.hour), icon(it.kind, it.day), "${it.temp}°") }
        val n = items.size
        if (n > 0) {
            val step = (x1 - x0 - 30 * d) / (n - 1).coerceAtLeast(1)
            for ((i, it) in items.withIndex()) {
                val x = x0 + 15 * d + i * step
                p.reset(); p.isAntiAlias = true; p.color = withAlpha(Lav.SUB, 140); canvas.drawCircle(x, yH, 6 * d, p)
                Lav.text(canvas, ctx, it.first, x, yH + 26 * d, 15 * d, Lav.SUB, Paint.Align.CENTER, p)
                drawIcon(canvas, it.second, x, yH + 48 * d, min(38 * d, step * 0.7f))
                Lav.patata(canvas, ctx, it.third, x, yH + 88 * d, 22 * d, Lav.CREAM, Paint.Align.CENTER, p)
            }
        }

        // NiNo parked on the hours track, driving across it during the animation
        if (tr == null && car != null) {
            val home = x0 + carW * 0.5f
            val cx = if (anim) {
                val travel = (x1 - x0) + carW * 1.4f
                val pos = x0 - carW * 0.7f + travel * f
                if (f > 0.85f) home - carW * 2 + (carW * 2) * ((f - 0.85f) / 0.15f) else pos
            } else home
            val bump = if (anim) abs(sin(t * 9f)) * 2 * d else 0f
            canvas.save(); canvas.clipRect(0f, 0f, w, h)
            canvas.drawBitmap(car, null, RectF(cx - carW / 2, yH - carH - 3 * d - bump, cx + carW / 2, yH - 3 * d - bump), null)
            canvas.restore()
        }

        if (anim) postInvalidateDelayed(33) else if (sunny) postInvalidateDelayed(80)
    }

    /** Short-lived effects around the icon: rain, snow, fog, lightning, sun sparkle. */
    private fun particles(c: Canvas, kind: WxKind, cx: Float, top: Float, size: Float, t: Float, f: Float) {
        val fade = (if (f < 0.1f) f / 0.1f else if (f > 0.85f) (1 - f) / 0.15f else 1f).coerceIn(0f, 1f)
        val a = (255 * fade).toInt()
        p.reset(); p.isAntiAlias = true
        when (kind) {
            WxKind.RAIN, WxKind.STORM -> {
                p.color = Color.argb(a, 120, 200, 255); p.strokeWidth = 3 * d; p.strokeCap = Paint.Cap.ROUND
                for (r in drops) {
                    val y = top + ((r[1] + t * r[2] * 1.4f) % 1f) * size * 0.8f
                    val x = cx - size * 0.4f + r[0] * size * 0.8f
                    c.drawLine(x, y, x - 2 * d, y + 9 * d, p)
                }
                if (kind == WxKind.STORM && (t % 2.5f) < 0.12f) { p.color = Color.argb((90 * fade).toInt(), 255, 250, 210); c.drawCircle(cx, top - size * 0.2f, size * 0.7f, p) }
            }
            WxKind.SNOW -> {
                p.color = Color.argb(a, 255, 255, 255)
                for (r in drops) {
                    val y = top + ((r[1] + t * r[2] * 0.35f) % 1f) * size * 0.8f
                    val x = cx - size * 0.4f + r[0] * size * 0.8f + sin(t * 2 + r[0] * 9) * 6 * d
                    c.drawCircle(x, y, 3.2f * d * r[2], p)
                }
            }
            WxKind.FOG -> {
                p.color = Color.argb((120 * fade).toInt(), 255, 248, 230); p.strokeWidth = 5 * d; p.strokeCap = Paint.Cap.ROUND
                for (i in 0 until 3) {
                    val off = sin(t * 1.3f + i) * 14 * d
                    c.drawLine(cx - size * 0.45f + off, top + i * 12 * d, cx + size * 0.35f + off, top + i * 12 * d, p)
                }
            }
            else -> {
                p.color = Color.argb(a, 255, 230, 140)
                for (i in 0 until 6) {
                    val ang = i * PI / 3 + t * 0.8
                    val r = size * (0.55f + 0.05f * sin(t * 4 + i))
                    c.drawCircle(cx + (r * kotlin.math.cos(ang)).toFloat(), top - size * 0.35f + (r * sin(ang)).toFloat(), 3 * d, p)
                }
            }
        }
    }
}
