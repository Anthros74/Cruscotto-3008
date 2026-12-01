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
    val LEVELS = listOf("Leggera", "Media", "Forte")
    /** Panel opacity for each transparency level. */
    fun panelAlpha(level: Int) = when (level) { 0 -> 215; 2 -> 95; else -> 150 }
    fun skyAlpha(level: Int) = when (level) { 0 -> 255; 2 -> 180; else -> 220 }
}

fun Context.glassCard(color: Int, alpha: Int, radius: Float = 28f): GradientDrawable = GradientDrawable().apply {
    setColor(withAlpha(color, alpha))
    cornerRadius = dp(radius).toFloat()
    setStroke(dp(1f), Color.argb(34, 255, 255, 255))
}

const val SLOT_COUNT = 4
const val YOUTUBE = "com.google.android.youtube"

/** Four app slots; empty string = "+" waiting for a choice. Default: only YouTube. */
fun SharedPreferences.slots(): MutableList<String> {
    val raw = getString("slots", null) ?: "$YOUTUBE,,,"
    val list = raw.split(",").toMutableList()
    while (list.size < SLOT_COUNT) list.add("")
    return list.take(SLOT_COUNT).toMutableList()
}

fun SharedPreferences.saveSlots(list: List<String>) {
    edit().putString("slots", list.joinToString(",")).apply()
}
