package it.antonio.cruscotto

import android.app.Notification
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification

/**
 * Trip read from the navigation notification of Waze or Google Maps:
 * arrival time, distance and minutes left, destination if shown.
 * progress goes from 0 (start, A) to 1 (arrival, B), measured against the first values seen.
 */
data class Trip(
    val app: String,
    val destination: String?,
    val eta: String?,
    val km: Double?,
    val minutes: Int?,
    val progress: Float,
    val raw: String
)

object Nav {
    val NAV_APPS = mapOf("com.waze" to "Waze", "com.google.android.apps.maps" to "Maps")

    @Volatile var trip: Trip? = null
        private set
    private var startKm: Double? = null
    private var startMin: Int? = null
    private var lastRaw = ""
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<(Trip?) -> Unit>()

    fun listen(l: (Trip?) -> Unit) { listeners.add(l); l(trip) }
    fun unlisten(l: (Trip?) -> Unit) { listeners.remove(l) }
    private fun emit() { val t = trip; main.post { listeners.toList().forEach { it(t) } } }

    private val reTime = Regex("""\b([01]?\d|2[0-3])[:.]([0-5]\d)\b""")
    private val reKm = Regex("""(\d+(?:[.,]\d+)?)\s*(km|m)\b""", RegexOption.IGNORE_CASE)
    private val reH = Regex("""(\d+)\s*(h|ora|ore|hr)\b""", RegexOption.IGNORE_CASE)
    private val reMin = Regex("""(\d+)\s*(min|minuti|mins)\b""", RegexOption.IGNORE_CASE)

    private var lastLog = 0L

    /** Texts written inside a custom notification layout (Waze draws its own card). */
    private fun viewTexts(ctx: android.content.Context, rv: android.widget.RemoteViews?): List<String> {
        if (rv == null) return emptyList()
        return try {
            val root = rv.apply(ctx, android.widget.FrameLayout(ctx))
            val out = ArrayList<String>()
            fun walk(v: android.view.View) {
                if (v is android.widget.TextView) v.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
                if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
            walk(root); out
        } catch (e: Exception) { emptyList() }
    }

    fun onPosted(ctx: android.content.Context, sbn: StatusBarNotification) {
        val app = NAV_APPS[sbn.packageName] ?: return
        val n = sbn.notification
        val ex = n.extras
        val fromExtras = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_SUB_TEXT, Notification.EXTRA_BIG_TEXT, Notification.EXTRA_INFO_TEXT, Notification.EXTRA_SUMMARY_TEXT)
            .mapNotNull { ex.getCharSequence(it)?.toString()?.trim() }.filter { it.isNotEmpty() }
        @Suppress("DEPRECATION")
        val fromViews = if (fromExtras.size < 2) viewTexts(ctx, n.bigContentView ?: n.contentView) else emptyList()
        val parts = (fromExtras + fromViews).distinct()
        val raw = parts.joinToString(" | ")
        val ongoing = n.flags and Notification.FLAG_ONGOING_EVENT != 0
        // record what Waze/Maps really write, at most every 30 s, so the reader can be tuned
        val now = System.currentTimeMillis()
        if (raw != lastRaw && now - lastLog > 30_000) {
            lastLog = now
            Diagnostics.note(ctx, "navigatore $app [fissa=$ongoing cat=${n.category}] testo: ${raw.ifEmpty { "(vuoto)" }}".take(400))
        }
        if (raw.isEmpty() || raw == lastRaw) return
        // a live trip needs a duration or a distance plus an arrival time somewhere
        val looksLikeTrip = reMin.containsMatchIn(raw) || reH.containsMatchIn(raw) || (reKm.containsMatchIn(raw) && reTime.containsMatchIn(raw))
        if (!looksLikeTrip) return
        lastRaw = raw
        // prefer the summary line (time left / arrival), not the distance to the next turn
        val summary = parts.filter { reMin.containsMatchIn(it) || reH.containsMatchIn(it) || reTime.containsMatchIn(it) }
        val all = (summary.ifEmpty { parts }).joinToString(" ")
        val km = reKm.findAll(all).lastOrNull()?.let {
            val v = it.groupValues[1].replace(',', '.').toDoubleOrNull()
            if (v != null && it.groupValues[2].equals("m", true)) v / 1000 else v
        }
        val h = reH.find(all)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val m = reMin.find(all)?.groupValues?.get(1)?.toIntOrNull()
        val minutes = if (m != null || h > 0) h * 60 + (m ?: 0) else null
        val etaMatch = Regex("""(?i)(arrivo|arriv|eta|alle)\D{0,12}(\d{1,2}[:.]\d{2})""").find(all)?.groupValues?.get(2)
            ?: reTime.findAll(all).lastOrNull()?.value
        val dest = parts.firstOrNull { p -> reKm.find(p) == null && reMin.find(p) == null && reTime.find(p) == null && p.length in 3..60 }
        if (startKm == null && km != null) startKm = km
        if (startMin == null && minutes != null) startMin = minutes
        val prog = when {
            km != null && startKm != null && startKm!! > 0.05 -> 1f - (km / startKm!!).toFloat()
            minutes != null && startMin != null && startMin!! > 0 -> 1f - minutes.toFloat() / startMin!!
            else -> 0f
        }.coerceIn(0f, 1f)
        trip = Trip(app, dest, etaMatch?.replace('.', ':'), km, minutes, prog, raw)
        emit()
    }

    fun onRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName !in NAV_APPS) return
        if (trip == null || sbn.packageName != NAV_APPS.entries.firstOrNull { it.value == trip?.app }?.key) return
        trip = null; startKm = null; startMin = null; lastRaw = ""
        emit()
    }
}
