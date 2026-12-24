package it.antonio.cruscotto

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.view.animation.OvershootInterpolator
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Clock faces drawn in code. Tap cycles; the list of names lives in FACES. */
class ClockView(ctx: Context, private val font: Typeface) : View(ctx) {

    companion object {
        val FACES = listOf(
            "Lavagna (Deer Patata)", "Anello dei secondi", "Analogico", "Forma Material",
            "A parole", "A palette (flip)", "LED a punti", "Orbite"
        )

        private val LED = mapOf(
            '0' to "01110100011001110101110011000101110", '1' to "00100011000010000100001000010001110",
            '2' to "01110100010000100010001000100011111", '3' to "11111000100010000010000011000101110",
            '4' to "00010001100101010010111110001000010", '5' to "11111100001111000001000011000101110",
            '6' to "00110010001000011110100011000101110", '7' to "11111000010001000100010000100001000",
            '8' to "01110100011000101110100011000101110", '9' to "01110100011000101111000010001001100"
        )

        private val UNITS = listOf(
            "zero", "uno", "due", "tre", "quattro", "cinque", "sei", "sette", "otto", "nove", "dieci",
            "undici", "dodici", "tredici", "quattordici", "quindici", "sedici", "diciassette", "diciotto", "diciannove"
        )

        fun words(n: Int): String {
            if (n < 20) return UNITS[n]
            var tens = listOf("", "", "venti", "trenta", "quaranta", "cinquanta")[n / 10]
            val u = n % 10
            if (u == 0) return tens
            if (u == 1 || u == 8) tens = tens.dropLast(1)
            return tens + if (u == 3) "tré" else UNITS[u]
        }
    }

    var palette: Palette = M3.palette("terracotta", "Terracotta", 0xFFE0794F.toInt(), 0)
        set(v) { field = v; invalidate() }

    var face = 0
        set(v) { field = ((v % FACES.size) + FACES.size) % FACES.size; invalidate() }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dateFmt = SimpleDateFormat("EEEE d MMMM", Locale.ITALIAN)
    private val overshoot = OvershootInterpolator(2.2f)
    private var lastMinute = -1
    private var prevTime = "0000"
    private var minuteChangedAt = 0L
    private val d = resources.displayMetrics.density

    private val ticker = object : Runnable {
        override fun run() {
            invalidate()
            val animating = System.currentTimeMillis() - minuteChangedAt < 700
            // battery: faces without seconds wake up once a minute; the others once a second
            val now = System.currentTimeMillis()
            val delay = when {
                animating -> 33L
                face == 0 || face == 4 -> 60_000L - now % 60_000L + 30
                else -> 1000L - now % 1000L
            }
            postDelayed(this, delay)
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); post(ticker) }
    override fun onDetachedFromWindow() { removeCallbacks(ticker); super.onDetachedFromWindow() }

    private fun two(n: Int) = if (n < 10) "0$n" else "$n"

    override fun onDraw(canvas: Canvas) {
        val cal = Calendar.getInstance()
        val minute = cal.get(Calendar.MINUTE)
        val hhmm = two(cal.get(Calendar.HOUR_OF_DAY)) + two(minute)
        if (minute != lastMinute) {
            if (lastMinute != -1) minuteChangedAt = System.currentTimeMillis()
            lastMinute = minute
        }
        if (System.currentTimeMillis() - minuteChangedAt > 700) prevTime = hhmm
        val date = dateFmt.format(cal.time).replaceFirstChar { it.uppercase() }
        when (face) {
            0 -> drawDigits(canvas, cal, date)
            1 -> drawRing(canvas, cal, date)
            2 -> drawAnalog(canvas, cal, date)
            3 -> drawShape(canvas, cal, date)
            4 -> drawWords(canvas, cal, date)
            5 -> drawFlip(canvas, hhmm, date)
            6 -> drawLed(canvas, cal, hhmm, date)
            else -> drawOrbits(canvas, cal, date)
        }
    }

    private fun text(canvas: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, tf: Typeface = font, align: Paint.Align = Paint.Align.CENTER) {
        p.reset(); p.isAntiAlias = true
        p.typeface = tf; p.textSize = size; p.color = color; p.textAlign = align
        canvas.drawText(s, x, y, p)
    }

    /** Date always on the bottom line; faces draw in the space above it. */
    @Suppress("UNUSED_PARAMETER")
    private fun dateLine(canvas: Canvas, date: String, y: Float) {
        p.reset(); p.textSize = 100f
        val size = min(14 * d, width * 0.86f / p.measureText(date) * 100f)
        text(canvas, date, width / 2f, height - 14 * d, size * 1.15f, Lav.SUB, Lav.hand(context))
    }

    /** Height available above the date line (the card is square now). */
    private val uh get() = height - 34 * d

    // 0 — stacked digits, Pixel style
    /** Lavagna: HH:MM in Deer Patata on one line, hours in the track colour, date written below. */
    private fun drawDigits(canvas: Canvas, cal: Calendar, date: String) {
        val w = width.toFloat(); val h = height.toFloat()
        val hh = two(cal.get(Calendar.HOUR_OF_DAY)); val mm = ":" + two(cal.get(Calendar.MINUTE))
        p.reset(); p.typeface = Lav.fill(context); p.textSize = 100f
        val size = min(h * 0.62f, w * 0.94f / p.measureText(hh + mm) * 100f)
        p.textSize = size
        val wh = p.measureText(hh); val total = wh + p.measureText(mm)
        val x0 = 6 * d
        val base = size * 0.86f + 4 * d
        Lav.patata(canvas, context, hh, x0, base, size, palette.track, Paint.Align.LEFT, p)
        Lav.patata(canvas, context, mm, x0 + wh, base, size, Lav.CREAM, Paint.Align.LEFT, p)
        // date: "giovedì 24 dicembre" with the day number in orange
        val parts = date.lowercase(Locale.ITALIAN).split(" ")
        val ds = 20 * d; var x = x0 + 4 * d; val y = base + 34 * d
        p.reset(); p.typeface = Lav.hand(context); p.textSize = ds; p.isAntiAlias = true
        for ((i, word) in parts.withIndex()) {
            p.color = if (i == 1) palette.orange else Lav.CREAM
            canvas.drawText(word, x, y, p); x += p.measureText("$word ")
        }
        @Suppress("UNUSED_VARIABLE") val unusedTotal = total
    }

    // 1 — seconds ring
    private fun drawRing(canvas: Canvas, cal: Calendar, date: String) {
        val w = width.toFloat(); val h = height.toFloat()
        val r = min(w, uh) * 0.38f
        val cx = w / 2; val cy = uh / 2 + 6 * d
        val sec = cal.get(Calendar.SECOND) + cal.get(Calendar.MILLISECOND) / 1000f
        p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.12f; p.strokeCap = Paint.Cap.ROUND
        p.color = withAlpha(palette.onC1, 30); canvas.drawCircle(cx, cy, r, p)
        p.color = palette.a1
        canvas.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), -90f, 360f * sec / 60f, false, p)
        text(canvas, two(cal.get(Calendar.HOUR_OF_DAY)) + ":" + two(cal.get(Calendar.MINUTE)), cx, cy + r * 0.2f, r * 0.55f, palette.onC1)
        dateLine(canvas, date, cy + r + 36 * d)
    }

    // 2 — soft analog
    private fun drawAnalog(canvas: Canvas, cal: Calendar, date: String) {
        val w = width.toFloat(); val h = height.toFloat()
        val r = min(w, uh) * 0.42f
        val cx = w / 2; val cy = uh / 2 + 6 * d
        p.reset(); p.isAntiAlias = true
        p.color = withAlpha(palette.a1, 40); canvas.drawCircle(cx, cy, r, p)
        for (i in 0 until 12) {
            val a = i * PI / 6
            p.color = if (i % 3 == 0) palette.a2 else withAlpha(palette.onC1, 150)
            canvas.drawCircle(cx + (r * 0.84f * sin(a)).toFloat(), cy - (r * 0.84f * cos(a)).toFloat(), if (i % 3 == 0) r * 0.06f else r * 0.03f, p)
        }
        val hh = cal.get(Calendar.HOUR) + cal.get(Calendar.MINUTE) / 60f
        val mm = cal.get(Calendar.MINUTE) + cal.get(Calendar.SECOND) / 60f
        val ss = cal.get(Calendar.SECOND) + cal.get(Calendar.MILLISECOND) / 1000f
        hand(canvas, cx, cy, hh * 30f, r * 0.5f, r * 0.12f, palette.a1)
        hand(canvas, cx, cy, mm * 6f, r * 0.74f, r * 0.08f, palette.a2)
        hand(canvas, cx, cy, ss * 6f, r * 0.8f, r * 0.025f, palette.a3)
        p.reset(); p.isAntiAlias = true; p.color = palette.onC1
        canvas.drawCircle(cx, cy, r * 0.07f, p)
        dateLine(canvas, date, cy + r + 36 * d)
    }

    private fun hand(canvas: Canvas, cx: Float, cy: Float, deg: Float, len: Float, width: Float, color: Int) {
        p.reset(); p.isAntiAlias = true; p.color = color; p.strokeWidth = width
        p.strokeCap = Paint.Cap.ROUND; p.style = Paint.Style.STROKE
        val a = Math.toRadians(deg.toDouble())
        canvas.drawLine(cx, cy, cx + (len * sin(a)).toFloat(), cy - (len * cos(a)).toFloat(), p)
    }

    // 3 — Material 3 Expressive "cookie" shape, slowly turning, time inside
    private fun drawShape(canvas: Canvas, cal: Calendar, date: String) {
        val w = width.toFloat(); val h = height.toFloat()
        val r = min(w, uh) * 0.4f
        val cx = w / 2; val cy = uh / 2 + 6 * d
        val sec = cal.get(Calendar.SECOND) + cal.get(Calendar.MILLISECOND) / 1000f
        val rot = sec / 60f * 2 * PI / 12
        val path = Path()
        for (i in 0..240) {
            val th = i / 240.0 * 2 * PI
            val rr = r * (1 + 0.075 * cos(12 * (th + rot)))
            val x = (cx + rr * cos(th)).toFloat(); val y = (cy + rr * sin(th)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        p.reset(); p.isAntiAlias = true; p.color = palette.a1
        canvas.drawPath(path, p)
        val size = r * 0.72f
        text(canvas, two(cal.get(Calendar.HOUR_OF_DAY)), cx, cy - size * 0.06f, size, palette.onA1)
        text(canvas, two(cal.get(Calendar.MINUTE)), cx, cy + size * 0.78f, size, withAlpha(palette.onA1, 200))
        dateLine(canvas, date, cy + r * 1.08f + 30 * d)
    }

    // 4 — the time written in Italian
    private fun drawWords(canvas: Canvas, cal: Calendar, date: String) {
        val w = width.toFloat(); val h = height.toFloat()
        val hr = cal.get(Calendar.HOUR_OF_DAY); val m = cal.get(Calendar.MINUTE)
        val h12 = hr % 12
        val (leadWord, hourWord) = when {
            hr == 0 -> "è" to "mezzanotte"
            hr == 12 -> "è" to "mezzogiorno"
            h12 == 1 -> "è" to "l'una"
            else -> "sono le" to words(h12)
        }
        val mins = when (m) { 0 -> "in punto"; 15 -> "e un quarto"; 30 -> "e mezza"; 45 -> "e tre quarti"; else -> "e " + words(m) }
        p.reset(); p.typeface = font
        fun fit(s: String, max: Float): Float { p.textSize = 100f; return min(max, (w * 0.86f) / p.measureText(s) * 100f) }
        val big = fit(hourWord, uh * 0.32f)
        val mid = fit(mins, uh * 0.17f)
        val lead = min(16 * d, uh * 0.1f)
        val total = lead + big * 0.95f + mid * 1.15f
        var y = (uh - total) / 2 + lead + 4 * d
        text(canvas, leadWord, w / 2, y, lead, withAlpha(palette.onC1, 200), Typeface.DEFAULT)
        y += big * 0.95f
        text(canvas, hourWord, w / 2, y, big, palette.a1)
        y += mid * 1.15f
        text(canvas, mins, w / 2, y, mid, palette.a2)
        dateLine(canvas, date, y + 34 * d)
    }

    // 5 — split-flap cards that flip when the minute changes
    private fun drawFlip(canvas: Canvas, now: String, date: String) {
        val w = width.toFloat(); val h = height.toFloat()
        val ch = min(uh * 0.42f, w * 0.5f); val cw = min(w * 0.8f, ch * 1.45f)
        val left = (w - cw) / 2
        val top1 = (uh - ch * 2 - 8 * d) / 2 + 4 * d
        val top2 = top1 + ch + 8 * d
        val f = ((System.currentTimeMillis() - minuteChangedAt) / 600f).coerceIn(0f, 1f)
        flipCard(canvas, RectF(left, top1, left + cw, top1 + ch), prevTime.substring(0, 2), now.substring(0, 2), f, palette.a1)
        flipCard(canvas, RectF(left, top2, left + cw, top2 + ch), prevTime.substring(2), now.substring(2), f, palette.a2)
        dateLine(canvas, date, top2 + ch + 32 * d)
    }

    private fun cardFace(canvas: Canvas, r: RectF, s: String, color: Int, clipTop: Boolean?) {
        canvas.save()
        if (clipTop == true) canvas.clipRect(r.left, r.top, r.right, r.centerY())
        if (clipTop == false) canvas.clipRect(r.left, r.centerY(), r.right, r.bottom)
        p.reset(); p.isAntiAlias = true; p.color = palette.panelHigh
        canvas.drawRoundRect(r, 18 * d, 18 * d, p)
        text(canvas, s, r.centerX(), r.centerY() + r.height() * 0.3f, r.height() * 0.86f, color)
        canvas.restore()
    }

    private fun flipCard(canvas: Canvas, r: RectF, old: String, new: String, f: Float, color: Int) {
        if (old == new || f >= 1f) {
            cardFace(canvas, r, new, color, null)
        } else {
            cardFace(canvas, r, new, color, true)    // new top already showing behind
            cardFace(canvas, r, old, color, false)   // old bottom until the flap lands
            canvas.save()
            if (f < 0.5f) { canvas.scale(1f, 1f - f * 2, r.centerX(), r.centerY()); cardFace(canvas, r, old, color, true) }
            else { canvas.scale(1f, (f - 0.5f) * 2, r.centerX(), r.centerY()); cardFace(canvas, r, new, color, false) }
            canvas.restore()
        }
        p.reset(); p.color = palette.c1; p.strokeWidth = 3 * d
        canvas.drawLine(r.left, r.centerY(), r.right, r.centerY(), p)
    }

    // 6 — dot-matrix LED digits, seconds as a running dot
    private fun drawLed(canvas: Canvas, cal: Calendar, now: String, date: String) {
        val w = width.toFloat(); val h = height.toFloat()
        val pitch = min(w * 0.8f / 11f, uh * 0.88f / 15f)
        val gw = pitch * 11; val gh = pitch * 15
        val left = (w - gw) / 2 + pitch / 2
        val top = (uh - gh) / 2 + pitch / 2 + 4 * d
        p.reset(); p.isAntiAlias = true
        for (row in 0 until 2) for (di in 0 until 2) {
            val pattern = LED[now[row * 2 + di]] ?: continue
            val col = if (row == 0) palette.a1 else palette.a2
            for (y in 0 until 7) for (x in 0 until 5) {
                val on = pattern[y * 5 + x] == '1'
                p.color = if (on) col else withAlpha(palette.onC1, 22)
                canvas.drawCircle(left + (di * 6 + x) * pitch, top + (row * 8 + y) * pitch, pitch * 0.38f, p)
            }
        }
        val sec = cal.get(Calendar.SECOND)
        p.color = palette.a3
        canvas.drawCircle(left + (sec / 59f) * 10 * pitch, top + 7 * pitch, pitch * 0.3f, p)
        dateLine(canvas, date, top + gh + 24 * d)
    }

    // 7 — hours and minutes as planets on two orbits, seconds as a moon
    private fun drawOrbits(canvas: Canvas, cal: Calendar, date: String) {
        val w = width.toFloat(); val h = height.toFloat()
        val r = min(w, uh) * 0.5f
        val cx = w / 2; val cy = uh / 2 + 6 * d
        val hh = cal.get(Calendar.HOUR) + cal.get(Calendar.MINUTE) / 60f
        val mm = cal.get(Calendar.MINUTE) + cal.get(Calendar.SECOND) / 60f
        val ss = cal.get(Calendar.SECOND) + cal.get(Calendar.MILLISECOND) / 1000f
        p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d
        p.color = withAlpha(palette.onC1, 50)
        canvas.drawCircle(cx, cy, r * 0.48f, p); canvas.drawCircle(cx, cy, r * 0.88f, p)
        p.style = Paint.Style.FILL
        p.color = palette.a3; canvas.drawCircle(cx, cy, r * 0.13f, p)
        val ha = hh / 12f * 2 * PI - PI / 2; val ma = mm / 60f * 2 * PI - PI / 2
        val hx = (cx + r * 0.48f * cos(ha)).toFloat(); val hy = (cy + r * 0.48f * sin(ha)).toFloat()
        val mx = (cx + r * 0.88f * cos(ma)).toFloat(); val my = (cy + r * 0.88f * sin(ma)).toFloat()
        p.color = palette.a1; canvas.drawCircle(hx, hy, r * 0.12f, p)
        p.color = palette.a2; canvas.drawCircle(mx, my, r * 0.085f, p)
        val sa = ss / 60f * 2 * PI * 4
        p.color = palette.onC1
        canvas.drawCircle((mx + r * 0.17f * cos(sa)).toFloat(), (my + r * 0.17f * sin(sa)).toFloat(), r * 0.025f, p)
        dateLine(canvas, two(cal.get(Calendar.HOUR_OF_DAY)) + ":" + two(cal.get(Calendar.MINUTE)) + " · " + date, 0f)
    }
}
