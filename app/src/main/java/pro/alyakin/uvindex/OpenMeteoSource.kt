package pro.alyakin.uvindex

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

/**
 * Open-Meteo: бесплатно, без ключа, CC BY 4.0. Один запрос на всё: текущее значение,
 * почасовой прогноз на 7 дней (UV, UV при ясном небе, температура) и дневные максимумы.
 * Все времена — по местному времени места (timezone=auto).
 */
object OpenMeteoSource : UvSource {
    override val id = "open-meteo"
    override val attribution = "Weather data by Open-Meteo.com (CC BY 4.0)"

    private const val DAYS = 7
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun download(target: Target, fahrenheit: Boolean): String = Http.get(
        "https://api.open-meteo.com/v1/forecast" +
            "?latitude=%.4f&longitude=%.4f".format(Locale.US, target.lat, target.lon) +
            "&current=uv_index,uv_index_clear_sky,temperature_2m" +
            "&hourly=uv_index,uv_index_clear_sky,temperature_2m" +
            "&daily=uv_index_max,uv_index_clear_sky_max,temperature_2m_max,temperature_2m_min" +
            "&forecast_days=$DAYS&timezone=auto" +
            if (fahrenheit) "&temperature_unit=fahrenheit" else ""
    )

    override fun parse(raw: String, place: String?, fetchedAt: Long, clearSky: Boolean, now: Instant): Forecast {
        val r = json.decodeFromString<Response>(raw)
        val hourlyUv = (if (clearSky) r.hourly.uvClearSky else r.hourly.uv).zeroed()
        val hourlyTemp = r.hourly.temperature.zeroed()
        val dailyMax = if (clearSky) r.daily.uvClearSkyMax else r.daily.uvMax

        val days = r.daily.time.mapIndexed { i, date ->
            DayForecast(
                LocalDate.parse(date),
                dailyMax.getOrNull(i) ?: 0.0,
                hourlyUv.slice24(i),
                r.daily.temperatureMax.getOrNull(i),
                r.daily.temperatureMin.getOrNull(i),
            )
        }
        val offset = r.utcOffsetSeconds ?: systemOffsetSec()
        val local = now.atOffset(ZoneOffset.ofTotalSeconds(offset))
        // День загрузки — 0; после полуночи без новой загрузки — следующий день из того же ответа.
        val day = days.indexOfFirst { it.date == local.toLocalDate() }.coerceAtLeast(0)
        // Час — всегда местный «сейчас», а не момент загрузки: при разборе из кеша в 15:00 окно графика
        // и узкий виджет должны стоять на 15, а не на утреннем часе загрузки.
        val curHour = local.hour
        // Блок current — замер на момент загрузки ("2026-12-18T08:54"). Берём его, только пока не ушли из того часа.
        val current = r.current?.takeIf {
            it.time?.take(13) == "${local.toLocalDate()}T%02d".format(curHour)
        }
        val today = UvData(
            uv = (if (clearSky) current?.uvClearSky else current?.uv) ?: hourlyUv.getOrElse(day * 24 + curHour) { 0.0 },
            uvMaxToday = dailyMax.getOrNull(day),
            place = place,
            updatedAt = fetchedAt,
            hourly = hourlyUv.slice24(day),
            currentHour = curHour,
            temp = current?.temperature ?: hourlyTemp.getOrNull(day * 24 + curHour),
            hourlyTemp = hourlyTemp.slice24(day),
            utcOffsetSec = offset,
            date = days.getOrNull(day)?.date,
        )
        return Forecast(today, days)
    }

    /** Ночью Open-Meteo присылает null вместо 0. */
    private fun List<Double?>.zeroed() = map { it ?: 0.0 }
    private fun List<Double>.slice24(day: Int) = drop(day * 24).take(24)

    // Ответ API. Все поля необязательны: отсутствие поля — пустой список, а не ошибка разбора.
    @Serializable
    private class Response(
        @SerialName("utc_offset_seconds") val utcOffsetSeconds: Int? = null,
        val current: Current? = null,
        val hourly: Hourly = Hourly(),
        val daily: Daily = Daily(),
    )

    @Serializable
    private class Current(
        val time: String? = null,
        @SerialName("uv_index") val uv: Double? = null,
        @SerialName("uv_index_clear_sky") val uvClearSky: Double? = null,
        @SerialName("temperature_2m") val temperature: Double? = null,
    )

    @Serializable
    private class Hourly(
        @SerialName("uv_index") val uv: List<Double?> = emptyList(),
        @SerialName("uv_index_clear_sky") val uvClearSky: List<Double?> = emptyList(),
        @SerialName("temperature_2m") val temperature: List<Double?> = emptyList(),
    )

    @Serializable
    private class Daily(
        val time: List<String> = emptyList(),
        @SerialName("uv_index_max") val uvMax: List<Double?> = emptyList(),
        @SerialName("uv_index_clear_sky_max") val uvClearSkyMax: List<Double?> = emptyList(),
        @SerialName("temperature_2m_max") val temperatureMax: List<Double?> = emptyList(),
        @SerialName("temperature_2m_min") val temperatureMin: List<Double?> = emptyList(),
    )
}

/** HTTP GET с таймаутами. Ошибка сервера — HttpException с кодом, сети нет — IOException. */
object Http {
    class HttpException(val code: Int) : java.io.IOException("HTTP $code")

    fun get(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
        }
        return try {
            if (conn.responseCode != 200) throw HttpException(conn.responseCode)
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
