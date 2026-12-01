package it.antonio.cruscotto

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.view.animation.OvershootInterpolator
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Three faces: 0 stacked Pixel-style digits, 1 seconds ring, 2 soft analog. Tap cycles. */
class ClockView(ctx: Context, private val font: Typeface) : View(ctx) {

    var palette: Palette = Themes.all[0]
        set(v) { field = v; invalidate() }

    var face = 0
        set(v) { field = v % 3; invalidate() }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dateFmt = SimpleDateFormat("EEEE d MMMM", Locale.ITALIAN)
    private val overshoot = OvershootInterpolator(2.2f)
    private var lastMinute = -1
    private var minuteChangedAt = 0L
    private val d = resources.displayMetrics.density

    private val ticker = object : Runnable {
        override fun run() {
            invalidate()
            val animating = System.currentTimeMillis() - minuteChangedAt < 600
            postDelayed(this, if (face == 0 && !animating) 1000L - System.currentTimeMillis() % 1000 else 33L)
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); post(ticker) }
    override fun onDetachedFromWindow() { removeCallbacks(ticker); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        val cal = Calendar.getInstance()
        val minute = cal.get(Calendar.MINUTE)
        if (minute != lastMinute) {
            if (lastMinute != -1) minuteChangedAt = System.currentTimeMillis()
            lastMinute = minute
        }
        val date = dateFmt.format(cal.time).replaceFirstChar { it.uppercase() }
        when (face) {
            0 -> drawDigits(canvas, cal, date)
            1 -> drawRing(canvas, cal, date)
            else -> drawAnalog(canvas, cal, date)
        }
    }

    private fun text(canvas: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, tf: Typeface = font) {
        p.reset(); p.isAntiAlias = true
        p.typeface = tf; p.textSize = size; p.color = color; p.textAlign = Paint.Align.CENTER
        canvas.drawText(s, x, y, p)
    }

    private fun two(n: Int) = if (n < 10) "0$n" else "$n"

    private fun drawDigits(canvas: Canvas, cal: Calendar, date: String) {
        val w = width.toFloat(); val h = height.toFloat()
        val size = min(w * 0.52f, h * 0.34f)
        val cx = w / 2
        val top = (h - size * 1.7f - 40 * d) / 2
        text(canvas, two(cal.get(Calendar.HOUR_OF_DAY)), cx, top + size * 0.78f, size, palette.a1)
        val since = System.currentTimeMillis() - minuteChangedAt
        val k = if (since < 500) 0.8f + 0.2f * overshoot.getInterpolation(since / 500f) else 1f
        canvas.save()
        val my = top + size * 1.6f
        canvas.scale(k, k, cx, my - size * 0.35f)
        text(canvas, two(cal.get(Calendar.MINUTE)), cx, my, size, palette.a2)
        canvas.restore()
        text(canvas, date, cx, my + 34 * d, 15 * d, palette.mute, Typeface.DEFAULT)
    }

    private fun drawRing(canvas: Canvas, cal: Calendar, date: String) {
        val w = width.toFloat(); val h = height.toFloat()
        val r = min(w, h) * 0.36f
        val cx = w / 2; val cy = h / 2 - 14 * d
        val sec = cal.get(Calendar.SECOND) + cal.get(Calendar.MILLISECOND) / 1000f
        p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.12f
        p.strokeCap = Paint.Cap.ROUND
        p.color = withAlpha(palette.ink, 22)
        canvas.drawCircle(cx, cy, r, p)
        p.color = palette.a1
        canvas.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), -90f, 360f * sec / 60f, false, p)
        text(canvas, two(cal.get(Calendar.HOUR_OF_DAY)) + ":" + two(cal.get(Calendar.MINUTE)), cx, cy + r * 0.2f, r * 0.55f, palette.ink)
        text(canvas, date, cx, cy + r + 36 * d, 15 * d, palette.mute, Typeface.DEFAULT)
    }

    private fun drawAnalog(canvas: Canvas, cal: Calendar, date: String) {
        val w = width.toFloat(); val h = height.toFloat()
        val r = min(w, h) * 0.38f
        val cx = w / 2; val cy = h / 2 - 14 * d
        p.reset(); p.isAntiAlias = true
        p.color = withAlpha(palette.a1, 38)
        canvas.drawCircle(cx, cy, r, p)
        for (i in 0 until 12) {
            val a = i * Math.PI / 6
            p.color = if (i % 3 == 0) palette.a2 else palette.mute
            canvas.drawCircle(cx + (r * 0.84f * sin(a)).toFloat(), cy - (r * 0.84f * cos(a)).toFloat(), if (i % 3 == 0) r * 0.06f else r * 0.03f, p)
        }
        val hh = cal.get(Calendar.HOUR) + cal.get(Calendar.MINUTE) / 60f
        val mm = cal.get(Calendar.MINUTE) + cal.get(Calendar.SECOND) / 60f
        val ss = cal.get(Calendar.SECOND) + cal.get(Calendar.MILLISECOND) / 1000f
        hand(canvas, cx, cy, hh * 30f, r * 0.5f, r * 0.12f, palette.a1)
        hand(canvas, cx, cy, mm * 6f, r * 0.74f, r * 0.08f, palette.a2)
        hand(canvas, cx, cy, ss * 6f, r * 0.8f, r * 0.025f, palette.a3)
        p.reset(); p.isAntiAlias = true; p.color = palette.ink
        canvas.drawCircle(cx, cy, r * 0.07f, p)
        text(canvas, date, cx, cy + r + 36 * d, 15 * d, palette.mute, Typeface.DEFAULT)
    }

    private fun hand(canvas: Canvas, cx: Float, cy: Float, deg: Float, len: Float, width: Float, color: Int) {
        p.reset(); p.isAntiAlias = true; p.color = color; p.strokeWidth = width
        p.strokeCap = Paint.Cap.ROUND; p.style = Paint.Style.STROKE
        val a = Math.toRadians(deg.toDouble())
        canvas.drawLine(cx, cy, cx + (len * sin(a)).toFloat(), cy - (len * cos(a)).toFloat(), p)
    }
}
