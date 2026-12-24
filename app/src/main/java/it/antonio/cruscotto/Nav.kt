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

    fun onPosted(ctx: android.content.Context, sbn: StatusBarNotification) {
        val app = NAV_APPS[sbn.packageName] ?: return
        val n = sbn.notification
        if (n.flags and Notification.FLAG_ONGOING_EVENT == 0) return   // only the live navigation card
        val ex = n.extras
        val parts = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_SUB_TEXT, Notification.EXTRA_BIG_TEXT, Notification.EXTRA_INFO_TEXT)
            .mapNotNull { ex.getCharSequence(it)?.toString()?.trim() }.filter { it.isNotEmpty() }.distinct()
        val raw = parts.joinToString(" | ")
        if (raw.isEmpty() || raw == lastRaw) return
        if (lastRaw.isEmpty() || trip == null) Diagnostics.note(ctx, "navigatore $app: $raw".take(300))
        lastRaw = raw
        val all = parts.joinToString(" ")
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
        if (sbn.notification.flags and Notification.FLAG_ONGOING_EVENT == 0) return
        trip = null; startKm = null; startMin = null; lastRaw = ""
        emit()
    }
}
