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
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import android.os.SystemClock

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
    /** Смещение часового пояса места от UTC (секунды): по нему считаются «сегодня» и текущий час. */
    val utcOffsetSec: Int = systemOffsetSec(),
) {
    val zone: ZoneOffset get() = ZoneOffset.ofTotalSeconds(utcOffsetSec)

    /** Дата и время сейчас — по местному времени места, а не телефона. */
    fun localNow(now: Instant = Instant.now()): LocalDateTime = now.atOffset(zone).toLocalDateTime()

    /**
     * UV сейчас. Сразу после загрузки — значение Open-Meteo «на текущие 15 минут».
     * Позже — линейно между часовыми точками прогноза: 5 в 10:00 и 7 в 11:00 дают 6 в 10:30.
     */
    fun uvNow(now: Instant = Instant.now()): Double {
        if (now.toEpochMilli() - updatedAt < FRESH_MS || hourly.size < 24) return uv
        val n = now.atOffset(zone)
        if (n.toLocalDate() != Instant.ofEpochMilli(updatedAt).atOffset(zone).toLocalDate()) return uv
        val a = hourly[n.hour]
        val b = hourly.getOrElse(n.hour + 1) { a }
        return (a + (b - a) * (n.minute / 60.0)).coerceAtLeast(0.0)
    }

    /** Текущий час места: пока данные за сегодня — по часам, иначе час на момент загрузки. */
    fun hourNow(now: Instant = Instant.now()): Int {
        val n = now.atOffset(zone)
        val fetched = Instant.ofEpochMilli(updatedAt).atOffset(zone)
        return if (n.toLocalDate() == fetched.toLocalDate()) n.hour else currentHour
    }
}

/** Сколько считать значение Open-Meteo «текущим» без пересчёта по прогнозу. */
private const val FRESH_MS = 15 * 60 * 1000L

fun systemOffsetSec(): Int = ZoneId.systemDefault().rules.getOffset(Instant.now()).totalSeconds

data class DayForecast(
    val date: LocalDate,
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
        prefs.recentLocation(LOCATION_CACHE_MS)?.let { return it }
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
        val now = SystemClock.elapsedRealtimeNanos()
        return runCatching {
            lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }
                // Точка старше суток могла остаться в другом городе — лучше спросить заново.
                .filter { now - it.elapsedRealtimeNanos < MAX_FIX_AGE_NS }
                .maxByOrNull { it.elapsedRealtimeNanos }
        }.getOrNull()
    }

    /** Источник: Open-Meteo (бесплатно, без API-ключа). */
    suspend fun fetch(context: Context, t: Target): UvData = withContext(Dispatchers.IO) {
        val body = get(
            "https://api.open-meteo.com/v1/forecast" +
                "?latitude=%.4f&longitude=%.4f".format(Locale.US, t.lat, t.lon) +
                "&current=uv_index,uv_index_clear_sky,temperature_2m" +
                "&hourly=uv_index,uv_index_clear_sky,temperature_2m&daily=uv_index_max,uv_index_clear_sky_max" +
                "&forecast_days=1&timezone=auto" + unitParam(context)
        )
        parseToday(body, t.place ?: placeName(context, t.lat, t.lon), System.currentTimeMillis(), Prefs(context).clearSky)
    }

    /**
     * Ответ Open-Meteo на сегодня. Все часы — по местному времени места (timezone=auto).
     * Текущий час — тот, в котором мы сейчас (в 08:54 это 8). Почасовой прогноз не меняем:
     * круг показывает измеренное сейчас, столбики — прогноз.
     * clearSky — брать UV при ясном небе (без облаков) вместо обычного.
     */
    internal fun parseToday(body: String, place: String?, now: Long, clearSky: Boolean = false): UvData {
        val json = JSONObject(body)
        val uvKey = if (clearSky) "uv_index_clear_sky" else "uv_index"
        val current = json.getJSONObject("current")
        val curHour = current.getString("time").substringAfter('T').take(2).toIntOrNull()?.coerceIn(0, 23) ?: 12
        val hourly = json.optJSONObject("hourly")?.optJSONArray(uvKey).doubles()
        val max = json.optJSONObject("daily")?.optJSONArray(uvKey + "_max")?.optDouble(0)?.takeIf { !it.isNaN() }
        val temp = current.optDouble("temperature_2m").takeIf { !it.isNaN() }
        val hourlyTemp = json.optJSONObject("hourly")?.optJSONArray("temperature_2m").doubles()
        return UvData(
            current.getDouble(uvKey), max, place, now, hourly, curHour, temp, hourlyTemp,
            json.optInt("utc_offset_seconds", systemOffsetSec()),
        )
    }

    /** Пустые значения (null) — 0: ночью Open-Meteo иногда не присылает UV. */
    private fun org.json.JSONArray?.doubles(): List<Double> =
        if (this == null) emptyList() else (0 until length()).map { optDouble(it).let { v -> if (v.isNaN()) 0.0 else v } }

    /** Прогноз на 7 дней: максимум UV и окно защиты по каждому дню. */
    suspend fun fetchWeek(context: Context, t: Target): List<DayForecast> = withContext(Dispatchers.IO) {
        val prefs = Prefs(context)
        val body = get(
            "https://api.open-meteo.com/v1/forecast" +
                "?latitude=%.4f&longitude=%.4f".format(Locale.US, t.lat, t.lon) +
                "&hourly=uv_index,uv_index_clear_sky" +
                "&daily=uv_index_max,uv_index_clear_sky_max,temperature_2m_max,temperature_2m_min" +
                "&forecast_days=7&timezone=auto" + unitParam(context)
        )
        parseWeek(body, prefs.clearSky).also { prefs.weekJson = body }
    }

    /** Неделя из кеша (без сети); прошедшие дни отбрасываются. */
    fun cachedWeek(context: Context, today: LocalDate): List<DayForecast> {
        val prefs = Prefs(context)
        val body = prefs.weekJson ?: return emptyList()
        return runCatching { parseWeek(body, prefs.clearSky).filter { !it.date.isBefore(today) } }
            .getOrDefault(emptyList())
    }

    internal fun parseWeek(body: String, clearSky: Boolean = false): List<DayForecast> {
        val json = JSONObject(body)
        val uvKey = if (clearSky) "uv_index_clear_sky" else "uv_index"
        val daily = json.getJSONObject("daily")
        val dates = daily.getJSONArray("time")
        val maxes = daily.getJSONArray(uvKey + "_max")
        val tMax = daily.optJSONArray("temperature_2m_max")
        val tMin = daily.optJSONArray("temperature_2m_min")
        val h = json.getJSONObject("hourly").getJSONArray(uvKey)
        return (0 until dates.length()).map { day ->
            val hours = (0 until 24).map { i -> h.optDouble(day * 24 + i).let { if (it.isNaN()) 0.0 else it } }
            DayForecast(
                LocalDate.parse(dates.getString(day)),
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

    private fun placeName(context: Context, lat: Double, lon: Double): String? {
        val prefs = Prefs(context)
        prefs.cachedPlace(lat, lon, CACHE_RADIUS_M)?.let { return it }
        @Suppress("DEPRECATION")
        val name = runCatching {
            Geocoder(context, Locale.getDefault()).getFromLocation(lat, lon, 1)
                ?.firstOrNull()?.let { it.locality ?: it.subAdminArea ?: it.adminArea }
        }.getOrNull()
        if (name != null) prefs.cachePlace(lat, lon, name)
        return name
    }

    /** Точка геолокации считается актуальной 45 минут. */
    private const val LOCATION_CACHE_MS = 45 * 60 * 1000L
    private const val MAX_FIX_AGE_NS = 24 * 60 * 60 * 1_000_000_000L
    private const val CACHE_RADIUS_M = 5_000f
}
