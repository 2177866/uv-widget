package pro.alyakin.uvindex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/** Разбор ответа Open-Meteo, часовой пояс места, значение «сейчас» по линии и окно графика. */
class ForecastTest {

    private fun day(vararg v: Pair<Int, Double>): List<Double> =
        MutableList(24) { 0.0 }.also { l -> v.forEach { (h, x) -> l[h] = x } }

    private fun arr(l: List<Any?>) = l.joinToString(",", "[", "]")

    /** Ответ на 2 дня для Токио (UTC+9): сейчас 08:54 по местному времени. */
    private val tokyo = """
        {"utc_offset_seconds":32400,
         "current":{"time":"2026-06-01T08:54","uv_index":4.2,"uv_index_clear_sky":5.1,"temperature_2m":21.5},
         "hourly":{"uv_index":${arr(day(8 to 4.0, 9 to 5.0, 10 to 7.0, 12 to 9.0) + day(12 to 3.0))},
                   "uv_index_clear_sky":${arr(day(8 to 5.0, 12 to 10.0) + day(12 to 6.0))},
                   "temperature_2m":${arr(List(48) { 20.0 })}},
         "daily":{"time":["2026-06-01","2026-06-02"],"uv_index_max":[9.0,null],"uv_index_clear_sky_max":[10.0,6.0],
                  "temperature_2m_max":[25,26],"temperature_2m_min":[15,16]}}
    """.trimIndent()

    /** Загружено 1 июня в 08:54 по Токио. */
    private val loadedAt = Instant.parse("2026-05-31T23:54:00Z")

    private fun parse(clearSky: Boolean = false, now: Instant = loadedAt) =
        OpenMeteoSource.parse(tokyo, "Tokyo", loadedAt.toEpochMilli(), clearSky, now)

    @Test fun afterMidnightTodayIsTakenFromCachedNextDay() {
        // 2 июня 00:30 по Токио, новой загрузки не было: «сегодня» — второй день из того же ответа.
        val now = Instant.parse("2026-06-01T15:30:00Z")
        val d = parse(now = now).today
        assertEquals(LocalDate.of(2026, 6, 2), d.date)
        assertEquals(3.0, d.hourly[12], 1e-9)
        assertEquals(0, d.currentHour)
        assertEquals(0.5, d.nowPosition(now)!!, 1e-9)
        assertEquals(0.0, d.uvNow(now), 1e-9) // ночь — 0, а не вчерашние 4.2
        assertNull(d.uvMaxToday) // максимум на 2 июня в ответе — null
        assertEquals(20.0, d.temp!!, 1e-9) // температура из почасового прогноза
    }

    @Test fun laterTheSameDayHourFollowsTheClockNotTheDownload() {
        // Загружено в 08:54, без сети до 12:20 того же дня.
        val now = Instant.parse("2026-06-01T03:20:00Z")
        val d = parse(now = now).today
        assertEquals(LocalDate.of(2026, 6, 1), d.date)
        assertEquals(12, d.currentHour) // окно узкого виджета — от 12, а не от 8
        assertEquals(9.0, d.uv, 1e-9) // замер current (4.2) устарел — берём час 12 из прогноза
        assertEquals(20.0, d.temp!!, 1e-9) // и температуру тоже, а не 21.5 на момент загрузки
    }

    @Test fun todayAndWeekFromOneResponse() {
        val f = parse()
        assertEquals(8, f.today.currentHour)
        assertEquals(24, f.today.hourly.size)
        assertEquals(5.0, f.today.hourly[9], 1e-9)
        assertEquals(9.0, f.today.uvMaxToday!!, 1e-9)
        assertEquals(21.5, f.today.temp!!, 1e-9)
        assertEquals(2, f.days.size)
        assertEquals(LocalDate.of(2026, 6, 2), f.days[1].date)
        assertEquals(3.0, f.days[1].hourly[12], 1e-9)
        assertEquals(0.0, f.days[1].max, 1e-9) // null → 0
        assertEquals(26.0, f.days[1].tempMax!!, 1e-9)
    }

    @Test fun clearSkyUsesClearSkyFields() {
        val f = parse(clearSky = true)
        assertEquals(5.1, f.today.uv, 1e-9)
        assertEquals(10.0, f.today.hourly[12], 1e-9)
        assertEquals(10.0, f.today.uvMaxToday!!, 1e-9)
        assertEquals(6.0, f.days[1].max, 1e-9)
    }

    @Test fun usesPlaceTimeZone() {
        val d = parse().today
        assertEquals(32400, d.utcOffsetSec)
        // 2026-06-01 23:30 UTC — в Токио уже 2 июня, 08:30.
        val now = Instant.parse("2026-06-01T23:30:00Z")
        assertEquals(LocalDate.of(2026, 6, 2), d.localNow(now).toLocalDate())
        assertEquals(8, d.localNow(now).hour)
    }

    @Test fun missingFieldsDoNotBreakParsing() {
        val f = OpenMeteoSource.parse("""{"hourly":{"uv_index":[null,1.5]}}""", null, 0, false)
        assertEquals(listOf(0.0, 1.5), f.today.hourly)
        assertNull(f.today.uvMaxToday)
        assertNull(f.today.temp)
        assertEquals(0, f.days.size)
    }

    @Test fun nowIsOnTheLineBetweenHours() {
        // Место в UTC, загружено в 10:00: 5 в 10:00 и 7 в 11:00.
        val t0 = Instant.parse("2026-06-01T10:00:00Z")
        val d = UvData(9.9, 7.0, null, t0.toEpochMilli(), day(10 to 5.0, 11 to 7.0), 10, utcOffsetSec = 0)
        assertEquals(5.0, d.uvNow(t0), 1e-9)
        assertEquals(5.5, d.uvNow(t0.plusSeconds(15 * 60)), 1e-9)
        assertEquals(6.0, d.uvNow(t0.plusSeconds(30 * 60)), 1e-9)
        assertEquals(7.0, d.uvNow(t0.plusSeconds(60 * 60)), 1e-9)
        assertEquals(10.5, d.nowPosition(t0.plusSeconds(30 * 60))!!, 1e-9)
    }

    @Test fun yesterdaysDataHasNoNowAndKeepsLastValue() {
        val t0 = Instant.parse("2026-06-01T10:00:00Z")
        val d = UvData(4.2, 7.0, null, t0.toEpochMilli(), day(10 to 5.0), 10, utcOffsetSec = 0)
        val tomorrow = Instant.parse("2026-06-02T09:00:00Z")
        assertNull(d.nowPosition(tomorrow))
        assertEquals(4.2, d.uvNow(tomorrow), 1e-9)
    }

    @Test fun citySearchParsing() {
        val cities = UvRepository.parseCities(
            """{"results":[{"name":"Tokyo","admin1":"Tokyo","country_code":"JP","latitude":35.69,"longitude":139.69,"population":1},
                {"name":"Toki","latitude":35.3,"longitude":137.1}]}"""
        )
        assertEquals(2, cities.size)
        assertEquals("Tokyo", cities[0].label)
        assertEquals("", cities[1].countryCode)
        assertEquals(0, UvRepository.parseCities("{}").size)
    }

    @Test fun chartShowsWholeDayWhenItFits() {
        val d = day(7 to 0.5, 12 to 8.0, 18 to 0.3)
        assertEquals((6..19).toList(), ChartRenderer.window(d, 12, 24))
    }

    @Test fun narrowChartStartsAtCurrentHour() {
        val d = day(7 to 0.5, 12 to 8.0, 18 to 0.3)
        assertEquals(listOf(9, 10, 11, 12), ChartRenderer.window(d, 9, 4))
    }

    @Test fun narrowChartAtNightShowsDaylightNotEmptyHours() {
        val d = day(7 to 0.5, 11 to 6.0, 12 to 8.0, 13 to 6.0, 18 to 0.3)
        assertEquals(listOf(10, 11, 12, 13), ChartRenderer.window(d, 21, 4))
    }
}
