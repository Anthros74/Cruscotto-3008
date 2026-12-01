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
    var palette: Palette = Themes.all[0]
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
