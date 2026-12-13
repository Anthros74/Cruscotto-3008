package it.antonio.cruscotto

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import android.widget.ImageView
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Always square, as large as the space allows: album art is shown whole, never cropped. */
class SquareImageView(ctx: Context) : ImageView(ctx) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val s = if (h == 0) w else min(w, h)
        setMeasuredDimension(s, s)
    }
}

/** Full-screen backdrop behind the glass modules: deep theme gradient with slow, soft colour glows. */
class BackdropView(ctx: Context) : View(ctx) {
    var palette: Palette = M3.palette("terracotta", "Terracotta", 0xFFE0794F.toInt(), 0)
        set(v) { field = v; base = null; invalidate() }
    var animated = true
        set(v) { field = v; invalidate() }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var base: Shader? = null
    private val start = System.currentTimeMillis()

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { base = null }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (base == null) base = LinearGradient(0f, 0f, w, h, blend(palette.bg, palette.a1, 0.10f), blend(palette.bg, palette.a2, 0.06f), Shader.TileMode.CLAMP)
        p.shader = base; p.alpha = 255
        canvas.drawRect(0f, 0f, w, h, p)
        val t = if (animated) (System.currentTimeMillis() - start) / 1000f else 0f
        val blobs = listOf(
            Triple(palette.a1, 0.18f + 0.06f * sin(t * 0.07f), 0.30f + 0.08f * cos(t * 0.05f)),
            Triple(palette.a2, 0.62f + 0.07f * cos(t * 0.06f), 0.75f + 0.06f * sin(t * 0.08f)),
            Triple(palette.a3, 0.88f + 0.05f * sin(t * 0.05f), 0.20f + 0.07f * cos(t * 0.07f))
        )
        val r = max(w, h) * 0.42f
        for ((col, fx, fy) in blobs) {
            p.shader = RadialGradient(fx * w, fy * h, r, withAlpha(col, 70), withAlpha(col, 0), Shader.TileMode.CLAMP)
            canvas.drawCircle(fx * w, fy * h, r, p)
        }
        p.shader = null
        if (animated) postInvalidateDelayed(66)
    }
}

/** Material 3 Expressive wavy progress: the played part is a moving wave, the rest a flat track. */
class WavyProgress(ctx: Context) : View(ctx) {
    var progress = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var playing = false
        set(v) { field = v; invalidate() }
    var active = 0
    var track = 0

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val path = android.graphics.Path()
    private val start = System.currentTimeMillis()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val cy = height / 2f
        val sw = 4 * d
        p.strokeWidth = sw
        val end = sw / 2 + (w - sw) * progress
        val amp = if (playing) 3 * d else 0f
        val wl = 26 * d
        val phase = (System.currentTimeMillis() - start) / 1000f * 2f * Math.PI.toFloat()
        path.reset()
        var x = sw / 2
        path.moveTo(x, cy)
        while (x < end) {
            x = min(end, x + 2 * d)
            path.lineTo(x, cy + amp * sin(x / wl * 2 * Math.PI.toFloat() - phase))
        }
        p.color = active
        if (end > sw) canvas.drawPath(path, p)
        p.color = track
        if (end + 8 * d < w - sw / 2) canvas.drawLine(end + 8 * d, cy, w - sw / 2, cy, p)
        p.style = Paint.Style.FILL; p.color = active
        canvas.drawCircle(w - sw / 2, cy, sw / 2, p)
        p.style = Paint.Style.STROKE
        if (playing) postInvalidateDelayed(33)
    }
}

/** A grid of square cells: the side comes from the available height, the width follows. */
class TileGrid(ctx: Context, private val cols: Int, private val rows: Int, private val gap: Int) : android.view.ViewGroup(ctx) {
    private fun side(h: Int) = ((h - gap * (rows - 1)) / rows).coerceAtLeast(1)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val s = side(h)
        val spec = MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(spec, spec)
        setMeasuredDimension(s * cols + gap * (cols - 1), h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val s = side(b - t)
        for (i in 0 until childCount) {
            val x = (i % cols) * (s + gap); val y = (i / cols) * (s + gap)
            getChildAt(i).layout(x, y, x + s, y + s)
        }
    }
}
