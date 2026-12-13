package it.antonio.cruscotto

import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.GradientDrawable

fun Context.dp(v: Float): Int = (v * resources.displayMetrics.density).toInt()

fun Context.prefs(): SharedPreferences = getSharedPreferences("cruscotto", Context.MODE_PRIVATE)

fun Context.dialog(): AlertDialog.Builder = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)

object Glass {
    /** Transparency in percent, 0 = solid Material, 70 = very see-through. Old 4-step setting is carried over. */
    fun percent(p: SharedPreferences): Int =
        p.getInt("glassPct", when (p.getInt("glass", 1)) { 0 -> 0; 1 -> 12; 2 -> 35; else -> 57 }).coerceIn(0, 70)
    fun panelAlpha(pct: Int) = (255 * (1 - pct / 100f)).toInt().coerceIn(70, 255)
    fun skyAlpha(pct: Int) = (255 * (1 - pct / 160f)).toInt().coerceIn(140, 255)
}

fun Context.glassCard(color: Int, alpha: Int, radius: Float = 28f): GradientDrawable = GradientDrawable().apply {
    setColor(withAlpha(color, alpha))
    cornerRadius = dp(radius).toFloat()
    if (alpha < 250) setStroke(dp(1f), Color.argb(30, 255, 255, 255))  // glass edge only when see-through
}

const val SLOT_COUNT = 8
const val GEMINI = "gemini"
const val YOUTUBE = "com.google.android.youtube"

/**
 * Eight places (2 columns x 4 rows): YouTube, Gemini and five contacts by default.
 * Values: app package, "contact:<key>/<id>", "find:<name>" (still to look up), or "" for "+".
 */
fun SharedPreferences.slots(): MutableList<String> {
    val family = Contacts.FAMILY.map { "find:$it" }
    val raw = getString("slots", null) ?: (listOf(YOUTUBE, GEMINI) + family).joinToString(",")
    val list = raw.split(",").toMutableList()
    if (!getBoolean("geminiAdded", false)) {
        // one-time: Gemini goes right after YouTube
        if (GEMINI !in list) list.add(minOf(1, list.size), GEMINI)
        edit().putBoolean("geminiAdded", true).putString("slots", list.joinToString(",")).apply()
    }
    while (list.size < SLOT_COUNT) list.add("")
    val out = list.take(SLOT_COUNT).toMutableList()
    if (!getBoolean("family2Added", false)) {
        // one-time: add Papuzzo and Anna Laura in the new free places
        for (name in listOf("Papuzzo", "Anna Laura")) {
            if (out.none { it.startsWith("find:") && it.removePrefix("find:").equals(name, true) }) {
                val free = out.indexOfFirst { it.isEmpty() }
                if (free >= 0) out[free] = "find:$name"
            }
        }
        edit().putBoolean("family2Added", true).putBoolean("familyAdded", true).putString("slots", out.joinToString(",")).apply()
    }
    if (!getBoolean("familyAdded", false)) {
        // one-time: the empty "+" places become Rosalia, Mattia, Jacopo
        val todo = family.filter { f -> out.none { it == f } }.toMutableList()
        for (i in out.indices) if (out[i].isEmpty() && todo.isNotEmpty()) out[i] = todo.removeAt(0)
        edit().putBoolean("familyAdded", true).putString("slots", out.joinToString(",")).apply()
    }
    if (!getBoolean("annaLauraFix", false)) {
        // "Annalonza" was a dictation slip for Anna Laura
        for (i in out.indices) if (out[i].equals("find:Annalonza", true)) out[i] = "find:Anna Laura"
        edit().putBoolean("annaLauraFix", true).putString("slots", out.joinToString(",")).apply()
    }
    return out
}

fun SharedPreferences.saveSlots(list: List<String>) {
    edit().putString("slots", list.joinToString(",")).apply()
}
