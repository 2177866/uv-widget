package pro.alyakin.uvindex

import java.time.Instant

/**
 * Источник данных UV. Новый провайдер — новый класс; экраны, виджет и уведомления о нём не знают.
 *
 * Ответ кешируется как есть (raw) и разбирается заново при чтении: так смена настроек,
 * которые не требуют новых данных (например, «UV при ясном небе»), работает без сети.
 */
interface UvSource {
    /** Постоянный идентификатор — хранится в настройках и рядом с кешем. */
    val id: String

    /** Подпись источника для экрана (требование лицензии данных). */
    val attribution: String

    /** Загрузить прогноз для точки: сегодня, по часам и на несколько дней вперёд. */
    suspend fun download(target: Target, fahrenheit: Boolean): String

    /** Разобрать сохранённый ответ. fetchedAt — когда он был загружен (мс). */
    /**
     * «Сегодня» в результате — сегодняшний день места на момент now, а не день загрузки:
     * после полуночи виджет берёт новый день из того же кеша.
     */
    fun parse(raw: String, place: String?, fetchedAt: Long, clearSky: Boolean, now: Instant = Instant.now()): Forecast
}

/** Известные источники. Сейчас один; выбор появится в настройках, когда их станет больше. */
object UvSources {
    val all: List<UvSource> = listOf(OpenMeteoSource)
    val default: UvSource = OpenMeteoSource

    fun byId(id: String?): UvSource = all.firstOrNull { it.id == id } ?: default
}
