package it.antonio.cruscotto

import android.graphics.Color
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

private fun c(v: Long): Int = v.toInt()

data class Palette(
    val key: String, val label: String,
    val bg: Int, val panel: Int, val ink: Int, val mute: Int,
    val a1: Int, val a2: Int, val a3: Int
)

object Themes {
    val all = listOf(
        Palette("terracotta", "Terracotta", c(0xFF141110), c(0xFF1F1A18), c(0xFFF6EDE4), c(0xFFB9AA9C), c(0xFFE0794F), c(0xFFE9C9A0), c(0xFFF3A37A)),
        Palette("notte", "Blu notte", c(0xFF0C1020), c(0xFF141A30), c(0xFFEEF0F7), c(0xFF9AA3C0), c(0xFFD9B779), c(0xFF8FA6E8), c(0xFFF0D9A8)),
        Palette("salvia", "Salvia", c(0xFF111613), c(0xFF1A221D), c(0xFFEEF3EA), c(0xFFA3B3A5), c(0xFF9FC49A), c(0xFFE8DCC0), c(0xFFC9E3A8))
    )

    fun byKey(k: String?): Palette = all.firstOrNull { it.key == k } ?: all[0]
}

fun blend(a: Int, b: Int, t: Float): Int {
    val u = 1f - t
    return Color.argb(
        (Color.alpha(a) * u + Color.alpha(b) * t).toInt(),
        (Color.red(a) * u + Color.red(b) * t).toInt(),
        (Color.green(a) * u + Color.green(b) * t).toInt(),
        (Color.blue(a) * u + Color.blue(b) * t).toInt()
    )
}

fun withAlpha(color: Int, alpha: Int): Int =
    Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

enum class WxKind { SUN, CLOUD, RAIN, SNOW, STORM, FOG }

/** Colours of the theme nudged toward the weather, so clock and sky stay in harmony. */
fun Palette.tinted(kind: WxKind?, day: Boolean): Palette {
    if (kind == null) return this
    val tint = when {
        !day -> c(0xFF7D8BD6)
        kind == WxKind.SUN -> c(0xFFFFB066)
        kind == WxKind.RAIN || kind == WxKind.STORM -> c(0xFF7FA3C8)
        kind == WxKind.SNOW -> c(0xFFDDE8F5)
        else -> c(0xFFB3BCC8)
    }
    return copy(a1 = blend(a1, tint, 0.2f), a2 = blend(a2, tint, 0.12f))
}

data class Hour(val hour: Int, val temp: Int, val kind: WxKind, val day: Boolean)

data class Weather(
    val place: String,
    val temp: Int,
    val label: String,
    val kind: WxKind,
    val day: Boolean,
    val max: Int,
    val min: Int,
    val rain: Int,
    val wind: Int,
    val windDir: String,
    val hours: List<Hour>,
    val updated: Long
)

object WeatherRepo {

    fun kindOf(code: Int): WxKind = when (code) {
        0, 1 -> WxKind.SUN
        2, 3 -> WxKind.CLOUD
        45, 48 -> WxKind.FOG
        in 71..77, 85, 86 -> WxKind.SNOW
        95, 96, 99 -> WxKind.STORM
        else -> if (code >= 51) WxKind.RAIN else WxKind.CLOUD
    }

    fun label(code: Int, day: Boolean): String = when (code) {
        0 -> if (day) "Sereno" else "Sereno, notte"
        1 -> "Poco nuvoloso"
        2 -> "Parzialmente nuvoloso"
        3 -> "Coperto"
        45, 48 -> "Nebbia"
        51, 53, 55, 56, 57 -> "Pioviggine"
        61 -> "Pioggia leggera"
        63 -> "Pioggia"
        65 -> "Pioggia forte"
        66, 67 -> "Pioggia gelata"
        71, 73, 75, 77 -> "Neve"
        80, 81 -> "Rovesci"
        82 -> "Rovesci forti"
        85, 86 -> "Neve a tratti"
        95 -> "Temporale"
        96, 99 -> "Temporale con grandine"
        else -> "—"
    }

    private fun compass(deg: Double): String {
        val names = arrayOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")
        return names[(((deg % 360) + 22.5) / 45).toInt() % 8]
    }

    /** Blocking call: run it off the main thread. */
    fun fetch(lat: Double, lon: Double, place: String): Weather {
        val url = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f" +
                "&current=temperature_2m,weather_code,wind_speed_10m,wind_direction_10m,is_day" +
                "&hourly=temperature_2m,weather_code,is_day" +
                "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
                "&timezone=auto&forecast_days=2",
            lat, lon
        )
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10000
        conn.readTimeout = 10000
        val text = try {
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
        val root = JSONObject(text)
        val cur = root.getJSONObject("current")
        val code = cur.getInt("weather_code")
        val day = cur.optInt("is_day", 1) == 1
        val daily = root.getJSONObject("daily")
        val hourly = root.getJSONObject("hourly")
        val times = hourly.getJSONArray("time")
        val temps = hourly.getJSONArray("temperature_2m")
        val codes = hourly.getJSONArray("weather_code")
        val days = hourly.getJSONArray("is_day")
        val nowKey = cur.getString("time").take(13)
        var start = 0
        for (i in 0 until times.length()) {
            if (times.getString(i).startsWith(nowKey)) { start = i; break }
        }
        val hours = ArrayList<Hour>()
        for (i in start + 1..start + 6) {
            if (i >= times.length()) break
            hours.add(
                Hour(
                    times.getString(i).substring(11, 13).toInt(),
                    Math.round(temps.getDouble(i)).toInt(),
                    kindOf(codes.getInt(i)),
                    days.getInt(i) == 1
                )
            )
        }
        return Weather(
            place = place,
            temp = Math.round(cur.getDouble("temperature_2m")).toInt(),
            label = label(code, day),
            kind = kindOf(code),
            day = day,
            max = Math.round(daily.getJSONArray("temperature_2m_max").getDouble(0)).toInt(),
            min = Math.round(daily.getJSONArray("temperature_2m_min").getDouble(0)).toInt(),
            rain = daily.getJSONArray("precipitation_probability_max").optInt(0, 0),
            wind = Math.round(cur.getDouble("wind_speed_10m")).toInt(),
            windDir = compass(cur.getDouble("wind_direction_10m")),
            hours = hours,
            updated = System.currentTimeMillis()
        )
    }
}
