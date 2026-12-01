package it.antonio.cruscotto

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.AdaptiveIconDrawable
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

/** App icons: themed monochrome, originals, or from an installed icon pack (ADW/Nova appfilter format). */
class IconProvider(private val ctx: Context) {
    private val pm = ctx.packageManager
    private var packPkg: String? = null
    private var packRes: Resources? = null
    private var packMap: Map<String, String> = emptyMap()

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

    fun label(pkg: String): String = try {
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { pkg }

    fun icon(pkg: String, mode: String, pal: Palette): Drawable? {
        val original = try { pm.getApplicationIcon(pkg) } catch (e: Exception) { return null }
        if (mode.startsWith("pack:")) {
            fromPack(pkg, mode.removePrefix("pack:"))?.let { return it }
        }
        if (mode == "mono" && Build.VERSION.SDK_INT >= 33 && original is AdaptiveIconDrawable) {
            val mono = original.monochrome
            if (mono != null) return mono.mutate().apply { setTint(pal.a2) }
        }
        return original
    }

    private fun loadPack(pack: String) {
        if (packPkg == pack) return
        packPkg = pack
        val map = HashMap<String, String>()
        try {
            val res = pm.getResourcesForApplication(pack)
            packRes = res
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
        } catch (e: Exception) {
            packRes = null
        }
        packMap = map
    }

    @SuppressLint("DiscouragedApi", "UseCompatLoadingForDrawables")
    private fun fromPack(pkg: String, pack: String): Drawable? {
        loadPack(pack)
        val res = packRes ?: return null
        val launch: ComponentName? = pm.getLaunchIntentForPackage(pkg)?.component
        val name = launch?.let { packMap["ComponentInfo{${it.packageName}/${it.className}}"] }
            ?: packMap.entries.firstOrNull { it.key.startsWith("ComponentInfo{$pkg/") }?.value
            ?: return null
        val id = res.getIdentifier(name, "drawable", pack)
        if (id == 0) return null
        return try { res.getDrawable(id, null) } catch (e: Exception) { null }
    }
}

/** Needed only so Android lets us read what Spotify (or any player) is playing. */
class MediaListener : NotificationListenerService()

/** Opens the dashboard when the phone connects to the chosen car Bluetooth, closes it on disconnect. */
class BtReceiver : BroadcastReceiver() {
    @SuppressLint("MissingPermission")
    override fun onReceive(ctx: Context, intent: Intent) {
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
                if (Settings.canDrawOverlays(ctx)) {
                    ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                if (prefs.getBoolean("closeOnDisconnect", true)) MainActivity.current?.finish()
            }
        }
    }
}
