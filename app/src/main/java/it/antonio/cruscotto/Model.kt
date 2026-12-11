package it.antonio.cruscotto

import android.graphics.Color
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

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

data class Hour(val hour: Int, val temp: Int, val kind: WxKind, val day: Boolean, val rain: Int = 0)

data class Day(val name: String, val kind: WxKind, val max: Int, val min: Int, val rain: Int)

data class Weather(
    val place: String,
    val temp: Int,
    val feels: Int,
    val label: String,
    val kind: WxKind,
    val day: Boolean,
    val max: Int,
    val min: Int,
    val rain: Int,
    val wind: Int,
    val windDir: String,
    val hours: List<Hour>,
    val days: List<Day>,
    val sunrise: Long,
    val sunset: Long,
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

    private val dayNames = arrayOf("Dom", "Lun", "Mar", "Mer", "Gio", "Ven", "Sab")

    private fun epoch(local: String, offset: Int): Long =
        java.time.LocalDateTime.parse(local).toEpochSecond(java.time.ZoneOffset.ofTotalSeconds(offset)) * 1000L

    /** Blocking call: run it off the main thread. */
    fun fetch(lat: Double, lon: Double, place: String): Weather {
        val url = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f" +
                "&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m,wind_direction_10m,is_day" +
                "&hourly=temperature_2m,weather_code,is_day,precipitation_probability" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset" +
                "&timezone=auto&forecast_days=6",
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
        val offset = root.optInt("utc_offset_seconds", 3600)
        val cur = root.getJSONObject("current")
        val code = cur.getInt("weather_code")
        val day = cur.optInt("is_day", 1) == 1
        val daily = root.getJSONObject("daily")
        val hourly = root.getJSONObject("hourly")
        val times = hourly.getJSONArray("time")
        val temps = hourly.getJSONArray("temperature_2m")
        val codes = hourly.getJSONArray("weather_code")
        val days = hourly.getJSONArray("is_day")
        val probs = hourly.getJSONArray("precipitation_probability")
        val nowKey = cur.getString("time").take(13)
        var start = 0
        for (i in 0 until times.length()) {
            if (times.getString(i).startsWith(nowKey)) { start = i; break }
        }
        val hours = ArrayList<Hour>()
        for (i in start + 1..start + 6) {
            if (i >= times.length()) break
            hours.add(Hour(times.getString(i).substring(11, 13).toInt(), Math.round(temps.getDouble(i)).toInt(),
                kindOf(codes.getInt(i)), days.getInt(i) == 1, probs.optInt(i, 0)))
        }
        val dTimes = daily.getJSONArray("time")
        val dCodes = daily.getJSONArray("weather_code")
        val dMax = daily.getJSONArray("temperature_2m_max")
        val dMin = daily.getJSONArray("temperature_2m_min")
        val dRain = daily.getJSONArray("precipitation_probability_max")
        val dayList = ArrayList<Day>()
        for (i in 1 until dTimes.length()) {
            val dow = java.time.LocalDate.parse(dTimes.getString(i)).dayOfWeek.value % 7
            dayList.add(Day(dayNames[dow], kindOf(dCodes.getInt(i)), Math.round(dMax.getDouble(i)).toInt(), Math.round(dMin.getDouble(i)).toInt(), dRain.optInt(i, 0)))
        }
        return Weather(
            place = place,
            temp = Math.round(cur.getDouble("temperature_2m")).toInt(),
            feels = Math.round(cur.optDouble("apparent_temperature", cur.getDouble("temperature_2m"))).toInt(),
            label = label(code, day),
            kind = kindOf(code),
            day = day,
            max = Math.round(dMax.getDouble(0)).toInt(),
            min = Math.round(dMin.getDouble(0)).toInt(),
            rain = dRain.optInt(0, 0),
            wind = Math.round(cur.getDouble("wind_speed_10m")).toInt(),
            windDir = compass(cur.getDouble("wind_direction_10m")),
            hours = hours,
            days = dayList,
            sunrise = epoch(daily.getJSONArray("sunrise").getString(0), offset),
            sunset = epoch(daily.getJSONArray("sunset").getString(0), offset),
            updated = System.currentTimeMillis()
        )
    }
}
