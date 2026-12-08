package com.winweather.depth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

data class City(
    val name: String,
    val region: String,
    val country: String,
    val lat: Double,
    val lon: Double
) {
    fun subtitle(): String {
        val parts = listOf(region, country).filter { it.isNotBlank() && it != name }
        return parts.joinToString(", ")
    }
}

data class HourlySlot(
    val time: String,
    val iconKey: String,
    val tempC: Double
)

data class DailySlot(
    val day: String,
    val iconKey: String,
    val minC: Double,
    val maxC: Double
)

data class WeatherState(
    val scene: String,
    val iconKey: String,
    val tempC: Double,
    val feelsLikeC: Double,
    val tempMinC: Double,
    val tempMaxC: Double,
    val humidity: Int,
    val windKmh: Double,
    val rainProb: Int,
    val uvIndex: Double,
    val aqi: Int,
    val pm25: Double,
    val sunrise: String,
    val sunset: String,
    val dayProgress: Float,
    val condition: String,
    val hourly: List<HourlySlot>,
    val daily: List<DailySlot>
)

object WeatherRepository {
    val DEFAULT_CITIES = listOf(
        City("Tangerang Selatan", "Banten", "Indonesia", -6.2886, 106.7179),
        City("Jakarta", "DKI Jakarta", "Indonesia", -6.2088, 106.8456),
        City("Bandung", "Jawa Barat", "Indonesia", -6.9175, 107.6191),
        City("Yogyakarta", "DI Yogyakarta", "Indonesia", -7.7956, 110.3695),
        City("Denpasar", "Bali", "Indonesia", -8.6705, 115.2126)
    )

    val POPULAR_CITIES = listOf(
        City("Surabaya", "Jawa Timur", "Indonesia", -7.2575, 112.7521),
        City("Medan", "Sumatera Utara", "Indonesia", 3.5952, 98.6722),
        City("Semarang", "Jawa Tengah", "Indonesia", -6.9667, 110.4167),
        City("Makassar", "Sulawesi Selatan", "Indonesia", -5.1477, 119.4327),
        City("Bogor", "Jawa Barat", "Indonesia", -6.5971, 106.8060),
        City("Malang", "Jawa Timur", "Indonesia", -7.9666, 112.6326),
        City("Singapore", "Singapore", "Singapore", 1.3521, 103.8198),
        City("Tokyo", "Tokyo", "Japan", 35.6762, 139.6503),
        City("Seoul", "Seoul", "South Korea", 37.5665, 126.9780),
        City("Makkah", "Makkah", "Saudi Arabia", 21.3891, 39.8579)
    )

    private fun decodeWmo(code: Int, isDay: Boolean): Triple<String, String, String> {
        return when (code) {
            0 -> Triple(
                if (isDay) "clear_day" else "clear_night",
                if (isDay) "Cerah" else "Cerah Malam",
                if (isDay) "sun" else "moon"
            )
            1, 2 -> Triple(
                if (isDay) "cloudy_day" else "cloudy_night",
                "Cerah Berawan",
                if (isDay) "partly_day" else "partly_night"
            )
            3, 45, 48 -> Triple(
                if (isDay) "cloudy_day" else "cloudy_night",
                "Berawan",
                "cloud"
            )
            in 51..67, in 80..82 -> Triple("rain", "Hujan Ringan", "rain")
            in 95..99 -> Triple("storm", "Badai Petir", "storm")
            else -> Triple(
                if (isDay) "cloudy_day" else "cloudy_night",
                "Berawan",
                if (isDay) "partly_day" else "partly_night"
            )
        }
    }

    suspend fun searchCities(query: String): List<City> = withContext(Dispatchers.IO) {
        if (query.trim().length < 2) return@withContext emptyList()
        try {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val urlStr = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=8&language=id&format=json"
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6500
                readTimeout = 6500
            }
            val raw = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(raw)
            val arr = json.optJSONArray("results") ?: return@withContext emptyList()
            val out = mutableListOf<City>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                out.add(
                    City(
                        name = obj.getString("name"),
                        region = obj.optString("admin1", ""),
                        country = obj.optString("country", ""),
                        lat = obj.getDouble("latitude"),
                        lon = obj.getDouble("longitude")
                    )
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun fetchAirQuality(lat: Double, lon: Double): Pair<Int, Double> {
        return try {
            val urlStr = "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=$lat&longitude=$lon&current=european_aqi,pm2_5"
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4500
                readTimeout = 4500
            }
            val raw = conn.inputStream.bufferedReader().use { it.readText() }
            val cur = JSONObject(raw).getJSONObject("current")
            Pair(cur.optInt("european_aqi", 24), cur.optDouble("pm2_5", 8.4))
        } catch (_: Exception) {
            Pair(24, 8.4)
        }
    }

    private fun computeSunProgress(sunriseStr: String, sunsetStr: String, currentTimeIso: String): Float {
        return try {
            val sr = LocalTime.parse(sunriseStr.substringAfter("T"))
            val ss = LocalTime.parse(sunsetStr.substringAfter("T"))
            val now = LocalTime.parse(currentTimeIso.substringAfter("T"))
            val totalSec = (ss.toSecondOfDay() - sr.toSecondOfDay()).coerceAtLeast(1)
            val elapsedSec = now.toSecondOfDay() - sr.toSecondOfDay()
            (elapsedSec.toFloat() / totalSec.toFloat()).coerceIn(0f, 1f)
        } catch (_: Exception) {
            0.55f
        }
    }

    suspend fun fetchWeather(city: City): WeatherState = withContext(Dispatchers.IO) {
        try {
            val urlStr = "https://api.open-meteo.com/v1/forecast?latitude=${city.lat}&longitude=${city.lon}" +
                "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,weather_code,wind_speed_10m" +
                "&hourly=temperature_2m,weather_code,is_day&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,uv_index_max,precipitation_probability_max" +
                "&timezone=auto&forecast_days=5"
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 7000
                readTimeout = 7000
            }
            val raw = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(raw)

            val cur = json.getJSONObject("current")
            val curTime = cur.optString("time", "2026-01-01T12:00")
            val temp = cur.getDouble("temperature_2m")
            val feels = cur.getDouble("apparent_temperature")
            val humidity = cur.getInt("relative_humidity_2m")
            val windKmh = cur.getDouble("wind_speed_10m")
            val isDay = cur.getInt("is_day") == 1
            val code = cur.getInt("weather_code")
            val (scene, cond, iconKey) = decodeWmo(code, isDay)

            val hourlyObj = json.getJSONObject("hourly")
            val hTimes = hourlyObj.getJSONArray("time")
            val hTemps = hourlyObj.getJSONArray("temperature_2m")
            val hCodes = hourlyObj.getJSONArray("weather_code")
            val hDays = hourlyObj.getJSONArray("is_day")

            val hourlyList = mutableListOf<HourlySlot>()
            val step = 3
            var idx = 1
            while (hourlyList.size < 6 && idx < hTimes.length()) {
                val tStr = hTimes.getString(idx).substringAfter("T")
                val (_, _, hIcon) = decodeWmo(hCodes.getInt(idx), hDays.getInt(idx) == 1)
                hourlyList.add(HourlySlot(tStr, hIcon, hTemps.getDouble(idx)))
                idx += step
            }

            val dailyObj = json.getJSONObject("daily")
            val dDates = dailyObj.getJSONArray("time")
            val dMax = dailyObj.getJSONArray("temperature_2m_max")
            val dMin = dailyObj.getJSONArray("temperature_2m_min")
            val dCodes = dailyObj.getJSONArray("weather_code")
            val dSunrise = dailyObj.optJSONArray("sunrise")
            val dSunset = dailyObj.optJSONArray("sunset")
            val dUv = dailyObj.optJSONArray("uv_index_max")
            val dRainProb = dailyObj.optJSONArray("precipitation_probability_max")

            val dailyList = mutableListOf<DailySlot>()
            for (i in 0 until minOf(5, dDates.length())) {
                val label = if (i == 0) {
                    "Hari Ini"
                } else {
                    LocalDate.parse(dDates.getString(i))
                        .dayOfWeek
                        .getDisplayName(TextStyle.SHORT, Locale("id", "ID"))
                }
                val (_, _, dIcon) = decodeWmo(dCodes.getInt(i), true)
                dailyList.add(
                    DailySlot(
                        day = label,
                        iconKey = dIcon,
                        minC = dMin.getDouble(i),
                        maxC = dMax.getDouble(i)
                    )
                )
            }

            val sunriseRaw = dSunrise?.optString(0, "2026-01-01T05:48") ?: "2026-01-01T05:48"
            val sunsetRaw = dSunset?.optString(0, "2026-01-01T17:58") ?: "2026-01-01T17:58"
            val uvVal = if (isDay) (dUv?.optDouble(0, 5.2) ?: 5.2) else 0.0
            val rainProbVal = dRainProb?.optInt(0, 20) ?: 20
            val (aqiVal, pm25Val) = fetchAirQuality(city.lat, city.lon)

            WeatherState(
                scene = scene,
                iconKey = iconKey,
                tempC = temp,
                feelsLikeC = feels,
                tempMinC = dailyList.firstOrNull()?.minC ?: (temp - 4.0),
                tempMaxC = dailyList.firstOrNull()?.maxC ?: (temp + 3.0),
                humidity = humidity,
                windKmh = windKmh,
                rainProb = rainProbVal,
                uvIndex = uvVal,
                aqi = aqiVal,
                pm25 = pm25Val,
                sunrise = sunriseRaw.substringAfter("T"),
                sunset = sunsetRaw.substringAfter("T"),
                dayProgress = computeSunProgress(sunriseRaw, sunsetRaw, curTime),
                condition = cond,
                hourly = hourlyList,
                daily = dailyList
            )
        } catch (_: Exception) {
            fallbackWeather()
        }
    }

    fun fallbackWeather(): WeatherState {
        return WeatherState(
            scene = "cloudy_day",
            iconKey = "partly_day",
            tempC = 29.0,
            feelsLikeC = 32.0,
            tempMinC = 24.0,
            tempMaxC = 32.0,
            humidity = 68,
            windKmh = 12.0,
            rainProb = 20,
            uvIndex = 5.4,
            aqi = 24,
            pm25 = 8.4,
            sunrise = "05:48",
            sunset = "17:58",
            dayProgress = 0.55f,
            condition = "Cerah Berawan",
            hourly = listOf(
                HourlySlot("15:00", "partly_day", 30.0),
                HourlySlot("18:00", "cloud", 28.0),
                HourlySlot("21:00", "moon", 26.0),
                HourlySlot("00:00", "moon", 25.0),
                HourlySlot("03:00", "partly_night", 24.0),
                HourlySlot("06:00", "sun", 26.0)
            ),
            daily = listOf(
                DailySlot("Hari Ini", "partly_day", 24.0, 32.0),
                DailySlot("Besok", "rain", 23.0, 30.0),
                DailySlot("Kam", "partly_day", 24.0, 31.0),
                DailySlot("Jum", "sun", 24.0, 33.0),
                DailySlot("Sab", "storm", 23.0, 29.0)
            )
        )
    }
}
