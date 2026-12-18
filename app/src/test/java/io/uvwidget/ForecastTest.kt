package io.uvwidget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/** Разбор ответа Open-Meteo, текущий час, часовой пояс места и окно графика. */
class ForecastTest {

    private fun hours(vararg v: Pair<Int, Double>): List<Double> =
        MutableList(24) { 0.0 }.also { l -> v.forEach { (h, x) -> l[h] = x } }

    /** Ответ для Токио (UTC+9): 08:54 по местному времени. */
    private val tokyo = """
        {"utc_offset_seconds":32400,
         "current":{"time":"2026-06-01T08:54","uv_index":4.2,"temperature_2m":21.5},
         "hourly":{"uv_index":${hours(8 to 4.0, 9 to 5.0, 10 to 7.0, 12 to 9.0).joinToString(",", "[", "]")},
                   "temperature_2m":${List(24) { 20.0 }.joinToString(",", "[", "]")}},
         "daily":{"uv_index_max":[9.0]}}
    """.trimIndent()

    @Test fun currentHourIsTheHourWeAreIn() {
        val d = UvRepository.parseToday(tokyo, "Tokyo", 0)
        assertEquals(8, d.currentHour)
    }

    @Test fun forecastIsNotReplacedByCurrentValue() {
        val d = UvRepository.parseToday(tokyo, "Tokyo", 0)
        assertEquals(4.2, d.uv, 1e-9)
        assertEquals(4.0, d.hourly[8], 1e-9)
        assertEquals(5.0, d.hourly[9], 1e-9)
        assertEquals(9.0, d.uvMaxToday!!, 1e-9)
        assertEquals(21.5, d.temp!!, 1e-9)
    }

    @Test fun usesPlaceTimeZone() {
        val d = UvRepository.parseToday(tokyo, "Tokyo", 0)
        assertEquals(32400, d.utcOffsetSec)
        // 2026-06-01 23:30 UTC — в Токио уже 2 июня, 08:30.
        val now = Instant.parse("2026-06-01T23:30:00Z")
        assertEquals(LocalDate.of(2026, 6, 2), d.localNow(now).toLocalDate())
        assertEquals(8, d.localNow(now).hour)
    }

    @Test fun nullValuesBecomeZero() {
        val body = """{"current":{"time":"2026-06-01T23:00","uv_index":0},
            "hourly":{"uv_index":[null,null,1.5]}}"""
        val d = UvRepository.parseToday(body, null, 0)
        assertEquals(listOf(0.0, 0.0, 1.5), d.hourly)
        assertNull(d.uvMaxToday)
        assertNull(d.temp)
    }

    @Test fun uvBetweenHoursIsInterpolated() {
        // Загружено в 10:00 по UTC, место в UTC: через 30 минут значение между 10:00 (5) и 11:00 (7).
        val t0 = Instant.parse("2026-06-01T10:00:00Z")
        val d = UvData(5.0, 7.0, null, t0.toEpochMilli(), hours(10 to 5.0, 11 to 7.0), 10, utcOffsetSec = 0)
        assertEquals(5.0, d.uvNow(t0.plusSeconds(10 * 60)), 1e-9) // меньше 15 минут — значение Open-Meteo
        assertEquals(6.0, d.uvNow(t0.plusSeconds(30 * 60)), 1e-9)
        assertEquals(5.5, d.uvNow(t0.plusSeconds(15 * 60)), 1e-9)
        assertEquals(7.0, d.uvNow(t0.plusSeconds(60 * 60)), 1e-9)
    }

    @Test fun hourNowMovesWithTimeOnTheSameDay() {
        val t0 = Instant.parse("2026-06-01T10:00:00Z")
        val d = UvData(5.0, 7.0, null, t0.toEpochMilli(), hours(), 10, utcOffsetSec = 0)
        assertEquals(13, d.hourNow(Instant.parse("2026-06-01T13:20:00Z")))
        // На следующий день данные вчерашние — остаётся час загрузки.
        assertEquals(10, d.hourNow(Instant.parse("2026-06-02T09:00:00Z")))
    }

    @Test fun weekParsing() {
        val body = """{"daily":{"time":["2026-06-01","2026-06-02"],"uv_index_max":[8.5,null],
            "temperature_2m_max":[25,26],"temperature_2m_min":[15,16]},
            "hourly":{"uv_index":${List(48) { 1.0 }.joinToString(",", "[", "]")}}}"""
        val w = UvRepository.parseWeek(body)
        assertEquals(2, w.size)
        assertEquals(LocalDate.of(2026, 6, 2), w[1].date)
        assertEquals(8.5, w[0].max, 1e-9)
        assertEquals(0.0, w[1].max, 1e-9)
        assertEquals(24, w[1].hourly.size)
        assertEquals(26.0, w[1].tempMax!!, 1e-9)
    }

    @Test fun chartShowsWholeDayWhenItFits() {
        val day = hours(7 to 0.5, 12 to 8.0, 18 to 0.3)
        assertEquals((6..19).toList(), ChartRenderer.window(day, 12, 24))
    }

    @Test fun narrowChartStartsAtCurrentHour() {
        val day = hours(7 to 0.5, 12 to 8.0, 18 to 0.3)
        assertEquals(listOf(9, 10, 11, 12), ChartRenderer.window(day, 9, 4))
    }

    @Test fun narrowChartAtNightShowsDaylightNotEmptyBars() {
        val day = hours(7 to 0.5, 11 to 6.0, 12 to 8.0, 13 to 6.0, 18 to 0.3)
        assertEquals(listOf(10, 11, 12, 13), ChartRenderer.window(day, 21, 4))
    }

    @Test fun clearSkyModeUsesClearSkyFields() {
        val body = """{"current":{"time":"2026-12-18T16:00","uv_index":2.5,"uv_index_clear_sky":3.9},
            "hourly":{"uv_index":[1.0,2.0],"uv_index_clear_sky":[1.5,3.0]},
            "daily":{"uv_index_max":[8.5],"uv_index_clear_sky_max":[9.5]}}"""
        val normal = UvRepository.parseToday(body, null, 0)
        val clear = UvRepository.parseToday(body, null, 0, clearSky = true)
        assertEquals(2.5, normal.uv, 1e-9)
        assertEquals(3.9, clear.uv, 1e-9)
        assertEquals(listOf(1.5, 3.0), clear.hourly)
        assertEquals(9.5, clear.uvMaxToday!!, 1e-9)
    }
}
