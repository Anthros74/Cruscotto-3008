package it.antonio.cruscotto

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.BatteryManager
import android.view.View
import kotlin.math.min

/**
 * Lavagna style from Studio Deer: a full-screen electronic blackboard, no frames.
 * Dotted background, glowing chunky tracks, Deer Patata digits (fill + ink contour), Patrick Hand text,
 * drawings with a thick dark outline and a hard shadow toward bottom-right.
 */
object Lav {
    const val INK = 0xFF050B2C.toInt()
    const val CREAM = 0xFFFFF8E6.toInt()
    const val SUB = 0xFFC3D0FF.toInt()

    private var fill: Typeface? = null
    private var line: Typeface? = null
    private var hand: Typeface? = null

    fun fill(ctx: Context) = fill ?: load(ctx, "fonts/deer_patata_pieno.ttf").also { fill = it }
    fun line(ctx: Context) = line ?: load(ctx, "fonts/deer_patata_contorno.ttf").also { line = it }
    fun hand(ctx: Context) = hand ?: load(ctx, "fonts/patrick_hand.ttf").also { hand = it }

    private fun load(ctx: Context, path: String): Typeface =
        try { Typeface.createFromAsset(ctx.assets, path) } catch (e: Exception) { Typeface.DEFAULT_BOLD }

    private val bitmaps = HashMap<Int, Bitmap>()
    fun bitmap(ctx: Context, res: Int): Bitmap? = bitmaps[res] ?: try {
        BitmapFactory.decodeResource(ctx.resources, res)?.also { bitmaps[res] = it }
    } catch (e: Exception) { null }

    /** Deer Patata: coloured body, ink contour on top, same size and position. */
    fun patata(c: Canvas, ctx: Context, s: String, x: Float, y: Float, size: Float, color: Int, align: Paint.Align, p: Paint) {
        p.reset(); p.isAntiAlias = true; p.textSize = size; p.textAlign = align
        p.typeface = fill(ctx); p.color = color; c.drawText(s, x, y, p)
        p.typeface = line(ctx); p.color = INK; c.drawText(s, x, y, p)
    }

    fun text(c: Canvas, ctx: Context, s: String, x: Float, y: Float, size: Float, color: Int, align: Paint.Align, p: Paint) {
        p.reset(); p.isAntiAlias = true; p.textSize = size; p.textAlign = align
        p.typeface = hand(ctx); p.color = color; c.drawText(s, x, y, p)
    }

    /** Chunky glowing track: ink underneath, colour on top with a soft halo. */
    fun track(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, color: Int, w: Float, p: Paint, glow: Boolean = true) {
        p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
        p.color = INK; p.strokeWidth = w + w * 0.7f; c.drawLine(x1, y1, x2, y2, p)
        p.color = color; p.strokeWidth = w
        if (glow) p.setShadowLayer(w * 0.9f, 0f, 0f, withAlpha(color, 150))
        c.drawLine(x1, y1, x2, y2, p)
        p.clearShadowLayer()
    }

    fun pad(c: Canvas, x: Float, y: Float, color: Int, r: Float, p: Paint) {
        p.reset(); p.isAntiAlias = true
        p.color = INK; c.drawCircle(x, y, r, p)
        p.color = color; c.drawCircle(x, y, r * 0.68f, p)
        p.color = INK; c.drawCircle(x, y, r * 0.27f, p)
    }

    /** Speech bubble with the hard shadow, tail on the right. Returns its width. */
    fun bubble(c: Canvas, ctx: Context, lines: List<Pair<String, Float>>, x: Float, y: Float, d: Float, p: Paint): Float {
        p.reset(); p.typeface = hand(ctx)
        var w = 0f; var h = 10 * d
        for ((s, size) in lines) { p.textSize = size; w = maxOf(w, p.measureText(s)); h += size * 1.12f }
        w += 24 * d
        val r = RectF(x, y, x + w, y + h)
        p.isAntiAlias = true; p.style = Paint.Style.FILL
        p.color = INK; c.drawRoundRect(RectF(r.left + 3 * d, r.top + 3 * d, r.right + 3 * d, r.bottom + 3 * d), 16 * d, 16 * d, p)
        p.color = CREAM; c.drawRoundRect(r, 16 * d, 16 * d, p)
        val path = android.graphics.Path(); path.moveTo(r.right - 1, r.centerY() - 7 * d); path.lineTo(r.right + 10 * d, r.centerY()); path.lineTo(r.right - 1, r.centerY() + 7 * d); path.close()
        c.drawPath(path, p)
        var ty = y + 5 * d
        for ((s, size) in lines) { ty += size; text(c, ctx, s, x + 12 * d, ty - size * 0.12f, size, INK, Paint.Align.LEFT, p); ty += size * 0.12f }
        return w
    }
}

/** Tile, button or cover frame: fill, thick ink outline, hard ink shadow toward bottom-right. */
fun Context.chunky(color: Int, radius: Float, shadow: Float = 4f, stroke: Float = 2.5f): Drawable {
    val r = dp(radius).toFloat(); val sh = dp(shadow)
    val back = GradientDrawable().apply { setColor(Lav.INK); cornerRadius = r }
    val front = GradientDrawable().apply { setColor(color); cornerRadius = r; setStroke(dp(stroke), Lav.INK) }
    return LayerDrawable(arrayOf(back, front)).apply {
        setLayerInset(0, sh, sh, 0, 0)
        setLayerInset(1, 0, 0, sh, sh)
    }
}

/** The board itself, drawn once per size and palette (no animation: saves battery). */
class BoardView(ctx: Context) : View(ctx) {
    var palette: Palette? = null
        set(v) { if (v != field) { field = v; cache = null; invalidate() } }
    var dividers: FloatArray = floatArrayOf()
        set(v) { field = v; cache = null; invalidate() }
    private var cache: Bitmap? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { cache = null }

    override fun onDraw(canvas: Canvas) {
        val pl = palette ?: return
        if (width == 0 || height == 0) return
        val bmp = cache ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { b ->
            val c = Canvas(b)
            val w = width.toFloat(); val h = height.toFloat()
            p.shader = LinearGradient(0f, 0f, w * 0.35f, h, intArrayOf(pl.board1, pl.board2, pl.board3), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, p); p.shader = null
            p.color = withAlpha(Lav.SUB, 34)
            val step = 14 * d
            var y = step / 2
            while (y < h) { var x = step / 2; while (x < w) { c.drawCircle(x, y, 1.1f * d, p); x += step }; y += step }
            p.color = withAlpha(Lav.SUB, 30); p.strokeWidth = 2 * d
            for (x in dividers) c.drawLine(x, 16 * d, x, h - 16 * d, p)
            cache = b
        }
        canvas.drawBitmap(bmp, 0f, 0f, null)
    }
}

/** NiNo shows the phone battery: cobalt and smiling above 50%, gold and serious 21–50, copper and asleep up to 20. */
class BatteryView(ctx: Context) : View(ctx) {
    private var level = -1
    private var charging = false
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density
    private val receiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { if (i != null) read(i) }
    }

    private fun read(i: Intent) {
        val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val s = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val nl = if (l >= 0 && s > 0) l * 100 / s else -1
        val nc = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        if (nl != level || nc != charging) { level = nl; charging = nc; invalidate() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        try { context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { read(it) } } catch (e: Exception) { }
    }

    override fun onDetachedFromWindow() {
        try { context.unregisterReceiver(receiver) } catch (e: Exception) { }
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        if (level < 0) return
        val res = when { level > 50 -> R.drawable.nino_cobalto; level > 20 -> R.drawable.nino_oro; else -> R.drawable.nino_rame }
        val lines = mutableListOf("telefono $level%" to 15 * d)
        lines.add((if (charging) "in carica ⚡" else when { level > 50 -> "tutto bene"; level > 20 -> "a metà"; else -> "da caricare" }) to 13 * d)
        val bw = Lav.bubble(canvas, context, lines, 2 * d, (height - 48 * d) / 2, d, p)
        Lav.bitmap(context, res)?.let {
            val h = min(height.toFloat(), 64 * d); val w = h * it.width / it.height
            val left = bw + 18 * d
            canvas.drawBitmap(it, null, RectF(left, (height - h) / 2, left + w, (height + h) / 2), null)
        }
    }
}

/** Music progress as a glowing track with a pad at the playing point. Static: redrawn every few seconds. */
class TrackProgress(ctx: Context) : View(ctx) {
    var progress = 0f
        set(v) { val n = v.coerceIn(0f, 1f); if (kotlin.math.abs(n - field) > 0.002f) { field = n; invalidate() } }
    var color = Lav.CREAM
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        val cy = height / 2f; val r = 9 * d
        val x0 = r; val x1 = width - r
        val px = x0 + (x1 - x0) * progress
        p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = 5 * d; p.color = withAlpha(Lav.SUB, 70)
        canvas.drawLine(px, cy, x1, cy, p)
        Lav.track(canvas, x0, cy, px, cy, color, 5 * d, p)
        Lav.pad(canvas, px, cy, color, r, p)
    }
}
