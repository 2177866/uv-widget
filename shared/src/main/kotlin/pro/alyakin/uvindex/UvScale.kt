package pro.alyakin.uvindex

/**
 * Шкала UV-индекса ВОЗ — одна на телефон и часы.
 * Подключается в оба модуля как общий каталог исходников (см. build.gradle.kts).
 */
object UvScale {
    enum class Level(val color: Int) {
        LOW(0xFF4CAF50.toInt()),
        MODERATE(0xFFFDD835.toInt()),
        HIGH(0xFFFB8C00.toInt()),
        VERY_HIGH(0xFFE53935.toInt()),
        EXTREME(0xFF8E24AA.toInt()),
    }

    fun level(uv: Double): Level = when {
        uv < 3 -> Level.LOW
        uv < 6 -> Level.MODERATE
        uv < 8 -> Level.HIGH
        uv < 11 -> Level.VERY_HIGH
        else -> Level.EXTREME
    }

    fun color(uv: Double): Int = level(uv).color
}
