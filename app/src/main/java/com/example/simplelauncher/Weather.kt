package com.example.simplelauncher

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

data class City(val name: String, val detail: String, val lat: Double, val lon: Double)

data class DayForecast(val date: LocalDate, val code: Int, val max: Int, val min: Int)

data class WeatherData(
    val temp: Int,
    val code: Int,
    val days: List<DayForecast>,
    val fetchedAt: Long,
)

/** 天気の種類。Open-Meteo の天気コード（WMO）をまとめたもの。 */
enum class Sky(val title: String, val glyph: List<String>) {
    CLEAR("clear", listOf("0001000", "0100010", "0011100", "1011101", "0011100", "0100010", "0001000")),
    PARTLY("partly", listOf("0100000", "0010110", "0001111", "0111111", "1111111", "0111110", "0000000")),
    CLOUDY("cloudy", listOf("0000000", "0011100", "0111110", "1111111", "1111111", "0111110", "0000000")),
    FOG("fog", listOf("0000000", "1111111", "0000000", "0111110", "0000000", "1111111", "0000000")),
    RAIN("rain", listOf("0011100", "0111110", "1111111", "0000000", "0100100", "0010010", "0100100")),
    SNOW("snow", listOf("0001000", "0101010", "0011100", "1111111", "0011100", "0101010", "0001000")),
    STORM("storm", listOf("0011100", "0111110", "1111111", "0001000", "0011000", "0001100", "0001000"));

    companion object {
        fun of(code: Int) = when (code) {
            0 -> CLEAR
            1, 2 -> PARTLY
            3 -> CLOUDY
            45, 48 -> FOG
            in 51..67, in 80..82 -> RAIN
            in 71..77, 85, 86 -> SNOW
            in 95..99 -> STORM
            else -> CLOUDY
        }
    }
}

object WeatherApi {
    private const val REFRESH_MS = 30 * 60 * 1000L

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 10_000
        return try {
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /** 都市名で探す。日本語でも探せる。 */
    fun searchCity(query: String): List<City> = runCatching {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val json = JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=6&language=ja&format=json"))
        val arr = json.optJSONArray("results") ?: return emptyList()
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            City(
                name = o.getString("name"),
                detail = listOfNotNull(o.optString("admin1").ifEmpty { null }, o.optString("country").ifEmpty { null })
                    .joinToString(" · "),
                lat = o.getDouble("latitude"),
                lon = o.getDouble("longitude"),
            )
        }
    }.getOrDefault(emptyList())

    private fun parse(json: JSONObject, fetchedAt: Long): WeatherData {
        val cur = json.getJSONObject("current")
        val d = json.getJSONObject("daily")
        val dates = d.getJSONArray("time")
        val days = List(dates.length()) { i ->
            DayForecast(
                date = LocalDate.parse(dates.getString(i)),
                code = d.getJSONArray("weather_code").getInt(i),
                max = Math.round(d.getJSONArray("temperature_2m_max").getDouble(i)).toInt(),
                min = Math.round(d.getJSONArray("temperature_2m_min").getDouble(i)).toInt(),
            )
        }
        return WeatherData(
            temp = Math.round(cur.getDouble("temperature_2m")).toInt(),
            code = cur.getInt("weather_code"),
            days = days,
            fetchedAt = fetchedAt,
        )
    }

    /** 前回の結果を読む。都市が変わっていたら使わない。 */
    fun cached(context: Context, city: City): WeatherData? = runCatching {
        val prefs = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
        val o = JSONObject(prefs.getString("weather_cache", null) ?: return null)
        if (o.getDouble("lat") != city.lat || o.getDouble("lon") != city.lon) return null
        parse(o.getJSONObject("body"), o.getLong("fetchedAt"))
    }.getOrNull()

    /** 古ければ取り直す。失敗したら手元の結果をそのまま返す。 */
    fun refresh(context: Context, city: City, current: WeatherData?): WeatherData? {
        if (current != null && System.currentTimeMillis() - current.fetchedAt < REFRESH_MS) return current
        return runCatching {
            val url = "https://api.open-meteo.com/v1/forecast?latitude=${city.lat}&longitude=${city.lon}" +
                "&current=temperature_2m,weather_code" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min" +
                "&timezone=auto&forecast_days=4"
            val body = JSONObject(get(url))
            val now = System.currentTimeMillis()
            context.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit()
                .putString(
                    "weather_cache",
                    JSONObject().put("lat", city.lat).put("lon", city.lon).put("fetchedAt", now).put("body", body).toString(),
                )
                .apply()
            parse(body, now)
        }.getOrElse { current }
    }
}

@Composable
fun rememberWeather(city: City?): WeatherData? {
    val context = LocalContext.current
    val data by produceState<WeatherData?>(null, city) {
        if (city == null) { value = null; return@produceState }
        value = withContext(Dispatchers.IO) { WeatherApi.cached(context, city) }
        while (true) {
            value = withContext(Dispatchers.IO) { WeatherApi.refresh(context, city, value) }
            delay(5 * 60 * 1000L) // 5 分ごとに古さを確かめ、30 分を過ぎていれば取り直す
        }
    }
    return data
}

/* ---------------- 表示 ---------------- */

@Composable
fun SkyGlyph(sky: Sky, pitch: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(pitch * 7, pitch * 7)) {
        val p = pitch.toPx()
        sky.glyph.forEachIndexed { y, row ->
            row.forEachIndexed { x, c ->
                if (c == '1') {
                    // 雷だけは真ん中の稲妻を赤に
                    val color = if (sky == Sky.STORM && y >= 3) Accent else Fg
                    drawCircle(color, p * 0.4f, Offset(x * p + p / 2, y * p + p / 2))
                }
            }
        }
    }
}

@Composable
fun WeatherCard(city: City?, modifier: Modifier = Modifier) {
    val data = rememberWeather(city)
    BoxWithConstraints(modifier.background(Card, RoundedCornerShape(18.dp)).padding(12.dp)) {
        val wide = maxWidth > 220.dp
        when {
            city == null -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Label("weather")
                Text("設定で都市を選んでください", color = Fg, fontSize = 12.sp)
            }
            data == null -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Label(city.name)
                Label("loading…")
            }
            else -> Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SkyGlyph(Sky.of(data.code), 3.dp)
                        Spacer(Modifier.width(10.dp))
                        DotText("${data.temp}", pitch = 3.6.dp)
                        Text("°", color = Fg, fontSize = 14.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    Label("${city.name} · ${Sky.of(data.code).title}")
                    data.days.firstOrNull()?.let { Label("↑${it.max}° ↓${it.min}°") }
                }
                if (wide) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        data.days.drop(1).take(3).forEach { d ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Label(d.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH))
                                SkyGlyph(Sky.of(d.code), 2.dp)
                                Text("${d.max}°", color = Fg, fontFamily = Mono, fontSize = 11.sp)
                                Text("${d.min}°", color = Dim, fontFamily = Mono, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
