package pro.alyakin.uvindex

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

// Модели данных приложения. Не зависят от источника: любой UvSource приводит свой ответ к ним.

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
    /** День, к которому относятся hourly; null — день загрузки. После полуночи — следующий день из кеша. */
    val date: LocalDate? = null,
) {
    val zone: ZoneOffset get() = ZoneOffset.ofTotalSeconds(utcOffsetSec)

    /** Дата и время сейчас — по местному времени места, а не телефона. */
    fun localNow(now: Instant = Instant.now()): LocalDateTime = now.atOffset(zone).toLocalDateTime()

    /**
     * UV сейчас — по линии прогноза: прямая между часовыми точками (5 в 10:00 и 7 в 11:00 дают 6 в 10:30).
     * Та же формула рисует линию на графике, поэтому значение в круге и точка «сейчас» на линии совпадают.
     * Если почасовых данных на сегодня нет (данные вчерашние), — последнее значение источника.
     */
    fun uvNow(now: Instant = Instant.now()): Double {
        val t = nowPosition(now) ?: return uv
        return uvAt(hourly, t)
    }

    /** Положение «сейчас» в часах (10.5 — 10:30) по времени места; null, если данные не за сегодня. */
    fun nowPosition(now: Instant = Instant.now()): Double? {
        if (hourly.size < 24) return null
        val n = now.atOffset(zone)
        val dataDay = date ?: Instant.ofEpochMilli(updatedAt).atOffset(zone).toLocalDate()
        if (n.toLocalDate() != dataDay) return null
        return n.hour + n.minute / 60.0
    }

}

/** Значение на линии прогноза в момент t (часы, 10.5 — 10:30): линейно между соседними часами. */
fun uvAt(hourly: List<Double>, t: Double): Double {
    if (hourly.isEmpty()) return 0.0
    val h = t.toInt().coerceIn(0, hourly.lastIndex)
    val a = hourly[h]
    val b = hourly.getOrElse(h + 1) { a }
    val fraction = t - h
    val delta = b - a
    return (a + delta * fraction).coerceAtLeast(0.0)
}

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

/** Прогноз целиком: сегодня (с текущим значением) и дни вперёд, включая сегодня. */
data class Forecast(val today: UvData, val days: List<DayForecast>)
