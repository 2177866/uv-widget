package pro.alyakin.uvindex

import android.content.Context
import kotlin.math.roundToInt

/** Уровни, советы по защите, окно защиты и время до ожога. Все оценки приблизительные. */
object Sun {

    /**
     * Текущий UV с одним знаком после запятой (5,3 или 5.3 — по языку). Значение между часами считается
     * линейно, и дробь показывает, где именно на линии графика оно находится. Целое — без дроби: 11, а не 11.0.
     */
    fun formatUv(uv: Double): String {
        val tenths = Math.round(uv * 10)
        return if (tenths % 10 == 0L) (tenths / 10).toString()
               else String.format(java.util.Locale.getDefault(), "%.1f", tenths / 10.0)
    }

    /** Минимальная эритемная доза (Дж/м²) по типу кожи Фицпатрика I–VI. */
    private val MED = mapOf(1 to 200.0, 2 to 250.0, 3 to 300.0, 4 to 450.0, 5 to 600.0, 6 to 1000.0)

    /** Уровень по шкале ВОЗ: подпись и цвет. */
    fun level(ctx: Context, uv: Double): Pair<String, Int> {
        val l = UvScale.level(uv)
        val name = when (l) {
            UvScale.Level.LOW -> R.string.level_low
            UvScale.Level.MODERATE -> R.string.level_moderate
            UvScale.Level.HIGH -> R.string.level_high
            UvScale.Level.VERY_HIGH -> R.string.level_very_high
            UvScale.Level.EXTREME -> R.string.level_extreme
        }
        return ctx.getString(name) to l.color
    }

    fun color(uv: Double): Int = UvScale.color(uv)

    data class Advice(val emoji: String, val label: Int)

    /**
     * Что надеть/сделать — по рекомендациям ВОЗ:
     * < 3 — очки в яркий день; 3–5 — очки, крем, шляпа; 6–7 — плюс тень в полдень;
     * 8+ — плюс по возможности переждать полдень в помещении.
     */
    fun advice(uv: Double): List<Advice> {
        val list = mutableListOf(Advice("🕶", R.string.adv_glasses))
        if (uv >= 3) {
            list += Advice("🧴", R.string.adv_sunscreen)
            list += Advice("👒", R.string.adv_hat)
        }
        if (uv >= 6) list += Advice("⛱", R.string.adv_shade)
        if (uv >= 8) list += Advice("🏠", R.string.adv_indoors)
        return list
    }

    fun adviceEmoji(uv: Double) = advice(uv).joinToString(" ") { it.emoji }
    fun adviceText(ctx: Context, uv: Double) =
        advice(uv).joinToString(" · ") { "${it.emoji} ${ctx.getString(it.label)}" }

    /** Часы, когда UV ≥ 3: [с, до) по местному времени места, или null, если защита не нужна. */
    fun protectionWindow(hourly: List<Double>): Pair<Int, Int>? {
        val hours = hourly.indices.filter { hourly[it] >= 3.0 }
        if (hours.isEmpty()) return null
        return hours.first() to (hours.last() + 1)
    }

    fun windowText(ctx: Context, hourly: List<Double>): String =
        protectionWindow(hourly)?.let { (a, b) -> ctx.getString(R.string.window_fmt, a, b) }
            ?: ctx.getString(R.string.window_none)

    /**
     * Минуты до покраснения кожи без крема. 1 ед. UV-индекса = 0,025 Вт/м² эритемного излучения.
     * null — тип кожи не указан или UV слишком низкий (< 1).
     */
    fun burnMinutes(uv: Double, skinType: Int): Int? {
        val med = MED[skinType] ?: return null
        if (uv < 1.0) return null
        return (med / (uv * 0.025 * 60)).roundToInt()
    }

    fun formatMinutes(ctx: Context, min: Int): String = when {
        min < 60 -> ctx.getString(R.string.min_fmt, min)
        min % 60 == 0 -> ctx.getString(R.string.hour_fmt, min / 60)
        else -> ctx.getString(R.string.hour_min_fmt, min / 60, min % 60)
    }

    /** Через сколько минут обновить крем: каждые 2 часа, или раньше, если защиты не хватит. */
    fun reapplyMinutes(uv: Double, skinType: Int, spf: Int): Int {
        val burn = burnMinutes(uv, skinType) ?: return 120
        if (spf <= 0) return 120
        // Реально наносят меньше нормы, поэтому считаем эффективный SPF вдвое ниже заявленного.
        val protected = burn * (spf / 2.0)
        return minOf(120, protected.roundToInt()).coerceAtLeast(15)
    }

    fun temp(t: Double?) = t?.let { "${it.roundToInt()}°" }
}
