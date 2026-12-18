package io.uvwidget

import android.annotation.SuppressLint
import android.content.Context
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class UvData(
    val uv: Double,
    val uvMaxToday: Double?,
    val place: String?,
    val updatedAt: Long,
    /** UV по часам 0..23 текущих суток (в часовом поясе места). */
    val hourly: List<Double>,
    /** Текущий час в часовом поясе места. */
    val currentHour: Int,
    /** Текущая температура и почасовая на сутки (в выбранных единицах). */
    val temp: Double? = null,
    val hourlyTemp: List<Double> = emptyList(),
)

data class DayForecast(
    val date: java.time.LocalDate,
    val max: Double,
    val hourly: List<Double>,
    val tempMax: Double?,
    val tempMin: Double?,
)

/** Точка, для которой показываем данные. place == null — определить название геокодером. */
data class Target(val lat: Double, val lon: Double, val place: String?)

object UvRepository {

    /** Где показывать UV: выбранный город или геолокация телефона. */
    suspend fun target(context: Context): Target? {
        val prefs = Prefs(context)
        if (!prefs.useGps) {
            return prefs.city?.let { Target(it.lat, it.lon, it.name) }
        }
        return gpsLocation(context)?.let { Target(it.first, it.second, null) }
    }

    @SuppressLint("MissingPermission")
    private suspend fun gpsLocation(context: Context): Pair<Double, Double>? {
        val prefs = Prefs(context)
        if (Prefs.hasLocationPermission(context)) {
            val loc = currentLocation(context) ?: lastKnown(context)
            if (loc != null) {
                prefs.saveLocation(loc.latitude, loc.longitude)
                return loc.latitude to loc.longitude
            }
        }
        return prefs.lastLocation()
    }

    /**
     * Геолокация средствами самого Android (LocationManager), без Google Play Services:
     * так приложение работает и на телефонах без сервисов Google.
     */
    @SuppressLint("MissingPermission")
    private suspend fun currentLocation(context: Context): Location? {
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val provider = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) } ?: return null
        return withTimeoutOrNull(20_000) {
            suspendCancellableCoroutine { cont ->
                val cancel = CancellationSignal()
                cont.invokeOnCancellation { cancel.cancel() }
                runCatching {
                    lm.getCurrentLocation(provider, cancel, context.mainExecutor) { if (cont.isActive) cont.resume(it) }
                }.onFailure { if (cont.isActive) cont.resume(null) }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun lastKnown(context: Context): Location? {
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        return runCatching { lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time } }.getOrNull()
    }

    /** Источник: Open-Meteo (бесплатно, без API-ключа). */
    suspend fun fetch(context: Context, t: Target): UvData = withContext(Dispatchers.IO) {
        val json = JSONObject(
            get(
                "https://api.open-meteo.com/v1/forecast" +
                    "?latitude=%.4f&longitude=%.4f".format(Locale.US, t.lat, t.lon) +
                    "&current=uv_index,temperature_2m&hourly=uv_index,temperature_2m&daily=uv_index_max" +
                    "&forecast_days=1&timezone=auto" + unitParam(context)
            )
        )
        val current = json.getJSONObject("current")
        val uv = current.getDouble("uv_index")
        // "2026-12-18T08:54" -> ближайший час: 9
        val hm = current.getString("time").substringAfter('T')
        val h = hm.take(2).toIntOrNull() ?: 12
        val m = hm.drop(3).take(2).toIntOrNull() ?: 0
        val curHour = (if (m >= 30) h + 1 else h).coerceAtMost(23)
        val hArr = json.optJSONObject("hourly")?.optJSONArray("uv_index")
        val hourly = if (hArr == null) mutableListOf() else
            (0 until hArr.length()).map { hArr.optDouble(it).let { v -> if (v.isNaN()) 0.0 else v } }.toMutableList()
        // Выделенный столбец показывает то же значение, что и круг.
        if (curHour in hourly.indices) hourly[curHour] = uv
        val max = json.optJSONObject("daily")?.optJSONArray("uv_index_max")?.optDouble(0)
            ?.takeIf { !it.isNaN() }
        val temp = current.optDouble("temperature_2m").takeIf { !it.isNaN() }
        val tArr = json.optJSONObject("hourly")?.optJSONArray("temperature_2m")
        val hourlyTemp = if (tArr == null) emptyList() else
            (0 until tArr.length()).map { tArr.optDouble(it).let { v -> if (v.isNaN()) 0.0 else v } }
        UvData(uv, max, t.place ?: placeName(context, t.lat, t.lon), System.currentTimeMillis(),
            hourly, curHour, temp, hourlyTemp)
    }

    /** Прогноз на 7 дней: максимум UV и окно защиты по каждому дню. */
    suspend fun fetchWeek(context: Context, t: Target): List<DayForecast> = withContext(Dispatchers.IO) {
        val json = JSONObject(
            get(
                "https://api.open-meteo.com/v1/forecast" +
                    "?latitude=%.4f&longitude=%.4f".format(Locale.US, t.lat, t.lon) +
                    "&hourly=uv_index&daily=uv_index_max,temperature_2m_max,temperature_2m_min" +
                    "&forecast_days=7&timezone=auto" + unitParam(context)
            )
        )
        val daily = json.getJSONObject("daily")
        val dates = daily.getJSONArray("time")
        val maxes = daily.getJSONArray("uv_index_max")
        val tMax = daily.optJSONArray("temperature_2m_max")
        val tMin = daily.optJSONArray("temperature_2m_min")
        val h = json.getJSONObject("hourly").getJSONArray("uv_index")
        (0 until dates.length()).map { day ->
            val hours = (0 until 24).map { i -> h.optDouble(day * 24 + i).let { if (it.isNaN()) 0.0 else it } }
            DayForecast(
                java.time.LocalDate.parse(dates.getString(day)),
                maxes.optDouble(day).let { if (it.isNaN()) 0.0 else it },
                hours,
                tMax?.optDouble(day)?.takeIf { !it.isNaN() },
                tMin?.optDouble(day)?.takeIf { !it.isNaN() },
            )
        }
    }

    private fun unitParam(ctx: Context) = if (Prefs(ctx).fahrenheit) "&temperature_unit=fahrenheit" else ""

    /** Поиск города в стране через Open-Meteo Geocoding. */
    suspend fun searchCities(query: String, countryCode: String?): List<City> = withContext(Dispatchers.IO) {
        val lang = Locale.getDefault().language
        val url = "https://geocoding-api.open-meteo.com/v1/search?count=20&format=json" +
            "&language=$lang&name=" + URLEncoder.encode(query.trim(), "UTF-8") +
            (countryCode?.let { "&countryCode=$it" } ?: "")
        val arr = JSONObject(get(url)).optJSONArray("results") ?: return@withContext emptyList()
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            City(
                o.getString("name"), o.optString("admin1").ifBlank { null },
                o.optString("country_code"), o.getDouble("latitude"), o.getDouble("longitude")
            )
        }
    }

    private fun get(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
        }
        return try {
            if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    @Suppress("DEPRECATION")
    private fun placeName(context: Context, lat: Double, lon: Double): String? = runCatching {
        Geocoder(context, Locale.getDefault()).getFromLocation(lat, lon, 1)
            ?.firstOrNull()?.let { it.locality ?: it.subAdminArea ?: it.adminArea }
    }.getOrNull()

}
