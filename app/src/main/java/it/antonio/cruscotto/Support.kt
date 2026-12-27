package it.antonio.cruscotto

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import kotlin.math.min

/** Simple vector glyphs drawn in code: player controls, plus, settings. */
class Glyph(private val kind: Int, color: Int) : Drawable() {
    companion object { const val PREV = 0; const val PLAY = 1; const val PAUSE = 2; const val NEXT = 3; const val PLUS = 4; const val SETTINGS = 5 }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    override fun getIntrinsicWidth() = 96
    override fun getIntrinsicHeight() = 96

    override fun draw(canvas: Canvas) {
        val b = bounds
        val s = min(b.width(), b.height()) * 0.5f
        val cx = b.exactCenterX(); val cy = b.exactCenterY()
        val u = s * 0.55f
        p.style = Paint.Style.FILL
        when (kind) {
            PLAY -> canvas.drawPath(Path().apply { moveTo(cx - u * 0.6f, cy - u); lineTo(cx + u, cy); lineTo(cx - u * 0.6f, cy + u); close() }, p)
            PAUSE -> { canvas.drawRect(cx - u * 0.8f, cy - u, cx - u * 0.2f, cy + u, p); canvas.drawRect(cx + u * 0.2f, cy - u, cx + u * 0.8f, cy + u, p) }
            PREV -> { canvas.drawRect(cx - u, cy - u, cx - u * 0.7f, cy + u, p); canvas.drawPath(Path().apply { moveTo(cx + u, cy - u); lineTo(cx - u * 0.6f, cy); lineTo(cx + u, cy + u); close() }, p) }
            NEXT -> { canvas.drawRect(cx + u * 0.7f, cy - u, cx + u, cy + u, p); canvas.drawPath(Path().apply { moveTo(cx - u, cy - u); lineTo(cx + u * 0.6f, cy); lineTo(cx - u, cy + u); close() }, p) }
            PLUS -> { p.style = Paint.Style.STROKE; p.strokeWidth = u * 0.3f; p.strokeCap = Paint.Cap.ROUND
                canvas.drawLine(cx - u, cy, cx + u, cy, p); canvas.drawLine(cx, cy - u, cx, cy + u, p) }
            SETTINGS -> { p.style = Paint.Style.STROKE; p.strokeWidth = u * 0.22f; p.strokeCap = Paint.Cap.ROUND
                canvas.drawLine(cx - u, cy - u * 0.5f, cx + u, cy - u * 0.5f, p); canvas.drawLine(cx - u, cy + u * 0.5f, cx + u, cy + u * 0.5f, p)
                p.style = Paint.Style.FILL
                canvas.drawCircle(cx + u * 0.35f, cy - u * 0.5f, u * 0.28f, p); canvas.drawCircle(cx - u * 0.35f, cy + u * 0.5f, u * 0.28f, p) }
        }
    }

    override fun setAlpha(alpha: Int) { p.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { p.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** How app icons are drawn; read from preferences. */
data class IconStyle(val source: String, val shape: String, val size: Int, val labels: Boolean) {
    companion object {
        val SHAPES = listOf("none" to "Nessuna", "circle" to "Cerchio", "squircle" to "Squircle", "rounded" to "Quadrato arrotondato")
        val SIZES = listOf("Piccola", "Media", "Grande")
        fun from(p: SharedPreferences) = IconStyle(
            p.getString("iconSrc", "mono") ?: "mono",
            p.getString("iconShape", "squircle") ?: "squircle",
            p.getInt("iconSize", 1),
            p.getBoolean("labels", true)
        )
    }
}

/** App icons: themed monochrome, originals, or from an installed icon pack (ADW/Nova appfilter format). */
class IconProvider(private val ctx: Context) {
    private val pm = ctx.packageManager
    private val packs = HashMap<String, Pair<Resources?, Map<String, String>>>()

    private val packActions = listOf(
        "org.adw.launcher.THEMES", "com.novalauncher.THEME", "com.teslacoilsw.launcher.THEME",
        "com.gau.go.launcherex.theme", "com.anddoes.launcher.THEME", "com.dlto.atom.launcher.THEME"
    )

    fun iconPacks(): List<Pair<String, String>> {
        val found = LinkedHashMap<String, String>()
        for (a in packActions) {
            for (ri in pm.queryIntentActivities(Intent(a), 0)) {
                val pkg = ri.activityInfo.packageName
                if (!found.containsKey(pkg)) found[pkg] = ri.loadLabel(pm).toString()
            }
        }
        return found.map { it.key to it.value }.sortedBy { it.second.lowercase() }
    }

    fun sourceLabel(src: String): String = when {
        src == "mono" -> "Monocromatiche, colori del tema"
        src == "orig" -> "Originali"
        src.startsWith("pack:") -> label(src.removePrefix("pack:"))
        else -> src
    }

    fun label(pkg: String): String = try {
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { pkg }

    /** Renders the finished tile icon (shape + glyph) as a bitmap, so it never gets cropped by the layout. */
    fun render(pkg: String, source: String, style: IconStyle, shapeColor: Int, glyphColor: Int, px: Int): Drawable? {
        val original = try { pm.getApplicationIcon(pkg) } catch (e: Exception) { return null }
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val s = px.toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        var glyph: Drawable? = null
        var mono = false
        if (source.startsWith("pack:")) glyph = fromPack(pkg, source.removePrefix("pack:"))
        if (glyph == null && source == "mono" && Build.VERSION.SDK_INT >= 33 && original is AdaptiveIconDrawable) {
            original.monochrome?.let { glyph = it.mutate().apply { setTint(glyphColor) }; mono = true }
        }
        val isPack = glyph != null && !mono
        val icon = glyph ?: original

        // background shape (packs and full-bleed originals draw their own)
        if (style.shape != "none" && (mono || source == "mono")) {
            paint.color = shapeColor
            drawShape(c, style.shape, RectF(0f, 0f, s, s), paint)
        }
        if (mono) {
            // the monochrome layer is a 108dp canvas with the glyph in the middle: zoom it to fill the shape
            val inset = -s * 0.14f
            icon.setBounds(inset.toInt(), inset.toInt(), (s - inset).toInt(), (s - inset).toInt())
        } else if (!isPack && source == "mono") {
            val pad = (s * 0.14f).toInt()
            icon.setBounds(pad, pad, px - pad, px - pad)
        } else {
            icon.setBounds(0, 0, px, px)
        }
        icon.draw(c)
        return BitmapDrawable(ctx.resources, bmp)
    }

    private fun drawShape(c: Canvas, shape: String, r: RectF, p: Paint) {
        when (shape) {
            "circle" -> c.drawOval(r, p)
            "rounded" -> c.drawRoundRect(r, r.width() * 0.22f, r.width() * 0.22f, p)
            else -> { // squircle
                val w = r.width(); val path = Path()
                path.moveTo(w / 2, 0f)
                path.cubicTo(w * 0.95f, 0f, w, w * 0.05f, w, w / 2)
                path.cubicTo(w, w * 0.95f, w * 0.95f, w, w / 2, w)
                path.cubicTo(w * 0.05f, w, 0f, w * 0.95f, 0f, w / 2)
                path.cubicTo(0f, w * 0.05f, w * 0.05f, 0f, w / 2, 0f)
                path.close(); c.drawPath(path, p)
            }
        }
    }

    private fun loadPack(pack: String): Pair<Resources?, Map<String, String>> {
        packs[pack]?.let { return it }
        val map = HashMap<String, String>()
        var res: Resources? = null
        try {
            res = pm.getResourcesForApplication(pack)
            @SuppressLint("DiscouragedApi")
            val id = res.getIdentifier("appfilter", "xml", pack)
            val parser: XmlPullParser = if (id != 0) res.getXml(id) else {
                XmlPullParserFactory.newInstance().newPullParser().apply { setInput(res.assets.open("appfilter.xml"), "UTF-8") }
            }
            var ev = parser.eventType
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG && parser.name == "item") {
                    val comp = parser.getAttributeValue(null, "component")
                    val dr = parser.getAttributeValue(null, "drawable")
                    if (comp != null && dr != null) map[comp] = dr
                }
                ev = parser.next()
            }
        } catch (e: Exception) { }
        val r = res to map
        packs[pack] = r
        return r
    }

    fun packHas(pkg: String, pack: String): Boolean = fromPack(pkg, pack) != null

    @SuppressLint("DiscouragedApi", "UseCompatLoadingForDrawables")
    private fun fromPack(pkg: String, pack: String): Drawable? {
        val (res, map) = loadPack(pack)
        if (res == null) return null
        val launch: ComponentName? = pm.getLaunchIntentForPackage(pkg)?.component
        val name = launch?.let { map["ComponentInfo{${it.packageName}/${it.className}}"] }
            ?: map.entries.firstOrNull { it.key.startsWith("ComponentInfo{$pkg/") }?.value
            ?: return null
        val id = res.getIdentifier(name, "drawable", pack)
        if (id == 0) return null
        return try { res.getDrawable(id, null) } catch (e: Exception) { null }
    }
}

/** Lets us read what Spotify plays and the live trip from Waze or Google Maps. */
class MediaListener : NotificationListenerService() {
    companion object {
        @Volatile var connected = false
        @Volatile var navSeen = 0
        @Volatile var lastNavPkg = ""
        /** Android sometimes forgets to reconnect the listener after an app update: ask again. */
        fun rebind(ctx: Context) {
            try { requestRebind(ComponentName(ctx, MediaListener::class.java)) } catch (e: Exception) { }
        }
    }
    override fun onListenerConnected() {
        connected = true
        try { activeNotifications?.forEach { if (it.packageName in Nav.NAV_APPS) { navSeen++; lastNavPkg = it.packageName }; Nav.onPosted(this, it) } } catch (e: Exception) { }
    }
    override fun onListenerDisconnected() { connected = false; rebind(this) }
    override fun onNotificationPosted(sbn: android.service.notification.StatusBarNotification?) {
        try {
            if (sbn != null) {
                if (sbn.packageName in Nav.NAV_APPS) { navSeen++; lastNavPkg = sbn.packageName }
                Nav.onPosted(this, sbn)
            }
        } catch (e: Exception) { Diagnostics.note(this, "lettura navigatore", e) }
    }
    override fun onNotificationRemoved(sbn: android.service.notification.StatusBarNotification?) {
        try { if (sbn != null) Nav.onRemoved(sbn) } catch (e: Exception) { }
    }
}

/** Opens the dashboard when the phone connects to the chosen car Bluetooth, closes it on disconnect. */
class BtReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        // never let the car connection take the app down: record what happened and move on
        try { handle(ctx, intent) } catch (e: Throwable) { Diagnostics.note(ctx, "Bluetooth ${intent.action?.substringAfterLast('.')}", e) }
    }

    @SuppressLint("MissingPermission")
    private fun handle(ctx: Context, intent: Intent) {
        val prefs = ctx.getSharedPreferences("cruscotto", Context.MODE_PRIVATE)
        val target = prefs.getString("car", "") ?: ""
        if (target.isEmpty()) return
        val dev: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
        val address = try { dev?.address } catch (e: SecurityException) { null }
        if (address != target) return
        when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                // no longer opens straight away: waits for the phone to be turned to landscape
                CarWatchService.start(ctx)
            }
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                CarWatchService.stop(ctx)
                val act = MainActivity.current
                if (prefs.getBoolean("closeOnDisconnect", true) && act != null && !act.isFinishing && !act.isDestroyed) act.runOnUiThread { act.finish() }
            }
        }
    }
}
